package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.DeveloperOptions
import me.rerere.rikkahub.utils.plus
import me.rerere.rikkahub.utils.sortVersionsByVersion
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.max
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.RmInset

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
 * 「统计数据」二级页：从开发者选项进入。
 *
 * 只保留三块信息：规模与活跃、版本/系统分布、近 7 天趋势。长列表默认折叠，
 * 版本号按数值从新到旧排，不按人数。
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
                actions = {
                    if (stats != null && token.isNotBlank()) {
                        TextButton(
                            enabled = !loading,
                            onClick = { refresh(token) },
                        ) { Text(if (loading) "刷新中…" else "刷新") }
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = RmSpace.Lg.value, vertical = RmSpace.Sm.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            if (token.isBlank() || editingToken) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(RmSpace.Lg.value),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
                        ) {
                            Text(
                                if (token.isBlank()) "输入管理员密码" else "重新绑定密码",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "密码只保存在本机，用来读取汇总数据；验证成功后会记住。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    }
                }
            }

            if (loading && stats == null) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = RmSpace.Xxxl.value),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }
                }
            }

            stats?.let { snapshot ->
                item { StatusCard(snapshot) }
                item { OverviewCard(snapshot) }
                item {
                    DistributionCard(
                        title = "版本分布",
                        subtitle = "近 30 天 · 按版本号从新到旧",
                        entries = snapshot.versions,
                        itemLabel = { it },
                    )
                }
                item {
                    DistributionCard(
                        title = "Android 版本",
                        subtitle = "近 30 天 · 按 API 等级从新到旧",
                        entries = snapshot.sdk,
                        itemLabel = { "API $it" },
                    )
                }
                item { TrendCard(snapshot) }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "每台设备每天最多上报一次",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = {
                                editingToken = true
                                password = ""
                                error = null
                            },
                        ) { Text("更换密码") }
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

@Composable
private fun StatusCard(snapshot: TelemetryStats) {
    val color = if (snapshot.paused) MaterialTheme.colorScheme.error else Color(0xFF2E7D32)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = RmSpace.Lg.value, vertical = RmSpace.Md.value),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        ) {
            Box(
                modifier = Modifier
                    .size(RmSpace.Sm.value)
                    .clip(RoundedCornerShape(RmSpace.Xs.value))
                    .background(color),
            )
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                Text(
                    if (snapshot.paused) "采集已暂停" else "采集运行中",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (snapshot.paused) {
                        "服务端暂不收新上报，看板停在停收前。"
                    } else {
                        "只收版本、系统版本与随机安装 ID，不含聊天内容。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OverviewCard(snapshot: TelemetryStats) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
    ) {
        Column(
            modifier = Modifier.padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmInset.Snug.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "累计安装",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        snapshot.installsTotal.toString(),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "近 30 天 +${snapshot.newInstalls30d}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                Metric("MAU", snapshot.mau, Modifier.weight(1f))
                Metric("WAU", snapshot.wau, Modifier.weight(1f))
                Metric("DAU", snapshot.dau, Modifier.weight(1f))
            }
            if (snapshot.installsTotal > 0) {
                Text(
                    "月活跃占累计安装 ${snapshot.mau * 100 / snapshot.installsTotal}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: Long, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun DistributionCard(
    title: String,
    subtitle: String,
    entries: List<Pair<String, Long>>,
    itemLabel: (String) -> String,
) {
    var expanded by remember(entries) { mutableStateOf(false) }
    val sorted = remember(entries) { sortVersionsByVersion(entries) }
    val total = sorted.sumOf { it.second }
    val visible = if (expanded) sorted else sorted.take(6)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
    ) {
        Column(
            modifier = Modifier.padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Snug.value),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sorted.isEmpty()) {
                Text(
                    "还没有数据",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                visible.forEach { (key, count) ->
                    val fraction = if (total <= 0) 0f else count.toFloat() / total
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                    ) {
                        Text(
                            itemLabel(key),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "$count · ${(fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(RmSpace.Xs.value)
                            .clip(RoundedCornerShape(RmSpace.Hairline.value)),
                    )
                }
                if (sorted.size > 6) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(if (expanded) "收起" else "查看全部 ${sorted.size} 项")
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendCard(snapshot: TelemetryStats) {
    val days = snapshot.recentDays
    val peak = days.maxOfOrNull { it.second } ?: 0L
    val activeDays = snapshot.allDays.count { it.second > 0 }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
    ) {
        Column(
            modifier = Modifier.padding(RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value)) {
                    Text("近 7 天活跃", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "峰值 $peak · 有上报 $activeDays/${snapshot.allDays.size} 天",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "今日 ${snapshot.dau}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (days.isEmpty()) {
                Text(
                    "还没有日活数据",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(96.dp),
                    horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    days.forEach { (day, active) ->
                        val ratio = if (peak <= 0) 0f else active.toFloat() / peak
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Text(
                                active.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(RmSpace.Xs.value))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.62f)
                                    .height(max(3f, ratio * 56f).dp)
                                    .clip(RoundedCornerShape(topStart = RmSpace.Xs.value, topEnd = RmSpace.Xs.value))
                                    .background(
                                        if (ratio > 0f) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    ),
                            )
                            Spacer(Modifier.height(RmSpace.Tight.value))
                            Text(
                                day.takeLast(5),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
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

private fun JSONObject.pairs(field: String): List<Pair<String, Long>> {
    val obj = optJSONObject(field) ?: return emptyList()
    return buildList {
        obj.keys().forEach { key -> add(key to obj.optLong(key)) }
    }
}
