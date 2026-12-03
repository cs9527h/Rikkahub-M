package me.rerere.rikkahub

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.utils.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupNotificationChannelsTest {
    @Test
    fun applicationStartupRegistersAllSixOriginalChannels() {
        // Instrumentation has already started RikkaHubApp. Do not create or reset channels
        // here: inspect the registrations actually made by the app in the clean test install.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        fun channel(id: String, name: Int, importance: Int) =
            requireNotNull(manager.getNotificationChannel(id)) { "Missing startup notification channel: $id" }
                .also {
                    assertEquals("Name of $id", context.getString(name), it.name.toString())
                    assertEquals("Importance of $id", importance, it.importance)
                }

        assertTrue(channel(CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID,
            R.string.notification_channel_chat_completed, NotificationManager.IMPORTANCE_HIGH).shouldVibrate())
        assertFalse(channel(CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID,
            R.string.notification_channel_chat_live_update, NotificationManager.IMPORTANCE_LOW).shouldVibrate())
        assertFalse(channel(WEB_SERVER_NOTIFICATION_CHANNEL_ID,
            R.string.notification_channel_web_server, NotificationManager.IMPORTANCE_LOW).canShowBadge())
        channel(MEDIA_CREATION_NOTIFICATION_CHANNEL_ID,
            R.string.media_creation_title, NotificationManager.IMPORTANCE_DEFAULT)
        assertFalse(channel(MEMORY_DREAM_NOTIFICATION_CHANNEL_ID,
            R.string.memory_dream_title, NotificationManager.IMPORTANCE_LOW).canShowBadge())
        assertEquals(context.getString(R.string.update_channel_app_updates_desc),
            channel(UpdateChecker.UPDATE_NOTIFICATION_CHANNEL_ID, R.string.update_channel_app_updates,
                NotificationManager.IMPORTANCE_DEFAULT).description)
    }
}
