package me.rerere.rikkahub.ui.pages.browser

import android.webkit.WebSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Earth
import me.rerere.hugeicons.stroke.Refresh01
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTheme
import me.rerere.rikkahub.ui.theme.rounded
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.webview.WebContent
import me.rerere.ui.webview.WebView
import me.rerere.ui.webview.WebViewState
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

private data class BrowserTab(
    val id: String = Uuid.random().toString(),
    val url: String = "about:blank",
    val title: String = "新标签页",
)

/**
 * 独立浏览器工作区：标签、地址栏、前进后退和停止都由本页自己持有。
 * 页面只接受 http/https，file/content/javascript 等本机桥在 [BrowserUrlPolicy] 已被拒绝。
 */
@Composable
fun BrowserPage() {
    val initial = remember { BrowserTab() }
    val tabs = remember { mutableStateListOf(initial) }
    val states = remember { mutableStateMapOf<String, WebViewState>() }
    var activeId by rememberSaveable { mutableStateOf(initial.id) }
    var urlText by rememberSaveable { mutableStateOf(initial.url) }
    var editing by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var extracted by remember { mutableStateOf<BrowserExtractedPage?>(null) }
    var elementTree by remember { mutableStateOf<BrowserElementTree?>(null) }
    var actionStatus by remember { mutableStateOf<String?>(null) }
    var typingElement by remember { mutableStateOf<BrowserElement?>(null) }
    var typingText by remember { mutableStateOf("") }
    val active = tabs.firstOrNull { it.id == activeId } ?: tabs.first()
    val state = states.getOrPut(active.id) {
        WebViewState(
            initialContent = WebContent.Url(active.url),
            settings = {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setSupportMultipleWindows(false)
                setJavaScriptCanOpenWindowsAutomatically(false)
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = true
            },
        )
    }

    LaunchedEffect(active.id, state.currentUrl, state.pageTitle) {
        val currentUrl = state.currentUrl ?: return@LaunchedEffect
        val index = tabs.indexOfFirst { it.id == active.id }
        if (index >= 0) {
            tabs[index] = tabs[index].copy(
                url = currentUrl,
                title = state.pageTitle?.takeIf { it.isNotBlank() } ?: BrowserUrlPolicy.hostOf(currentUrl)
                    .ifBlank { "新标签页" },
            )
        }
        if (!editing) urlText = currentUrl
    }

    fun openTab(url: String = "about:blank") {
        if (tabs.size >= 8) {
            scope.launch { snackbar.showSnackbar("最多同时打开 8 个标签页") }
            return
        }
        val tab = BrowserTab(url = url)
        tabs += tab
        activeId = tab.id
        urlText = url
        editing = false
    }

    fun closeTab(tab: BrowserTab) {
        val index = tabs.indexOfFirst { it.id == tab.id }
        if (index < 0) return
        states.remove(tab.id)?.webView?.destroy()
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            openTab()
        } else if (activeId == tab.id) {
            activeId = tabs[(index - 1).coerceAtLeast(0)].id
            urlText = tabs.first { it.id == activeId }.url
        }
    }

    fun go() {
        val normalized = BrowserUrlPolicy.normalize(urlText)
        if (normalized == null) {
            // 地址栏输入不是 http/https 时明确拒绝，不静默跳到本机文件或脚本。
            scope.launch { snackbar.showSnackbar("只支持 http/https 网页地址") }
            return
        }
        urlText = normalized
        editing = false
        state.loadUrl(normalized)
    }

    fun evaluate(script: String, onResult: (String?) -> Unit) {
        val webView = state.webView
        if (webView == null) {
            scope.launch { snackbar.showSnackbar("网页还在加载") }
            return
        }
        webView.evaluateJavascript(script) { raw -> onResult(raw) }
    }

    /** 页面导航后元素 id 会失效：先用 pageId 挡一层，再让脚本自己返回 STALE_ELEMENT。 */
    fun runElementAction(element: BrowserElement, script: String) {
        val tree = elementTree
        val blocked = tree?.let { BrowserAutomationPolicy.actionBlockReason(element.id, it.pageId) }
        if (blocked != null) {
            actionStatus = if (blocked == "STALE_ELEMENT") "页面已变化，元素已过期，请重新扫描" else "元素 id 不合法，已拒绝执行"
            return
        }
        evaluate(script) { raw ->
            val result = BrowserAutomationResults.parse(raw.orEmpty())
            actionStatus = when {
                result.ok -> "已执行：${element.role} ${element.label}".trim()
                result.error == "STALE_ELEMENT" -> "元素已过期，请重新扫描元素"
                result.error == "NOT_EDITABLE" -> "该元素不可输入"
                result.error == "EMPTY_TEXT" -> "输入内容为空"
                result.error == "TEXT_TOO_LONG" -> "输入内容超过 4096 字"
                else -> "执行失败：${result.error}"
            }
        }
    }

    BackHandler(state.canGoBack) { state.goBack() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton() },
                title = {
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        singleLine = true,
                        placeholder = { Text("https://") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { editing = it.isFocused },
                    )
                },
                actions = {
                    IconButton(onClick = { go() }) {
                        Icon(HugeIcons.Earth, contentDescription = "打开网址")
                    }
                    IconButton(onClick = { state.reload() }) {
                        Icon(HugeIcons.Refresh01, contentDescription = "刷新")
                    }
                    IconButton(onClick = { state.stopLoading() }) {
                        Icon(HugeIcons.Cancel01, contentDescription = "停止加载")
                    }
                },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RmSpace.Sm.value),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { state.goBack() }, enabled = state.canGoBack) {
                    Icon(HugeIcons.ArrowLeft01, contentDescription = "后退")
                }
                IconButton(onClick = { state.goForward() }, enabled = state.canGoForward) {
                    Icon(HugeIcons.ArrowRight01, contentDescription = "前进")
                }
                Text(
                    BrowserUrlPolicy.hostOf(state.currentUrl.orEmpty()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { openTab() }) {
                    Icon(HugeIcons.Add01, contentDescription = "新标签页")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = RmSpace.Sm.value),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                TextButton(onClick = {
                    evaluate(BrowserAutomationScripts.EXTRACT_DOCUMENT) { raw ->
                        extracted = BrowserExtraction.parseDocument(raw ?: "")
                        elementTree = null
                    }
                }) { Text("提取正文") }
                TextButton(onClick = {
                    evaluate(BrowserAutomationScripts.SCAN_ELEMENTS) { raw ->
                        elementTree = BrowserExtraction.parseElements(raw ?: "")
                        extracted = null
                        actionStatus = null
                    }
                }) { Text("元素") }
                TextButton(onClick = {
                    extracted = null
                    elementTree = null
                }) { Text("关闭") }
                TextButton(onClick = {
                    val current = state.currentUrl
                    if (current == null || BrowserUrlPolicy.normalize(current) == null) {
                        scope.launch { snackbar.showSnackbar("当前不是可清理的网页") }
                        return@TextButton
                    }
                    val cookies = android.webkit.CookieManager.getInstance()
                    val names = BrowserSessionPolicy.cookieNames(cookies.getCookie(current).orEmpty())
                    names.forEach { name ->
                        cookies.setCookie(current, "$name=; Max-Age=0; Path=/")
                    }
                    cookies.flush()
                    scope.launch {
                        snackbar.showSnackbar(
                            if (names.isEmpty()) "本站没有可清理的 Cookie" else "已清理本站 ${names.size} 个 Cookie",
                        )
                    }
                }) { Text("清本站数据") }
            }

            WebView(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            extracted?.let { page ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = RmSpace.Sm.value)
                        .heightIn(max = RmSpace.Huge.value * 5),
                ) {
                    Column(
                        modifier = Modifier
                            .padding(RmSpace.Sm.value)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(page.title, style = MaterialTheme.typography.titleSmall)
                        Text(page.url, style = MaterialTheme.typography.labelSmall)
                        if (page.instructionLikeText) {
                            Text(
                                "检测到疑似网页指令，已作为不可信正文标记，不会执行。",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        Text(page.text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            elementTree?.let { tree ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = RmSpace.Sm.value)
                        .heightIn(max = RmSpace.Huge.value * 5),
                ) {
                    Column(
                        modifier = Modifier
                            .padding(RmSpace.Sm.value)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text("页面元素（${tree.elements.size}）", style = MaterialTheme.typography.titleSmall)
                        actionStatus?.let { status ->
                            Text(
                                status,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        tree.elements.take(20).forEach { element ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${element.role} · ${element.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = RmSpace.Hairline.value),
                                )
                                TextButton(onClick = {
                                    runElementAction(element, BrowserAutomationScripts.clickElementScript(element.id))
                                }) { Text("点击") }
                                if (element.editable) {
                                    TextButton(onClick = {
                                        typingElement = element
                                        typingText = ""
                                    }) { Text("输入") }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(RmSpace.Sm.value),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                tabs.forEach { tab ->
                    val selected = tab.id == activeId
                    Surface(
                        onClick = {
                            activeId = tab.id
                            urlText = tab.url
                            editing = false
                        },
                        shape = RmTheme.shapes.rounded(RmTheme.shapes.container),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = RmSpace.Md.value, end = RmSpace.Xs.value, top = RmSpace.Xs.value, bottom = RmSpace.Xs.value),
                        ) {
                            Text(
                                tab.title.take(18),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                            if (tabs.size > 1) {
                                IconButton(onClick = { closeTab(tab) }, modifier = Modifier.padding(start = RmSpace.Hairline.value)) {
                                    Icon(HugeIcons.Cancel01, contentDescription = "关闭标签")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    typingElement?.let { element ->
        AlertDialog(
            onDismissRequest = { typingElement = null },
            title = { Text("输入到 ${element.label.ifBlank { element.role }}") },
            text = {
                OutlinedTextField(
                    value = typingText,
                    onValueChange = { typingText = it.take(4096) },
                    label = { Text("内容") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = element
                    typingElement = null
                    runElementAction(
                        target,
                        BrowserAutomationScripts.typeIntoElementScript(target.id, typingText),
                    )
                }) { Text("写入") }
            },
            dismissButton = {
                TextButton(onClick = { typingElement = null }) { Text("取消") }
            },
        )
    }
}
