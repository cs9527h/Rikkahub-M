package me.rerere.rikkahub.ui.components.ui

import android.util.Log
import me.rerere.rikkahub.ui.components.runUiOperation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import coil3.compose.rememberAsyncImagePainter
import me.rerere.ui.toast.ToastType
import com.jvziyaoyao.scale.image.pager.ImagePager
import com.jvziyaoyao.scale.zoomable.pager.rememberZoomablePagerState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Download01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.ui.context.LocalToaster
import org.koin.compose.koinInject
import me.rerere.rikkahub.ui.theme.RmSpace

@Composable
fun ImagePreviewDialog(
    images: List<String>,
    initialPage: Int = 0,
    // 底部操作栏里额外的按钮，参数是当前页
    actions: @Composable RowScope.(page: Int) -> Unit = {},
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val filesManager: FilesManager = koinInject()
    val state = rememberZoomablePagerState(initialPage = initialPage) { images.size }
    var detailPage by remember(state) { mutableStateOf<Int?>(null) }
    LaunchedEffect(state) {
        snapshotFlow {
            val page = state.currentPage
            page to imagePreviewDetailCandidate(
                page = page,
                scale = state.zoomableViewState.value?.scale?.value,
                scrolling = state.pagerState.pagerState.isScrollInProgress,
            )
        }.collectLatest { (currentPage, candidate) ->
            if (detailPage != currentPage) detailPage = null
            if (candidate != null && detailPage != candidate) {
                // When the pager changes pages its zoom state updates after composition. Wait for
                // a stable candidate, and avoid extra decodes while the user pinches or swipes.
                delay(180)
                detailPage = candidate
            }
        }
    }
    val toaster = LocalToaster.current
    val lifecycleOwner = LocalLifecycleOwner.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val viewport = imagePreviewViewport(constraints.maxWidth, constraints.maxHeight)
            if (viewport != null) {
                ImagePager(
                    modifier = Modifier.fillMaxSize(),
                    pagerState = state,
                    imageLoader = { index ->
                        val source = images[index]
                        var detailFailed by remember(context, source, viewport) { mutableStateOf(false) }
                        val decodeViewport = if (index == detailPage && index == state.currentPage && !detailFailed) {
                            viewport.detailViewport()
                        } else {
                            viewport
                        }
                        val request = remember(context, source, decodeViewport) {
                            viewportImagePreviewRequest(context, source, decodeViewport)
                        }
                        val painter = rememberAsyncImagePainter(
                            model = request,
                            onError = {
                                if (decodeViewport != viewport) detailFailed = true
                            },
                        )
                        painter to painter.intrinsicSize
                    },
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(1f)
                    .padding(RmSpace.Sm.value),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)
            ) {
                IconButton(
                    onClick = {
                        lifecycleOwner.lifecycleScope.launch {
                            // 保存完成前一直显示，结束后收起，避免和结果提示叠在一起
                            val saving = toaster.showProgress(resources.getString(R.string.image_preview_saving))
                            runUiOperation("Image.saveGallery", { Log.e("ImagePreview", it) }, { saving.dismiss() }) {
                                val imgUrl = images[state.currentPage]
                                filesManager.saveMessageImage(context, imgUrl)
                            }.onSuccess {
                                toaster.show(message = resources.getString(R.string.image_preview_saved), type = ToastType.Success)
                            }.onFailure {
                                toaster.show(
                                    message = it.toString(),
                                    type = ToastType.Error
                                )
                            }
                        }
                    }
                ) {
                    Icon(HugeIcons.Download01, null, tint = Color.White)
                }
                actions(state.currentPage)
            }
        }
    }
}
