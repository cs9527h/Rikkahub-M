package me.rerere.rikkahub.ui.components.file

import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
import java.io.File
import java.io.IOException
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt
import me.rerere.rikkahub.ui.theme.RmSpace

internal data class ManagedPdfPage(val bitmap: Bitmap, val index: Int, val pageCount: Int)

private sealed interface ManagedPdfState {
    data object Loading : ManagedPdfState
    data class Ready(val page: ManagedPdfPage) : ManagedPdfState
    data class Failure(val message: String) : ManagedPdfState
}

/** One bounded bitmap at a time; every descriptor/page/renderer is opened and closed on IO. */
internal suspend fun renderManagedPdfPage(source: File, index: Int): ManagedPdfPage = withContext(Dispatchers.IO) {
    currentCoroutineContext().ensureActive()
    ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            if (renderer.pageCount == 0) throw IOException("PDF 没有可预览的页面")
            val selected = index.coerceIn(0, renderer.pageCount - 1)
            renderer.openPage(selected).use { page ->
                val (width, height) = managedPdfPreviewDimensions(page.width, page.height)
                val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    currentCoroutineContext().ensureActive()
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    currentCoroutineContext().ensureActive()
                    ManagedPdfPage(bitmap, selected, renderer.pageCount)
                } catch (error: Throwable) {
                    bitmap.recycle()
                    throw error
                }
            }
        }
    }
}

/** Guards malicious/extreme page dimensions without allocating a bitmap during tests. */
internal fun managedPdfPreviewDimensions(pageWidth: Int, pageHeight: Int): Pair<Int, Int> {
    require(pageWidth > 0 && pageHeight > 0) { "PDF 页面尺寸无效" }
    val width = pageWidth.toDouble()
    val height = pageHeight.toDouble()
    val scale = min(1440.0 / width, min(2048.0 / height, sqrt(3_000_000.0 / (width * height))))
    return floor(width * scale).toInt().coerceAtLeast(1) to
        floor(height * scale).toInt().coerceAtLeast(1)
}

@Composable
internal fun ManagedFilePreviewPdf(
    source: File,
    modifier: Modifier = Modifier,
    renderPage: suspend (File, Int) -> ManagedPdfPage = ::renderManagedPdfPage,
) {
    var requestedPage by remember(source) { mutableIntStateOf(0) }
    var knownPageCount by remember(source) { mutableIntStateOf(0) }
    // A prior page's Ready state must not remain interactive after changing the target page.
    val rendered = key(source, requestedPage) {
        produceState<ManagedPdfState>(ManagedPdfState.Loading) {
            value = try {
                val page = renderPage(source, requestedPage)
                knownPageCount = page.pageCount
                ManagedPdfState.Ready(page)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ManagedPdfState.Failure("PDF 预览失败：${error.localizedMessage ?: "文件损坏或已加密"}")
            }
        }
    }
    val state by rendered
    val currentIndex = (state as? ManagedPdfState.Ready)?.page?.index ?: requestedPage
    val canNavigate = state != ManagedPdfState.Loading && currentIndex in 0 until knownPageCount
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (val current = state) {
                ManagedPdfState.Loading -> CircularProgressIndicator()
                is ManagedPdfState.Failure -> Text(
                    text = current.message,
                    modifier = Modifier.padding(RmSpace.Xxl.value),
                    color = MaterialTheme.colorScheme.error,
                )
                is ManagedPdfState.Ready -> Image(
                    bitmap = current.page.bitmap.asImageBitmap(),
                    contentDescription = "PDF 第 ${current.page.index + 1} 页",
                    modifier = Modifier.fillMaxSize().padding(RmSpace.Sm.value),
                    contentScale = ContentScale.Fit,
                )
            }
        }
        Row(
            modifier = Modifier.padding(RmSpace.Sm.value),
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Xl.value),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = { requestedPage = currentIndex - 1 },
                enabled = canNavigate && currentIndex > 0,
            ) { Icon(HugeIcons.ArrowLeft01, contentDescription = "上一页") }
            Text(when {
                state == ManagedPdfState.Loading -> "正在读取页面"
                canNavigate -> "${currentIndex + 1} / $knownPageCount"
                else -> "页数不可用"
            })
            FilledTonalIconButton(
                onClick = { requestedPage = currentIndex + 1 },
                enabled = canNavigate && currentIndex < knownPageCount - 1,
            ) { Icon(HugeIcons.ArrowRight01, contentDescription = "下一页") }
        }
    }
}
