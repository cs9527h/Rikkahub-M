package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 正则替换在流式输出每个 chunk 都会走：配置写错（非法正则、引用不存在的分组）
 * 必须退化成"原文不动"，不能把异常抛进生成链路。
 * 这组用例覆盖 [Assistant.kt] 里 catch 分支改成脱敏日志后的行为等价性。
 */
class AssistantRegexReplaceTest {

    private fun assistant(vararg regexes: AssistantRegex) = Assistant(regexes = regexes.toList())

    private fun regex(
        find: String,
        replace: String,
        scope: Set<AssistantAffectScope> = setOf(AssistantAffectScope.ASSISTANT),
        visualOnly: Boolean = false,
        enabled: Boolean = true,
    ) = AssistantRegex(
        id = Uuid.random(),
        findRegex = find,
        replaceString = replace,
        affectingScope = scope,
        visualOnly = visualOnly,
        enabled = enabled,
    )

    @Test
    fun validRegexReplacesAssistantText() {
        val assistant = assistant(regex("foo", "bar"))
        assertEquals("bar baz", "foo baz".replaceRegexes(assistant, AssistantAffectScope.ASSISTANT))
    }

    @Test
    fun invalidRegexLeavesTextUntouchedInsteadOfThrowing() {
        val assistant = assistant(regex("(", "x"))
        assertEquals("hello", "hello".replaceRegexes(assistant, AssistantAffectScope.ASSISTANT))
    }

    @Test
    fun invalidRegexStaysSilentWhenCalledRepeatedly() {
        // 编译失败会被缓存，重复调用不能每次重新构造异常或抛出
        val assistant = assistant(regex("[", "x"))
        repeat(5) {
            assertEquals("a[b", "a[b".replaceRegexes(assistant, AssistantAffectScope.ASSISTANT))
        }
    }

    @Test
    fun replacementReferencingMissingGroupLeavesTextUntouched() {
        val assistant = assistant(regex("foo", "<\$1>"))
        assertEquals("foo tail", "foo tail".replaceRegexes(assistant, AssistantAffectScope.ASSISTANT))
    }

    @Test
    fun regexIsSkippedOutsideItsScope() {
        val assistant = assistant(regex("foo", "bar", scope = setOf(AssistantAffectScope.USER)))
        assertEquals("foo", "foo".replaceRegexes(assistant, AssistantAffectScope.ASSISTANT))
    }

    @Test
    fun visualOnlyRegexAppliesOnlyWhenVisualIsRequested() {
        val assistant = assistant(regex("foo", "bar", visualOnly = true))
        assertEquals("foo", "foo".replaceRegexes(assistant, AssistantAffectScope.ASSISTANT))
        assertEquals("bar", "foo".replaceRegexes(assistant, AssistantAffectScope.ASSISTANT, visual = true))
    }

    @Test
    fun disabledRegexIsNeverApplied() {
        val assistant = assistant(regex("foo", "bar", enabled = false))
        assertEquals("foo", "foo".replaceRegexes(assistant, AssistantAffectScope.ASSISTANT))
    }
}
