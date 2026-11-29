package me.rerere.rikkahub.ui.pages.setting

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import me.rerere.telemetry.Telemetry
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 统计看板接口：只读聚合数据，凭管理员令牌访问，令牌只在内存里用，不落盘。 */
private const val STATS_ENDPOINT = "https://8.133.167.195/telemetry/admin/api/stats?days=30"

private data class TelemetryStats(
    val installsTotal: Long,
    val newInstalls30d: Long,
    val dau: Long,
    val wau: Long,
    val mau: Long,
    val paused: Boolean,
    val versions: List<Pair<String, Long>>,
)

/**
 * 开发者选项二级页。
 *
 * 关于页最底下只有一个「开发者选项」入口，进来才是统计开关和统计后台：
 * 统计后台要输入管理员密码，密码只在内存里用，不落盘，用来核对上报是否真的到了服务端。
 */
@Composable
fun SettingDeveloperPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(Telemetry.isEnabled(context)) }

    var showPasswordDialog by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var stats by remember { mutableStateOf<TelemetryStats?>(null) }

    fun loadStats(token: String) {
        if (loading) return
        loading = true
        error = null
        scope.launch {
            val result = runCatching { fetchStats(token) }
            loading = false
            result.onSuccess {
                stats = it
                password = token
                showPasswordDialog = false
            }.onFailure {
                error = it.message ?: "加载失败"
            }
        }
    }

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
                    item(
                        onClick = {
                            error = null
                            showPasswordDialog = true
                        },
                        headlineContent = { Text(stringResource(R.string.setting_telemetry_console)) },
                    )
                    stats?.let { snapshot ->
                        item(
                            supportingContent = {
                                Text(
                                    "实例 ${snapshot.installsTotal} · 近30天新增 ${snapshot.newInstalls30d} · " +
                                        "DAU ${snapshot.dau} / WAU ${snapshot.wau} / MAU ${snapshot.mau} · " +
                                        if (snapshot.paused) "采集已暂停" else "采集中"
                                )
                            },
                            headlineContent = { Text("统计看板") },
                        )
                        item(
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (snapshot.versions.isEmpty()) {
                                        Text("还没有版本数据")
                                    } else {
                                        snapshot.versions.forEach { (version, count) ->
                                            Text("$version · $count 个实例")
                                        }
                                    }
                                }
                            },
                            headlineContent = { Text("版本分布（近30天）") },
                        )
                    }
                }
            }

            if (loading) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            error?.let { message ->
                item {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showPasswordDialog) {
        AlertDialog(
            onDismissRequest = { if (!loading) showPasswordDialog = false },
            title = { Text(stringResource(R.string.setting_telemetry_console)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "密码就是服务端的管理员令牌，只在本页使用，不会写入设置或日志。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        label = { Text("管理员密码") },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = password.isNotBlank() && !loading,
                    onClick = { loadStats(password.trim()) },
                ) { Text(if (loading) "加载中…" else "查看") }
            },
            dismissButton = {
                TextButton(enabled = !loading, onClick = { showPasswordDialog = false }) { Text("取消") }
            },
        )
    }
}

private suspend fun fetchStats(token: String): TelemetryStats = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    val request = Request.Builder()
        .url(STATS_ENDPOINT)
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")
        .get()
        .build()
    client.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        when {
            response.code == 401 || response.code == 403 -> throw IllegalStateException("密码不对，或服务端未启用管理接口")
            !response.isSuccessful -> throw IllegalStateException("服务端返回 ${response.code}")
        }
        val json = JSONObject(body)
        val versions = json.optJSONObject("versions")?.let { objectMap ->
            buildList {
                objectMap.keys().forEach { key -> add(key to objectMap.optLong(key)) }
            }.sortedByDescending { it.second }
        }.orEmpty()
        TelemetryStats(
            installsTotal = json.optLong("installs_total"),
            newInstalls30d = json.optLong("new_installs_30d"),
            dau = json.optLong("dau"),
            wau = json.optLong("wau"),
            mau = json.optLong("mau"),
            paused = json.optBoolean("paused"),
            versions = versions,
        )
    }
}
