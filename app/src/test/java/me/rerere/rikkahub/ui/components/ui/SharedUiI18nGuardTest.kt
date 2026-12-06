package me.rerere.rikkahub.ui.components.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-i18n：共享 UI 组件（分享配置面板、更新卡片）的用户可见文案必须走资源，
 * 不能残留中文字面量；引用的 `R.string.*` 必须在 9 个 locale 都有对应键。
 *
 * 与 [me.rerere.rikkahub.ui.pages.backup.BackupPageI18nGuardTest] 同一套源码级守卫。
 */
class SharedUiI18nGuardTest {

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

    private val sourceFiles = listOf(
        "ui/components/ui/ShareSheet.kt",
        "ui/components/ui/UpdateCard.kt",
    ).map { File(moduleRoot, it) }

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

    private fun cleanedSource(file: File): String {
        assertTrue("组件源码不存在：${file.path}", file.isFile)
        var code = file.readText()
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
        val offenders = mutableListOf<String>()
        sourceFiles.forEach { file ->
            val code = cleanedSource(file)
            stringLiterals(code).forEach { (offset, literal) ->
                if (!CJK.containsMatchIn(literal)) return@forEach
                val prefix = code.substring(0, offset).takeLast(40)
                if (OFFENDER_PREFIXES.any { it.containsMatchIn(prefix) }) {
                    offenders += "${file.name}: 残留中文文案字面量：\"$literal\"（前缀：…$prefix）"
                }
            }
        }
        assertTrue("共享组件回退到了硬编码中文：\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }

    @Test
    fun referencedKeysExistInAllLocales() {
        val referenced = sourceFiles.flatMap { file ->
            RESOURCE_REF.findAll(cleanedSource(file)).map { it.groupValues[1] }
        }.toSet()
        assertTrue("共享组件至少应引用一个 stringResource 键", referenced.isNotEmpty())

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
