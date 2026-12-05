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
        "ui/pages/stats/StatsPage.kt",
        "ui/pages/setting/SettingTelemetryStatsPage.kt",
        "ui/pages/backup/BackupPage.kt",
        "ui/pages/memory/MemoryCenterPage.kt",
        "ui/pages/imggen/ImgGenPage.kt",
        "ui/pages/mediacreation/MediaCreationComposerControls.kt",
        "ui/pages/mediacreation/MediaCreationRecordItem.kt",
        "ui/components/ai/ChatInput.kt",
        // RM-011 第六轮：文件变更卡片、安全模式、搜索详情三页的裸 dp 间距已收敛
        "ui/components/message/ChatMessageEditedFiles.kt",
        "ui/activity/SafeModeActivity.kt",
        "ui/pages/setting/SettingSearchDetailPage.kt",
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
        "ui/pages/stats/StatsPage.kt" to listOf(
            Regex("""\b11\.dp""") to "日历单元格边长，由日期栅格计算，不在 2dp 间距标度内",
            Regex("""\b14\.dp""") to "月份标签行高，图表排版常量",
            Regex("""\b180\.dp""") to "图表绘制区高度",
            Regex("""coerceAtLeast\(1\.dp""") to "柱高下限 1dp，防止零高柱消失",
        ),
        "ui/pages/setting/SettingTelemetryStatsPage.kt" to listOf(
            Regex("""\b14\.dp""") to "既有列表间距 14dp，不在 2dp 栅格上，本轮不改视觉",
            Regex("""\b96\.dp""") to "图表卡片固定高度",
        ),
        "ui/pages/backup/BackupPage.kt" to listOf(
            Regex("""\b(300|360)\.dp""") to "对话框内列表最大高度",
        ),
        "ui/pages/memory/MemoryCenterPage.kt" to listOf(
            Regex("""\b18\.dp""") to "搜索框图标尺寸",
            Regex("""\b180\.dp""") to "标签列最大宽度",
            Regex("""\b14\.dp""") to "行内水平内边距，沿用既有视觉",
        ),
        "ui/pages/imggen/ImgGenPage.kt" to listOf(
            Regex("""\b(120|140)\.dp""") to "预览缩略图边长",
            Regex("""\b(56|64)\.dp""") to "按钮/头像固定尺寸",
            Regex("""\b(1|3)\.dp""") to "描边与分割线厚度",
        ),
        "ui/pages/mediacreation/MediaCreationComposerControls.kt" to listOf(
            Regex("""\b(1|1\.5|3|14|18|36|60|96|360|420)\.dp""") to "画布/弹层/图标固定尺寸，不参与间距标度",
        ),
        "ui/pages/mediacreation/MediaCreationRecordItem.kt" to listOf(
            Regex("""\b(1|28|48|160|200)\.dp""") to "缩略图/触控区固定尺寸",
        ),
        "ui/components/ai/ChatInput.kt" to listOf(
            Regex("""\b(1|5|14|18|200|280|360|800)\.dp""") to "弹层宽度上限与输入区固定尺寸",
        ),
        "ui/pages/setting/SettingSearchDetailPage.kt" to listOf(
            Regex("""strokeWidth\s*=\s*2\.dp""") to "进度环描边宽度，不是布局尺寸",
        ),
    )

    /**
     * RM-011 第七轮：只收敛了「间距」这一类的文件。
     *
     * 这些文件里还留着圆角、字号等其它裸数值，不能整文件纳入 [guardedFiles]，
     * 但本轮迁移过的 padding/spacedBy 必须锁住——否则下一轮随手写回 `16.dp`，
     * 库存就又涨回去，而棘轮只在 CI 汇总层面报警、定位不到具体文件。
     */
    private val spacingConvergedFiles = listOf(
        // 第九轮：设置页 23 个文件的 padding/spacedBy 已全部走 RmSpace，锁住不许写回。
        "ui/pages/setting/SettingAboutPage.kt",
        "ui/pages/setting/SettingDeveloperPage.kt",
        "ui/pages/setting/SettingFilesContent.kt",
        "ui/pages/setting/SettingFilesPage.kt",
        "ui/pages/setting/SettingMediaProviderDetailPage.kt",
        "ui/pages/setting/SettingModelPage.kt",
        "ui/pages/setting/SettingModelPromptPage.kt",
        "ui/pages/setting/SettingPage.kt",
        "ui/pages/setting/SettingPreferencesGeneralPage.kt",
        "ui/pages/setting/SettingPreferencesNetworkPage.kt",
        "ui/pages/setting/SettingPreferencesNotificationPage.kt",
        "ui/pages/setting/SettingPreferencesPage.kt",
        "ui/pages/setting/SettingPreferencesThemePage.kt",
        "ui/pages/setting/SettingPreferencesUIPage.kt",
        "ui/pages/setting/SettingWebPage.kt",
        "ui/pages/setting/components/ASRProviderConfigure.kt",
        "ui/pages/setting/components/MediaGenerationProviderConfigure.kt",
        "ui/pages/setting/components/ModelPricingSettings.kt",
        "ui/pages/setting/components/ProviderConfigure.kt",
        "ui/pages/setting/components/ProviderConnectionTester.kt",
        // 第十轮：设置页与预制主题按钮的 14 处裸间距收敛（数值不变），锁住不许写回。
        "ui/pages/setting/SettingSpeechPage.kt",
        "ui/pages/setting/components/PresetThemeButton.kt",
        "ui/pages/setting/components/ProviderSheets.kt",
        "ui/pages/setting/components/QuotaQueryOption.kt",
        "ui/pages/setting/components/TTSProviderConfigure.kt",
        "ui/components/message/tools/BuiltinToolUIs.kt",
        "ui/components/file/ManagedFilePreviewDialog.kt",
        "ui/floating/ChatFloatingContent.kt",
        "ui/pages/extensions/workspace/WorkspaceDetailPage.kt",
        "ui/components/message/tools/WorkspaceToolUIs.kt",
        "ui/pages/assistant/AssistantPage.kt",
        "ui/pages/assistant/detail/AssistantPromptPage.kt",
        "ui/pages/debug/DebugPage.kt",
    )

    /**
     * RM-011 第八轮：把裸 Material3 `Card(` 改成现有 `Surface` + `RmTheme.shapes` 组合的文件。
     *
     * 这些文件里还留着既有内边距/间距与非等值字号、圆角，本轮未迁移，不能整文件纳入
     * [guardedFiles]；但容器这一类必须锁住——否则下一轮随手写回裸 `Card(`，库存又涨回去。
     * 清单按「`Card(` 计数真的下降了」逐个核对，实际收敛的 29 个文件全部登记：
     * 只登记一部分等于守卫形同虚设——没登记的文件写回裸 `Card(` 也不会红。
     *
     * 另外注意：`Card` 的默认形状是 `MaterialTheme.shapes.medium`（本项目映射到 `md` = 14dp），
     * 换成 `Surface` 时必须显式补 `shape`，否则默认 `RectangleShape` 会让卡片变直角，
     * 而这类回归编译、单测、棘轮计数全都不会红。见 [convertedSurfacesKeepAShape]。
     */
    private val cardConvertedFiles = listOf(
        "ui/activity/SafeModeActivity.kt",
        "ui/components/ai/AssistantPicker.kt",
        "ui/components/ai/ModelList.kt",
        "ui/components/message/ChatMessageEditedFiles.kt",
        "ui/components/message/ChatMessageTranslation.kt",
        "ui/components/message/tools/BuiltinToolUIs.kt",
        "ui/components/ui/BackupReminderCard.kt",
        "ui/components/ui/ChainOfThought.kt",
        "ui/components/ui/Emoji.kt",
        "ui/components/ui/UpdateCard.kt",
        "ui/components/ui/permission/PermissionRationaleDialog.kt",
        "ui/pages/assistant/AssistantPage.kt",
        "ui/pages/chat/ConversationExport.kt",
        "ui/pages/extensions/PromptPage.kt",
        "ui/pages/favorite/FavoritePage.kt",
        "ui/pages/imggen/ImgGenPage.kt",
        "ui/pages/log/LogPage.kt",
        "ui/pages/mediacreation/MediaCreationRecordItem.kt",
        "ui/pages/memory/MemoryCenterPage.kt",
        "ui/pages/share/handler/ShareHandlerPage.kt",
        "ui/pages/setting/SettingMcpDetailPage.kt",
        "ui/pages/setting/SettingMcpPage.kt",
        "ui/pages/setting/SettingMediaPage.kt",
        "ui/pages/setting/SettingProviderDetailPage.kt",
        "ui/pages/setting/SettingProviderPage.kt",
        "ui/pages/setting/SettingSearchDetailPage.kt",
        "ui/pages/setting/SettingSearchPage.kt",
        "ui/pages/setting/SettingSpeechPage.kt",
        "ui/pages/setting/SettingTelemetryStatsPage.kt",
        "ui/pages/stats/StatsPage.kt",
    )

    /** 本轮锁的是「间距」写法：padding/spacedBy 里直接写 dp。 */
    private val literalSpacing = Regex(
        """(?:padding\(\s*[0-9.]+\s*\.\s*dp|Arrangement\.spacedBy\(\s*[0-9.]+\s*\.\s*dp)"""
    )

    /** 裸写的 dp/sp 字面量（前面不能紧跟标识符，避免命中 `1.5.dp` 之外的误报）。 */
    private val rawDimension = Regex("""(?<![\w.])\d+(?:\.\d+)?\s*\.\s*(dp|sp)\b""")

    /** 裸 Material3 `Card(` 构造器（前面不能紧跟标识符，排除 `XxxCard(` 这类自定义组件）。 */
    private val legacyCard = Regex("""(?<![\w.])Card\(""")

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
    fun spacingConvergedFilesDoNotRegressToLiteralPadding() {
        // 第七轮把 96 处裸间距换成 RmSpace；这 8 个文件的 padding/spacedBy 必须继续走标度。
        val offenders = mutableListOf<String>()
        spacingConvergedFiles.forEach { relative ->
            val file = File(moduleRoot, relative)
            assertTrue("RM-011 间距收敛文件不存在：${file.absolutePath}", file.isFile)
            file.readLines().forEachIndexed { index, rawLine ->
                val line = rawLine.substringBefore("//")
                if (literalSpacing.containsMatchIn(line)) {
                    offenders += "$relative:${index + 1}  ${rawLine.trim()}"
                }
            }
        }
        assertTrue(
            "RM-011：这些 padding/spacedBy 又写回裸 dp 了，应改用 RmSpace.<档位>.value：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    @Test
    fun cardConvertedFilesDoNotRegressToLegacyCard() {
        // 第八轮把裸 Card 换成 Surface + RmTheme.shapes；这些文件不允许再写回裸 Material3 Card。
        val offenders = mutableListOf<String>()
        cardConvertedFiles.forEach { relative ->
            val file = File(moduleRoot, relative)
            assertTrue("RM-011 卡片收敛文件不存在：${file.absolutePath}", file.isFile)
            file.readLines().forEachIndexed { index, rawLine ->
                val line = rawLine.substringBefore("//")
                if (legacyCard.containsMatchIn(line)) {
                    offenders += "$relative:${index + 1}  ${rawLine.trim()}"
                }
            }
        }
        assertTrue(
            "RM-011：这些文件又写回裸 Material3 Card( 了，应改用 Surface + RmTheme.shapes：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    /**
     * 本轮最容易犯的错：`Card(` → `Surface(` 时忘掉 `shape`。
     *
     * `Card` 自带 `MaterialTheme.shapes.medium`（本项目映射到 `md` = 14dp），
     * `Surface` 默认 `RectangleShape`，漏一个参数就让卡片变直角——而这种回归
     * 编译能过、单测能过、棘轮计数也不会变。这里检查「从 Card 换过来、并且用了
     * themed 容器色」的 Surface：透明 scrim、纯色背景这类 Surface 本来就不需要圆角。
     */
    @Test
    fun convertedSurfacesKeepAShape() {
        val surfaceCall = Regex("""(?<![\w.])Surface\(""")
        val offenders = mutableListOf<String>()
        cardConvertedFiles.forEach { relative ->
            val file = File(moduleRoot, relative)
            assertTrue("RM-011 卡片收敛文件不存在：${file.absolutePath}", file.isFile)
            val text = file.readText()
            surfaceCall.findAll(text).forEach { match ->
                val open = match.range.last
                var depth = 0
                var end = open
                while (end < text.length) {
                    when (text[end]) {
                        '(' -> depth++
                        ')' -> {
                            depth--
                            if (depth == 0) break
                        }
                    }
                    end++
                }
                val args = text.substring(open + 1, end)
                val isThemedContainer = listOf(
                    "containerColor",
                    "colorScheme.surface",
                    "colorScheme.primaryContainer",
                    "colorScheme.errorContainer",
                    "colorScheme.tertiaryContainer",
                    "colorScheme.surfaceContainer",
                ).any { args.contains(it) }
                if (isThemedContainer && !args.contains("shape =")) {
                    val line = text.substring(0, match.range.first).count { it == '\n' } + 1
                    offenders += "$relative:$line"
                }
            }
        }
        assertTrue(
            "RM-011：这些 Surface 是从 Card 换过来的，缺 shape 会丢掉 shapes.medium 圆角：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    /**
     * `bubblePressed` 只表达「气泡按下时圆角收拢」，不是通用 12dp 圆角桶。
     *
     * 第八轮之前有十几处容器拿它当 12dp 用：气泡按压的中间态一改，这些容器跟着变形。
     * 容器请用 `shapes.container`。
     */
    @Test
    fun bubblePressShapeIsOnlyUsedForBubblePress() {
        val uiRoot = File(moduleRoot, "ui")
        val offenders = mutableListOf<String>()
        uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "RmTokens.kt" && it.name != "RmShapeSpecs.kt" }
            .forEach { file ->
                file.readLines().forEachIndexed { index, rawLine ->
                    val line = rawLine.substringBefore("//")
                    if (line.contains("bubblePressed")) {
                        offenders += file.relativeTo(uiRoot).path + ":" + (index + 1)
                    }
                }
            }
        assertTrue(
            "RM-011：气泡按压态圆角被当成通用圆角用了，请改用 shapes.container：\n" +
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
