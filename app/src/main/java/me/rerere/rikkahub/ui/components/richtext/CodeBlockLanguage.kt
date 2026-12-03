package me.rerere.rikkahub.ui.components.richtext

/**
 * 代码块的语言信息：把 markdown 里写的 info string（如 ```kotlin title=Foo）收敛成
 * 一个稳定的 key 和一个给人看的标签。
 *
 * - [key] 统一小写、去掉附加参数，用来判断预览能力、扩展名和高亮。
 * - [displayName] 为 null 表示「没有语言 / 纯文本」，界面换成当前语言的纯文本文案；
 *   未知语言原样显示用户写的语言名，不吞掉信息。
 */
internal data class CodeBlockLanguage(
    val key: String,
    val displayName: String?,
) {
    val isPlainText: Boolean get() = displayName == null

    /** 交给高亮器的语言键；纯文本一律走 `plaintext`，避免把 text/txt 当未知语言 */
    val highlightKey: String get() = if (isPlainText) "plaintext" else key
}

/** 无语言或等价的几种写法，统一按纯文本处理 */
private val PLAIN_TEXT_KEYS = setOf("", "text", "txt", "plain", "plaintext", "plain-text", "none", "-")

/** 常见语言的规范显示名，键是小写别名 */
private val LANGUAGE_DISPLAY_NAMES = mapOf(
    "kotlin" to "Kotlin",
    "kt" to "Kotlin",
    "kts" to "Kotlin",
    "java" to "Java",
    "python" to "Python",
    "py" to "Python",
    "javascript" to "JavaScript",
    "js" to "JavaScript",
    "jsx" to "JSX",
    "typescript" to "TypeScript",
    "ts" to "TypeScript",
    "tsx" to "TSX",
    "c" to "C",
    "h" to "C",
    "cpp" to "C++",
    "c++" to "C++",
    "cxx" to "C++",
    "cc" to "C++",
    "csharp" to "C#",
    "cs" to "C#",
    "rust" to "Rust",
    "rs" to "Rust",
    "go" to "Go",
    "golang" to "Go",
    "swift" to "Swift",
    "ruby" to "Ruby",
    "rb" to "Ruby",
    "php" to "PHP",
    "bash" to "Shell",
    "sh" to "Shell",
    "shell" to "Shell",
    "zsh" to "Shell",
    "powershell" to "PowerShell",
    "ps1" to "PowerShell",
    "sql" to "SQL",
    "html" to "HTML",
    "css" to "CSS",
    "scss" to "SCSS",
    "less" to "Less",
    "xml" to "XML",
    "json" to "JSON",
    "jsonc" to "JSON",
    "yaml" to "YAML",
    "yml" to "YAML",
    "toml" to "TOML",
    "ini" to "INI",
    "markdown" to "Markdown",
    "md" to "Markdown",
    "svg" to "SVG",
    "mermaid" to "Mermaid",
    "diff" to "Diff",
    "patch" to "Diff",
    "dockerfile" to "Dockerfile",
    "docker" to "Dockerfile",
    "makefile" to "Makefile",
    "cmake" to "CMake",
    "gradle" to "Gradle",
    "groovy" to "Groovy",
    "proto" to "Protobuf",
    "protobuf" to "Protobuf",
    "graphql" to "GraphQL",
    "lua" to "Lua",
    "perl" to "Perl",
    "r" to "R",
    "dart" to "Dart",
    "objc" to "Objective-C",
    "objective-c" to "Objective-C",
    "vue" to "Vue",
    "svelte" to "Svelte",
    "properties" to "Properties",
)

/** 语言到导出文件扩展名的映射；未知语言存成 txt，不丢内容 */
private val LANGUAGE_FILE_EXTENSIONS = mapOf(
    "kotlin" to "kt",
    "kt" to "kt",
    "kts" to "kts",
    "java" to "java",
    "python" to "py",
    "py" to "py",
    "javascript" to "js",
    "js" to "js",
    "jsx" to "jsx",
    "typescript" to "ts",
    "ts" to "ts",
    "tsx" to "tsx",
    "cpp" to "cpp",
    "c++" to "cpp",
    "cxx" to "cpp",
    "cc" to "cpp",
    "c" to "c",
    "h" to "h",
    "csharp" to "cs",
    "cs" to "cs",
    "rust" to "rs",
    "rs" to "rs",
    "go" to "go",
    "golang" to "go",
    "swift" to "swift",
    "ruby" to "rb",
    "rb" to "rb",
    "php" to "php",
    "bash" to "sh",
    "sh" to "sh",
    "shell" to "sh",
    "zsh" to "sh",
    "powershell" to "ps1",
    "ps1" to "ps1",
    "sql" to "sql",
    "html" to "html",
    "css" to "css",
    "scss" to "scss",
    "less" to "less",
    "xml" to "xml",
    "json" to "json",
    "jsonc" to "jsonc",
    "yaml" to "yml",
    "yml" to "yml",
    "toml" to "toml",
    "ini" to "ini",
    "markdown" to "md",
    "md" to "md",
    "svg" to "svg",
    "mermaid" to "mmd",
    "diff" to "diff",
    "patch" to "patch",
    "dockerfile" to "dockerfile",
    "docker" to "dockerfile",
    "makefile" to "mk",
    "cmake" to "cmake",
    "gradle" to "gradle",
    "groovy" to "groovy",
    "proto" to "proto",
    "protobuf" to "proto",
    "graphql" to "graphql",
    "lua" to "lua",
    "perl" to "pl",
    "r" to "r",
    "dart" to "dart",
    "objc" to "m",
    "objective-c" to "m",
    "vue" to "vue",
    "svelte" to "svelte",
    "properties" to "properties",
)

/**
 * 取出 info string 里的语言名：第一个空白前的部分，小写。
 * ```Kotlin、```kotlin title=Main.kt 都收敛成 `kotlin`。
 */
internal fun normalizeCodeBlockLanguage(raw: String?): String =
    raw?.trim()?.substringBefore(' ')?.substringBefore('\t')?.trim()?.lowercase().orEmpty()

/** 解析语言标签；未知语言保留用户写的名字，只是没有规范显示名 */
internal fun codeBlockLanguage(raw: String?): CodeBlockLanguage {
    val key = normalizeCodeBlockLanguage(raw)
    if (key in PLAIN_TEXT_KEYS) return CodeBlockLanguage(key = key, displayName = null)
    val originalName = raw?.trim()?.substringBefore(' ')?.substringBefore('\t')?.trim().orEmpty()
    return CodeBlockLanguage(
        key = key,
        displayName = LANGUAGE_DISPLAY_NAMES[key] ?: originalName.ifEmpty { key },
    )
}

/** 导出扩展名；纯文本和未知语言都用 txt */
internal fun codeBlockFileExtension(language: String?): String =
    LANGUAGE_FILE_EXTENSIONS[normalizeCodeBlockLanguage(language)] ?: "txt"
