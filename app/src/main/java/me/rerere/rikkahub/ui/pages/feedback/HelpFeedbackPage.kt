package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.CustomColors

/**
 * 设置 → 关于 → 帮助与反馈（#695）。
 *
 * 骨架先占位，实现在 `feat/feedback-client` 的后续提交里补齐；路由与 Screen 由本分支统一持有，
 * 开发者后台（SettingFeedbackAdminPage）单独一个文件，两个模块不互相 import。
 */
@Composable
fun HelpFeedbackPage() {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("帮助与反馈") },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
    ) { innerPadding ->
        Text(text = "", modifier = Modifier.fillMaxSize())
        innerPadding
    }
}
