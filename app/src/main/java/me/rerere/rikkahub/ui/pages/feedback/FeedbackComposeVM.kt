package me.rerere.rikkahub.ui.pages.feedback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.feedback.FeedbackException
import me.rerere.feedback.FeedbackPolicy
import me.rerere.feedback.FeedbackVisibility
import me.rerere.feedback.ImagePart
import me.rerere.feedback.SubmitRequest
import me.rerere.rikkahub.data.feedback.FeedbackDraft
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import java.io.ByteArrayOutputStream

sealed interface SubmitState {
    data object Idle : SubmitState
    data class Uploading(val progress: Float) : SubmitState
    data class Failed(val message: String) : SubmitState
    data class Done(val no: String) : SubmitState
}

data class ComposeUi(
    val draft: FeedbackDraft = FeedbackDraft(),
    val submit: SubmitState = SubmitState.Idle,
    val policy: FeedbackPolicy? = null,
    val imageError: String? = null,
    val diagnosticsPreview: String = "",
)

class FeedbackComposeVM(
    private val repository: FeedbackRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(
        ComposeUi(diagnosticsPreview = repository.diagnosticsPreview().toJson())
    )
    val ui: StateFlow<ComposeUi> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { repository.policy() }
                .onSuccess { policy -> _ui.update { it.copy(policy = policy) } }
        }
    }

    fun setType(type: me.rerere.feedback.FeedbackType) = update { it.copy(type = type) }

    fun setTitle(value: String) = update { it.copy(title = value.take(120)) }

    fun setDescription(value: String) = update { it.copy(description = value.take(5000)) }

    fun setContact(value: String) = update { it.copy(contact = value.take(120)) }

    fun setVisibility(value: FeedbackVisibility) = update { it.copy(visibility = value) }

    fun setAttachDiagnostics(value: Boolean) = update { it.copy(attachDiagnostics = value) }

    private fun update(block: (FeedbackDraft) -> FeedbackDraft) {
        _ui.update { it.copy(draft = block(it.draft)) }
    }

    /** 选图后立刻压缩：长边 2048、JPEG 82，体积超 2 MB 再降质量；EXIF 随重编码丢失。 */
    fun addImages(context: Context, uris: List<Uri>) {
        val room = FeedbackRepository.MAX_IMAGES - _ui.value.draft.images.size
        if (room <= 0) {
            _ui.update { it.copy(imageError = "最多 ${FeedbackRepository.MAX_IMAGES} 张") }
            return
        }
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                uris.take(room).mapNotNull { uri -> runCatching { compress(context, uri) }.getOrNull() }
            }
            if (prepared.isEmpty()) {
                _ui.update { it.copy(imageError = "图片读取失败，请换一张试试") }
                return@launch
            }
            _ui.update { state ->
                state.copy(
                    draft = state.draft.copy(images = (state.draft.images + prepared)),
                    imageError = null,
                )
            }
        }
    }

    fun removeImage(index: Int) {
        _ui.update { state ->
            state.copy(draft = state.draft.copy(images = state.draft.images.filterIndexed { i, _ -> i != index }))
        }
    }

    fun clearImageError() = _ui.update { it.copy(imageError = null) }

    fun submit() {
        val state = _ui.value
        if (state.submit is SubmitState.Uploading) return
        val draft = state.draft
        if (!draft.canSubmit) return
        _ui.update { it.copy(submit = SubmitState.Uploading(0f)) }
        viewModelScope.launch {
            val request = SubmitRequest(
                type = draft.type,
                title = draft.title.trim(),
                body = draft.description.trim(),
                visibility = draft.visibility,
                contact = draft.contact.trim().ifBlank { null },
                diagnosticsJson =
                if (draft.attachDiagnostics) repository.diagnosticsPreview().toJson() else null,
                images = draft.images,
            )
            runCatching {
                repository.submit(request) { progress ->
                    _ui.update { current ->
                        if (current.submit is SubmitState.Uploading) {
                            current.copy(submit = SubmitState.Uploading(progress))
                        } else {
                            current
                        }
                    }
                }
            }.onSuccess { item ->
                _ui.update { it.copy(submit = SubmitState.Done(item.no)) }
                FeedbackEvents.notifySubmitted()
            }.onFailure { error ->
                val message = when (error) {
                    is FeedbackException -> error.message
                    else -> error.message ?: "提交失败，请稍后重试"
                }
                _ui.update { it.copy(submit = SubmitState.Failed(message)) }
            }
        }
    }

    private fun compress(context: Context, uri: Uri): ImagePart {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法读取图片")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) error("不是有效图片")
        var sample = 1
        while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: error("图片解码失败")
        var quality = 82
        var out = encode(bitmap, quality)
        while (out.size > 2 * 1024 * 1024 && quality > 40) {
            quality -= 10
            out = encode(bitmap, quality)
        }
        bitmap.recycle()
        return ImagePart(fileName = "shot-${System.currentTimeMillis()}.jpg", bytes = out)
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        return stream.toByteArray()
    }

    /** 提交前预览用：把当前勾选状态对应的白名单内容原样展示，避免「说的和传的不一致」。 */
    fun diagnosticsReadable(): String {
        val payload = repository.diagnosticsPreview()
        return buildString {
            append("app_version=").append(payload.appVersion).append('\n')
            append("sdk_major=").append(payload.sdkMajor).append('\n')
            append("abi=").append(payload.abi ?: "-").append('\n')
            append("device_tier=").append(payload.deviceTier ?: "-").append('\n')
            append("metrics=").append(payload.metrics.ifEmpty { emptyMap<String, Double>() })
        }
    }
}
