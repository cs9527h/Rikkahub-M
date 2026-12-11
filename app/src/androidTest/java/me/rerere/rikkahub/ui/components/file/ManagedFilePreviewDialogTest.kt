package me.rerere.rikkahub.ui.components.file

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ManagedFilePreviewDialogTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fixtures = mutableListOf<File>()
    private var exportRequests = 0

    @After fun cleanFixtures() {
        fixtures.forEach { it.delete() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28) // Compose can capture dialog pixels starting at API 28.
    fun generatedPngRendersDecodedPixelsInManagedPreview() {
        val source = fixture(".png")
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.MAGENTA)
            source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        val original = source.readBytes()
        val displayName = "synthetic-managed-image.png"
        showPreview(source, displayName, "image/png")

        val pager = hasContentDescription(displayName)
        val loading = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        compose.waitUntil(timeoutMillis = 30_000) {
            compose.onAllNodes(pager, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(loading, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("图片解码失败", substring = true).assertDoesNotExist()
        val pixels = compose.onNodeWithContentDescription(displayName, useUnmergedTree = true)
            .captureToImage().toPixelMap()
        val center = pixels[pixels.width / 2, pixels.height / 2]
        assertTrue("Expected decoded magenta image at the pager center, got $center", center.red > 0.8f)
        assertTrue("Expected decoded magenta image at the pager center, got $center", center.blue > 0.8f)
        assertTrue("Expected decoded magenta image at the pager center, got $center", center.green < 0.2f)
        assertArrayEquals(original, source.readBytes())
    }

    @Test fun generatedDocxShowsExtractedTextAndKeepsOriginalExportable() {
        val source = fixture(".docx")
        val paragraph = "Synthetic managed DOCX paragraph"
        ZipOutputStream(source.outputStream()).use { archive ->
            val entries = mapOf(
                "[Content_Types].xml" to """
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                      <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                      <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>
                """.trimIndent(),
                "_rels/.rels" to """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                    </Relationships>
                """.trimIndent(),
                "word/document.xml" to """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body><w:p><w:r><w:t>$paragraph</w:t></w:r></w:p></w:body>
                    </w:document>
                """.trimIndent(),
            )
            entries.forEach { (name, body) ->
                archive.putNextEntry(ZipEntry(name))
                archive.write(body.toByteArray())
                archive.closeEntry()
            }
        }
        val original = source.readBytes()
        showPreview(source, "synthetic-managed-document.docx", DOCX_MIME)

        waitForText(paragraph)
        compose.onNodeWithContentDescription("导出文件").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, exportRequests) }
        assertArrayEquals(original, source.readBytes())
    }

    @Test fun markdownHeadingAndLocalImageAltRenderNativelyWithoutLoadingAsset() {
        val source = fixture(".md")
        source.writeText(
            """
            # Synthetic native heading

            This short paragraph is **formatted locally**.

            ![synthetic absent attachment](./nonexistent-rm049-asset.png)
            """.trimIndent(),
        )
        val original = source.readBytes()
        showPreview(source, "synthetic-managed-markdown.md", "text/markdown")

        waitForText("Synthetic native heading")
        waitForText("[图片] synthetic absent attachment")
        compose.onNodeWithText("# Synthetic native heading", substring = true).assertDoesNotExist()
        compose.onNodeWithText("./nonexistent-rm049-asset.png", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("导出文件").assertIsEnabled()
        assertArrayEquals(original, source.readBytes())
    }

    private fun fixture(suffix: String): File =
        File.createTempFile("rm049-preview-fixture-", suffix, context.cacheDir).also { fixtures.add(it) }

    private fun showPreview(source: File, name: String, mime: String) {
        val entity = ManagedFileEntity(
            id = 1,
            folder = "upload",
            relativePath = "upload/${source.name}",
            displayName = name,
            mimeType = mime,
            sizeBytes = source.length(),
            createdAt = 1,
            updatedAt = 1,
        )
        compose.setContent {
            MaterialTheme {
                ManagedFilePreviewDialog(entity, source, onDismiss = {}, onExport = { exportRequests++ })
            }
        }
    }

    private fun waitForText(text: String) {
        try {
            compose.waitUntil(timeoutMillis = 30_000) {
                compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "等待文本超时: $text\n可见语义树:\n" +
                    compose.onRoot(useUnmergedTree = true).printToString(maxDepth = 20),
                timeout,
            )
        }
    }

    private companion object {
        const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    }
}
