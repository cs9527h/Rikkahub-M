package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.FeedbackCategory
import me.rerere.rikkahub.data.feedback.FeedbackStatus
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme

/**
 * 「帮助与反馈」里跨页面复用的小部件。
 *
 * 只放状态/分类的文案映射与几个排版用的容器：文案全部走 `feedback_` 前缀的字符串资源，
 * 不在这里拼中文常量，方便以后统一翻译。
 */

/** 分类标签。分类是契约里的枚举，不认识的值在 [FeedbackCategory.fromWire] 里已经落到 OTHER。 */
@Composable
internal fun feedbackCategoryLabel(category: FeedbackCategory): String = stringResource(
    when (category) {
        FeedbackCategory.BUG -> R.string.feedback_category_bug
        FeedbackCategory.FEATURE -> R.string.feedback_category_feature
        FeedbackCategory.UI -> R.string.feedback_category_ui
        FeedbackCategory.PERFORMANCE -> R.string.feedback_category_performance
        FeedbackCategory.OTHER -> R.string.feedback_category_other
    }
)

/** 状态标签。契约里只有 open / replied / resolved 三种。 */
@Composable
internal fun feedbackStatusLabel(status: FeedbackStatus): String = stringResource(
    when (status) {
        FeedbackStatus.OPEN -> R.string.feedback_status_open
        FeedbackStatus.REPLIED -> R.string.feedback_status_replied
        FeedbackStatus.RESOLVED -> R.string.feedback_status_resolved
    }
)

@Composable
internal fun FeedbackStatusChip(
    status: FeedbackStatus,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val container = when (status) {
        FeedbackStatus.OPEN -> colors.surfaceContainerHighest
        FeedbackStatus.REPLIED -> colors.secondaryContainer
        FeedbackStatus.RESOLVED -> colors.primaryContainer
    }
    val content = when (status) {
        FeedbackStatus.OPEN -> colors.onSurfaceVariant
        FeedbackStatus.REPLIED -> colors.onSecondaryContainer
        FeedbackStatus.RESOLVED -> colors.onPrimaryContainer
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = container,
        contentColor = content,
    ) {
        Text(
            text = feedbackStatusLabel(status),
            modifier = Modifier.padding(horizontal = RmSpace.Snug.value, vertical = RmSpace.Hairline.value),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** 分组小标题，跟设置页的 SectionHeader 一个观感。 */
@Composable
internal fun FeedbackSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = RmTheme.spacing.inlineGap.value),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.primary,
        )
        if (description != null) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 一条可展示的错误 + 可选的手动重试。绝不静默吞掉失败。 */
@Composable
internal fun FeedbackErrorLine(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        if (onRetry != null) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.feedback_retry)) }
        }
    }
}

/** 正文的圆角容器：公告卡片、反馈流条目、空态都用它，保持一致的表面层级。 */
@Composable
internal fun FeedbackSurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = CustomColors.listItemColors.containerColor,
    ) {
        Column(
            modifier = Modifier.padding(RmTheme.spacing.cardPadding.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            content()
        }
    }
}

/** 一行元信息：时间、附件数之类，用 labelMedium，不抢主文案。 */
@Composable
internal fun FeedbackMetaLine(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
