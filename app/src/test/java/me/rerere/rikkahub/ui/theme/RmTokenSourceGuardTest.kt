package me.rerere.rikkahub.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-011：token 收敛的源码级守卫。
 *
 * 「把 `12.dp` 换成 `RmTheme.spacing.Md.value`」这种改动，只靠 review 是守不住的：
 * 下一个人顺手写回 `16.dp`，编译和单测都不会红，视觉才开始各自漂移。
 * 所以这里直接读源码，凡是被纳入收敛范围的 Composable 文件，不允许再出现
 * 裸写的 `数字.dp` / `数字.sp`。
 *
 * 允许的例外只有两类，且都必须写在 [allowedPatterns] 里带上理由：
 * - `0.dp`（无间距/无高度，没有「设计取值」可言）；
 * - 取色/取色差这类**不是布局尺寸**的参数（例如 `surfaceColorAtElevation(8.dp)`）。
 *
 * 新增文件纳入守卫时，要么先把它收敛干净，要么把例外连同理由写进来——不允许
 * 「先加进列表、红了再说」。
 */
class RmTokenSourceGuardTest {

    private val moduleRoot: File = listOf(
        File("src/main/java/me/rerere/rikkahub"),
        File("app/src/main/java/me/rerere/rikkahub"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 app 模块源码目录（当前目录 ${File(".").absolutePath}）")

    /** 已经收敛到 token 的文件（相对 `me/rerere/rikkahub`）。 */
    private val guardedFiles = listOf(
        "ui/pages/chat/ConversationList.kt",
        "ui/pages/chat/ChatDrawer.kt",
        "ui/components/ui/CardGroup.kt",
        // RM-014：用量面板与消息菜单改成固定密度后，纳进同一套守卫
        "ui/components/message/ChatMessageActions.kt",
        "ui/components/message/ChatMessageNerdLine.kt",
        "ui/components/message/MessageUsagePanel.kt",
        "ui/pages/setting/SettingThemePage.kt",
        "ui/pages/setting/SettingMcpDetailPage.kt",
        "ui/pages/extensions/PromptPage.kt",
        "ui/pages/setting/SettingProviderDetailPage.kt",
        "ui/pages/setting/SettingProviderPage.kt",
        "ui/pages/setting/SettingMediaPage.kt",
    )

    /**
     * 例外：文件 → (正则, 理由)。命中例外的那一行仍然要说明它为什么不是设计取值。
     */
    private val allowedPatterns: Map<String, List<Pair<Regex, String>>> = mapOf(
        "ui/pages/chat/ConversationList.kt" to listOf(
            // 选中行底色用的是 surface 的 tonal elevation，参数是 elevation 而不是排布尺寸，
            // 颜色本身在 RM-019 里单独断言。
            Regex("""surfaceColorAtElevation\(""") to "取色 API 的 elevation 参数，不是布局尺寸",
        ),
    )

    /** 裸写的 dp/sp 字面量（前面不能紧跟标识符，避免命中 `1.5.dp` 之外的误报）。 */
    private val rawDimension = Regex("""(?<![\w.])\d+(?:\.\d+)?\s*\.\s*(dp|sp)\b""")

    @Test
    fun guardedFilesUseTokensInsteadOfRawDimensions() {
        val offenders = mutableListOf<String>()

        guardedFiles.forEach { relative ->
            val file = File(moduleRoot, relative)
            assertTrue("RM-011 守卫文件不存在：${file.absolutePath}", file.isFile)
            val exceptions = allowedPatterns[relative].orEmpty()

            file.readLines().forEachIndexed { index, rawLine ->
                val line = rawLine.substringBefore("//")
                if (line.isBlank()) return@forEachIndexed
                val matches = rawDimension.findAll(line).toList()
                if (matches.isEmpty()) return@forEachIndexed

                matches.forEach { match ->
                    val value = match.value.replace(" ", "")
                    val allowedHere = value == "0.dp" ||
                        value == "0.sp" ||
                        exceptions.any { (pattern, _) -> pattern.containsMatchIn(line) }
                    if (!allowedHere) {
                        offenders += "$relative:${index + 1}  ${rawLine.trim()}"
                    }
                }
            }
        }

        assertTrue(
            "RM-011：这些地方还在裸写 dp/sp，应改用 RmTheme.spacing / RmTheme.shapes / " +
                "RmTheme.sizes / RmTheme.motion 或 RmSizeTokens()：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    @Test
    fun guardedFilesActuallyConsumeTheTokenLayer() {
        // 守卫必须「双向」：既不许裸写数值，也不能只是把 import 加着不用。
        guardedFiles.forEach { relative ->
            val text = File(moduleRoot, relative).readText()
            assertTrue(
                "$relative 被列为 token 收敛文件，但没有引用任何 RM token（RmTheme / RmSpace / RmSizeTokens）",
                "RmTheme." in text || "RmSpace." in text || "RmSizeTokens(" in text,
            )
        }
    }

    @Test
    fun tokenLayerDefinesEveryScaleUsedByComponents() {
        // 组件里常用的这几档必须在标度里存在，否则「收敛」只能靠回去写魔法数字。
        val sizes = RmSizeTokens()
        assertTrue("小图标必须存在", sizes.iconSmall > 0)
        assertTrue("常规图标必须大于小图标", sizes.icon > sizes.iconSmall)
        assertTrue("中号图标必须大于常规图标", sizes.iconMedium > sizes.icon)
        assertTrue("状态点必须小于任何图标", sizes.dot < sizes.iconSmall)
        assertTrue("抽屉宽度必须能容纳两侧留白", sizes.drawerWidth > sizes.sheetMaxHeight / 2)
        listOf(sizes.iconSmall, sizes.iconTight, sizes.icon, sizes.iconMedium, sizes.iconLarge, sizes.iconAction)
            .zipWithNext { lower, higher ->
                assertTrue("图标尺寸必须递增：$lower -> $higher", lower < higher)
            }
    }
}
