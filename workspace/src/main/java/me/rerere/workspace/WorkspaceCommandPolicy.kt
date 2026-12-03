package me.rerere.workspace

import java.io.File

/**
 * 命令被拒绝执行时抛出；消息是英文，会原样交给调用方（模型 / 界面）展示。
 */
class WorkspaceCommandDeniedException(message: String) : IllegalArgumentException(message)

/**
 * 直连宿主机执行命令时的访问限制（见 [HostShellRunner]）。
 *
 * PRoot 里跑命令时边界来自 proot 的 `-r` 根目录：Rootfs 之外的宿主机路径根本不可见。
 * [HostShellRunner] 没有这一层，命令与应用同权限，能读写应用的全部私有目录和外部存储。
 * 这里补上两件事：
 *
 * 1. 可执行环境：不继承宿主进程的环境变量（避免把 API 密钥、代理设置、LD_PRELOAD 之类带进去），
 *    PATH 固定成系统目录，HOME / TMPDIR 指回工作区内的目录。
 * 2. 工作目录与路径：命令里每一处绝对路径都必须落在工作区（或 [systemReadOnlyPrefixes] 这类只读系统目录），
 *    向工作区外的相对路径（`../../x`）、以及 `sudo` / `su` / `chroot` 这类提权或换根的命令一律拒绝。
 *
 * 这是直连宿主机时的兜底，不是沙箱：能执行的工作区脚本仍然拥有应用权限，
 * 需要真正隔离时必须走 PRoot（[ProotShellRunner]）。
 */
class WorkspaceCommandPolicy(
    /** 允许命令读写的目录：工作区文件区、临时目录，以及用户授权挂载的目录 */
    private val allowedRoots: List<File>,
    private val systemReadOnlyPrefixes: List<String> = DEFAULT_SYSTEM_READ_ONLY_PREFIXES,
) {
    private class ResolvedRoot(val path: String)

    private val roots: List<ResolvedRoot> = allowedRoots
        .map { runCatching { it.canonicalFile.path }.getOrDefault(it.absoluteFile.path) }
        .distinct()
        .map(::ResolvedRoot)

    /**
     * 交给子进程的环境变量：不继承宿主进程的任何一项，只列这里写死的值。
     * [home] 与 [temp] 必须指向工作区内的目录，否则命令写出去的文件落在工作区外。
     */
    fun environment(home: File, temp: File): Map<String, String> = mapOf(
        "HOME" to home.absolutePath,
        "PWD" to home.absolutePath,
        "TMPDIR" to temp.absolutePath,
        "TMP" to temp.absolutePath,
        "TEMP" to temp.absolutePath,
        "PATH" to DEFAULT_PATH,
        "SHELL" to "/bin/sh",
        "TERM" to "xterm-256color",
        "LANG" to "C.UTF-8",
        "LC_ALL" to "C.UTF-8",
    )

    /** 校验命令的工作目录与路径引用；通过时原样返回命令，拒绝时抛 [WorkspaceCommandDeniedException] */
    fun requireAllowed(command: String, workingDir: File): String {
        require(command.isNotBlank()) { "Command is required" }
        if (command.contains('\u0000')) {
            throw WorkspaceCommandDeniedException("Command contains an invalid character")
        }
        requireInside(workingDir, "Working directory")

        val tokens = tokenize(command)
        leadingPrograms(command).forEach { program ->
            if (program in DENIED_PROGRAMS) {
                throw WorkspaceCommandDeniedException("$program is not allowed in this workspace")
            }
        }
        tokens.forEach { token ->
            when {
                token.startsWith("/") -> requireInside(File(token), "Path in command")
                token.contains("..") -> {
                    // 相对路径一律按工作目录解析，越界即拒绝（`cat ../../app_config` 这类）
                    val candidate = File(workingDir, token)
                    if (!isInsideRoots(candidate)) {
                        throw WorkspaceCommandDeniedException(
                            "Path escapes the workspace: $token (working directory ${workingDir.name})"
                        )
                    }
                }
            }
        }
        return command
    }

    private fun requireInside(file: File, description: String) {
        val path = file.absoluteFile.path
        if (isInsideRoots(file)) return
        if (file.isAbsolute || !path.contains("..")) {
            throw WorkspaceCommandDeniedException("$description is outside the workspace: $path")
        }
        throw WorkspaceCommandDeniedException("$description escapes the workspace: $path")
    }

    private fun isInsideRoots(file: File): Boolean {
        val normalized = normalize(file)
        if (roots.any { normalized == it.path || normalized.startsWith(it.path.trimEnd('/') + "/") }) return true
        return systemReadOnlyPrefixes.any { prefix ->
            normalized == prefix || normalized.startsWith(prefix.trimEnd('/') + "/")
        }
    }

    /** 逐段消掉 `.` 与 `..`；软链解析失败时退回文本归一化，不把不存在的路径当成逃逸 */
    private fun normalize(file: File): String {
        val canonical = runCatching { file.canonicalFile.path }.getOrNull()
        if (canonical != null) return canonical
        val raw = file.absoluteFile.path
        val segments = ArrayDeque<String>()
        raw.split('/').forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> segments.removeLastOrNull()
                else -> segments.addLast(segment)
            }
        }
        return "/" + segments.joinToString("/")
    }

    /**
     * 把命令行切成「可能是路径」的片段：去掉重定向符号、引号和管道符，
     * 保留开头就是 `/` 或含 `..` 的片段。
     */
    private fun tokenize(command: String): List<String> =
        command.split(TOKEN_SEPARATORS)
            .map { it.trim().trim('\'', '"') }
            .map { it.trimEnd(',', ';', '|', '&', ')') }
            .filter { it.isNotEmpty() }
            .filter { token ->
                token.startsWith("/") || token.split('/').any { segment -> segment == ".." }
            }

    /**
     * 每一条子命令（`;` `&&` `||` `|` 与换行分开）的程序名，跳过 `VAR=value` 形式的环境赋值。
     * `sh -c '...'` 里的内容看不穿：这是文本层的兜底，真正的隔离要靠 PRoot。
     */
    private fun leadingPrograms(command: String): List<String> =
        command.split(SEGMENT_SEPARATORS).mapNotNull { segment ->
            segment.trim()
                .split(WHITESPACE)
                .map { it.trim('\'', '"', '(') }
                .firstOrNull { it.isNotEmpty() && !it.contains('=') }
                ?.substringAfterLast('/')
        }

    companion object {
        /** 固定 PATH：只用系统目录，不含应用可写目录 */
        const val DEFAULT_PATH = "/system/bin:/system/xbin:/usr/bin:/bin:/usr/sbin:/sbin"

        /** 只读系统目录：读这些路径不会越权改到应用数据 */
        val DEFAULT_SYSTEM_READ_ONLY_PREFIXES = listOf(
            "/system", "/bin", "/sbin", "/usr", "/lib", "/lib64", "/vendor", "/odm", "/apex",
            "/dev/null", "/dev/stdin", "/dev/stdout", "/dev/stderr", "/dev/zero", "/dev/urandom",
        )

        /** 提权、换根、改写挂载表：直连宿主机时没有可用的隔离，一律拒绝 */
        val DENIED_PROGRAMS = setOf(
            "sudo", "doas", "su", "chroot", "nsenter", "unshare", "mount", "umount", "setenforce",
        )

        private val TOKEN_SEPARATORS = Regex("""[\s'"`;|&<>()=]+""")

        private val SEGMENT_SEPARATORS = Regex("""[;|&\n]""")

        private val WHITESPACE = Regex("""[\s]+""")
    }
}
