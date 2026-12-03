package me.rerere.rikkahub.ui.components.file

import android.content.Context
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ManagedPdfNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val fixtures = mutableListOf<File>()

    @After fun removeFixtures() {
        fixtures.forEach { it.delete() }
    }

    private fun fixture() = File.createTempFile(
        "managed-preview-test-",
        ".pdf",
        ApplicationProvider.getApplicationContext<Context>().cacheDir,
    ).also { fixtures.add(it) }

    private fun generatePdf(pageCount: Int) = fixture().also { file ->
        val pdf = PdfDocument()
        try {
            for (index in 1..pageCount) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(240, 320, index).create())
                page.canvas.drawColor(if (index % 2 == 0) Color.LTGRAY else Color.WHITE)
                pdf.finishPage(page)
            }
            file.outputStream().use { pdf.writeTo(it) }
        } finally {
            pdf.close()
        }
    }

    private fun waitForPage(number: Int) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasContentDescription("PDF 第 $number 页")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun realGeneratedPdfSupportsBothPageDirections() {
        val source = generatePdf(2)
        compose.setContent {
            MaterialTheme { ManagedFilePreviewPdf(source, Modifier.fillMaxSize()) }
        }
        waitForPage(1)
        compose.onNodeWithContentDescription("上一页").assertIsNotEnabled()
        compose.onNodeWithContentDescription("下一页").performClick()
        waitForPage(2)
        compose.onNodeWithContentDescription("下一页").assertIsNotEnabled()
        compose.onNodeWithContentDescription("上一页").performClick()
        waitForPage(1)
    }

    @Test fun failedLaterPageCanBeLeftInBothDirections() {
        val source = generatePdf(3)
        compose.setContent {
            MaterialTheme {
                ManagedFilePreviewPdf(source, Modifier.fillMaxSize()) { file, index ->
                    if (index == 1) throw IOException("synthetic page failure")
                    renderManagedPdfPage(file, index)
                }
            }
        }
        waitForPage(1)
        compose.onNodeWithContentDescription("下一页").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText("synthetic page failure", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("正在读取页面").assertDoesNotExist()
        compose.onNodeWithContentDescription("上一页").assertIsEnabled()
        compose.onNodeWithContentDescription("下一页").performClick()
        waitForPage(3)
        compose.onNodeWithContentDescription("上一页").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText("synthetic page failure", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("上一页").performClick()
        waitForPage(1)
    }

    @Test fun invalidPdfShowsFailureInsteadOfIndefiniteLoading() {
        val source = fixture().apply { writeText("synthetic not-a-pdf") }
        compose.setContent {
            MaterialTheme { ManagedFilePreviewPdf(source, Modifier.fillMaxSize()) }
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText("PDF 预览失败", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("页数不可用").assertExists()
        compose.onNodeWithText("正在读取页面").assertDoesNotExist()
        compose.onNodeWithContentDescription("上一页").assertIsNotEnabled()
        compose.onNodeWithContentDescription("下一页").assertIsNotEnabled()
    }
}
