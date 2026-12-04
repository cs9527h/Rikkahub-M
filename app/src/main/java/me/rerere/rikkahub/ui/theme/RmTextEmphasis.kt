package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * RM-019：次要文字的颜色只允许从一个地方取。
 *
 * 深色模式的对比度问题不是「主题色不好看」，而是同一层信息在十几个页面里各写了一份
 * `onSurface.copy(alpha = 0.6f)`：透明度是相对背景算的，同一份 0.6 压在
 * `surface` 和 `surfaceContainerHigh` 上得到的比值不同，换一套预设主题又是另一个结果。
 * 只要有一处恰好掉到 4.5:1 以下，就是「弱化」变成「看不清」，而且是逐个页面才能发现的。
 *
 * 这里把三档语义固定下来，组件只引用语义，不再自己写 alpha：
 * - [primary]：正文，`onSurface`；
 * - [secondary]：时间戳、单位、空状态提示、次数说明这类次要信息，`onSurfaceVariant`；
 * - [disabled]：禁用态，WCAG 2.2 对禁用控件豁免对比度要求，但仍保留 3:1 的可辨识下限。
 *
 * 之所以不用 `onSurface.copy(alpha = …)`：Material 的 `onSurfaceVariant` 已经是「同一表面上
 * 比正文弱一档、但仍满足 4.5:1」的标准 token，透明度反而是绕过这层保证的写法。
 */
object RmTextEmphasis {

    /**
     * 禁用态的不透明度。
     *
     * Material 默认 38%：它按 surface 算刚好能过 3:1，但真实的禁用行落在
     * [androidx.compose.material3.ColorScheme.surfaceBright]（设置页列表项）和
     * surfaceContainerHigh（聊天页操作区）上，深色主题里只有 2.61–2.91:1，等于看不清。
     * 45% 让 7 套预设在这些更亮的深色底上全部 ≥3:1（最差 Claude 3.06:1）。
     */
    const val DISABLED_ALPHA: Float = 0.45f

    /** 正文。 */
    fun primary(scheme: ColorScheme): Color = scheme.onSurface

    /** 次要信息：时间戳、单位、计数、空状态说明。 */
    fun secondary(scheme: ColorScheme): Color = scheme.onSurfaceVariant

    /** 禁用态。 */
    fun disabled(scheme: ColorScheme): Color = scheme.onSurface.copy(alpha = DISABLED_ALPHA)
}
