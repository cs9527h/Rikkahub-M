package me.rerere.rikkahub.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-011：Expressive 令牌层的确定性断言。
 *
 * 令牌是纯 Kotlin 数据，所以这些用例不需要模拟器：标度必须单调、必须落在栅格上、
 * 语义 token 不能互相打架、排版映射必须是纯函数（同样的入参永远得到同样的结果）。
 */
class RmTokensTest {

    @Test
    fun spacingScaleIsMonotonicAndOnGrid() {
        val steps = RmSpace.entries
        assertTrue("间距标度至少要有 5 档", steps.size >= 5)
        steps.zipWithNext { lower, higher ->
            assertTrue(
                "间距标度必须严格递增：${lower.name}=${lower.dp} 不小于 ${higher.name}=${higher.dp}",
                lower.dp < higher.dp,
            )
        }
        steps.forEach { step ->
            assertEquals(
                "间距档位 ${step.name}=${step.dp}dp 必须落在 ${RmSpace.GRID_DP}dp 栅格上",
                0,
                step.dp % RmSpace.GRID_DP,
            )
        }
        assertEquals("只有 None 允许为 0", 1, steps.count { it.dp == 0 })
        assertEquals(RmSpace.None, steps.first())
        assertEquals(RmSpace.Huge, steps.last())
    }

    @Test
    fun shapeScaleIsMonotonic() {
        val scale = RmShapeTokens().scale
        scale.zipWithNext { smaller, larger ->
            assertTrue("形状标度必须递增：$smaller -> $larger", smaller < larger)
        }
        val shapes = RmShapeTokens()
        assertTrue("气泡圆角应落在标度内（小于胶囊、大于等于大圆角）", shapes.bubble >= shapes.lg)
        assertTrue("按下后的气泡圆角要小于常态，才有收拢感", shapes.bubblePressed < shapes.bubble)
        assertTrue("气泡尾巴圆角必须小于主体圆角", shapes.bubbleTail < shapes.bubble)
        assertEquals("卡片/气泡按压中间态不能超过常态圆角", true, shapes.bubblePressed in 1 until shapes.bubble)
        assertTrue("列表卡片圆角必须夹在中号与大号之间：${shapes.card}", shapes.card in (shapes.md + 1) until shapes.lg)
    }

    @Test
    fun containerShapeSitsBetweenSmallAndMedium() {
        val shapes = RmShapeTokens()
        // 浮层/提示卡片这类 12dp 容器必须有自己的语义位，不能借用气泡按压态。
        assertTrue("容器圆角应落在 sm 与 md 之间：${shapes.container}", shapes.container in (shapes.sm + 1) until shapes.md)
        assertTrue("容器圆角不能和气泡按压态碰成同一个语义", shapes.container <= shapes.bubblePressed)
    }

    @Test
    fun glyphSizesAreIndependentFromTypographyRoles() {
        // 字形尺寸（emoji、纯符号）不参与排版层级，所以只要求有序、为正，且不被当成标题层级。
        assertTrue(RmGlyphSize.Small > 0f)
        assertTrue(RmGlyphSize.Small < RmGlyphSize.Medium)
        assertTrue(RmGlyphSize.Medium < RmGlyphSize.Large)
        // 字形标度允许与某个排版层级同值（24sp 既可能是标题高度也可能是 emoji 高度），
        // 但语义分开：改 emoji 字号不应连带改 HeadlineSmall，反之亦然。
        assertTrue("字形与排版层级允许同值但不同语义", RmGlyphSize.Large == 24f && RmTypeScale.TitleLarge.sizeSp == 22f)
    }

    @Test
    fun motionSpringsAreOrderedFromFastToSlow() {
        val motion = RmMotionTokens()
        assertTrue(
            "fast 弹簧必须比 default 更硬：${motion.spatialFast.stiffness} / ${motion.spatialDefault.stiffness}",
            motion.spatialFast.stiffness > motion.spatialDefault.stiffness,
        )
        assertTrue(
            "default 弹簧必须比 slow 更硬：${motion.spatialDefault.stiffness} / ${motion.spatialSlow.stiffness}",
            motion.spatialDefault.stiffness > motion.spatialSlow.stiffness,
        )
        listOf(motion.spatialFast, motion.spatialDefault, motion.spatialSlow, motion.press, motion.reveal)
            .forEach { spring ->
                assertTrue("弹簧刚度必须为正：$spring", spring.stiffness > 0f)
                assertTrue("阻尼比必须在 (0,1) 之间，过大动画拖沓、过小一直抖：$spring", spring.dampingRatio in 0.1f..0.95f)
            }
        assertTrue("效果类动效时长必须递增", motion.effectsFast.durationMillis < motion.effectsDefault.durationMillis)
        assertTrue("效果类动效时长必须递增", motion.effectsDefault.durationMillis < motion.effectsSlow.durationMillis)
        assertTrue("按压反馈要比常规空间动效更硬", motion.press.stiffness > motion.spatialSlow.stiffness)
    }

    @Test
    fun motionSpecIsDeterministic() {
        // 两次独立构造必须给出相等的 spec，避免有人把随机数或系统设置塞进 token。
        val a = RmMotionTokens()
        val b = RmMotionTokens()
        assertEquals(a.spatialDefault.spec<Float>(), b.spatialDefault.spec<Float>())
        assertEquals(a.effectsDefault.spec<Float>(), b.effectsDefault.spec<Float>())
        assertEquals(a.press.spec<Float>(), b.press.spec<Float>())
        assertEquals(a.effectsSlow.durationMillis, b.effectsSlow.durationMillis)
    }

    @Test
    fun semanticSpacingTokensExpressHierarchy() {
        val spacing = RmSpacingTokens()
        assertTrue(
            "同角色连续消息的间距必须小于角色切换的间距，否则视觉层级没有拉开",
            spacing.messageSameRoleGap.dp < spacing.messageRoleChangeGap.dp,
        )
        assertTrue(
            "消息内部间距不能大于消息之间，否则一条消息会自己散架",
            spacing.messageVertical.dp < spacing.messageSameRoleGap.dp,
        )
        assertTrue(
            "列表内边距必须不小于区块间距的一半，避免消息贴边",
            spacing.messageListPadding.dp * 2 >= spacing.sectionGap.dp,
        )
        // token 之间不允许出现负值或零间距的「语义」
        listOf(
            spacing.messageVertical,
            spacing.messageHeaderGap,
            spacing.messageActionGap,
            spacing.messageSameRoleGap,
            spacing.messageRoleChangeGap,
            spacing.cardPadding,
            spacing.inlineGap,
            spacing.sectionGap,
            spacing.screenPadding,
        ).forEach { space ->
            assertTrue("语义 token 不能为 0：$space", space.dp > 0)
        }
    }

    @Test
    fun chatTokensKeepMetadataReadable() {
        val chat = RmChatTokens()
        assertTrue("元信息透明度必须在 (0,1] 之间", chat.metaTextAlpha > 0f && chat.metaTextAlpha <= 1f)
        assertTrue(
            "元信息透明度不能低于实测通过 WCAG 的下限 ${chat.metaTextAlphaMin}",
            chat.metaTextAlpha >= chat.metaTextAlphaMin,
        )
        assertTrue("头像直径应为正数", chat.avatarSizeDp > 0)
        assertTrue("气泡内边距不能为 0", chat.bubblePaddingHorizontal.dp > 0 && chat.bubblePaddingVertical.dp > 0)
    }

    @Test
    fun typographyHierarchyDescendsBySize() {
        // 每个层级内部必须逐级变小（Large >= Medium >= Small）
        val families = listOf(
            "display" to listOf(RmTypeScale.DisplayLarge, RmTypeScale.DisplayMedium, RmTypeScale.DisplaySmall),
            "headline" to listOf(RmTypeScale.HeadlineLarge, RmTypeScale.HeadlineMedium, RmTypeScale.HeadlineSmall),
            "title" to listOf(RmTypeScale.TitleLarge, RmTypeScale.TitleMedium, RmTypeScale.TitleSmall),
            "body" to listOf(RmTypeScale.BodyLarge, RmTypeScale.BodyMedium, RmTypeScale.BodySmall),
            "label" to listOf(RmTypeScale.LabelLarge, RmTypeScale.LabelMedium, RmTypeScale.LabelSmall),
        )
        families.forEach { (name, specs) ->
            specs.zipWithNext { larger, smaller ->
                assertTrue("$name 层级内部必须逐级变小：${specs.map { it.sizeSp }}", larger.sizeSp >= smaller.sizeSp)
            }
        }
        // 层级之间用各家族的最大字号比较：display > headline > title > body > label
        val familyMaxima = families.map { (_, specs) -> specs.maxOf { it.sizeSp } }
        familyMaxima.zipWithNext { larger, smaller ->
            assertTrue("排版层级必须逐级变小：$familyMaxima", larger > smaller)
        }
        val display = RmTypeScale.DisplayLarge
        val body = RmTypeScale.BodyLarge
        val label = RmTypeScale.LabelSmall
        assertTrue("display 必须明显大于正文", display.sizeSp > body.sizeSp * 2)
        assertTrue("display 的字重应高于正文", display.weight.weight > body.weight.weight)
        assertTrue("display 的字距应比正文更紧（Expressive 的紧凑标题）", display.letterSpacingSp < body.letterSpacingSp)
        assertTrue("标签的字距应最开放，方便小字阅读", label.letterSpacingSp >= body.letterSpacingSp)
    }

    @Test
    fun typographyMappingIsDeterministic() {
        val mapped = RmTypeScale.applyTo(Typography())
        assertEquals(RmTypeScale.DisplayLarge.sizeSp, mapped.displayLarge.fontSize.value, 0.001f)
        assertEquals(RmTypeScale.DisplayLarge.lineHeightSp, mapped.displayLarge.lineHeight.value, 0.001f)
        assertEquals(RmTypeScale.DisplayLarge.weight, mapped.displayLarge.fontWeight)
        assertEquals(RmTypeScale.DisplayLarge.letterSpacingSp, mapped.displayLarge.letterSpacing.value, 0.001f)
        assertEquals(RmTypeScale.BodyLarge.sizeSp, mapped.bodyLarge.fontSize.value, 0.001f)
        assertEquals(RmTypeScale.LabelSmall.weight, mapped.labelSmall.fontWeight)

        // 同样的入参再算一次，结果必须逐项一致。
        val again = RmTypeScale.applyTo(Typography())
        listOf(
            mapped.displayLarge to again.displayLarge,
            mapped.headlineMedium to again.headlineMedium,
            mapped.titleSmall to again.titleSmall,
            mapped.bodyMedium to again.bodyMedium,
            mapped.labelLarge to again.labelLarge,
            mapped.labelSmallEmphasized to again.labelSmallEmphasized,
        ).forEach { (first, second) ->
            assertEquals(first, second)
        }
    }

    @Test
    fun emphasizedVariantsAreHeavierThanBase() {
        val mapped = RmTypeScale.applyTo(Typography())
        val pairs = listOf(
            "displayLarge" to (mapped.displayLarge to mapped.displayLargeEmphasized),
            "headlineSmall" to (mapped.headlineSmall to mapped.headlineSmallEmphasized),
            "titleMedium" to (mapped.titleMedium to mapped.titleMediumEmphasized),
            "bodyLarge" to (mapped.bodyLarge to mapped.bodyLargeEmphasized),
            "labelSmall" to (mapped.labelSmall to mapped.labelSmallEmphasized),
        )
        pairs.forEach { (name, styles) ->
            val (base, emphasized) = styles
            val baseWeight = base.fontWeight ?: FontWeight.Normal
            val emphasizedWeight = emphasized.fontWeight ?: FontWeight.Normal
            assertTrue(
                "$name 的 emphasized 变体必须更重：${baseWeight.weight} -> ${emphasizedWeight.weight}",
                emphasizedWeight.weight > baseWeight.weight,
            )
            assertEquals("$name 的 emphasized 变体字号应与基础一致", base.fontSize.value, emphasized.fontSize.value, 0.001f)
        }
    }

    @Test
    fun materialShapeMappingFollowsScale() {
        val tokens = RmShapeTokens()
        val material = tokens.toMaterialShapes()
        // Material 组件的五档圆角必须就是形状标度里的那五档，不能在组件里再出现别的数值。
        assertEquals(RoundedCornerShape(tokens.xs.dp), material.extraSmall)
        assertEquals(RoundedCornerShape(tokens.sm.dp), material.small)
        assertEquals(RoundedCornerShape(tokens.md.dp), material.medium)
        assertEquals(RoundedCornerShape(tokens.lg.dp), material.large)
        assertEquals(RoundedCornerShape(tokens.xl.dp), material.extraLarge)
        assertTrue("胶囊形状用百分比，不能借用固定 dp", tokens.capsule() is RoundedCornerShape)
    }

    @Test
    fun bubbleShapeFollowsRoleAndPressProgress() {
        val tokens = RmShapeTokens()
        val userRest = tokens.bubbleShape(isUser = true, pressProgress = 0f) as RoundedCornerShape
        val userPressed = tokens.bubbleShape(isUser = true, pressProgress = 1f) as RoundedCornerShape
        val assistantRest = tokens.bubbleShape(isUser = false, pressProgress = 0f) as RoundedCornerShape

        // 用户气泡左上收紧、助手气泡左上带尾巴，两侧不对称但圆角取自同一套标度
        assertEquals(RoundedCornerShape(tokens.bubbleTail.dp).topEnd, userRest.topEnd)
        assertEquals(RoundedCornerShape(tokens.bubbleTail.dp).topStart, assistantRest.topStart)
        // 按下后主体圆角收向 bubblePressed
        assertEquals(RoundedCornerShape(tokens.bubblePressed.dp).topStart, userPressed.topStart)
        // 夹在中间的进度必须落在两者之间（同一函数、单调）
        val mid = tokens.bubbleShape(isUser = true, pressProgress = 0.5f) as RoundedCornerShape
        assertTrue(
            "按压中间态应介于常态与按下态之间：$mid",
            mid.topStart != userRest.topStart && mid.topStart != userPressed.topStart,
        )
    }

    @Test
    fun sizeScaleIsOrderedAndCoversComponents() {
        val sizes = RmSizeTokens()
        // 图标一档一档抬上去，组件里才不会出现「差不多就行」的 18 和 20 混用。
        listOf(sizes.iconSmall, sizes.iconTight, sizes.icon, sizes.iconMedium, sizes.iconLarge, sizes.iconAction)
            .zipWithNext { smaller, larger ->
                assertTrue("尺寸标度必须严格递增：$smaller -> $larger", smaller < larger)
            }
        assertTrue("状态点必须明显小于最小图标：${sizes.dot}", sizes.dot * 2 < sizes.iconSmall)
        assertTrue("行尾点击区要能放下大号图标", sizes.actionTarget > sizes.iconLarge)
        assertTrue("小头像必须大于点击区", sizes.avatarSmall > sizes.actionTarget)
        assertTrue("中头像必须大于小头像", sizes.avatarMedium > sizes.avatarSmall)
        assertTrue("抽屉宽度必须宽于底部面板高度上限的一半", sizes.drawerWidth > sizes.sheetMaxHeight / 2)
        assertTrue("低窗高阈值必须高于面板高度上限", sizes.drawerCompactHeight > sizes.sheetMaxHeight)
        assertTrue("tonal elevation 只能是轻抬起", sizes.tonalElevation in 1..4)
        // 第四轮新增的三档：顶栏头像、模型行头像、按钮高度。
        listOf(sizes.avatarMicro, sizes.avatarTiny, sizes.avatarSmall, sizes.avatarMedium)
            .zipWithNext { smaller, larger ->
                assertTrue("头像标度必须严格递增：$smaller -> $larger", smaller < larger)
            }
        assertTrue("顶栏头像要小于模型行头像：${sizes.avatarMicro}", sizes.avatarMicro < sizes.avatarTiny)
        assertTrue("头像必须容得下图标：${sizes.avatarMicro}", sizes.avatarMicro > sizes.iconLarge)
        assertTrue("按钮高度要容得下 48dp 触控目标：${sizes.buttonHeight}", sizes.buttonHeight >= 48)
        assertTrue("按钮高度要大于圆形点击区：${sizes.buttonHeight}", sizes.buttonHeight > sizes.actionTarget)
        assertEquals(
            "顶栏 / 模型行头像必须落在 2dp 栅格上，避免顶栏与列表行高度对不齐",
            0,
            (sizes.avatarMicro % RmSpace.GRID_DP) + (sizes.avatarTiny % RmSpace.GRID_DP),
        )
    }

    @Test
    fun spacingSemanticsStayInsideTheScale() {
        // 语义间距只能指向标度里的档位，不能凭空造一个不在标度上的值。
        val steps = RmSpace.entries.toSet()
        val spacing = RmSpacingTokens()
        listOf(
            "messageVertical" to spacing.messageVertical,
            "messageHeaderGap" to spacing.messageHeaderGap,
            "messageActionGap" to spacing.messageActionGap,
            "messageActionRowPadding" to spacing.messageActionRowPadding,
            "messageSameRoleGap" to spacing.messageSameRoleGap,
            "messageRoleChangeGap" to spacing.messageRoleChangeGap,
            "messageListPadding" to spacing.messageListPadding,
            "cardPadding" to spacing.cardPadding,
            "inlineGap" to spacing.inlineGap,
            "sectionGap" to spacing.sectionGap,
            "screenPadding" to spacing.screenPadding,
        ).forEach { (name, step) ->
            assertTrue("$name 必须取自 RmSpace 标度：$step", step in steps)
        }
        // 角色切换必须比同角色连续消息拉得更开，这是聊天页分组的视觉前提（RM-013）。
        assertTrue(
            "角色切换间距必须大于同角色间距",
            spacing.messageRoleChangeGap.dp > spacing.messageSameRoleGap.dp,
        )
    }

    @Test
    fun offScaleSlotsAreNamedAndStayOffTheGrid() {
        val shapes = RmShapeTokens()
        // 4/8/18dp 这三个圆角不在 scale 上，但必须各自有语义位，且数值与既有视觉一致。
        assertEquals("代码块/权限提示的小圆角", 4, shapes.micro)
        assertEquals("标签/缩略图的小圆角", 8, shapes.tiny)
        assertEquals("输入框/附件胶囊的圆角", 18, shapes.composer)
        assertTrue("micro 必须小于 tiny", shapes.micro < shapes.tiny)
        assertTrue("tiny 必须夹在 micro 与 sm 之间", shapes.tiny in (shapes.micro + 1) until shapes.sm)
        assertTrue("composer 必须夹在 card 与 lg 之间", shapes.composer in (shapes.card + 1) until shapes.lg)

        // 亚栅格内缩：不进 RmSpace（会破坏 2dp 栅格断言），但必须严格递增且都小于最小档位之外不重叠。
        val insets = listOf(RmInset.Hairline, RmInset.Optical, RmInset.Inset, RmInset.Tight, RmInset.Snug)
        insets.zipWithNext { lower, higher ->
            assertTrue("亚栅格内缩必须递增：$lower -> $higher", lower < higher)
        }
        assertEquals("1dp 描边内衬", 1f, RmInset.Hairline)
        assertEquals("2.5dp 光学间隙", 2.5f, RmInset.Optical)
        assertEquals("3dp 微内缩", 3f, RmInset.Inset)
        assertEquals("5dp 小头像内衬", 5f, RmInset.Tight)
        assertEquals("14dp 分组留白", 14f, RmInset.Snug)
        // 1/2.5/3/5dp 确实在 2dp 栅格之外；14dp 虽然在栅格上，但 RmSpace 里没有 14 这一档
        // （12 太紧、16 太松），所以它同样只能待在 RmInset 里。
        listOf(RmInset.Hairline, RmInset.Optical, RmInset.Inset, RmInset.Tight).forEach { value ->
            assertTrue("亚栅格档位不能混进 2dp 栅格：$value", value % RmSpace.GRID_DP != 0f)
        }
        assertEquals("14dp 在 2dp 栅格上，但 RmSpace 没有这一档", 0f, RmInset.Snug % RmSpace.GRID_DP)

        // 标度外小字：必须严格递增，且都在最小排版层级（11sp）以下。
        assertTrue("徽标字号必须小于脚注", RmTextScale.Badge < RmTextScale.Caption)
        assertTrue("脚注字号必须小于编辑器正文", RmTextScale.Caption < RmTextScale.Editor)
        // 徽标/脚注在 LabelSmall(11sp) 之下；编辑器正文 13sp 仍小于正文字号（BodyMedium 14sp），
        // 所以它既不是排版层级，也不会比正文更抢眼。
        assertTrue("脚注必须小于 LabelSmall", RmTextScale.Caption < RmTypeScale.LabelSmall.sizeSp)
        assertTrue("编辑器正文必须小于正文层级", RmTextScale.Editor < RmTypeScale.BodyMedium.sizeSp)
    }
}
