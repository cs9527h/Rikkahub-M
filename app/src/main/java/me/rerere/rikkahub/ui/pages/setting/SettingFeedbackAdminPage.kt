package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.CustomColors

/**
 * 开发者模式下的反馈管理后台（#695）。
 *
 * 与统计看板、技术诊断共用同一枚 `TELEMETRY_ADMIN_TOKEN`：一次授权，三个模块通用。
 * 骨架占位，实现在 `feat/feedback-admin` 分支补齐。
 */
@Composable
fun SettingFeedbackAdminPage() {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("反馈管理") },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
    ) { innerPadding ->
        Text(text = "", modifier = Modifier.fillMaxSize())
        innerPadding
    }
}
