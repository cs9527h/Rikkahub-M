package me.rerere.rikkahub.ui.a11y

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-021：列表/顶栏标题在 200% 字号下不再被单行截断（源码级守卫）。
 *
 * 纯函数 [AccessibilityPolicy.titleMaxLines] 已经有用例，但「页面到底有没有用它」测不出来：
 * 会话列表和记忆主列表早就放宽到 2~3 行，回收站、快捷消息、提示词、世界书、记忆详情顶栏
 * 却还停在 `maxLines = 1` —— 200% 字号下标题只剩几个字，用户看到的就是「文字被截断」。
 * 而这类回退不会让编译或任何单测变红，只能读源码守。
 *
 * 因此这里做两件事：
 * 1. 对每个纳入范围的标题断言「用的是 titleMaxLines(...) 而不是 maxLines = 1」；
 * 2. 断言这些标题用的档位在 200% 字号下确实给出多行，避免把 `large = 1` 当成修复。
 *
 * 例外要写明理由，不允许「先加进列表、红了再说」。
 */
class TitleWrapSourceGuardTest {

    private val moduleRoot: File = listOf(
        File("src/main/java/me/rerere/rikkahub"),
        File("app/src/main/java/me/rerere/rikkahub"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 app 模块源码目录（当前目录 ${File(".").absolutePath}）")

    /**
     * 纳入范围：[文件, 锚点（标题 Text 的 text = ... 那一行）, 200% 字号下期望的最少行数]。
     *
     * 锚点必须唯一：它用来定位到这个标题的 Text 参数块，再从锚点到 `overflow = ...Ellipsis`
     * 之间检查 maxLines 的写法。
     */
    private data class GuardedTitle(
        val file: String,
        val anchor: String,
        val largeLines: Int,
        val reason: String,
    )

    private val guardedTitles = listOf(
        GuardedTitle(
            file = "ui/pages/memory/MemoryCenterPage.kt",
            anchor = "text = memory.title,",
            largeLines = 3,
            reason = "回收站列表标题要和记忆主列表同一套规则",
        ),
        GuardedTitle(
            file = "ui/pages/extensions/QuickMessagesPage.kt",
            anchor = "text = quickMessage.title.ifBlank {",
            largeLines = 2,
            reason = "快捷消息标题是用户自己起的名字",
        ),
        GuardedTitle(
            file = "ui/pages/extensions/PromptPage.kt",
            anchor = "text = injection.name.ifEmpty {",
            largeLines = 2,
            reason = "提示词注入名",
        ),
        GuardedTitle(
            file = "ui/pages/extensions/PromptPage.kt",
            anchor = "text = book.name.ifEmpty {",
            largeLines = 2,
            reason = "世界书名",
        ),
        GuardedTitle(
            file = "ui/pages/memory/MemoryFilePage.kt",
            anchor = "MemoryFile(path = path ?: draftPath, content = \"\", updatedAt = 0).title)",
            largeLines = 2,
            reason = "记忆详情页顶栏标题",
        ),
        // RM-014 之后的消息菜单：宫格用 PanelAdaptivePolicy.gridColumns + 标签 2 行，
        // 但「更多」列表行和危险行还是单行，320dp/200% 下标签会被省略号吃掉。
        GuardedTitle(
            file = "ui/components/message/ChatMessageActions.kt",
            anchor = "private fun CompactActionRow(",
            largeLines = 2,
            reason = "消息菜单「更多」列表行的标签",
        ),
        GuardedTitle(
            file = "ui/components/message/ChatMessageActions.kt",
            anchor = "private fun DestructiveActionRow(",
            largeLines = 2,
            reason = "消息菜单危险行（删除）的标签",
        ),
        // 2.4.0 UI 专项：RM-021 当时漏覆盖的同级列表页——收藏、工作区、助手、技能目录。
        GuardedTitle(
            file = "ui/pages/favorite/FavoritePage.kt",
            anchor = "text = item.conversationTitle.ifBlank {",
            largeLines = 2,
            reason = "收藏条目对应的会话标题",
        ),
        GuardedTitle(
            file = "ui/pages/extensions/workspace/WorkspacePage.kt",
            anchor = "text = workspace.name,",
            largeLines = 2,
            reason = "工作区名称",
        ),
        GuardedTitle(
            file = "ui/pages/assistant/AssistantPage.kt",
            anchor = "text = assistant.name.ifBlank {",
            largeLines = 2,
            reason = "助手名称",
        ),
        GuardedTitle(
            file = "ui/pages/extensions/skills/SkillsPage.kt",
            anchor = "dir.dirName,",
            largeLines = 2,
            reason = "无效技能目录名",
        ),
        GuardedTitle(
            file = "ui/pages/extensions/skills/SkillsPage.kt",
            anchor = "text = skill.name,",
            largeLines = 2,
            reason = "技能名",
        ),
    )

    private fun source(title: GuardedTitle): String {
        val file = File(moduleRoot, title.file)
        assertTrue("${title.file} 不存在（锚点：${title.reason}）", file.isFile)
        return file.readText()
    }

    /**
     * 定位到这条文案的参数块：从锚点到它后面的 Ellipsis。
     *
     * 锚点可以是 `text = ...` 那一行，也可以是 `private fun XxxRow(` 这种函数签名——
     * 菜单行里的两条文案都叫 `text = spec.label,`，只能按函数定位。
     */
    private fun block(source: String, title: GuardedTitle): String {
        // 先去掉 `//` 注释：说明文字里会写「原来是 maxLines = 1」「补上 Ellipsis」，
        // 不剥离的话守卫会被自己的注释命中的假象骗到（本轮实测踩过）
        val code = source.lineSequence()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
        val start = code.indexOf(title.anchor)
        assertTrue("${title.file} 里找不到锚点 `${title.anchor}`（${title.reason}）", start >= 0)
        val end = code.indexOf("Ellipsis", start)
        assertTrue("${title.file} 的文案没有 overflow = ...Ellipsis（${title.reason}）", end > start)
        return code.substring(start, end)
    }

    @Test
    fun titlesUseTheAccessibilityLinePolicyInsteadOfASingleLine() {
        val offenders = mutableListOf<String>()
        guardedTitles.forEach { title ->
            val text = source(title)
            val block = block(text, title)
            if (!block.contains("AccessibilityPolicy.titleMaxLines(")) {
                offenders += "${title.file}: `${title.anchor}`（${title.reason}）没有用 AccessibilityPolicy.titleMaxLines"
            }
            if (Regex("""maxLines\s*=\s*1\b""").containsMatchIn(block)) {
                offenders += "${title.file}: `${title.anchor}`（${title.reason}）又写回了 maxLines = 1"
            }
        }
        assertEquals("标题单行截断的回归：\n${offenders.joinToString("\n")}", emptyList<String>(), offenders)
    }

    @Test
    fun guardedTitlesReallyWrapAtTwoHundredPercent() {
        guardedTitles.forEach { title ->
            assertTrue(
                "${title.file}: ${title.reason} 在 200% 字号下至少要 2 行，实际 ${title.largeLines}",
                AccessibilityPolicy.titleMaxLines(2f, large = title.largeLines) >= 2,
            )
            // 默认字号保持原样的单行密度：放行 200% 不等于把列表整体拉高
            assertEquals(
                "${title.file}: ${title.reason} 在默认字号下仍应是 1 行",
                1,
                AccessibilityPolicy.titleMaxLines(1f, large = title.largeLines),
            )
        }
    }

    @Test
    fun guardedFilesStillCompileAgainstTheSharedPolicy() {
        // 断言这些文件 import 的是共享策略，而不是自己另写一套行数规则
        guardedTitles.map { it.file }.distinct().forEach { file ->
            val text = source(GuardedTitle(file, "", 1, ""))
            assertTrue(
                "$file 没有 import AccessibilityPolicy：$file",
                text.contains("import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy"),
            )
            assertFalse(
                "$file 里出现了自造的行数常量，应该复用 AccessibilityPolicy.titleMaxLines",
                Regex("""private\s+const\s+val\s+\w*(TITLE|Title)(MAX|Max)Lines""").containsMatchIn(text),
            )
        }
    }
}
