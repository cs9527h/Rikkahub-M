package me.rerere.rikkahub.ui.pages.backup

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import me.rerere.rikkahub.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * 「备份中」对话框正文的排版回归（2.3.1 备份文案精简）。
 *
 * 实机反馈：正文「大备份（几百 MB）需要几十秒到几分钟，请不要退出本页面。」把对话框撑成三层，
 * 窄屏 + 大字号下还会继续涨行数。收紧文案后，这里按真机最差的组合把行数与宽度钉死：
 * 320dp 屏幕（对话框内容宽约 224dp）+ 200% 系统字号，9 个语言都必须两行以内、不越界、
 * 不与百分比进度文字重叠。
 *
 * 对话框宽度用 [Modifier.width] 固定，而不是依赖模拟器分辨率：平台默认宽度会随屏幕变化，
 * 断言就成了「跑在什么机器上就验什么」。
 */
class BackupBusyDialogLayoutTest {
    @get:Rule val compose = createComposeRule()

    /** 320dp 屏幕上 Material 对话框的实际宽度：整宽减去平台默认的左右各 24dp 边距。 */
    private val narrowDialogWidth = 272.dp

    private val base: Context = ApplicationProvider.getApplicationContext()

    private val noteState = mutableStateOf("")

    private val locales = listOf(
        "values" to "en",
        "values-ar" to "ar",
        "values-de" to "de",
        "values-ja" to "ja",
        "values-ko-rKR" to "ko",
        "values-ru" to "ru",
        "values-th" to "th",
        "values-zh" to "zh",
        "values-zh-rTW" to "zh-TW",
    )

    /** 按 locale 取真实资源文案，测试用的不是自造的占位句。 */
    private fun noteFor(languageTag: String): String {
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(languageTag))
        return base.createConfigurationContext(configuration)
            .getString(R.string.backup_page_busy_note)
    }

    private fun startDialog(fontScale: Float, fraction: Float?) {
        noteState.value = noteFor("en")
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                MaterialExpressiveTheme {
                    BackupBusyDialogContent(
                        label = "Backing up…",
                        fraction = fraction,
                        note = noteState.value,
                        modifier = Modifier.width(narrowDialogWidth),
                    )
                }
            }
        }
    }

    private fun lineCount(tag: String): Int {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read ->
                assertTrue("读不到文字布局：$tag", read(results))
            }
        return results.single().lineCount
    }

    @Test
    fun noteStaysWithinTwoLinesAt200PercentOnNarrowScreen() {
        startDialog(fontScale = 2f, fraction = 0.58f)

        locales.forEach { (locale, tag) ->
            compose.runOnIdle { noteState.value = noteFor(tag) }
            compose.waitForIdle()

            val text = noteState.value
            val bounds = compose.onNodeWithTag(BACKUP_BUSY_NOTE_TAG, useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            val percent = compose.onNodeWithTag("backup_busy_percent", useUnmergedTree = true)
                .getUnclippedBoundsInRoot()

            val lines = lineCount(BACKUP_BUSY_NOTE_TAG)
            assertTrue("$locale 200% 字号下正文 $lines 行，超过两行：$text", lines <= 2)
            assertTrue(
                "$locale 正文越出对话框：${bounds.left}..${bounds.right}（宽 $narrowDialogWidth）",
                bounds.left >= (-1).dp && bounds.right <= narrowDialogWidth + 1.dp,
            )
            assertTrue(
                "$locale 正文与百分比文字重叠：note.top=${bounds.top} percent.bottom=${percent.bottom}",
                bounds.top >= percent.bottom,
            )
            assertTrue(
                "$locale 正文高度为 0：$text",
                (bounds.bottom - bounds.top) > 0.dp,
            )
        }
    }

    @Test
    fun englishNoteIsSingleLineAtDefaultFontScale() {
        startDialog(fontScale = 1f, fraction = null)
        assertEquals(
            "英文默认字号下正文应只占一行",
            1,
            lineCount(BACKUP_BUSY_NOTE_TAG),
        )
    }

    @Test
    fun everyLocaleFitsTheDialogAtDefaultFontScale() {
        startDialog(fontScale = 1f, fraction = null)

        locales.forEach { (locale, tag) ->
            compose.runOnIdle { noteState.value = noteFor(tag) }
            compose.waitForIdle()

            val bounds = compose.onNodeWithTag(BACKUP_BUSY_NOTE_TAG, useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            val lines = lineCount(BACKUP_BUSY_NOTE_TAG)
            assertTrue("$locale 默认字号下正文 $lines 行，超过两行", lines <= 2)
            assertTrue(
                "$locale 正文宽度越界：${bounds.left}..${bounds.right}",
                bounds.left >= (-1).dp && bounds.right <= narrowDialogWidth + 1.dp,
            )
        }
    }
}
