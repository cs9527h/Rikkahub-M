package me.rerere.rikkahub.data.sync

import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * 包损坏/半截写入的最外层边界：连 zip 中央目录都打不开的文件必须在解压任何条目之前被拒绝，
 * 不能当成空备份静默恢复。条目级 CRC/哈希校验由 [BackupManifestTest] 覆盖。
 */
class BackupArchiveCorruptionTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun validArchiveBytes(): ByteArray {
        val file = temporary.newFile("valid.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("settings.json"))
            zip.write("{\"assistants\":[]}".toByteArray())
            zip.closeEntry()
        }
        return file.readBytes()
    }

    @Test fun `empty file cannot be opened as a backup archive`() {
        val empty = temporary.newFile("empty.zip")
        assertThrows(java.util.zip.ZipException::class.java) { ZipFile(empty) }
    }

    @Test fun `random garbage cannot be opened as a backup archive`() {
        val garbage = temporary.newFile("garbage.zip")
        garbage.writeBytes(ByteArray(256) { (it * 31 + 7).toByte() })
        assertThrows(java.util.zip.ZipException::class.java) { ZipFile(garbage) }
    }

    @Test fun `truncated central directory cannot be opened as a backup archive`() {
        val valid = validArchiveBytes()
        val truncated = temporary.newFile("truncated.zip")
        truncated.writeBytes(valid.copyOfRange(0, valid.size / 2))
        assertThrows(java.util.zip.ZipException::class.java) { ZipFile(truncated) }
    }
}
