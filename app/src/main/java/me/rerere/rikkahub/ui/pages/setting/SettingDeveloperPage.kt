package me.rerere.rikkahub.ui.pages.setting

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.utils.DeveloperOptions
import me.rerere.rikkahub.utils.Diagnostics
import me.rerere.rikkahub.utils.plus
import kotlinx.coroutines.launch
import me.rerere.telemetry.DeleteResult
import me.rerere.telemetry.Telemetry

/** #638：上传范围必须逐项写清，不能只说“诊断信息”。 */
private const val DIAGNOSTICS_DISCLOSURE =
    "将上传：应用版本、Android 版本、ABI、设备性能档位，以及启动/接口/记忆/数据库/渲染等耗时与计数的分桶数值、固定错误码分类。" +
        "不会上传：聊天内容、提示词、记忆正文、模型名称、API 地址、Key、账号、Cookie、文件与路径、截图、剪贴板、位置、设备标识、原始日志或异常文本。"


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
    var deleting by remember { mutableStateOf(false) }
    var deleteStatus by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var confirmUpload by remember { mutableStateOf(false) }
    var showDiagDetails by remember { mutableStateOf(false) }
    val lastSuccess = remember(diagnosticsStatus) { Diagnostics.lastSuccessStamp(context) }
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
            verticalArrangement = Arrangement.spacedBy(RmSpace.Lg.value),
        ) {
            item {
                CardGroup {
                    switchItem(
                        checked = enabled,
                        onCheckedChange = {
                            enabled = it
                            Diagnostics.setStatisticsEnabled(context, it)
                            // 打开就立刻跑一次，不必等到明天；关掉后不再发起任何上报请求
                            if (it && BuildConfig.TELEMETRY_ALLOWED) {
                                Telemetry.reportNow(context, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT)
                            }
                        },
                        headlineContent = { Text(stringResource(R.string.setting_telemetry_title)) },
                        // 一行摘要就够；完整口径放进可点的隐私说明，避免四行长文案把开关挤歪
                        supportingContent = {
                            Text(
                                text = stringResource(R.string.setting_telemetry_desc_short),
                                modifier = Modifier.clickable { showPrivacy = true },
                            )
                        },
                    )
                    item(
                        headlineContent = { Text(stringResource(R.string.setting_telemetry_delete_title)) },
                        supportingContent = {
                            Text(deleteStatus ?: stringResource(R.string.setting_telemetry_delete_summary))
                        },
                        onClick = {
                            if (!deleting) confirmDelete = true
                        },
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
                        headlineContent = { Text(stringResource(R.string.developer_diagnostics_title)) },
                        supportingContent = { Text(stringResource(R.string.developer_diagnostics_desc)) },
                    )
                    item(
                        onClick = {
                            if (!uploading) confirmUpload = true
                        },
                        headlineContent = { Text(stringResource(R.string.developer_diagnostics_upload_now)) },
                        supportingContent = {
                            Text(
                                text = when {
                                    uploading -> stringResource(R.string.developer_diagnostics_uploading)
                                    lastSuccess != null -> stringResource(
                                        R.string.developer_diagnostics_upload_ok,
                                        lastSuccess,
                                    )
                                    else -> stringResource(R.string.developer_diagnostics_never)
                                },
                                modifier = Modifier.clickable { showDiagDetails = true },
                            )
                        },
                    )
                }
            }

            item {
                CardGroup {
                    item(
                        onClick = { navController.navigate(Screen.SettingTelemetryStats) },
                        headlineContent = { Text(stringResource(R.string.setting_telemetry_console)) },
                        supportingContent = { Text(stringResource(R.string.developer_diagnostics_stats_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.FeedbackAdmin) },
                        headlineContent = { Text(stringResource(R.string.feedback_admin_title)) },
                        supportingContent = { Text(stringResource(R.string.feedback_admin_entry_desc)) },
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
                        headlineContent = { Text(stringResource(R.string.developer_close)) },
                    )
                }
            }
        }
    }
    // 在 Composable 作用域解析资源，协程里不再持有 LocalContext 抓取文案，避免配置变化后的旧值。
    val telemetryDeletedText = stringResource(R.string.setting_telemetry_delete_deleted)
    val telemetryNothingText = stringResource(R.string.setting_telemetry_delete_nothing)
    val telemetryFailedTemplate = stringResource(R.string.setting_telemetry_delete_failed)

    if (showDiagDetails) {
        AlertDialog(
            onDismissRequest = { showDiagDetails = false },
            title = { Text(stringResource(R.string.developer_diagnostics_details_title)) },
            text = { Text(Diagnostics.summary(context)) },
            confirmButton = {
                TextButton(onClick = { showDiagDetails = false }) {
                    Text(stringResource(R.string.confirm))
                }
            },
        )
    }

    if (confirmUpload) {
        AlertDialog(
            onDismissRequest = { if (!uploading) confirmUpload = false },
            title = { Text("上传诊断日志？") },
            text = {
                Text(
                    if (Telemetry.isEnabled(context)) {
                        DIAGNOSTICS_DISCLOSURE
                    } else {
                        "匿名统计已关闭，本次是你在开发者选项里的单独手动上传。范围同自动上报：$DIAGNOSTICS_DISCLOSURE"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !uploading,
                    onClick = {
                        confirmUpload = false
                        uploading = true
                        scope.launch {
                            diagnosticsStatus = Diagnostics.uploadNow(
                                context,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE.toIntOrNull() ?: 0,
                                Build.VERSION.SDK_INT,
                                explicitlyConfirmed = true,
                            )
                            diagnosticsStatus += " · " + Diagnostics.summary(context)
                            uploading = false
                        }
                    },
                ) { Text("确认上传") }
            },
            dismissButton = {
                TextButton(enabled = !uploading, onClick = { confirmUpload = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text(stringResource(R.string.setting_telemetry_delete_confirm_title)) },
            text = {
                Text(stringResource(R.string.setting_telemetry_delete_confirm_message))
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        deleting = true
                        scope.launch {
                            val result = Telemetry.deleteAll(context)
                            // 删除已上报数据的同时清掉本地待补报的崩溃计数，否则下次
                            // 崩溃会把这些「已删除」的计数重新补报上去。
                            Diagnostics.clearPendingCrashes(context)
                            deleteStatus = when (result) {
                                DeleteResult.Deleted -> telemetryDeletedText
                                DeleteResult.NothingToDelete -> telemetryNothingText
                                is DeleteResult.Failed -> telemetryFailedTemplate.format(result.reason)
                            }
                            deleting = false
                            confirmDelete = false
                        }
                    },
                ) {
                    Text(
                        stringResource(
                            if (deleting) R.string.setting_telemetry_delete_in_progress
                            else R.string.setting_telemetry_delete_action
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = { confirmDelete = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
                )
    }

    if (showPrivacy) {
        AlertDialog(
            onDismissRequest = { showPrivacy = false },
            title = { Text(stringResource(R.string.setting_telemetry_title)) },
            text = { Text(stringResource(R.string.setting_telemetry_desc)) },
            confirmButton = {
                TextButton(onClick = { showPrivacy = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }

}
