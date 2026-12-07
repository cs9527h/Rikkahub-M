package me.rerere.rikkahub.ui.theme

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * RM-011：Rikkahub-M 的 Material 3 Expressive 令牌层。
 *
 * 这套东西解决的是「哪里都写死 12.dp、24.dp 圆角、spring(600f, 0.8f)」的问题：
 * 间距、形状、动效、排版都只有这一份定义，界面代码只取语义 token，不再自己发明数值。
 *
 * 全部是纯 Kotlin 数据（dp/sp 只是 Int/Float），JVM 单测可以直接断言标度单调、
 * 映射确定，不需要跑模拟器。Compose 侧的 dp/Shape/AnimationSpec 转换都放在下面的
 * 扩展里。
 */
enum class RmSpace(val dp: Int) {
    /** 不额外加间距：列表首项、紧贴元素的场景。 */
    None(0),
    Hairline(2),
    Xs(4),
    Tight(6),
    Sm(8),
    Snug(10),
    Md(12),
    Lg(16),
    Xl(20),
    Xxl(24),
    Xxxl(32),
    Huge(40);

    val value: Dp get() = dp.dp

    companion object {
        /** 间距标度的最小步长；所有 step 都是它的整数倍，方便对齐。 */
        const val GRID_DP = 2
    }
}

/** 形状标度：从直角到胶囊，圆角数值沿标度单调递增。 */
data class RmShapeTokens(
    val none: Int = 0,
    val xs: Int = 6,
    val sm: Int = 10,
    val md: Int = 14,
    val lg: Int = 20,
    val xl: Int = 28,
    /**
     * 列表行 / 设置卡片这类「中等圆角」容器。
     *
     * 这个值原本以 16dp 圆角（`RoundedCornerShape` 传 16）的形式散落在设置页各文件里；
     * [md]（14）与 [lg]（20）之间没有 16 这一档，但既有视觉确实是 16，
     * 所以单独给它一个语义位，而不是为了对齐标度把卡片悄悄改圆或改方。
     */
    val card: Int = 16,
    /** 消息气泡主体圆角（既有视觉，保留）。 */
    val bubble: Int = 24,
    /** 靠头像一侧收紧的「尾巴」圆角。 */
    val bubbleTail: Int = 6,
    /** 气泡按下时圆角收拢到的值，制造 M3 Expressive 的「压扁」反馈。 */
    val bubblePressed: Int = 12,
    /**
     * 浮层 / 提示卡片 / 素材格子这类中等容器的既有圆角（12dp）。
     *
     * 它夹在 [sm]（10）与 [md]（14）之间，不在 [scale] 上；M3 的组件角色里也没有这一档，
     * 但全站有十几处容器确实是 12dp。之前这些地方借用 [bubblePressed] 表达，等于把
     * 「气泡按压中间态」当成通用圆角桶用：气泡的按压动画一改，这些容器会跟着变形。
     * 现在给它们独立的语义位，[bubblePressed] 只留给气泡的按压反馈。
     */
    val container: Int = 12,
    /**
     * 细描边容器 / 代码块 / 权限提示的既有圆角（4dp）。
     *
     * 不在 [scale] 上：M3 的组件角色里没有 4dp 这一档，但代码块、内联图片、调试卡片
     * 全站都用它做「紧贴内容」的小圆角。给它独立语义位，而不是拿 [none]（直角）
     * 或 [xs]（6dp）凑合——那会把代码块悄悄改成直角或变圆。
     */
    val micro: Int = 4,
    /** 小标签、缩略图、分享条目的既有圆角（8dp）；同样不在 [scale] 上。 */
    val tiny: Int = 8,
    /**
     * 输入框与附件胶囊的既有圆角（18dp）。
     *
     * 它和 [card]（16）/[lg]（20）都不同：输入框是「比卡片更圆一点但仍不是胶囊」的形态，
     * 附件缩略图与它同形。此前这两个组件各自写 18.dp，改一处不会带动另一处。
     */
    val composer: Int = 18,
    /** 胶囊形状用百分比表达，避免在大屏上变成超大圆角。 */
    val capsulePercent: Int = 50,
) {
    /** 从小到大排列的圆角标度，供标度断言与统一取值使用。 */
    val scale: List<Int> get() = listOf(none, xs, sm, md, lg, xl)
}

/**
 * 弹簧规格。Material 3 Expressive 的「物理感」来自弹簧而不是固定时长，
 * 所以空间类动效统一用弹簧，只有纯淡入淡出才用 tween。
 */
data class RmSpring(val stiffness: Float, val dampingRatio: Float) {
    fun <T> spec(): SpringSpec<T> = spring(stiffness = stiffness, dampingRatio = dampingRatio)
}

data class RmTween(
    val durationMillis: Int,
    val easing: Easing = FastOutSlowInEasing,
) {
    fun <T> spec(): TweenSpec<T> = tween(durationMillis = durationMillis, easing = easing)
}

/**
 * 动效标度。三档（fast/default/slow）与 Material 的 MotionScheme 对齐：
 * 轻量反馈用 fast、常规进出用 default、整块内容重排用 slow。
 */
data class RmMotionTokens(
    val spatialFast: RmSpring = RmSpring(stiffness = 1400f, dampingRatio = 0.9f),
    val spatialDefault: RmSpring = RmSpring(stiffness = 800f, dampingRatio = 0.85f),
    val spatialSlow: RmSpring = RmSpring(stiffness = 450f, dampingRatio = 0.8f),
    val effectsFast: RmTween = RmTween(durationMillis = 100),
    val effectsDefault: RmTween = RmTween(durationMillis = 180),
    val effectsSlow: RmTween = RmTween(durationMillis = 300),
    /** 按压 / 选中这类「手上有反馈」的动效，比常规空间动效更硬一点。 */
    val press: RmSpring = RmSpring(stiffness = 900f, dampingRatio = 0.72f),
    /** 分析、工具详情这类折叠面板展开。 */
    val reveal: RmSpring = RmSpring(stiffness = 600f, dampingRatio = 0.8f),
)

/** 单个排版角色的数值定义。 */
data class RmTypeSpec(
    val sizeSp: Float,
    val lineHeightSp: Float,
    val weight: FontWeight,
    val letterSpacingSp: Float,
)

/**
 * 排版层级：display > headline > title > body > label。
 *
 * 字号与行高沿用 Material 3 的既有数值（不改变既有排版密度与用户字号比例），
 * expressive 的部分体现在字重与字距：越大号的层级字重越高、字距越紧，
 * 正文与标签保持开放字距，保证长文可读性。字体族保持产品默认（不使用
 * GoogleSansFlex 可变字体，那是既有的产品决策，见 Type.kt 里被注释掉的写法）。
 */
object RmTypeScale {
    val DisplayLarge = RmTypeSpec(57f, 64f, FontWeight.Bold, -0.6f)
    val DisplayMedium = RmTypeSpec(45f, 52f, FontWeight.Bold, -0.4f)
    val DisplaySmall = RmTypeSpec(36f, 44f, FontWeight.Bold, -0.3f)

    val HeadlineLarge = RmTypeSpec(32f, 40f, FontWeight.SemiBold, -0.2f)
    val HeadlineMedium = RmTypeSpec(28f, 36f, FontWeight.SemiBold, -0.1f)
    val HeadlineSmall = RmTypeSpec(24f, 32f, FontWeight.SemiBold, 0f)

    val TitleLarge = RmTypeSpec(22f, 28f, FontWeight.SemiBold, 0f)
    val TitleMedium = RmTypeSpec(16f, 24f, FontWeight.SemiBold, 0.15f)
    val TitleSmall = RmTypeSpec(14f, 20f, FontWeight.SemiBold, 0.1f)

    val BodyLarge = RmTypeSpec(16f, 24f, FontWeight.Normal, 0.5f)
    val BodyMedium = RmTypeSpec(14f, 20f, FontWeight.Normal, 0.25f)
    val BodySmall = RmTypeSpec(12f, 16f, FontWeight.Normal, 0.4f)

    val LabelLarge = RmTypeSpec(14f, 20f, FontWeight.Medium, 0.1f)
    val LabelMedium = RmTypeSpec(12f, 16f, FontWeight.Medium, 0.5f)
    val LabelSmall = RmTypeSpec(11f, 16f, FontWeight.Medium, 0.5f)

    /** 按层级从大到小排列，供标度断言。 */
    val hierarchy: List<Pair<String, RmTypeSpec>> = listOf(
        "displayLarge" to DisplayLarge,
        "displayMedium" to DisplayMedium,
        "displaySmall" to DisplaySmall,
        "headlineLarge" to HeadlineLarge,
        "headlineMedium" to HeadlineMedium,
        "headlineSmall" to HeadlineSmall,
        "titleLarge" to TitleLarge,
        "titleMedium" to TitleMedium,
        "titleSmall" to TitleSmall,
        "bodyLarge" to BodyLarge,
        "bodyMedium" to BodyMedium,
        "bodySmall" to BodySmall,
        "labelLarge" to LabelLarge,
        "labelMedium" to LabelMedium,
        "labelSmall" to LabelSmall,
    )

    /** 强调变体在基础层级上再抬一档字重，用于「同一层级的重点信息」。 */
    const val EMPHASIZED_WEIGHT_STEP = 200

    private fun TextStyle.emphasized(): TextStyle =
        copy(
            fontWeight = FontWeight(
                (fontWeight?.weight ?: FontWeight.Normal.weight) + EMPHASIZED_WEIGHT_STEP
            )
        )

    /**
     * 把标度套到 Material 的 [Typography] 上。
     *
     * 纯函数：同样的入参永远得到同样的 [Typography]，单测可以逐项对照断言。
     */
    fun applyTo(base: Typography): Typography = base.copy(
        displayLarge = base.displayLarge.with(DisplayLarge),
        displayMedium = base.displayMedium.with(DisplayMedium),
        displaySmall = base.displaySmall.with(DisplaySmall),
        headlineLarge = base.headlineLarge.with(HeadlineLarge),
        headlineMedium = base.headlineMedium.with(HeadlineMedium),
        headlineSmall = base.headlineSmall.with(HeadlineSmall),
        titleLarge = base.titleLarge.with(TitleLarge),
        titleMedium = base.titleMedium.with(TitleMedium),
        titleSmall = base.titleSmall.with(TitleSmall),
        bodyLarge = base.bodyLarge.with(BodyLarge),
        bodyMedium = base.bodyMedium.with(BodyMedium),
        bodySmall = base.bodySmall.with(BodySmall),
        labelLarge = base.labelLarge.with(LabelLarge),
        labelMedium = base.labelMedium.with(LabelMedium),
        labelSmall = base.labelSmall.with(LabelSmall),
        displayLargeEmphasized = base.displayLargeEmphasized.with(DisplayLarge).emphasized(),
        displayMediumEmphasized = base.displayMediumEmphasized.with(DisplayMedium).emphasized(),
        displaySmallEmphasized = base.displaySmallEmphasized.with(DisplaySmall).emphasized(),
        headlineLargeEmphasized = base.headlineLargeEmphasized.with(HeadlineLarge).emphasized(),
        headlineMediumEmphasized = base.headlineMediumEmphasized.with(HeadlineMedium).emphasized(),
        headlineSmallEmphasized = base.headlineSmallEmphasized.with(HeadlineSmall).emphasized(),
        titleLargeEmphasized = base.titleLargeEmphasized.with(TitleLarge).emphasized(),
        titleMediumEmphasized = base.titleMediumEmphasized.with(TitleMedium).emphasized(),
        titleSmallEmphasized = base.titleSmallEmphasized.with(TitleSmall).emphasized(),
        bodyLargeEmphasized = base.bodyLargeEmphasized.with(BodyLarge).emphasized(),
        bodyMediumEmphasized = base.bodyMediumEmphasized.with(BodyMedium).emphasized(),
        bodySmallEmphasized = base.bodySmallEmphasized.with(BodySmall).emphasized(),
        labelLargeEmphasized = base.labelLargeEmphasized.with(LabelLarge).emphasized(),
        labelMediumEmphasized = base.labelMediumEmphasized.with(LabelMedium).emphasized(),
        labelSmallEmphasized = base.labelSmallEmphasized.with(LabelSmall).emphasized(),
    )

    private fun TextStyle.with(spec: RmTypeSpec): TextStyle = copy(
        fontSize = spec.sizeSp.sp,
        lineHeight = spec.lineHeightSp.sp,
        fontWeight = spec.weight,
        letterSpacing = spec.letterSpacingSp.sp,
    )
}

/**
 * 非文案字形的字号（emoji 面板、纯符号按钮、终端里的 ×/＋）。
 *
 * 这些数字表达的是「字形要多大才看得清、点得中」，不是排版层级，所以不进 [RmTypeScale]：
 * 借用 `HeadlineSmall`（24sp）会让「emoji 字号」和「标题层级」被同一条规则绑在一起，
 * 改标题字号会连带改 emoji，改 emoji 又会被标度断言当成排版回归。
 */
object RmGlyphSize {
    /** 大号字形：emoji 变体面板、tab 栏的「+」。 */
    const val Large = 24f

    /** 中号字形：emoji 面板单格。 */
    const val Medium = 20f

    /** 小号字形：终端 tab 的关闭「×」。 */
    const val Small = 18f
}

/**
 * 亚栅格内缩（不在 [RmSpace] 的 2dp 栅格上）。
 *
 * 这些值全部是既有视觉里「再小就不是间距、而是描边内衬或光学微调」的取值。
 * 放进 [RmSpace] 会破坏「所有档位都在 2dp 栅格上」的标度约束（`RmTokensTest` 会红），
 * 留在组件里又会变成新的裸 dp，所以单独一档、只允许用在这几个语义上：
 * - [Hairline]：1dp 描边/内衬，让 1dp 边框不贴内容；
 * - [Optical]：2.5dp 光学间隙（ASR 按钮组，2dp 太挤、3dp 又散）；
 * - [Inset]：3dp 微内缩（缩略图角标、输入区图标）；
 * - [Tight]：5dp 小头像内衬；
 * - [Snug]：14dp 分组留白（统计页指标组之间，12 太紧、16 太松；它本身在 2dp 栅格上，
 *   但 [RmSpace] 里没有 14 这一档，所以也只能待在这里）。
 */
object RmInset {
    const val Hairline = 1f
    const val Optical = 2.5f
    const val Inset = 3f
    const val Tight = 5f
    const val Snug = 14f
}

/**
 * 标度外的小字号（sp）。
 *
 * 这些不是排版层级，而是「固定密度区域里的说明/徽标/编辑器正文」：
 * 套 [RmTypeScale] 的层级会把工具脚注和正文绑在一起，改正文会连带改脚注。
 * 只允许用在这三个语义上，且不允许新增档位来绕开标度。
 */
object RmTextScale {
    /** 8sp：消息状态徽标这类必须极小、且不可点的字形。 */
    const val Badge = 8f
    /** 10sp：工具调用脚注、Markdown 脚注、导出文档的行内说明。 */
    const val Caption = 10f
    /** 13sp：工作区文件编辑器的等宽正文（比正文小一档以容纳长行）。 */
    const val Editor = 13f
}

/**
 * 语义化间距 token。
 *
 * 组件不再写 12.dp / 16.dp，而是说「消息之间的角色切换要拉开多少」。
 * 每个值都指向 [RmSpace] 标度里的档位，改标度就整体生效。
 */
data class RmSpacingTokens(
    // 聊天消息内部节奏
    val messageVertical: RmSpace = RmSpace.Xs,
    val messageHeaderGap: RmSpace = RmSpace.Sm,
    val messageActionGap: RmSpace = RmSpace.Xs,
    val messageActionRowPadding: RmSpace = RmSpace.Xs,
    /** 同角色连续消息：贴紧，形成一组。 */
    val messageSameRoleGap: RmSpace = RmSpace.Sm,
    /** 角色切换：拉开，让「谁在说话」一眼可见。 */
    val messageRoleChangeGap: RmSpace = RmSpace.Xl,
    val messageListPadding: RmSpace = RmSpace.Lg,
    // 通用区域内边距
    val cardPadding: RmSpace = RmSpace.Lg,
    val inlineGap: RmSpace = RmSpace.Sm,
    val sectionGap: RmSpace = RmSpace.Xl,
    val screenPadding: RmSpace = RmSpace.Lg,
)

/**
 * 尺寸标度：图标、头像、状态点、面板/抽屉的固定尺寸。
 *
 * 这些值不是「间距」（间距表达元素之间的距离，是 2dp 栅格上的节奏），也不是圆角，
 * 所以单独一档。之前它们散落在抽屉、会话列表里各写一遍（`size(18.dp)`、`size(16.dp)`…），
 * 同一个「小图标」在不同文件里大小不一致。
 */
data class RmSizeTokens(
    /** 行内最小图标（置顶标记、选中勾）。 */
    val iconSmall: Int = 12,
    /** 列表项里的紧一档图标（文件夹片的类目图标）。 */
    val iconTight: Int = 14,
    /** 常规图标：列表项前置/后置图标。 */
    val icon: Int = 16,
    /** 抽屉入口行图标。 */
    val iconMedium: Int = 18,
    /** 圆形快捷操作里的图标。 */
    val iconLarge: Int = 20,
    /** 输入区这类主操作按钮里的图标。 */
    val iconAction: Int = 24,
    /** 行尾圆形点击区：视觉 32dp，实际命中区域由 AccessibilityPolicy 接管。 */
    val actionTarget: Int = 32,
    /**
     * 主要/次要按钮高度（M3 标准 56dp）。
     *
     * 服务商导入页的「扫描二维码」「从相册选择」两个按钮此前各写一遍 56dp；按钮高度是
     * 触控目标的一部分，写错一次就会让两行按钮不等高，所以进标度。
     */
    val buttonHeight: Int = 56,
    /**
     * 顶栏里的服务商小头像：22dp。
     *
     * 顶栏高度由 Material 的 TopAppBar 决定，头像不能按 2dp 栅格往上跳一档（24 会顶满行高），
     * 所以给它一个独立语义位，而不是为了对齐标度把图标放大。
     */
    val avatarMicro: Int = 22,
    /**
     * 模型列表行里的头像：36dp。
     *
     * 它介于「图标」（≤24）与「小头像」（40）之间，是 `secondaryContainer` 形状容器的视觉取值，
     * 与 40dp 的会话头像不是同一个意思，所以不合并。
     */
    val avatarTiny: Int = 36,
    /** 小头像。 */
    val avatarSmall: Int = 40,
    /** 抽屉头部头像。 */
    val avatarMedium: Int = 50,
    /** 状态点（「正在生成」指示）。 */
    val dot: Int = 4,
    /** 列表状态点：开关、连接状态一眼可见的最小尺寸。 */
    val statusDot: Int = 8,
    /** 抽屉展开宽度。 */
    val drawerWidth: Int = 300,
    /** 低于这个窗口高度时抽屉头部改成可滚动（既有行为）。 */
    val drawerCompactHeight: Int = 640,
    /** 底部面板/弹窗的最大高度。 */
    val sheetMaxHeight: Int = 400,
    /** 选中行、当前助手行这类「轻抬起」的 tonal elevation。 */
    val tonalElevation: Int = 2,
    /**
     * 长列表底部留白：最后一项不贴在导航条/FAB 上。
     *
     * 这个 128dp 在扩展页、服务商详情页、MCP 详情页各写了一遍，属于典型「同一个意思写了多次」，
     * 收敛成一个 token 后调一处全站生效。
     */
    val scrollContentBottomInset: Int = 128,
    /** 多行编辑框（4 行可见）的高度。 */
    val multilineEditorHeight: Int = 150,
    /** 多行编辑框（5 行可见）的高度。 */
    val multilineEditorHeightWide: Int = 200,
)

/** 聊天界面专用的视觉常量（RM-013）。 */
data class RmChatTokens(
    val bubblePaddingHorizontal: RmSpace = RmSpace.Md,
    val bubblePaddingVertical: RmSpace = RmSpace.Snug,
    /** 头像直径：既有视觉 28dp，单独定义而不是借用间距档位，免得为了对齐标度把头像改小。 */
    val avatarSizeDp: Int = 28,
    val avatarTextGap: RmSpace = RmSpace.Sm,
    /** 头像与名字之间更紧的那一档。 */
    val avatarLabelGap: RmSpace = RmSpace.Tight,
    /**
     * 用户气泡左侧留白（既有视觉 24dp）：用户消息不占满整行，和助手回复错开。
     *
     * 之前这 24dp 直接写死在 ChatMessage 的气泡 modifier 里，和操作区/时间戳没有共同的
     * 对齐依据；现在由 [ChatMessageVisualHierarchy] 统一给出，内容和操作区共用同一条边。
     */
    val userContentStartInset: RmSpace = RmSpace.Xxl,
    /**
     * 元信息区的结构间距（2.3.2）：正文→操作行、操作行→用量行都用这一档。
     *
     * 取 None（0dp）：这两行的视觉留白已经由命中框内部的对称内缩给出——操作行 48dp 框套
     * 18dp 图标（上下各 15dp）、用量行 40dp 框里文字顶对齐（上方 0、下方 16dp）。
     * 结构间距再给 4dp 就成了「框内留白 + 额外 padding」的叠加，而且会把「最后一条消息
     * 专属的操作行」撑高，让流式增长时的锚点重算变大（LongMessagePeekAnchorTest 的 48px 上限）。
     * 两段都用同一档 None，因此仍然完全相等。
     */
    val messageMetaGap: RmSpace = RmSpace.None,
    /**
     * 正文块内部（思考条 / 正文 / 工具卡片之间）的段间距（2.3.3）。
     *
     * 与 `RmSpacingTokens.messageVertical` 同档：这里量的是「同一段内容里两块之间」，
     * 和消息之间的节奏不是一回事，但值一致才能让整段读起来是连着的。
     */
    val contentBlockGap: RmSpace = RmSpace.Xs,
    /** 同一角色被拆成多个气泡时的段间距（既有视觉 4dp）。 */
    val bubbleParagraphGap: RmSpace = RmSpace.Xs,
    /** 引用/注释块内部的逐行间距。 */
    val annotationRowGap: RmSpace = RmSpace.Sm,
    /** 注释面板内部的块间距。 */
    val annotationBlockGap: RmSpace = RmSpace.Snug,
    /**
     * 时间戳这层元信息的文字颜色角色：用 `onSurfaceVariant` 而不是把 `onSurface` 压暗。
     *
     * 实测（`RmMetadataContrastTest`）：把 onSurfaceVariant 乘上任何 <1 的透明度，都会让
     * Claude / Minimal 的浅色主题掉到 4.2:1 以下（这两个主题的 onSurfaceVariant 本身只有
     * 4.6–5.3:1）；反过来，onSurfaceVariant 不透明时 14 套配色全部 ≥4.5:1。
     * 所以层级靠「颜色角色 + labelSmall 字号」表达，不靠透明度。
     */
    val metaTextAlpha: Float = 1f,
    /** 允许的最低透明度：低于它必须重新验证对比度。 */
    val metaTextAlphaMin: Float = 1f,
)

/**
 * 列表与面板的密度/尺寸（RM-014）。
 *
 * 之前「菜单行多高」「宫格按钮多大」「面板最多占屏幕多少」散落在各个 Composable 里，
 * 同一个消息菜单在手机、平板、200% 字号下各长一套。这里给出一份可测的取值：
 * 行高按 [ListRowCompact] / [ListRowRegular] 两档，面板高度按可用高度的比例封顶。
 */
data class RmListTokens(
    /** 紧凑菜单行：单行文字 + 前置图标。低于 48dp 会牺牲触控目标，不再往下调。 */
    val rowCompact: Int = 48,
    /** 常规列表行：带一行说明文字时使用，和 M3 双行列表密度接近。 */
    val rowRegular: Int = 52,
    /** 菜单里一屏最多显示的高度占可用高度的比例，超出的内容内部滚动。 */
    val menuMaxHeightFraction: Float = 0.62f,
    /** 快捷操作宫格单元的最小边长，含图标与文字。 */
    val quickActionMinSize: Int = 64,
    /** 宫格单元之间的横向间隙。 */
    val quickActionGap: Int = 8,
    /** 面板在平板/横屏下的最大宽度：再宽也保持单列可读行宽。 */
    val panelMaxWidth: Int = 640,
    /** 面板左右内边距（底部面板不跟屏幕内边距走，避免平板上一侧过宽）。 */
    val panelHorizontalPadding: Int = 20,
    /** 面板顶部（拖拽条下方）留白。 */
    val panelTopPadding: Int = 8,
    /** 细进度条高度：只表达比例，不参与点击，4dp 足够看清又不会抢视觉重量。 */
    val progressTrackHeight: Int = 4,
)

data class RmTokens(
    val spacing: RmSpacingTokens = RmSpacingTokens(),
    val shapes: RmShapeTokens = RmShapeTokens(),
    val motion: RmMotionTokens = RmMotionTokens(),
    val sizes: RmSizeTokens = RmSizeTokens(),
    val chat: RmChatTokens = RmChatTokens(),
    val list: RmListTokens = RmListTokens(),
)

val LocalRmTokens = staticCompositionLocalOf { RmTokens() }

/** 界面代码取 token 的唯一入口：`RmTheme.spacing.messageRoleChangeGap`。 */
object RmTheme {
    val tokens: RmTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalRmTokens.current

    val spacing: RmSpacingTokens
        @Composable
        @ReadOnlyComposable
        get() = tokens.spacing

    val shapes: RmShapeTokens
        @Composable
        @ReadOnlyComposable
        get() = tokens.shapes

    val motion: RmMotionTokens
        @Composable
        @ReadOnlyComposable
        get() = tokens.motion

    val sizes: RmSizeTokens
        @Composable
        @ReadOnlyComposable
        get() = tokens.sizes

    val chat: RmChatTokens
        @Composable
        @ReadOnlyComposable
        get() = tokens.chat

    val list: RmListTokens
        @Composable
        @ReadOnlyComposable
        get() = tokens.list
}
