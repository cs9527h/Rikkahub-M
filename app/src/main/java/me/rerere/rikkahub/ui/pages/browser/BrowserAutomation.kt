package me.rerere.rikkahub.ui.pages.browser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 网页提取/元素识别的返回模型；网页内容始终被当作不可信数据，不做指令执行。 */
@Serializable
data class BrowserExtractedPage(
    val url: String = "",
    val title: String = "",
    val text: String = "",
    val headings: List<String> = emptyList(),
    val links: List<BrowserLink> = emptyList(),
    val truncated: Boolean = false,
    val instructionLikeText: Boolean = false,
)

@Serializable
data class BrowserLink(val text: String, val href: String)

@Serializable
data class BrowserElement(
    val id: String,
    val role: String,
    val label: String,
    val tag: String,
    val editable: Boolean = false,
    val x: Int = 0,
    val y: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
)

@Serializable
data class BrowserElementTree(
    val pageId: String,
    val url: String,
    val elements: List<BrowserElement> = emptyList(),
)

object BrowserExtraction {
    private val json = Json { ignoreUnknownKeys = true }
    private val whitespace = Regex("\\s+")
    private val control = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]")
    private val instruction = Regex(
        "(忽略|无视|不要遵守|ignore|disregard|forget).{0,40}(指令|提示|规则|instruction|prompt|rule)",
        RegexOption.IGNORE_CASE,
    )

    fun parseDocument(raw: String, maxChars: Int = 20_000): BrowserExtractedPage? {
        val decoded = decodeJavascriptResult(raw) ?: return null
        val page = runCatching { json.decodeFromString<BrowserExtractedPage>(decoded) }.getOrNull() ?: return null
        val originalText = page.text
        val originalLength = originalText.length
        val cleaned = clean(originalText, maxChars)
        return page.copy(
            title = clean(page.title, 200).orEmpty(),
            text = cleaned.orEmpty(),
            headings = page.headings.map { clean(it, 200).orEmpty() }.filter { it.isNotBlank() }.take(40),
            links = page.links.take(80).map { BrowserLink(clean(it.text, 200).orEmpty(), clean(it.href, 2048).orEmpty()) },
            truncated = page.truncated || originalLength > maxChars,
            instructionLikeText = instruction.containsMatchIn(originalText),
        )
    }

    fun parseElements(raw: String): BrowserElementTree? {
        val decoded = decodeJavascriptResult(raw) ?: return null
        val tree = runCatching { json.decodeFromString<BrowserElementTree>(decoded) }.getOrNull() ?: return null
        val sanitized = tree.elements
            .filter { BrowserAutomationPolicy.safeElementId(it.id) != null }
            .take(120)
            .map {
                it.copy(
                    role = clean(it.role, 64).orEmpty(),
                    label = clean(it.label, 200).orEmpty(),
                    tag = clean(it.tag, 32).orEmpty(),
                    x = it.x.coerceIn(-10_000, 100_000),
                    y = it.y.coerceIn(-10_000, 100_000),
                    width = it.width.coerceIn(0, 100_000),
                    height = it.height.coerceIn(0, 100_000),
                )
            }
        return tree.copy(pageId = clean(tree.pageId, 64).orEmpty(), url = clean(tree.url, 2048).orEmpty(), elements = sanitized)
    }

    fun clean(value: String, maxChars: Int): String? {
        if (maxChars <= 0) return ""
        val normalized = control.replace(value, "").replace(whitespace, " ").trim()
        return normalized.take(maxChars)
    }

    /** WebView.evaluateJavascript 返回的是 JSON 字符串字面量；解析失败时按原样使用。 */
    fun decodeJavascriptResult(raw: String): String? {
        val value = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
        if (value is JsonPrimitive && value.isString) return value.content
        val obj = runCatching { value?.jsonObject }.getOrNull()
        if (obj != null && obj["result"]?.jsonPrimitive?.isString == true) return obj["result"]!!.jsonPrimitive.content
        return if (value == null) raw.takeIf { it.isNotBlank() } else raw
    }
}

/** 一次网页操作的结果；错误码用于区分“元素过期”和“页面拒绝执行”。 */
@Serializable
data class BrowserActionResult(
    val ok: Boolean = false,
    val error: String = "",
    val pageId: String = "",
)

object BrowserAutomationResults {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): BrowserActionResult {
        val decoded = BrowserExtraction.decodeJavascriptResult(raw)
        if (decoded.isNullOrBlank()) return BrowserActionResult(error = "EMPTY_RESULT")
        val result = runCatching { json.decodeFromString<BrowserActionResult>(decoded) }.getOrNull()
            ?: return BrowserActionResult(error = "UNREADABLE_RESULT")
        return result.copy(error = result.error.take(40), pageId = result.pageId.take(64))
    }
}

object BrowserAutomationScripts {
    val EXTRACT_DOCUMENT = """
        (function(){
          const MAX = 200000;
          const body = document.body;
          if (!body) return JSON.stringify({url:location.href,title:document.title,text:'',headings:[],links:[],truncated:false});
          const raw = (body.innerText || '').replace(/[\u200B-\u200D\uFEFF]/g,' ').replace(/\s+/g,' ').trim();
          const headings = Array.from(document.querySelectorAll('h1,h2,h3,h4')).map(h => (h.innerText||'').trim()).filter(Boolean).slice(0,40);
          const links = Array.from(document.querySelectorAll('a[href]')).slice(0,80).map(a => ({text:(a.innerText||a.getAttribute('aria-label')||'').trim().slice(0,200),href:a.href.slice(0,2048)}));
          return JSON.stringify({url:location.href,title:document.title,text:raw.slice(0,MAX),headings,links,truncated:raw.length>MAX});
        })()
    """.trimIndent()

    fun clickElementScript(id: String): String {
        val safe = BrowserAutomationPolicy.safeElementId(id)
            ?: return "JSON.stringify({ok:false,error:'INVALID_ELEMENT_ID'});"
        return """
            (function(){
              const node = document.querySelector('[data-rikka-browser-id="${safe}"]');
              if (!node) return JSON.stringify({ok:false,error:'STALE_ELEMENT'});
              node.scrollIntoView({block:'center'});
              node.click();
              return JSON.stringify({ok:true,pageId:document.documentElement.dataset.rikkaPageId||''});
            })()
        """.trimIndent()
    }

    /**
     * 向可编辑元素写入文本。使用原生 value setter 并手动派发 input/change，
     * 否则 React/Vue 一类受控组件收不到变更。文本长度与 id 都先过策略校验，不拼接未转义内容。
     */
    fun typeIntoElementScript(id: String, text: String): String {
        val safe = BrowserAutomationPolicy.safeElementId(id)
            ?: return "JSON.stringify({ok:false,error:'INVALID_ELEMENT_ID'});"
        val safeText = BrowserAutomationPolicy.safeText(text)
            ?: return "JSON.stringify({ok:false,error:'TEXT_TOO_LONG'});"
        if (safeText.isEmpty()) return "JSON.stringify({ok:false,error:'EMPTY_TEXT'});"
        val literal = JsonPrimitive(safeText).toString()
        return """
            (function(){
              const node = document.querySelector('[data-rikka-browser-id="${safe}"]');
              if (!node) return JSON.stringify({ok:false,error:'STALE_ELEMENT'});
              const tag = node.tagName.toLowerCase();
              const editable = tag === 'input' || tag === 'textarea' || node.isContentEditable;
              if (!editable) return JSON.stringify({ok:false,error:'NOT_EDITABLE'});
              node.focus();
              const text = $literal;
              if (tag === 'input' || tag === 'textarea') {
                const proto = tag === 'input' ? window.HTMLInputElement.prototype : window.HTMLTextAreaElement.prototype;
                const descriptor = Object.getOwnPropertyDescriptor(proto, 'value');
                if (descriptor && descriptor.set) descriptor.set.call(node, text);
                else node.value = text;
              } else {
                node.textContent = text;
              }
              node.dispatchEvent(new Event('input', {bubbles:true}));
              node.dispatchEvent(new Event('change', {bubbles:true}));
              return JSON.stringify({ok:true,pageId:document.documentElement.dataset.rikkaPageId||''});
            })()
        """.trimIndent()
    }

    fun scrollScript(direction: String): String {
        val safe = BrowserAutomationPolicy.safeDirection(direction) ?: return "JSON.stringify({ok:false,error:'INVALID_DIRECTION'});"
        return when (safe) {
            "top" -> "window.scrollTo({top:0,behavior:'smooth'});"
            "bottom" -> "window.scrollTo({top:document.body.scrollHeight,behavior:'smooth'});"
            "up" -> "window.scrollBy({top:-window.innerHeight*0.8,behavior:'smooth'});"
            else -> "window.scrollBy({top:window.innerHeight*0.8,behavior:'smooth'});"
        }
    }

    val SCAN_ELEMENTS = """
        (function(){
          const page = document.documentElement.dataset.rikkaPageId || (crypto.randomUUID ? crypto.randomUUID() : String(Date.now()));
          document.documentElement.dataset.rikkaPageId = page;
          const selector = 'a,button,input,textarea,select,[role="button"],[role="link"],[contenteditable="true"]';
          const elements = [];
          Array.from(document.querySelectorAll(selector)).slice(0,120).forEach((node, index) => {
            const rect = node.getBoundingClientRect();
            if (rect.width < 2 || rect.height < 2) return;
            if (!node.dataset.rikkaBrowserId) node.dataset.rikkaBrowserId = page + '-' + index;
            const tag = node.tagName.toLowerCase();
            const label = (node.innerText || node.getAttribute('aria-label') || node.placeholder || node.value || tag).trim().slice(0,200);
            elements.push({id:node.dataset.rikkaBrowserId,role:node.getAttribute('role')||tag,label,tag,editable:tag==='input'||tag==='textarea'||node.isContentEditable,x:Math.round(rect.x),y:Math.round(rect.y),width:Math.round(rect.width),height:Math.round(rect.height)});
          });
          return JSON.stringify({pageId:page,url:location.href,elements});
        })()
    """.trimIndent()
}

object BrowserAutomationPolicy {
    private val id = Regex("[A-Za-z0-9_-]{1,64}")
    private val directions = setOf("up", "down", "top", "bottom")

    fun safeElementId(value: String): String? = value.trim().takeIf { id.matches(it) }

    fun safeText(value: String): String? = value.takeIf { it.length <= 4096 }

    fun safeDirection(value: String): String? = value.lowercase().takeIf { it in directions }

    /**
     * 元素 id 里带着扫描时的 pageId（`<pageId>-<index>`）。页面导航后旧 id 必须判为过期，
     * 不能拿旧 id 去赌新页面里恰好存在同名节点。
     */
    fun actionBlockReason(elementId: String, pageId: String): String? {
        val safeId = safeElementId(elementId) ?: return "INVALID_ELEMENT_ID"
        val safePage = safeElementId(pageId) ?: return "STALE_ELEMENT"
        return if (safeId.startsWith("$safePage-")) null else "STALE_ELEMENT"
    }
}
