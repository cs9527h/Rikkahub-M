package me.rerere.workspace

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile

/** 一条后台任务的生命周期状态 */
enum class WorkspaceTaskState {
    RUNNING,

    /** 命令自行退出，[WorkspaceTaskRecord.exitCode] 是它的退出码 */
    EXITED,

    /** 被用户或调用方终止，[WorkspaceTaskRecord.exitCode] 是终止后的退出码 */
    KILLED,

    /**
     * 记录停在 RUNNING 但进程已经不在了（应用被系统杀掉、断电）。
     * 任务的结果无法再取回，只能读日志，调用方应当把它当成失败而不是继续等待。
     */
    INTERRUPTED,
}

/** 账本里的一条任务 */
@Serializable
data class WorkspaceTaskRecord(
    val id: String,
    val workspaceId: String,
    val conversationId: String? = null,
    val command: String,
    val cwd: String,
    val logPath: String? = null,
    val startedAt: Long,
    val state: WorkspaceTaskState = WorkspaceTaskState.RUNNING,
    val exitCode: Int? = null,
    val endedAt: Long? = null,
) {
    val finished: Boolean
        get() = state != WorkspaceTaskState.RUNNING
}

/**
 * 后台任务的持久化账本，一个任务一个 id，状态每变化一次追加一行 JSON 快照，
 * 读的时候后写的覆盖先写的。[prune] 会把账本压缩成当前快照。
 *
 * 进程被杀时最后一条状态是 [WorkspaceTaskState.RUNNING]；下次启动 [recoverInterrupted] 把它们改成
 * [WorkspaceTaskState.INTERRUPTED] 并返回，调用方据此告诉模型「这条命令没有正常结束」，
 * 而不是让任务凭空消失或者一直被当成还在运行。
 *
 * 方法都是阻塞 IO，调用方负责切到 IO 线程。
 */
class WorkspaceTaskRegistry(
    private val file: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxFinished: Int = DEFAULT_MAX_FINISHED,
) {
    private val lock = Any()

    fun register(
        id: String,
        workspaceId: String,
        conversationId: String? = null,
        command: String,
        cwd: String,
        logPath: String? = null,
        startedAt: Long = clock(),
    ): WorkspaceTaskRecord = synchronized(lock) {
        require(id.isNotBlank()) { "Task id is required" }
        val record = WorkspaceTaskRecord(
            id = id,
            workspaceId = workspaceId,
            conversationId = conversationId,
            command = command,
            cwd = cwd,
            logPath = logPath,
            startedAt = startedAt,
        )
        append(record)
        record
    }

    fun markExited(id: String, exitCode: Int, endedAt: Long = clock()): WorkspaceTaskRecord? =
        finish(id, WorkspaceTaskState.EXITED, exitCode, endedAt)

    fun markKilled(id: String, exitCode: Int? = null, endedAt: Long = clock()): WorkspaceTaskRecord? =
        finish(id, WorkspaceTaskState.KILLED, exitCode, endedAt)

    fun get(id: String): WorkspaceTaskRecord? = synchronized(lock) { read().records[id] }

    /** 当前所有任务，按开始时间排序 */
    fun tasks(): List<WorkspaceTaskRecord> = synchronized(lock) {
        read().records.values.sortedBy { it.startedAt }
    }

    /** 上次进程退出时还在运行的任务；调用后账本里它们已经变成 [WorkspaceTaskState.INTERRUPTED] */
    fun recoverInterrupted(endedAt: Long = clock()): List<WorkspaceTaskRecord> = synchronized(lock) {
        val interrupted = read().records.values
            .filter { it.state == WorkspaceTaskState.RUNNING }
            .sortedBy { it.startedAt }
            .map { it.copy(state = WorkspaceTaskState.INTERRUPTED, endedAt = endedAt) }
        interrupted.forEach(::append)
        interrupted
    }

    /** 只保留最近 [maxFinished] 条已结束的任务，返回删掉的条数 */
    fun prune(maxFinished: Int = this.maxFinished): Int = synchronized(lock) {
        if (maxFinished < 0) return 0
        val all = read().records.values.sortedBy { it.startedAt }
        val (finished, running) = all.partition { it.finished }
        val dropped = finished.dropLast(maxFinished)
        if (dropped.isEmpty()) return 0
        val keep = running + finished.takeLast(maxFinished)
        rewrite(keep.sortedBy { it.startedAt })
        dropped.size
    }

    private fun finish(
        id: String,
        state: WorkspaceTaskState,
        exitCode: Int?,
        endedAt: Long,
    ): WorkspaceTaskRecord? = synchronized(lock) {
        val current = read().records[id] ?: return null
        // 已经结束的任务不再改写：终止请求晚于进程退出时，保留真实的结束方式
        if (current.finished) return current
        val updated = current.copy(state = state, exitCode = exitCode, endedAt = endedAt)
        append(updated)
        updated
    }

    private class Snapshot(val records: Map<String, WorkspaceTaskRecord>, val corruptLines: Int)

    private fun read(): Snapshot {
        val records = LinkedHashMap<String, WorkspaceTaskRecord>()
        var corrupt = 0
        if (!file.isFile) return Snapshot(records, 0)
        RandomAccessFile(file, "r").use { handle ->
            while (true) {
                val line = handle.readLine() ?: break
                if (line.isBlank()) continue
                val record = runCatching { json.decodeFromString<WorkspaceTaskRecord>(line) }.getOrNull()
                if (record == null) {
                    // 掉电时最后一行可能只写了一半，跳过即可，账本里别的任务照常可用
                    corrupt++
                } else {
                    records[record.id] = record
                }
            }
        }
        return Snapshot(records, corrupt)
    }

    private fun append(record: WorkspaceTaskRecord) {
        file.parentFile?.mkdirs()
        // 上次掉电可能只写了半行、没有换行：先补一个换行，否则新的一行会和残行粘在一起一起丢掉
        val separator = if (file.isFile && file.length() > 0 && !endsWithNewline()) "\n" else ""
        file.appendText(separator + json.encodeToString(WorkspaceTaskRecord.serializer(), record) + "\n")
    }

    private fun endsWithNewline(): Boolean =
        RandomAccessFile(file, "r").use { handle ->
            handle.seek(handle.length() - 1)
            handle.read() == '\n'.code
        }

    private fun rewrite(records: List<WorkspaceTaskRecord>) {
        file.parentFile?.mkdirs()
        val staging = File(file.parentFile, file.name + PARTIAL_SUFFIX)
        staging.writeText(
            records.joinToString(separator = "\n", postfix = "\n") {
                json.encodeToString(WorkspaceTaskRecord.serializer(), it)
            }
        )
        check(staging.renameTo(file)) { "Failed to rewrite task registry" }
    }

    private companion object {
        const val DEFAULT_MAX_FINISHED = 50
        const val PARTIAL_SUFFIX = ".tmp"

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
