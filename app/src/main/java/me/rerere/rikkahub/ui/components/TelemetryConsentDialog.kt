package me.rerere.rikkahub.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.telemetry.Telemetry

/**
 * 首次启动的匿名统计告知。用户明确选择前 Telemetry.initialize 不会上报；
 * 选择“不允许”只关闭统计，不影响任何聊天或本地功能。
 */
@Composable
fun TelemetryConsentDialog() {
    val context = LocalContext.current
    var visible by remember { mutableStateOf(Telemetry.shouldAskConsent(context)) }
    if (!visible) return

    AlertDialog(
        onDismissRequest = { /* 必须明确选择，不能用返回键跳过 */ },
        title = { Text(stringResource(R.string.telemetry_consent_title)) },
        text = { Text(stringResource(R.string.telemetry_consent_message)) },
        confirmButton = {
            TextButton(
                onClick = {
                    Telemetry.recordConsent(context, enabled = true)
                    Telemetry.reportNow(context, BuildConfig.VERSION_NAME, android.os.Build.VERSION.SDK_INT)
                    visible = false
                },
            ) {
                Text(stringResource(R.string.telemetry_consent_allow))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    Telemetry.recordConsent(context, enabled = false)
                    visible = false
                },
            ) {
                Text(stringResource(R.string.telemetry_consent_deny))
            }
        },
    )
}
