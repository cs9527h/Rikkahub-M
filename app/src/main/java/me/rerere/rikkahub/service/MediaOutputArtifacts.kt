package me.rerere.rikkahub.service

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * 一条记录落在磁盘上的结果文件。
 *
 * 一次生成可能产出多个文件，下载与保存又都可能在中途被取消或失败。要求「这条记录要么有一整套可用的结果，
 * 要么什么都不留」，所以写文件和丢弃必须串行：[transaction] 里写、[discard] 删除，同一把锁保证
 * 「保存刚 rename 成功、取消同时把目录清空、文件又被写回来」这种时序不会发生。
 *
 * 只处理 `out_` 前缀的文件（含 `.part` 临时文件），输入素材不会被动到。
 */
internal class MediaOutputArtifacts(val dir: File) {
    private val mutex = Mutex()

    /** 在锁内执行一次写入批次。 */
    suspend fun <T> transaction(block: suspend () -> T): T = mutex.withLock { block() }

    /** 删掉这条记录所有未提交的输出，返回删除的文件数；目录不存在时为 0。 */
    suspend fun discard(): Int = mutex.withLock { deleteMediaOutputs(dir) }

    companion object {
        /** 输出文件与临时文件共用的前缀。 */
        const val OUTPUT_PREFIX = "out_"
    }
}

/** 只删除 [MediaOutputArtifacts.OUTPUT_PREFIX] 开头的普通文件，返回实际删掉的数量。 */
internal fun deleteMediaOutputs(dir: File): Int {
    val files = dir.listFiles() ?: return 0
    var deleted = 0
    files.forEach { file ->
        if (file.isFile && file.name.startsWith(MediaOutputArtifacts.OUTPUT_PREFIX) && file.delete()) {
            deleted++
        }
    }
    return deleted
}
