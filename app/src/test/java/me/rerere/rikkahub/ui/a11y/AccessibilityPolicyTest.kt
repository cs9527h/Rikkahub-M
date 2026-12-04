package me.rerere.rikkahub.ui.a11y

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-021：触控区域与 200% 字号换行的纯函数策略。
 *
 * 这些数值是硬要求（WCAG 2.2 / Material 3 最小交互尺寸 48dp），改动必须先改这里的断言，
 * 而不是在 Compose 页面里悄悄缩回去。
 */
class AccessibilityPolicyTest {

    @Test
    fun `visual size smaller than minimum is expanded to 48dp`() {
        assertEquals(48f, AccessibilityPolicy.touchTargetDp(30f), 0.001f)
        assertEquals(48f, AccessibilityPolicy.touchTargetDp(24f), 0.001f)
        assertEquals(48f, AccessibilityPolicy.touchTargetDp(47.9f), 0.001f)
    }

    @Test
    fun `visual size at or above minimum is kept`() {
        assertEquals(48f, AccessibilityPolicy.touchTargetDp(48f), 0.001f)
        assertEquals(56f, AccessibilityPolicy.touchTargetDp(56f), 0.001f)
        assertEquals(136f, AccessibilityPolicy.touchTargetDp(136f), 0.001f)
    }

    @Test
    fun `invalid visual size and zero sizes still resolve to the minimum`() {
        assertEquals(48f, AccessibilityPolicy.touchTargetDp(0f), 0.001f)
        assertEquals(48f, AccessibilityPolicy.touchTargetDp(-12f), 0.001f)
        assertEquals(48f, AccessibilityPolicy.touchTargetDp(Float.NaN), 0.001f)
    }

    @Test
    fun `padding splits the extra hit area evenly around the visual`() {
        // 30dp 视觉 → 48dp 命中区域，上下左右各 9dp
        assertEquals(9f, AccessibilityPolicy.touchTargetPaddingDp(30f), 0.001f)
        // 视觉已经够大，不再补留白
        assertEquals(0f, AccessibilityPolicy.touchTargetPaddingDp(48f), 0.001f)
        assertEquals(0f, AccessibilityPolicy.touchTargetPaddingDp(56f), 0.001f)
        assertEquals(0f, AccessibilityPolicy.touchTargetPaddingDp(Float.NaN), 0.001f)
    }

    @Test
    fun `choice group stays horizontal at normal font scale`() {
        assertFalse(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 1f, optionCount = 2))
        assertFalse(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 1f, optionCount = 3))
        assertFalse(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 1.3f, optionCount = 4))
    }

    @Test
    fun `choice group stacks at one hundred and fifty percent and above`() {
        assertTrue(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 1.5f, optionCount = 2))
        assertTrue(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 2f, optionCount = 3))
        assertTrue(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 2f, optionCount = 4))
    }

    @Test
    fun `choice group stacks when there are too many options`() {
        assertTrue(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 1f, optionCount = 5))
        assertFalse(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 1f, optionCount = 4))
    }

    @Test
    fun `single option and invalid font scale never stack`() {
        assertFalse(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 2f, optionCount = 1))
        assertFalse(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = 2f, optionCount = 0))
        assertFalse(AccessibilityPolicy.shouldStackChoiceGroup(fontScale = Float.NaN, optionCount = 3))
    }

    @Test
    fun `list titles keep one line at default font scale`() {
        assertEquals(1, AccessibilityPolicy.titleMaxLines(1f))
        assertEquals(1, AccessibilityPolicy.titleMaxLines(1.49f))
        assertEquals(1, AccessibilityPolicy.titleMaxLines(Float.NaN))
        // 记忆列表允许 3 行，默认字号下仍然是 1 行
        assertEquals(1, AccessibilityPolicy.titleMaxLines(1f, large = 3))
    }

    @Test
    fun `list titles get extra lines from one hundred and fifty percent`() {
        assertEquals(2, AccessibilityPolicy.titleMaxLines(1.5f))
        assertEquals(2, AccessibilityPolicy.titleMaxLines(2f))
        assertEquals(3, AccessibilityPolicy.titleMaxLines(2f, large = 3))
        assertEquals(3, AccessibilityPolicy.titleMaxLines(3f, large = 3))
    }

    @Test
    fun `title lines never drop below one`() {
        assertEquals(1, AccessibilityPolicy.titleMaxLines(2f, normal = 0, large = 0))
    }
}
