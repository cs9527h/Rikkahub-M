package me.rerere.rikkahub.data.sync

import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * RM-046：备份在设备 A 生成、在设备 B 恢复。
 *
 * 这套用例只喂纯逻辑：设备 A 的暂存包长什么样（[staged] 里有哪些文件）、设备 B 的 filesDir 在哪，
 * 都作为入参。真机两设备与真实备份包不在 JVM 用例覆盖范围内。
 */
class CrossDeviceRestoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folders = setOf("upload", "skills", "fonts", "media_creation", "avatars")

    /** 设备 A 上的一份头像引用：包内路径 upload/avatar.png。 */
    private val deviceAAvatar = "file:///data/user/10/com.synthetic.old/files/upload/avatar.png"

    private fun settingsOf(avatar: Avatar = Avatar.Image(deviceAAvatar), background: String? = deviceAAvatar): Settings {
        val base = Settings()
        val assistant = Assistant(
            name = "Synthetic identity",
            systemPrompt = "Keep this exact text: $deviceAAvatar",
            avatar = avatar,
            background = background,
        )
        return base.copy(
            assistants = listOf(assistant),
            displaySetting = base.displaySetting.copy(userAvatar = avatar),
        )
    }

    /**
     * 设备 B 的 filesDir。托管引用的相对路径按 `/files/` 标记切分，
     * 所以测试目录也必须以 `files` 结尾，和真机上的 `<包名>/files` 一致。
     */
    private fun targetFilesDir(): File = File(temporary.newFolder("device-b"), "files").apply { mkdirs() }

    private fun relocatedUri(filesDir: File, relative: String): String =
        File(filesDir.canonicalFile, relative).toURI().toASCIIString()

    @Test
    fun `archiveAssetIsRelocatedToTheTargetFilesDirAndTextStaysUntouched`() {
        val filesDir = targetFilesDir()
        val archived = settingsOf()
        val restored = CrossDeviceRestore.settingsAfterRestore(
            settings = archived,
            filesDir = filesDir,
            folders = folders,
            staged = setOf("upload/avatar.png"),
        )

        val expected = relocatedUri(filesDir, "upload/avatar.png")
        val assistant = restored.assistants.single()
        assertEquals(expected, (assistant.avatar as Avatar.Image).url)
        assertEquals(expected, assistant.background)
        assertEquals(expected, (restored.displaySetting.userAvatar as Avatar.Image).url)
        // 只有托管引用改写：身份与正文里相同的字符串保持原样
        assertEquals("Synthetic identity", assistant.name)
        assertEquals(archived.assistants.single().id, assistant.id)
        assertTrue(assistant.systemPrompt.contains(deviceAAvatar))
    }

    @Test
    fun `assetMissingFromTheArchiveKeepsTheForeignReferenceInsteadOfGuessingAPath`() {
        val filesDir = targetFilesDir()
        val restored = CrossDeviceRestore.settingsAfterRestore(
            settings = settingsOf(),
            filesDir = filesDir,
            folders = folders,
            staged = emptySet(),
        )

        val assistant = restored.assistants.single()
        assertEquals(Avatar.Image(deviceAAvatar), assistant.avatar)
        assertEquals(deviceAAvatar, assistant.background)
        assertEquals(Avatar.Image(deviceAAvatar), restored.displaySetting.userAvatar)
    }

    @Test
    fun `sameNameFileOnTheTargetDeviceIsNeverBoundToTheArchivedReference`() {
        val filesDir = targetFilesDir()
        val live = File(filesDir, "upload/avatar.png").apply {
            parentFile!!.mkdirs()
            writeText("unrelated device-b pixels")
        }
        val restored = CrossDeviceRestore.settingsAfterRestore(
            settings = settingsOf(),
            filesDir = filesDir,
            folders = folders,
            staged = emptySet(),
        )

        val assistant = restored.assistants.single()
        assertEquals(Avatar.Image(deviceAAvatar), assistant.avatar)
        assertEquals(deviceAAvatar, assistant.background)
        assertEquals("unrelated device-b pixels", live.readText())
    }

    @Test
    fun `referenceThatAlreadyPointsAtThisDeviceSurvivesASettingsOnlyRestore`() {
        val filesDir = targetFilesDir()
        val liveAvatar = File(filesDir, "upload/avatar.png").apply {
            parentFile!!.mkdirs()
            writeText("device-b pixels")
        }
        val localUri = liveAvatar.toURI().toASCIIString()
        val restored = CrossDeviceRestore.settingsAfterRestore(
            settings = settingsOf(avatar = Avatar.Image(localUri), background = localUri),
            filesDir = filesDir,
            folders = folders,
            staged = emptySet(),
        )

        val assistant = restored.assistants.single()
        assertEquals(localUri, (assistant.avatar as Avatar.Image).url)
        assertEquals(localUri, assistant.background)
        assertEquals("device-b pixels", liveAvatar.readText())
    }

    @Test
    fun `webServerStateAndAccessPasswordNeverTravelWithTheBackup`() {
        val base = settingsOf()
        val archived = base.copy(webServerEnabled = true, webServerAccessPassword = "device-a-secret")
        val restored = CrossDeviceRestore.settingsAfterRestore(
            settings = archived,
            filesDir = targetFilesDir(),
            folders = folders,
            staged = emptySet(),
        )

        assertFalse(restored.webServerEnabled)
        assertEquals("", restored.webServerAccessPassword)
        // 其余设置原样恢复
        assertEquals(archived.themeId, restored.themeId)
        assertEquals(archived.providers, restored.providers)
        assertEquals(archived.assistantId, restored.assistantId)
        assertEquals(archived.assistants.single().systemPrompt, restored.assistants.single().systemPrompt)
    }

    @Test
    fun `launchCountRestoresTheArchivedValueAndDefaultsToZeroForOlderBackups`() {
        assertEquals(42, CrossDeviceRestore.launchCountAfterRestore(42))
        assertEquals(0, CrossDeviceRestore.launchCountAfterRestore(null))
    }

    @Test
    fun `referenceDecisionsCoverUnmanagedLocalRelocatedAndMissing`() {
        val filesDir = targetFilesDir()
        val staged = setOf("upload/avatar.png")

        for (value in listOf("https://example.com/avatar.png", "content://images/123", "file:///etc/passwd")) {
            val reference = BackupFileUris.restoreReference(value, filesDir, folders, staged)
            assertTrue(reference is BackupFileUris.RestoredReference.NotManaged)
        }
        assertEquals(
            BackupFileUris.RestoredReference.Relocated(relocatedUri(filesDir, "upload/avatar.png")),
            BackupFileUris.restoreReference(deviceAAvatar, filesDir, folders, staged),
        )
        assertEquals(
            BackupFileUris.RestoredReference.MissingFromArchive(deviceAAvatar),
            BackupFileUris.restoreReference(deviceAAvatar, filesDir, folders, emptySet()),
        )
        val localUri = relocatedUri(filesDir, "upload/avatar.png")
        assertEquals(
            BackupFileUris.RestoredReference.OnThisDevice(localUri),
            BackupFileUris.restoreReference(localUri, filesDir, folders, emptySet()),
        )
    }
}
