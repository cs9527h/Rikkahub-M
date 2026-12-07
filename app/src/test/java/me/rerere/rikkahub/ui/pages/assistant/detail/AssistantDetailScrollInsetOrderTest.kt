package me.rerere.rikkahub.ui.pages.assistant.detail

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 助手详情页的「滚动区域必须先吃掉系统内边距」契约（移植自上游 rikkahub/rikkahub `c96450544`，作者 re-ovo）。
 *
 * 实机问题：四个详情页的 `Column` 先 `.verticalScroll(...)` 再 `.padding(innerPadding)` / `.imePadding()`。
 * 滚动容器铺满整屏，输入框滚到顶栏下面或键盘后面时仍算「可见」，文本选择手柄会继续画在顶栏和键盘上。
 * 正确顺序是 `padding(innerPadding) → consumeWindowInsets(innerPadding) → imePadding() → verticalScroll(...)`，
 * 滚动视口只占顶栏与键盘之间的部分。
 *
 * 这是源码级守卫：Compose 里这类顺序问题编译能过、普通单测也发现不了，只能盯着调用链量。
 */
class AssistantDetailScrollInsetOrderTest {

    private val moduleRoot: File = listOf(
        File("src/main/java/me/rerere/rikkahub"),
        File("app/src/main/java/me/rerere/rikkahub"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 app 模块源码目录（当前目录 ${File(".").absolutePath}）")

    private val pages = listOf(
        "AssistantBasicPage.kt",
        "AssistantLocalToolPage.kt",
        "AssistantPromptPage.kt",
        "AssistantRequestPage.kt",
    )

    /** 取 `Assistant*Content` 里那条 modifier 调用链：从 `.fillMaxSize()` 到下一个空行/`) {`。 */
    private fun contentModifierChain(file: File): String {
        assertTrue("页面不存在：${file.path}", file.isFile)
        val text = file.readText()
        val start = text.lastIndexOf(".fillMaxSize()")
        assertTrue("$file 里找不到 .fillMaxSize() 修饰链", start >= 0)
        val end = text.indexOf("verticalArrangement", start)
        assertTrue("$file 的修饰链后面没有 verticalArrangement", end > start)
        return text.substring(start, end)
    }

    @Test
    fun scrollViewportIsInsetBeforeItScrolls() {
        val offenders = mutableListOf<String>()
        pages.forEach { page ->
            val chain = contentModifierChain(File(moduleRoot, "ui/pages/assistant/detail/$page"))
            val scrollAt = chain.indexOf(".verticalScroll(")
            assertTrue("$page 的修饰链里没有 .verticalScroll(...)", scrollAt >= 0)

            fun beforeScroll(fragment: String) = chain.indexOf(fragment).takeIf { it >= 0 && it < scrollAt }

            if (beforeScroll(".padding(innerPadding)") == null) {
                offenders += "$page：innerPadding 必须在 verticalScroll 之前，否则顶栏/底栏不会被滚动区域排除"
            }
            if (beforeScroll(".consumeWindowInsets(innerPadding)") == null) {
                offenders += "$page：consumeWindowInsets(innerPadding) 必须在 verticalScroll 之前，否则键盘高度会被重复计算"
            }
            if (beforeScroll(".imePadding()") == null) {
                offenders += "$page：imePadding 必须在 verticalScroll 之前，否则滚动区会铺到键盘后面"
            }
            // 旧写法会把 innerPadding 压到滚动之后，这里直接点名，避免「两套都在」的中间态
            if (chain.substringAfter(".verticalScroll(").contains(".padding(innerPadding)")) {
                offenders += "$page：verticalScroll 之后仍在叠加 innerPadding（旧顺序回来了）"
            }
        }
        assertTrue("助手详情页滚动区内边距顺序不合契约：\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }
}
