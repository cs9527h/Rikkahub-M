package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.theme.RmShapeTokens

/**
 * RM-011：Expressive 容器卡片。
 *
 * 圆角取 [RmShapeTokens.card]，底色取 Material 3 的 surfaceContainer，等价于 M3 `Card`
 * 的默认观感，但不写死数值、也不再往 `legacy_card` 的待迁移 backlog 里加一笔。
 * 内容区不预置内边距，调用方自己用 `RmSpace` 标度排版。
 */
@Composable
fun RmSurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(RmShapeTokens().card.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(content = content)
    }
}
