package me.rerere.rikkahub.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BackupRestoreTempTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test fun workspaceIsADedicatedSubdirOfTheNoBackupRoot() {
        val noBackup = tempFolder.newFolder("no-backup")
        val workspace = BackupRestoreTemp.workspace(noBackup)

        assertTrue(workspace.isDirectory)
        assertEquals(File(noBackup, BackupRestoreTemp.DIRECTORY).canonicalPath, workspace.canonicalPath)
        // 临时包必须落在 no-backup 命名空间内，而不是 cacheDir 或文件根目录本身。
        assertTrue(workspace.canonicalPath.startsWith(noBackup.canonicalPath + File.separator))
    }

    @Test fun staleLeftoversAreSweptButFreshOnesAreKept() {
        val noBackup = tempFolder.newFolder("no-backup")
        val workspace = BackupRestoreTemp.workspace(noBackup)
        val now = 1_000_000_000_000L

        val stale = File(workspace, "restore-stale.zip").apply { createNewFile() }
        val fresh = File(workspace, "restore-fresh.zip").apply { createNewFile() }
        stale.setLastModified(now - 7L * 60 * 60 * 1000)
        fresh.setLastModified(now - 60 * 1000)

        BackupRestoreTemp.sweepStale(noBackup, now = now)

        assertFalse(stale.exists())
        assertTrue(fresh.exists())
    }

    @Test fun sweepToleratesAMissingRootWithoutThrowing() {
        val missing = File(tempFolder.root, "does-not-exist")
        // 目录不存在时清理应当静默跳过，不能因为残留清理失败而阻断恢复。
        BackupRestoreTemp.sweepStale(missing, now = System.currentTimeMillis())
    }
}
