package me.rerere.rikkahub.ui.pages.setting

import android.graphics.BitmapFactory
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.launch
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.feedback.FeedbackAttachmentUpload
import me.rerere.rikkahub.data.feedback.FeedbackClient
import me.rerere.rikkahub.data.feedback.FeedbackCreated
import me.rerere.rikkahub.data.feedback.FeedbackDraft
import me.rerere.rikkahub.data.feedback.FeedbackScreenshots
import me.rerere.rikkahub.data.feedback.MyFeedback
import me.rerere.rikkahub.data.feedback.MyFeedbackStore
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.RmSurfaceCard
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmShapeTokens
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.utils.plus
import me.rerere.rikkahub.utils.writeClipboardText

private val FEEDBACK_CATEGORIES = listOf(
    "bug" to "问题",
    "feature" to "功能建议",
    "ui" to "界面体验",
    "performance" to "性能",
    "other" to "其他",
)

private const val MAX_BODY_CHARS = 4000

/**
 * 提交反馈。所有失败都留在本页显示真实原因并可手动重试，
 * 不会「先算成功、后台慢慢发」——那等于静默丢失用户写的内容。
 */
@Composable
fun SettingFeedbackComposePage(client: FeedbackClient = remember { FeedbackClient() }) {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()

    var category by remember { mutableStateOf("bug") }
    var body by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var publicVisible by remember { mutableStateOf(false) }
    var attachDiagnostics by remember { mutableStateOf(false) }
    var screenshots by remember { mutableStateOf<List<FeedbackScreenshots.Prepared>>(emptyList()) }
    var preparing by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var created by remember { mutableStateOf<FeedbackCreated?>(null) }
    var retentionDays by remember { mutableStateOf(180) }

    val diagnostics = remember {
        feedbackDiagnostics(
            appVersion = BuildConfig.VERSION_NAME,
            sdkMajor = Build.VERSION.SDK_INT,
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            heapMaxMb = (Runtime.getRuntime().maxMemory() / 1024 / 1024).toInt(),
        )
    }

    LaunchedEffect(Unit) {
        when (val reply = client.policy()) {
            is me.rerere.rikkahub.data.feedback.FeedbackResult.Ok -> retentionDays = reply.value.retentionDays
            else -> Unit
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (screenshots.size >= FeedbackScreenshots.MAX_COUNT) return@rememberLauncherForActivityResult
        scope.launch {
            preparing = true
            when (val result = FeedbackScreenshots.prepare(context, uri)) {
                is FeedbackScreenshots.Result.Ok -> screenshots = screenshots + result.prepared
                is FeedbackScreenshots.Result.Rejected -> error = result.reason
            }
            preparing = false
        }
    }

    fun submit() {
        if (submitting) return
        val draft = FeedbackDraft(
            category = category,
            body = body,
            contact = contact,
            visibility = if (publicVisible) "public" else "private",
            diagnostics = if (attachDiagnostics) diagnostics else emptyMap(),
            attachments = screenshots.map {
                FeedbackAttachmentUpload(
                    mime = it.mime,
                    dataBase64 = Base64.encodeToString(it.bytes, Base64.NO_WRAP),
                )
            },
        )
        submitting = true
        error = null
        scope.launch {
            when (
                val reply = client.submit(
                    draft = draft,
                    appVersion = BuildConfig.VERSION_NAME,
                    sdkMajor = Build.VERSION.SDK_INT,
                    locale = Locale.getDefault().toLanguageTag(),
                )
            ) {
                is me.rerere.rikkahub.data.feedback.FeedbackResult.Ok -> {
                    val value = reply.value
                    created = value
                    MyFeedbackStore.add(
                        context,
                        MyFeedback(
                            publicId = value.publicId,
                            token = value.queryToken,
                            category = category,
                            summary = body.trim().take(80),
                            createdAt = value.createdAt,
                            status = value.status,
                        ),
                    )
                }

                is me.rerere.rikkahub.data.feedback.FeedbackResult.Failed -> error = reply.message
                is me.rerere.rikkahub.data.feedback.FeedbackResult.Offline -> {
                    error = "网络不可用：${reply.message}。内容还在，可稍后重试。"
                }
            }
            submitting = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("提交反馈") },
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
                RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(RmSpace.Lg.value),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                    ) {
                        Text("反馈类型", style = MaterialTheme.typography.titleSmall)
                        FeedbackCategoryChips(selected = category, onSelect = { category = it })

                        OutlinedTextField(
                            value = body,
                            onValueChange = { if (it.length <= MAX_BODY_CHARS) body = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("发生了什么") },
                            placeholder = { Text("复现步骤、预期结果、实际结果。请勿填写密码或他人隐私。") },
                            minLines = 5,
                            supportingText = { Text("${body.length} / $MAX_BODY_CHARS") },
                        )
                    }
                }
            }

            item {
                RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(RmSpace.Lg.value),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                    ) {
                        Text("截图（可选，最多 3 张）", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "上传前会在本机重新编码，去掉拍摄地点、设备型号等元数据；发送前请自行遮盖聊天内容、账号等私人信息。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        screenshots.forEachIndexed { index, prepared ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                            ) {
                                val bitmap = remember(prepared.bytes) {
                                    BitmapFactory.decodeByteArray(prepared.bytes, 0, prepared.bytes.size)
                                        ?.asImageBitmap()
                                }
                                if (bitmap != null) {
                                    Image(
                                        bitmap = bitmap,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(RoundedCornerShape(RmShapeTokens().md.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("截图 ${index + 1}", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${prepared.bytes.size / 1024} KB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        screenshots = screenshots.filterIndexed { i, _ -> i != index }
                                    },
                                ) { Text("移除") }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Md.value)) {
                            TextButton(
                                enabled = !preparing && screenshots.size < FeedbackScreenshots.MAX_COUNT,
                                onClick = {
                                    picker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                            ) {
                                Text(if (preparing) "处理中…" else "添加截图")
                            }
                        }
                    }
                }
            }

            item {
                RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(RmSpace.Lg.value),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("公开到反馈区", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "只公开正文，联系方式与截图永远不公开；默认关闭。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = publicVisible, onCheckedChange = { publicVisible = it })
                        }
                    }
                }
            }

            item {
                RmSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(RmSpace.Lg.value),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = attachDiagnostics,
                                onCheckedChange = { attachDiagnostics = it },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("附带技术诊断", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "默认不勾选，与匿名统计开关无关；只含下列固定字段，不含聊天、记忆、日志。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (attachDiagnostics) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(RmShapeTokens().md.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(RmSpace.Md.value),
                                verticalArrangement = Arrangement.spacedBy(RmSpace.Hairline.value),
                            ) {
                                diagnostics.forEach { (key, value) ->
                                    Text("$key = $value", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = contact,
                    onValueChange = { if (it.length <= 120) contact = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("联系方式（选填）") },
                    placeholder = { Text("邮箱或其他能找到你的方式，只有开发者可见") },
                    singleLine = true,
                )
            }

            item {
                Text(
                    "提交即表示你同意开发者使用这些内容定位并处理问题。反馈保留 $retentionDays 天，期间可凭查询凭证查看或删除；" +
                        "反馈正文按纯文本保存，不会作为指令执行。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (error != null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        Text(
                            error!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(enabled = !submitting, onClick = { submit() }) { Text("重试") }
                    }
                }
            }

            item {
                Button(
                    onClick = { submit() },
                    enabled = !submitting && !preparing && body.trim().length >= 4,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (submitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text("提交")
                    }
                }
            }
        }
    }

    created?.let { value ->
        AlertDialog(
            onDismissRequest = {
                created = null
                navController.popBackStack()
            },
            title = { Text("已提交") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Text("反馈编号：${value.publicId}")
                    Text(
                        "查询凭证（只显示这一次，请保存好）：",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        value.queryToken,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "凭它可以查看进度、补充说明或删除这条反馈，保留 ${value.retentionDays} 天。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = {
                            context.writeClipboardText("${value.publicId}\n${value.queryToken}")
                        },
                    ) { Text("复制编号与凭证") }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = value.publicId
                        created = null
                        navController.navigate(Screen.FeedbackDetail(id))
                    },
                ) { Text("查看详情") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        created = null
                        navController.popBackStack()
                    },
                ) { Text("完成") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedbackCategoryChips(selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
        FEEDBACK_CATEGORIES.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
    }
}

/** 白名单就是这里列出的字段，界面上预览的也是这一份，不允许出现第二个版本。 */
internal fun feedbackDiagnostics(
    appVersion: String,
    sdkMajor: Int,
    abi: String,
    heapMaxMb: Int,
): Map<String, String> = linkedMapOf(
    "app_version" to appVersion,
    "sdk_major" to sdkMajor.toString(),
    "abi" to abi,
    "heap_max_mb" to heapMaxMb.toString(),
)
