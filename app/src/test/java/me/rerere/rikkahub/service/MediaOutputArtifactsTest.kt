package me.rerere.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rerere.rikkahub.data.model.MediaFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * RM-059：一条记录的本地结果文件要么整套可用、要么什么都不留。
 *
 * 这里用真实的临时目录、真实的 `writeMediaResultFile`（先写 `.part` 再 rename）和真实协程，
 * 覆盖取消中途、保存抛 IO、取消与保存并发、失败后重试四类时序；Android Context 相关的提示文案
 * 不在本用例范围内（见 docs/audit 的未覆盖边界）。
 */
class MediaOutputArtifactsTest {
    @get:Rule val files = TemporaryFolder()

    private fun partial(dir: File, name: String) = File(dir, name + ".part")

    private suspend fun write(target: File, bytes: ByteArray) = writeMediaResultFile(
        target = target,
        partial = partial(target.parentFile, target.name),
        emptyMessage = { EMPTY },
        saveFailedMessage = { SAVE_FAILED },
        write = { it.writeBytes(bytes) },
    )

    @Test
    fun cancellingMidwayLeavesNoPartialAndNoOutput() = runBlocking {
        val dir = files.newFolder()
        val artifacts = MediaOutputArtifacts(dir)
        val firstWritten = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            artifacts.transaction {
                writeMediaResultFile(
                    target = File(dir, "out_0.png"),
                    partial = partial(dir, "out_0.png"),
                    emptyMessage = { EMPTY },
                    saveFailedMessage = { SAVE_FAILED },
                ) { part ->
                    part.writeBytes(byteArrayOf(1, 2, 3))
                    firstWritten.complete(Unit)
                    // 模拟下载还在往 .part 里写，用户在这一刻点了取消
                    release.await()
                }
                write(File(dir, "out_1.png"), byteArrayOf(4))
            }
        }
        firstWritten.await()
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertEquals(0, artifacts.discard())
        assertTrue("取消后目录里不能有任何文件: ${dir.list()?.toList()}", dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun saveIoFailureKeepsTheFailureAndRollsBackEarlierOutputs() = runBlocking {
        val dir = files.newFolder()
        // 之前一次成功的下载：这一批失败后它不能留在磁盘上冒充「这次的结果」
        write(File(dir, "out_0.png"), byteArrayOf(9, 9))
        val artifacts = MediaOutputArtifacts(dir)
        val diskFull = IOException("write failed", IOException("ENOSPC (No space left on device)"))

        val failure = runCatching {
            artifacts.transaction {
                write(File(dir, "out_1.png"), byteArrayOf(7))
                throw diskFull
            }
        }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertEquals(
            MediaFailureKind.STORAGE_FULL,
            MediaFailurePolicy.classifySaveFailure(failure, failure!!.message.orEmpty(), EMPTY),
        )
        assertEquals(2, artifacts.discard())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun discardWaitsForTheInFlightSaveAndThenLeavesNothing() = runBlocking {
        val dir = files.newFolder()
        val artifacts = MediaOutputArtifacts(dir)
        val writing = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val save = launch(Dispatchers.Default) {
            artifacts.transaction {
                writeMediaResultFile(
                    target = File(dir, "out_0.mp4"),
                    partial = partial(dir, "out_0.mp4"),
                    emptyMessage = { EMPTY },
                    saveFailedMessage = { SAVE_FAILED },
                ) { part ->
                    part.writeBytes(byteArrayOf(1, 2, 3, 4))
                    writing.complete(Unit)
                    release.await()
                }
            }
        }
        writing.await()
        // 取消方与保存方并发：discard 必须等这一次写入结束，再删掉它刚落下的文件
        val discard = async(Dispatchers.Default) { artifacts.discard() }
        delay(200)
        assertFalse("保存还没结束，discard 不能提前返回", discard.isCompleted)
        release.complete(Unit)
        save.join()

        assertEquals(1, discard.await())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun failedAttemptRollsBackAndARetryCanSucceedWithoutTouchingInputs() = runBlocking {
        val dir = files.newFolder()
        // 输入素材不能被回滚逻辑删掉
        val input = File(dir, "in_0.png").apply { writeBytes(byteArrayOf(5, 5, 5)) }
        val artifacts = MediaOutputArtifacts(dir)
        val output = File(dir, "out_0.png")

        val first = runCatching {
            artifacts.transaction {
                writeMediaResultFile(
                    target = output,
                    partial = partial(dir, "out_0.png"),
                    emptyMessage = { EMPTY },
                    saveFailedMessage = { SAVE_FAILED },
                ) { part ->
                    part.writeBytes(byteArrayOf(1))
                    throw IOException("I/O error")
                }
            }
        }.exceptionOrNull()
        assertNotNull(first)
        assertEquals(0, artifacts.discard())
        assertFalse(output.exists())
        assertFalse(partial(dir, "out_0.png").exists())

        // 重试：同一目录整批重写，成功后只有完整文件，没有 .part
        val bytes = byteArrayOf(8, 8, 8, 8)
        artifacts.transaction {
            deleteMediaOutputs(dir)
            write(output, bytes)
        }
        assertTrue(output.isFile)
        assertEquals(bytes.toList(), output.readBytes().toList())
        assertFalse(partial(dir, "out_0.png").exists())
        assertTrue("输入素材必须保留", input.isFile)
    }

    private companion object {
        private const val EMPTY = "The API returned no results"
        private const val SAVE_FAILED = "Failed to save the result"
    }
}
