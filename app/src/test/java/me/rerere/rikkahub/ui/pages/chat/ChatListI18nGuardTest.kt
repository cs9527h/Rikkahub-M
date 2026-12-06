package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-i18n：聊天列表「加载更早 / 较新消息」提示不得再残留用户可见的中文字面量，
 * 引用的 `R.string.*` 必须在 9 个 locale 都有对应键。
 *
 * 与 [me.rerere.rikkahub.ui.pages.backup.BackupPageI18nGuardTest] 同一套源码级守卫：
 * 编译和普通单测发现不了「把 stringResource 写回中文字面量」这类回退，只能读源码守。
 */
class ChatListI18nGuardTest {

    private val moduleRoot: File = listOf(
        File("src/main/java/me/rerere/rikkahub"),
        File("app/src/main/java/me/rerere/rikkahub"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 app 模块源码目录（当前目录 ${File(".").absolutePath}）")

    private val resRoot: File = listOf(
        File("src/main/res"),
        File("app/src/main/res"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 app 资源目录（当前目录 ${File(".").absolutePath}）")

    private val sourceFile: File = File(moduleRoot, "ui/pages/chat/ChatList.kt")

    private val locales = listOf(
        "values", "values-ar", "values-de", "values-ja", "values-ko-rKR",
        "values-ru", "values-th", "values-zh", "values-zh-rTW",
    )

    private companion object {
        val CJK = Regex("[一-鿿]")
        val RESOURCE_REF = Regex("R\\.string\\.(\\w+)")
        val OFFENDER_PREFIXES = listOf(
            Regex("Text\\("),
            Regex("\\btoast\\("),
            Regex("toaster\\.show\\("),
            Regex("label\\s*="),
            Regex("headlineContent"),
            Regex("supportingContent"),
            Regex("title\\s*="),
            Regex("placeholder\\s*="),
        )
    }

    private fun cleanedSource(): String {
        assertTrue("聊天列表源码不存在：${sourceFile.path}", sourceFile.isFile)
        var code = sourceFile.readText()
        code = Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL).replace(code, "")
        code = Regex("//[^\\n]*").replace(code, "")
        return code
    }

    private fun stringLiterals(code: String): List<Pair<Int, String>> {
        val found = mutableListOf<Pair<Int, String>>()
        var i = 0
        while (i < code.length) {
            if (code[i] != '"') {
                i++
                continue
            }
            val start = i
            val literal = StringBuilder()
            i++
            while (i < code.length) {
                when (val ch = code[i]) {
                    '\\' -> {
                        if (i + 1 < code.length) literal.append(code[i + 1])
                        i += 2
                    }
                    '"' -> {
                        i++
                        break
                    }
                    else -> {
                        literal.append(ch)
                        i++
                    }
                }
            }
            found += start to literal.toString()
        }
        return found
    }

    @Test
    fun noHardcodedChinesePromptLiteralRemains() {
        val code = cleanedSource()
        val offenders = mutableListOf<String>()
        stringLiterals(code).forEach { (offset, literal) ->
            if (!CJK.containsMatchIn(literal)) return@forEach
            val prefix = code.substring(0, offset).takeLast(40)
            if (OFFENDER_PREFIXES.any { it.containsMatchIn(prefix) }) {
                offenders += "残留中文文案字面量：\"$literal\"（前缀：…$prefix）"
            }
        }
        assertTrue("聊天列表回退到了硬编码中文：\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }

    @Test
    fun referencedKeysExistInAllLocales() {
        val code = cleanedSource()
        val referenced = RESOURCE_REF.findAll(code).map { it.groupValues[1] }.toSet()
        assertTrue("聊天列表至少应引用一个 stringResource 键", referenced.isNotEmpty())

        val keysByLocale = locales.associateWith { locale ->
            val directory = File(resRoot, locale)
            assertTrue("缺少资源目录：${directory.path}", directory.isDirectory)
            directory.listFiles { file -> file.isFile && file.name.endsWith(".xml") }
                .orEmpty()
                .flatMap { file ->
                    Regex("<string name=\"([^\"]+)\"").findAll(file.readText()).map { it.groupValues[1] }
                }
                .toSet()
        }

        val missing = mutableListOf<String>()
        referenced.forEach { key ->
            locales.forEach { locale ->
                if (key !in keysByLocale.getValue(locale)) {
                    missing += "$key 缺失于 $locale"
                }
            }
        }
        assertTrue("引用的 stringResource 键未在 9 语言齐全：\n${missing.joinToString("\n")}", missing.isEmpty())
    }
}
