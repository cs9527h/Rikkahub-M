package me.rerere.rikkahub.ui.pages.backup

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-i18n：备份页不得再残留用户可见的中文提示字面量，且用到的 `R.string.*`
 * 必须在 9 个 locale 的 strings.xml 里都有对应键（否则英文/日文界面会漏出中文或回退）。
 *
 * 这是源码级守卫：编译和普通单测都发现不了「把 stringResource 写回中文字面量」这类回退，
 * 只能读源码守。匹配的是 `Text("中文")` / `toast("中文")` / `label = "中文"` 这类调用形态，
 * 不做「文件里出现任意中文字符」的宽泛判定——注释、异常消息、键名不会被误伤。
 */
class BackupPageI18nGuardTest {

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

    private val sourceFile: File = File(moduleRoot, "ui/pages/backup/BackupPage.kt")

    private val locales = listOf(
        "values", "values-ar", "values-de", "values-ja", "values-ko-rKR",
        "values-ru", "values-th", "values-zh", "values-zh-rTW",
    )

    private companion object {
        val CJK = Regex("[一-鿿]")
        val RESOURCE_REF = Regex("R\\.string\\.(\\w+)")

        // 命中这些调用形态才算用户可见文案；异常 requireNotNull 消息、状态码等不在其列。
        val OFFENDER_PREFIXES = listOf(
            Regex("Text\\("),
            Regex("\\btoast\\("),
            Regex("toaster\\.show\\("),
            Regex("label\\s*="),
            Regex("headlineContent"),
            Regex("supportingContent"),
            Regex("title\\s*="),
            Regex("placeholder\\s*="),
            Regex("mutableStateOf\\("),
            Regex("CardGroupValue\\("),
            Regex("ConnectedChoiceLabel\\("),
        )
    }

    private fun cleanedSource(): String {
        assertTrue("备份页源码不存在：${sourceFile.path}", sourceFile.isFile)
        var code = sourceFile.readText()
        code = Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL).replace(code, "")
        code = Regex("//[^\\n]*").replace(code, "")
        return code
    }

    /**
     * 逐字符扫字符串字面量，不用正则。
     *
     * 原先的 `"(?:(?:[^"\\]|\\.)*)"` 是嵌套量词，在 1162 行、最长 212 字符的源码上会让
     * `java.util.regex.Pattern` 回溯到栈溢出（CI 里 `StackOverflowError at Pattern.java:3957`），
     * 门禁本身先崩了。手写扫描是线性的，也不会把转义引号截断。
     */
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


    /**
     * 各语言的字符预算，按「200% 字号、320dp 屏幕、对话框内容宽约 224dp」实测的每字宽度换算：
     * 汉字/假名约 1 em（24dp），谚文 + 词间空格约 0.86 em，拉丁/西里尔/泰文约 0.5 em。
     * 224dp ÷ 24dp ≈ 9.3 字/行，两行上限：CJK 18、谚文 24、拉丁 40 —— 各留 10% 余量后再取整。
     */
    private fun noteCharBudget(locale: String): Int = when {
        locale == "values-zh" || locale == "values-zh-rTW" || locale == "values-ja" -> 22
        locale == "values-ko-rKR" -> 26
        else -> 40
    }

    /** 从某个 locale 的 strings.xml 里取一条字符串；找不到就直接失败，不静默返回空串。 */
    private fun stringValue(locale: String, key: String): String {
        val file = File(resRoot, "$locale/strings.xml")
        assertTrue("缺少 ${file.path}", file.isFile)
        val match = Regex("<string name=\"$key\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .find(file.readText())
            ?: error("$locale 缺少字符串 $key")
        return match.groupValues[1]
    }


    /**
     * 2.3.1 备份文案精简：`backup_page_busy_note` 只剩一句「可能几分钟 + 留在本页」。
     *
     * 实机反馈的原句是「大备份（几百 MB）需要几十秒到几分钟，请不要退出本页面。」——括号补充体积、
     * 精确到秒的时长、外加一句命令式叮嘱，在对话框里占三行还显得凶。收紧后不允许再回潮：
     * 1. 不许出现括号补充（体积 / 时长区间都是「知道了也没用」的信息）；
     * 2. 不许再写「MB」「几十秒 / tens of seconds」这类具体量；
     * 3. 长度按各语言行宽卡住（见 [noteCharBudget]），超了 200% 字号就会三行。
     */
    @Test
    fun busyNoteIsOneShortSentenceWithoutParentheticals() {
        val offenders = mutableListOf<String>()
        locales.forEach { locale ->
            val note = stringValue(locale, "backup_page_busy_note")
            val limit = noteCharBudget(locale)
            if (note.length > limit) {
                offenders += "$locale 过长（${note.length} > $limit）：$note"
            }
            if (note.any { it == '(' || it == ')' || it == '（' || it == '）' }) {
                offenders += "$locale 仍有括号补充：$note"
            }
            listOf("MB", "МБ", "мв", "ميجابايت", "秒", "seconds", "Sekunden", "الثواني", "초")
                .firstOrNull { note.contains(it, ignoreCase = true) }
                ?.let { offenders += "$locale 仍写具体量 \"$it\"：$note" }
            if (note.endsWith(" ") || note.startsWith(" ") || note.contains("  ")) {
                offenders += "$locale 有多余空白：\"$note\""
            }
        }
        assertTrue("备份对话框正文文案不合契约：\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }

    /**
     * 同一个对话框里标题已经在说「正在备份 / 正在打包 / 正在下载校验」，正文再写一遍就是冗余。
     * 正文允许复述「留在本页」，但不许把阶段词抄进去。
     */
    @Test
    fun busyNoteDoesNotRepeatTheDialogTitle() {
        val stages = listOf(
            "backup_page_busy_backing_up",
            "backup_page_busy_packing",
            "backup_page_busy_writing",
            "backup_page_busy_restoring",
            "backup_page_busy_downloading",
        )
        val offenders = mutableListOf<String>()
        locales.forEach { locale ->
            val note = stringValue(locale, "backup_page_busy_note")
            stages.forEach { key ->
                val title = stringValue(locale, key)
                    .removeSuffix("…")
                    .removeSuffix("...")
                    .trim()
                if (title.isNotBlank() && note.contains(title)) {
                    offenders += "$locale：正文复述了标题 $key（\"$title\"）：$note"
                }
            }
        }
        assertTrue("备份对话框正文与标题重复：\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }

    @Test
    fun noHardcodedChinesePromptLiteralRemains() {
        val code = cleanedSource()
        val offenders = mutableListOf<String>()
        stringLiterals(code).forEach { (offset, literal) ->
            if (!CJK.containsMatchIn(literal)) return@forEach
            val prefix = code.substring(0, offset).takeLast(40)
            val matchesCall = OFFENDER_PREFIXES.any { it.containsMatchIn(prefix) }
            if (matchesCall) {
                offenders += "残留中文文案字面量：\"$literal\"（前缀：…$prefix）"
            }
        }
        assertTrue("备份页回退到了硬编码中文：\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }

    @Test
    fun referencedKeysExistInAllLocales() {
        val code = cleanedSource()
        val referenced = RESOURCE_REF.findAll(code).map { it.groupValues[1] }.toSet()
        assertTrue("备份页至少应引用一个 stringResource 键", referenced.isNotEmpty())

        // 一个 locale 的 key 可能分散在 strings.xml 与专用资源文件里（如 mode_rule_roles.xml），
        // 只读 strings.xml 会把已经翻译好的 key 误判成缺失。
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
