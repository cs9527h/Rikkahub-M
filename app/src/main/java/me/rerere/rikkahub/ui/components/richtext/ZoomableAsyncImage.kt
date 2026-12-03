package me.rerere.rikkahub.ui.components.richtext

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.DefaultAlpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.request.placeholder
import coil3.size.Precision
import coil3.size.Scale
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.ui.ImagePreviewDialog
import me.rerere.rikkahub.ui.modifier.shimmer
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.utils.ImageDecodeSizing
import me.rerere.ui.components.LocalExportContext

@Composable
fun ZoomableAsyncImage(
    model: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    contentScale: ContentScale = ContentScale.Fit,
    alpha: Float = DefaultAlpha,
    /**
     * RM-005：显示位固定高度时传进来（例如聊天缩略图 72dp）。
     *
     * 请求尺寸必须由显示位决定，不能交给 Coil 从布局约束里推：LazyRow / 无界高度等
     * 场景约束里会出现 Infinity，Coil 只能退回原图尺寸，一张长图会在几十 dp 的缩略图里
     * 解码出上百 MB。传 null 时按「宽度上限 × 宽度上限」的方框解码（仍受长边上限裁剪）。
     */
    decodeHeight: Dp? = null,
) {
    var showImageViewer by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val placeholder = if(LocalDarkMode.current) R.drawable.placeholder_dark else R.drawable.placeholder
    val export = LocalExportContext.current
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val decodeBox = remember(decodeHeight, screenWidthPx, density.density) {
        ImageDecodeSizing.displayBox(
            fixedHeightPx = decodeHeight?.let { with(density) { it.roundToPx() } },
            maxWidthPx = screenWidthPx,
        )
    }
    val coilModel = ImageRequest.Builder(context)
        .data(model)
        // 明确的解码盒 + INEXACT：解码器按盒裁剪，不再按原图尺寸分配位图
        .size(decodeBox.width, decodeBox.height)
        .scale(Scale.FIT)
        .precision(Precision.INEXACT)
        .placeholder(placeholder)
        .crossfade(false)
        .allowHardware(!export)
        .build()
    var loading by remember { mutableStateOf(false) }
    AsyncImage(
        model = coilModel,
        contentDescription = contentDescription,
        modifier = modifier
            .shimmer(isLoading = loading)
            .clickable {
                showImageViewer = true
            },
        contentScale = contentScale,
        alpha = alpha,
        alignment = alignment,
        onLoading = {
            loading = true
        },
        onSuccess = {
            loading = false
        },
        onError = {
            loading = false
        },
    )
    if (showImageViewer) {
        ImagePreviewDialog(images = listOf(model ?: "")) {
            showImageViewer = false
        }
    }
}
