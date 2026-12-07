package me.rerere.rikkahub.ui.pages.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.RmSpace

/** 正文文案的 testTag：排版回归按它量行数与宽度。 */
internal const val BACKUP_BUSY_NOTE_TAG = "backup_busy_note"

/**
 * 备份 / 恢复进行中的模态对话框。
 *
 * 布局与文案契约（2.3.1 备份文案精简）：
 * 1. 标题只说明当前阶段（备份中、打包中、下载并校验…），正文不再重复「正在备份」；
 * 2. 正文一句话：可能耗时几分钟 + 留在本页，删掉「（几百 MB）」「几十秒」这类括号补充和单起一段的
 *    命令句；320dp 窄屏 + 200% 字号下最多两行；
 * 3. 百分比只在能拿到确定进度时才出现，避免和控制条重复说明。
 *
 * 抽成独立 composable 是为了让仪器测试直接量到「两行以内、不越界、不与百分比重叠」，
 * 生产调用见 [BackupPage]。
 */
@Composable
internal fun BackupBusyDialog(
    label: String,
    fraction: Float?,
    modifier: Modifier = Modifier,
) {
    BackupBusyDialogContent(
        label = label,
        fraction = fraction,
        note = stringResource(R.string.backup_page_busy_note),
        modifier = modifier,
    )
}

/** [BackupBusyDialog] 的实际排版；[note] 单独传入以便按 locale 逐一量宽度。 */
@Composable
internal fun BackupBusyDialogContent(
    label: String,
    fraction: Float?,
    note: String,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = { /* 进行中不可点掉，避免半成品备份 */ },
        modifier = modifier,
        title = {
            Text(
                text = label,
                modifier = Modifier.testTag("backup_busy_title"),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "${(fraction * 100).toInt()}%",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("backup_busy_percent"),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(BACKUP_BUSY_NOTE_TAG),
                )
            }
        },
        confirmButton = {},
    )
}
