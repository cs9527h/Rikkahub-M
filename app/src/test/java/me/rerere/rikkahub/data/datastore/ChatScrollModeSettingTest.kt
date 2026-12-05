package me.rerere.rikkahub.data.datastore

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 发送后滚动方式是上游 3.3.4 新增的用户设置。
 *
 * RM 的默认必须保持升级前的观感（置顶自己的消息），所以两条约束钉死：
 * 1. 新安装默认 [ChatScrollMode.Pin]；
 * 2. 旧配置文件里没有这个字段时，反序列化仍然得到 Pin，不能因为升级把老用户切到另一种滚动。
 */
class ChatScrollModeSettingTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `fresh settings pin the sent message`() {
        assertEquals(ChatScrollMode.Pin, DisplaySetting().chatScrollMode)
    }

    @Test
    fun `legacy json without the field keeps the old behaviour`() {
        val decoded = json.decodeFromString(DisplaySetting.serializer(), """{"showUserAvatar":false}""")
        assertEquals(ChatScrollMode.Pin, decoded.chatScrollMode)
    }

    @Test
    fun `explicit choice round trips`() {
        val follow = DisplaySetting(chatScrollMode = ChatScrollMode.Follow)
        val text = json.encodeToString(DisplaySetting.serializer(), follow)
        assertEquals(ChatScrollMode.Follow, json.decodeFromString(DisplaySetting.serializer(), text).chatScrollMode)
    }
}
