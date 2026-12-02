package me.rerere.rikkahub.data.ai.transformers

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import me.rerere.ai.provider.Model
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.time.LocalDate

/**
 * 占位符渲染的稳定性：历史消息的 `{{cur_date}}` 必须取消息自己的发送时间，
 * 不能取当前时钟，否则跨天之后同一个历史前缀会被改写，提示词缓存随之失效。
 */
@RunWith(AndroidJUnit4::class)
class PlaceholderTransformerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val settingsStore: SettingsStore = GlobalContext.get().get()

    private fun ctx(date: LocalDate) = PlaceholderCtx(
        context = context,
        settingsStore = settingsStore,
        model = Model(modelId = "placeholder-fixture-model"),
        assistant = Assistant(name = "placeholder-fixture-assistant"),
        date = date,
    )

    private fun dateOf(createdAt: LocalDateTime, zone: String = "Asia/Shanghai") =
        placeholderDate(createdAt, TimeZone.of(zone))

    @Test
    fun onlyPlaceholdersPresentInTextAreResolved() {
        val resolved = mutableListOf<String>()
        val placeholders = mapOf(
            "cur_date" to PlaceholderInfo(displayName = {}, resolver = {
                resolved += "cur_date"
                "2026-01-05"
            }),
            "battery_level" to PlaceholderInfo(displayName = {}, resolver = {
                resolved += "battery_level"
                "77"
            }),
        )

        val text = applyPlaceholders("今天是 {{cur_date}}", ctx(LocalDate.of(2020, 1, 1)), placeholders)

        assertEquals("今天是 2026-01-05", text)
        assertEquals(listOf("cur_date"), resolved)
    }

    @Test
    fun singleBracedPlaceholderIsAlsoReplaced() {
        val placeholders = mapOf(
            "char" to PlaceholderInfo(displayName = {}, resolver = { "小助手" }),
            "battery_level" to PlaceholderInfo(displayName = {}, resolver = { "77" }),
        )

        assertEquals("你好，小助手", applyPlaceholders("你好，{char}", ctx(LocalDate.of(2020, 1, 1)), placeholders))
    }

    @Test
    fun dateFollowsMessageLocalDateAcrossMidnight() {
        // 消息本地时间是 7 月 5 日 00:10（东八区），换算成 UTC 仍是 7 月 4 日：
        // 渲染必须取消息自己的本地日期，不能绕设备时区换算
        assertEquals(LocalDate.of(2019, 7, 5), dateOf(LocalDateTime(2019, 7, 5, 0, 10), "Asia/Shanghai"))
        assertEquals(LocalDate.of(2019, 7, 4), dateOf(LocalDateTime(2019, 7, 4, 23, 50), "Asia/Shanghai"))
    }

    @Test
    fun historyMessageKeepsItsOwnDateAcrossRuns() {
        val messageDate = dateOf(LocalDateTime(2019, 3, 8, 9, 0))
        val first = applyPlaceholders("今天 {{cur_date}}", ctx(messageDate), DefaultPlaceholderProvider.placeholders)
        val second = applyPlaceholders("今天 {{cur_date}}", ctx(messageDate), DefaultPlaceholderProvider.placeholders)

        assertEquals(first, second)
        assertTrue(first.contains("2019"))
        assertFalse(first.contains("2026"))
    }
}
