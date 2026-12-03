package me.rerere.rikkahub.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.net.URI

class BackupFileUrisTest {
    private val folders = setOf("upload", "skills", "fonts", "media_creation")

    @Test fun managedFileCanBeMappedAcrossPackagesAndAndroidUsers() {
        val old = "file:///data/user/10/com.example.old/files/upload/avatar.png"
        val target = File("/data/user/0/com.rikkahub.mate/files")
        assertEquals("upload/avatar.png", BackupFileUris.relativePath(old, folders))
        assertEquals(
            "/data/user/0/com.rikkahub.mate/files/upload/avatar.png",
            URI(BackupFileUris.restoreUri(old, target, folders, setOf("upload/avatar.png"))).path
        )
    }

    @Test fun unicodeSpacesAndUrlEscapingRoundTripWithoutChangingTheFileName() {
        val original = File("/synthetic/old/files/upload/头像 #1.png").toURI().toASCIIString()
        val restored = BackupFileUris.restoreUri(original, File("/synthetic/new/files"), folders, setOf("upload/头像 #1.png"))
        assertEquals("/synthetic/new/files/upload/头像 #1.png", URI(restored).path)
    }

    @Test fun remoteImagesAndContentUrisAreNeverRewritten() {
        for (value in listOf("https://example.com/avatar.png", "content://images/123", "data:image/png;base64,AAAA")) {
            assertEquals(value, BackupFileUris.restoreUri(value, File("/new/files"), folders, emptySet()))
        }
    }

    @Test fun traversalBackslashesAndUnmanagedFoldersAreNotAccepted() {
        for (value in listOf(
            "file:///old/files/upload/../secrets",
            "file:///old/files/upload/%2e%2e/secrets",
            "file:///old/files/upload/%5cescape",
            "file:///old/files/no_backup/passphrase.bin",
            "file:///etc/passwd",
        )) {
            assertNull(BackupFileUris.relativePath(value, folders))
        }
    }

    @Test fun fileUriAuthoritiesQueriesAndFragmentsAreNotAccepted() {
        for (value in listOf(
            "file://remote/old/files/upload/a",
            "file:///old/files/upload/a?x=1",
            "file:///old/files/upload/a#fragment"
        )) {
            assertNull(BackupFileUris.relativePath(value, folders))
        }
    }

    @Test fun nestedSkillAndMediaPathsArePreserved() {
        assertEquals(
            "skills/demo/SKILL.md",
            BackupFileUris.relativePath("file:///old/files/skills/demo/SKILL.md", folders)
        )
        assertEquals(
            "media_creation/session/output.png",
            BackupFileUris.relativePath("file:///old/files/media_creation/session/output.png", folders)
        )
    }

    @Test fun settingsRestoreRequiresTheExactManagedAssetPath() {
        val original = "file:///data/user/10/com.example.old/files/upload/avatar.png"
        val required = setOf(requireNotNull(BackupFileUris.relativePath(original, folders)))
        BackupFileUris.requireStagedCoreAssets(required, setOf("settings.json", "upload/avatar.png"))
        assertThrows(IllegalArgumentException::class.java) {
            BackupFileUris.requireStagedCoreAssets(required, setOf("settings.json", "avatars/avatar.png"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupFileUris.requireStagedCoreAssets(required, setOf("settings.json"))
        }
    }

    @Test fun onlyTheExactStagedPathCanRelocateAForeignReference() {
        val foreign = "file:///old/files/upload/collision.png"
        val root = File("/new/files")
        assertEquals(foreign, BackupFileUris.restoreUri(foreign, root, folders, emptySet()))
        assertEquals(foreign, BackupFileUris.restoreUri(foreign, root, folders, setOf("fonts/collision.png")))
        assertEquals(
            File(root, "upload/collision.png").canonicalPath,
            URI(BackupFileUris.restoreUri(foreign, root, folders, setOf("upload/collision.png"))).path,
        )
    }

    @Test fun plainTextAndPromptsAreNotTreatedAsFileReferences() {
        val prompt = "Keep this exact synthetic text: file:///old/files/upload/avatar.png"
        assertEquals(prompt, BackupFileUris.restoreUri(prompt, File("/new/files"), folders, setOf("upload/avatar.png")))
    }
}
