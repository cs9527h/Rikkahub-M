package me.rerere.rikkahub.data.sync

import java.io.File

/**
 * 远程（WebDAV / S3）恢复下载用的临时工作目录。
 *
 * 与 [BackupManager] 本地/流恢复路径保持同一条约定：备份包里可能带着聊天库，本机导出的包还可能
 * 带 API Key / OAuth，因此不能落在 `cacheDir`——低空间时系统会直接回收正在写的包，进程被杀后
 * 明文残留也会被云备份带走。统一放到 no-backup 命名空间下的专用子目录，残留按时间在下次进入时清掉。
 */
internal object BackupRestoreTemp {
    const val DIRECTORY = "backup-restore-tmp"

    /**
     * 进程中途被杀留下的临时包：超过这个时间就不再需要。
     * 与 [BackupManager] 的本地临时包留档时长一致（6 小时），避免另一份导出/恢复把正在传的包删掉。
     */
    private const val STALE_TEMP_MILLIS = 6L * 60 * 60 * 1000

    /** 恢复下载临时目录；调用方只在这个目录内创建临时文件。 */
    fun workspace(noBackupDir: File): File =
        File(noBackupDir, DIRECTORY).apply { mkdirs() }

    /** 清理超过留档时长的残留临时包；目录不存在或清理失败都不阻断恢复。 */
    fun sweepStale(noBackupDir: File, now: Long = System.currentTimeMillis()) {
        val cutoff = now - STALE_TEMP_MILLIS
        runCatching {
            workspace(noBackupDir).listFiles()
                ?.filter { it.lastModified() < cutoff }
                ?.forEach { it.deleteRecursively() }
        }
    }
}
