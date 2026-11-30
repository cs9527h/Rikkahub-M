package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.DeveloperOptions
import me.rerere.rikkahub.utils.plus
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 统计看板接口：只读聚合数据，凭管理员令牌访问。 */
private const val STATS_ENDPOINT = "https://8.133.167.195/telemetry/admin/api/stats?days=30"

private data class TelemetryStats(
    val installsTotal: Long,
    val newInstalls30d: Long,
    val dau: Long,
    val wau: Long,
    val mau: Long,
    val paused: Boolean,
    val versions: List<Pair<String, Long>>,
    val sdk: List<Pair<String, Long>>,
    val recentDays: List<Pair<String, Long>>,
    val allDays: List<Pair<String, Long>>,
)

/**
 * 「统计数据」二级页：从开发者选项进入，展示安装规模、活跃、版本与系统分布。
 *
 * 管理员令牌只保存在本机；第一次输入成功后就自动绑定，之后再进来直接拉数据。
 */
@Composable
fun SettingTelemetryStatsPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var token by remember { mutableStateOf(DeveloperOptions.adminToken(context).orEmpty()) }
    var password by remember { mutableStateOf(token) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var stats by remember { mutableStateOf<TelemetryStats?>(null) }
    var editingToken by remember { mutableStateOf(false) }

    fun refresh(useToken: String) {
        if (loading) return
        loading = true
        error = null
        scope.launch {
            val result = runCatching { fetchStats(useToken) }
            loading = false
            result.onSuccess {
                stats = it
                token = useToken
                password = useToken
                DeveloperOptions.setAdminToken(context, useToken)
                editingToken = false
            }.onFailure {
                error = it.message ?: "加载失败"
                if (stats == null) editingToken = true
            }
        }
    }

    // 已绑定过的进来直接拉一次，不再拦一层密码
    LaunchedEffect(Unit) {
        if (token.isNotBlank() && stats == null) refresh(token)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setting_telemetry_console)) },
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
            if (token.isBlank() || editingToken) {
                item {
                    CardGroup {
                        item(
                            headlineContent = { Text(if (token.isBlank()) "输入管理员密码" else "重新绑定密码") },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "密码只保存在本机，用来读取汇总数据；验证成功后会记住，下次进入不再询问。",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("管理员密码") },
                                        visualTransformation = PasswordVisualTransformation(),
                                    )
                                    error?.let {
                                        Text(
                                            it,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                    TextButton(
                                        enabled = password.isNotBlank() && !loading,
                                        onClick = { refresh(password.trim()) },
                                    ) { Text(if (loading) "验证中…" else "保存并查看") }
                                }
                            },
                        )
                    }
                }
            }

            if (loading && stats == null) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { CircularProgressIndicator() }
                }
            }

            stats?.let { snapshot ->
                item {
                    CardGroup {
                        item(
                            headlineContent = { Text("采集状态") },
                            supportingContent = {
                                Text(
                                    if (snapshot.paused) {
                                        "已暂停：服务端暂不收新上报，看板数据停在停收前。"
                                    } else {
                                        "运行中：每台设备每天最多上报一次，只含版本、系统版本与随机安装 ID。"
                                    }
                                )
                            },
                        )
                        item(
                            headlineContent = { Text("安装规模") },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("累计安装实例 ${snapshot.installsTotal}")
                                    Text("近 30 天新增 ${snapshot.newInstalls30d}")
                                    val retained = snapshot.installsTotal - snapshot.newInstalls30d
                                    if (retained > 0) Text("30 天前已存在 $retained")
                                }
                            },
                        )
                        item(
                            headlineContent = { Text("活跃") },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("DAU ${snapshot.dau} · WAU ${snapshot.wau} · MAU ${snapshot.mau}")
                                    if (snapshot.installsTotal > 0) {
                                        val rate = snapshot.mau * 100 / snapshot.installsTotal
                                        Text("月活跃占累计安装 $rate%")
                                    }
                                }
                            },
                        )
                    }
                }

                item {
                    CardGroup {
                        item(
                            headlineContent = { Text("版本分布（近 30 天）") },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (snapshot.versions.isEmpty()) {
                                        Text("还没有版本数据")
                                    } else {
                                        snapshot.versions.forEach { (version, count) ->
                                            Text("$version · $count 个实例（${percent(count, snapshot.versions)}%）")
                                        }
                                    }
                                }
                            },
                        )
                        item(
                            headlineContent = { Text("Android 版本（近 30 天）") },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (snapshot.sdk.isEmpty()) {
                                        Text("还没有系统版本数据")
                                    } else {
                                        snapshot.sdk.forEach { (sdk, count) ->
                                            Text("API $sdk · $count 个实例（${percent(count, snapshot.sdk)}%）")
                                        }
                                    }
                                }
                            },
                        )
                    }
                }

                item {
                    CardGroup {
                        item(
                            headlineContent = { Text("近 7 天活跃") },
                            supportingContent = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (snapshot.recentDays.isEmpty()) {
                                        Text("还没有日活数据")
                                    } else {
                                        snapshot.recentDays.forEach { (day, active) -> Text("$day · $active") }
                                    }
                                }
                            },
                        )
                        item(
                            headlineContent = { Text("近 30 天概览") },
                            supportingContent = {
                                val activeDays = snapshot.allDays.filter { it.second > 0 }
                                val total = snapshot.allDays.sumOf { it.second }
                                val peak = snapshot.allDays.maxOfOrNull { it.second } ?: 0L
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("有上报的天数 ${activeDays.size} / ${snapshot.allDays.size}")
                                    Text("日活合计 $total · 峰值 $peak")
                                    activeDays.lastOrNull()?.let { Text("最近有数据：${it.first} · ${it.second}") }
                                }
                            },
                        )
                        item(
                            headlineContent = { Text("刷新数据") },
                            supportingContent = { Text("重新拉取一次，不会重复上报") },
                            onClick = { token.takeIf { it.isNotBlank() }?.let { refresh(it) } },
                        )
                        item(
                            headlineContent = { Text("更换密码") },
                            onClick = {
                                editingToken = true
                                password = ""
                                error = null
                            },
                        )
                    }
                }

                if (loading) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { CircularProgressIndicator() }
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
    }
}

private fun percent(count: Long, all: List<Pair<String, Long>>): Long {
    val total = all.sumOf { it.second }
    return if (total <= 0) 0 else count * 100 / total
}

private fun JSONObject.pairs(field: String): List<Pair<String, Long>> {
    val obj = optJSONObject(field) ?: return emptyList()
    return buildList {
        obj.keys().forEach { key -> add(key to obj.optLong(key)) }
    }.sortedByDescending { it.second }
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
            response.code == 401 || response.code == 403 ->
                throw IllegalStateException("密码不对，或服务端未启用管理接口")
            !response.isSuccessful -> throw IllegalStateException("服务端返回 ${response.code}")
        }
        val json = JSONObject(body)
        val days = buildList {
            val series = json.optJSONArray("series")
            if (series != null) {
                for (index in 0 until series.length()) {
                    val point = series.optJSONObject(index) ?: continue
                    add(point.optString("day") to point.optLong("active"))
                }
            }
        }
        TelemetryStats(
            installsTotal = json.optLong("installs_total"),
            newInstalls30d = json.optLong("new_installs_30d"),
            dau = json.optLong("dau"),
            wau = json.optLong("wau"),
            mau = json.optLong("mau"),
            paused = json.optBoolean("paused"),
            versions = json.pairs("versions"),
            sdk = json.pairs("sdk"),
            recentDays = days.takeLast(7),
            allDays = days,
        )
    }
}
