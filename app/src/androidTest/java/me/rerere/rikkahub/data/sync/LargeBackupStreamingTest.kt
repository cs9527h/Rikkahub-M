package me.rerere.rikkahub.data.sync

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.util.Log
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Random

/** Opt in via -Pandroid.testInstrumentationRunnerArguments.rm042_mib=200 (or 1024). */
@RunWith(AndroidJUnit4::class)
class LargeBackupStreamingTest {
    @Test
    fun generatedAttachmentRoundTrip() {
        // 退出条件必须在 runBlocking 之外判定：在协程体内抛 AssumptionViolatedException
        // 会被包裹成普通失败，整条全量 connected 门禁因此长期红着，看不出真实回归。
        val sizeArg = InstrumentationRegistry.getArguments().getString("rm042_mib")
        assumeTrue("Opt in with rm042_mib=200 or rm042_mib=1024", sizeArg != null)
        runBlocking { runOptInRoundTrip(sizeArg!!) }
    }

    private fun runOptInRoundTrip(sizeArg: String): Unit = runBlocking {
        val mib = sizeArg.toInt()
        require(mib == 200 || mib == 1024) { "rm042_mib must be 200 or 1024" }
        val size = mib * MIB
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        check(app.cacheDir.usableSpace >= 4 * size + 64 * MIB) {
            "Insufficient free space for generated input, ZIP, staging, and output"
        }
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "rm042-").toFile()
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.IO)
        try {
            val context = object : ContextWrapper(app) {
                override fun getApplicationContext(): Context = this
                override fun getFilesDir() = File(root, "files").apply { mkdirs() }
                override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
                override fun getNoBackupFilesDir() = File(root, "no-backup").apply { mkdirs() }
                override fun getDatabasePath(name: String): File = if (File(name).isAbsolute) {
                    File(name)
                } else {
                    File(root, "databases/" + name).also { it.parentFile!!.mkdirs() }
                }
            }
            val db = AppDatabaseFactory.create(context)
            try {
                val prefs = PreferenceDataStoreFactory.create(scope = scope) {
                    File(root, "fixture.preferences_pb")
                }
                val store = SettingsStore(prefs, scope)
                withTimeout(10_000) { store.awaitLoaded() }
                val manager = BackupManager(context, db, store, JsonInstant)
                val file = File(context.filesDir, "upload/rm042-fixture.bin")
                check(file.parentFile!!.let { it.isDirectory || it.mkdirs() })
                val expectedHash = generateFixture(file, size)
                val beforeExport = SystemClock.elapsedRealtime()
                val archive = manager.createBackup(includeDatabase = false, includeFiles = true)
                val exportMs = SystemClock.elapsedRealtime() - beforeExport
                val archiveSize = archive.length()
                assertTrue("Generated input must not compress to a small ZIP", archiveSize >= size)
                assertTrue(file.delete())

                val beforeStage = SystemClock.elapsedRealtime()
                BoundedTestInput(archive.inputStream()).use { input ->
                    manager.stageRestoreFromStream(input, includeDatabase = false, includeFiles = true)
                    assertEquals(archiveSize, input.bytesRead)
                }
                val stageMs = SystemClock.elapsedRealtime() - beforeStage
                assertFalse("Staging must not write the live attachment", file.exists())
                assertTrue(archive.delete())
                // Applying settings would reach the real SettingsStore. Only apply the attachment fixture.
                assertTrue(File(context.noBackupFilesDir, "backup-restore/pending/settings.json").delete())
                val beforeApply = SystemClock.elapsedRealtime()
                assertTrue(BackupManager.applyPendingRestore(context, JsonInstant))
                val applyMs = SystemClock.elapsedRealtime() - beforeApply
                assertEquals(size, file.length())
                assertEquals(expectedHash, digest(file))
                Log.i("RM042Streaming", "mib=$mib zip_bytes=$archiveSize export_ms=$exportMs stage_ms=$stageMs apply_ms=$applyMs")
            } finally {
                db.close()
            }
        } finally {
            job.cancelAndJoin()
            if (!root.deleteRecursively()) Log.w("RM042Streaming", "Could not clean up test fixture")
        }
    }

    private fun generateFixture(file: File, size: Long): String {
        val random = Random(42)
        val hash = MessageDigest.getInstance("SHA-256")
        val block = ByteArray(BLOCK)
        file.outputStream().use { output ->
            var remaining = size
            while (remaining > 0) {
                random.nextBytes(block)
                val count = minOf(remaining, block.size.toLong()).toInt()
                hash.update(block, 0, count)
                output.write(block, 0, count)
                remaining -= count
            }
        }
        return BackupManifest.hex(hash.digest())
    }

    private fun digest(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val block = ByteArray(BLOCK)
        file.inputStream().use { input ->
            while (true) {
                val count = input.read(block)
                if (count < 0) break
                hash.update(block, 0, count)
            }
        }
        return BackupManifest.hex(hash.digest())
    }

    private class BoundedTestInput(input: InputStream) : FilterInputStream(input) {
        var bytesRead = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) bytesRead++ }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            check(length <= BLOCK) { "Restore input requested $length bytes in a single read" }
            return super.read(buffer, offset, length).also { if (it > 0) bytesRead += it }
        }
    }

    private companion object {
        const val BLOCK = 64 * 1024
        const val MIB = 1024L * 1024L
    }
}
