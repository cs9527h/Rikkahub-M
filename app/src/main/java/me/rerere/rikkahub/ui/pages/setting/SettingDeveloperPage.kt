package me.rerere.rikkahub.ui.pages.setting

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.DeveloperOptions
import me.rerere.rikkahub.utils.Diagnostics
import me.rerere.rikkahub.utils.plus
import kotlinx.coroutines.launch
import me.rerere.telemetry.Telemetry

/**
 * 开发者选项二级页。
 *
 * 安装后默认隐藏，关于页连点图标 6 次才会出现。页内只有三件事：匿名统计开关、
 * 进入「统计数据」二级页、以及重新隐藏入口；看板数据本身不在这一层展开。
 */
@Composable
fun SettingDeveloperPage() {
    val context = LocalContext.current
    val navController = LocalNavController.current
    var enabled by remember { mutableStateOf(Telemetry.isEnabled(context)) }
    var diagnosticsEnabled by remember { mutableStateOf(Diagnostics.isEnabled(context)) }
    var uploading by remember { mutableStateOf(false) }
    var diagnosticsStatus by remember { mutableStateOf(Diagnostics.summary(context)) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setting_developer_options)) },
                navigationIcon = { BackButton() },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                CardGroup {
                    switchItem(
                        checked = enabled,
                        onCheckedChange = {
                            enabled = it
                            Telemetry.setEnabled(context, it)
                            // 打开就立刻跑一次，不必等到明天；关掉后不再发起任何上报请求
                            if (it) {
                                Telemetry.reportNow(context, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT)
                            }
                        },
                        headlineContent = { Text(stringResource(R.string.setting_telemetry_title)) },
                    )
                }
            }

            item {
                CardGroup {
                    switchItem(
                        checked = diagnosticsEnabled,
                        onCheckedChange = {
                            diagnosticsEnabled = it
                            Diagnostics.setEnabled(context, it)
                        },
                        headlineContent = { Text("上传诊断日志") },
                        supportingContent = {
                            Text("只含机型、系统、内存与首帧耗时，不含聊天内容；默认开启，可随时关闭")
                        },
                    )
                    item(
                        onClick = {
                            if (!uploading) {
                                uploading = true
                                scope.launch {
                                    diagnosticsStatus = Diagnostics.uploadNow(
                                        context,
                                        BuildConfig.VERSION_NAME,
                                        BuildConfig.VERSION_CODE.toIntOrNull() ?: 0,
                                        Build.VERSION.SDK_INT,
                                    )
                                    diagnosticsStatus += " · " + Diagnostics.summary(context)
                                    uploading = false
                                }
                            }
                        },
                        headlineContent = { Text("立即上传诊断日志") },
                        supportingContent = { Text(if (uploading) "上传中…" else diagnosticsStatus) },
                    )
                }
            }

            item {
                CardGroup {
                    item(
                        onClick = { navController.navigate(Screen.SettingTelemetryStats) },
                        headlineContent = { Text(stringResource(R.string.setting_telemetry_console)) },
                        supportingContent = { Text("安装规模、活跃、版本与系统分布") },
                    )
                }
            }

            item {
                CardGroup {
                    item(
                        onClick = {
                            // 只藏入口，不动开关和已保存的令牌；下次连点图标还能回来
                            DeveloperOptions.setVisible(context, false)
                            navController.popBackStack()
                        },
                        headlineContent = { Text("关闭开发者选项") },
                    )
                }
            }
        }
    }
}
