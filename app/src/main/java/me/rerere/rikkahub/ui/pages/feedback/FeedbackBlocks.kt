package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.theme.RmTheme

/**
 * 反馈页的块状容器。
 *
 * 用 [Surface] 而不是 Material 3 裸 `Card`：圆角走 [RmTheme.shapes] 的 card 档，
 * 配色走 `surfaceContainerLow`，与设置页的 Expressive 卡片观感一致，
 * 同时不新增 RM-011 的 `legacy_card` 计数。
 */
@Composable
internal fun FeedbackBlock(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val clickModifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Surface(
        modifier = modifier.then(clickModifier),
        shape = RoundedCornerShape(RmTheme.shapes.card.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(content = content)
    }
}
