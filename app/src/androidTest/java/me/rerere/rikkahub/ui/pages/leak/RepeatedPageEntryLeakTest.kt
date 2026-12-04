package me.rerere.rikkahub.ui.pages.leak

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import me.rerere.asr.ASRState
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.CustomAsrState
import me.rerere.rikkahub.ui.hooks.rememberCustomTtsState
import me.rerere.rikkahub.ui.pages.chat.ChatPage
import me.rerere.rikkahub.ui.pages.chat.ChatVM
import me.rerere.rikkahub.ui.pages.memory.MemoryCenterPage
import me.rerere.rikkahub.ui.pages.memory.MemoryCenterVM
import me.rerere.rikkahub.ui.pages.setting.SettingPage
import me.rerere.rikkahub.ui.pages.setting.SettingVM
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference
import kotlin.uuid.Uuid

/**
 * RM-064：Activity / Compose 级「反复进出页面」泄漏检测。
 *
 * 用真实页面（聊天页、设置页、记忆页）与真实 Koin 依赖，在一个真实 `ComponentActivity` 上
 * 重复「进入 → 退出」：每一轮给页面一个自己的 `ViewModelStore`（与导航栈一项一个 store 的行为一致），
 * 退出后清空 store，然后在测试结束时对 Activity 与三个 ViewModel 只保留 `WeakReference`，
 * 强制 GC 轮询直到回收。
 *
 * 断言的是「没有别的东西继续持有它」：静态单例、应用级作用域、未反注册的监听器、
 * 记在 Composition 之外的回调，任何一条都会让对象活过 store.clear()，用例因此变红。
 *
 * 边界：模拟器（API 35）上的 ART 行为，不代表真机内存档位或低内存回收策略；只覆盖这三个页面
 * 与它们的 ViewModel，不覆盖其它页面、图片缓存与原生 View 泄漏。
 */
@RunWith(AndroidJUnit4::class)
class RepeatedPageEntryLeakTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private sealed interface Page {
        data class Chat(val id: Uuid) : Page
        data object Settings : Page
        data object Memory : Page
    }

    /** 一个导航项自己的 ViewModelStore，页面退出时清空。 */
    private class Entry : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    private val idleAsr = object : CustomAsrState {
        override val state = MutableStateFlow(ASRState())
        override fun start(onTranscriptChange: (String) -> Unit) = error("No microphone in this fixture")
        override fun stop() = Unit
        override fun cleanup() = Unit
    }

    @Test
    fun repeatedEntryOfChatSettingsAndMemoryReleasesActivityAndViewModels() {
        val page = mutableStateOf<Page?>(null)
        val entry = mutableStateOf(Entry())
        val navigator = Navigator(mutableListOf())
        val settings = Settings.dummy()
        val conversationId = Uuid.random()

        val activityRef = AtomicReference<WeakReference<ComponentActivity>>()
        val references = mutableListOf<Pair<String, WeakReference<out ViewModel>>>()
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            scenario.onActivity { activity ->
                activityRef.set(WeakReference(activity))
                activity.setContent {
                    val toaster = rememberToasterState()
                    // 聊天页的音量键/朗读入口会读这两个全局状态；真实应用里由 RouteActivity 提供
                    val ttsState = rememberCustomTtsState()
                    MaterialExpressiveTheme {
                        CompositionLocalProvider(
                            LocalViewModelStoreOwner provides entry.value,
                            LocalNavController provides navigator,
                            LocalSettings provides settings,
                            LocalToaster provides toaster,
                            LocalASRState provides idleAsr,
                            LocalTTSState provides ttsState,
                        ) {
                            when (val current = page.value) {
                                is Page.Chat -> key(current.id) {
                                    ChatPage(id = current.id, text = null, files = emptyList())
                                }

                                Page.Settings -> key("settings") { SettingPage() }
                                Page.Memory -> key("memory") { MemoryCenterPage() }
                                null -> Unit
                            }
                        }
                    }
                }
            }
            settle()

            val targets: List<Pair<Page, Class<out ViewModel>>> = listOf(
                Page.Settings to SettingVM::class.java,
                Page.Memory to MemoryCenterVM::class.java,
                Page.Chat(conversationId) to ChatVM::class.java,
            )

            repeat(ROUNDS) { round ->
                for ((target, vmClass) in targets) {
                    val cycleEntry = Entry()
                    // 进入：换页面 + 换这一项自己的 store，和导航新建一项时一样
                    scenario.onActivity {
                        page.value = null
                        entry.value = cycleEntry
                        page.value = target
                    }
                    val vm = awaitViewModel(scenario, cycleEntry, vmClass)
                    references += "${targetName(target)}#${round + 1}" to WeakReference(vm)

                    // 退出：先销毁 Compose 内容，再像导航栈弹出那样清掉这一项的 store
                    scenario.onActivity { page.value = null }
                    settle()
                    scenario.onActivity { cycleEntry.viewModelStore.clear() }
                    settle()
                }
            }

            scenario.onActivity {
                page.value = null
                entry.value = Entry()
            }
            settle()
        } finally {
            scenario.close()
        }

        val activity = requireNotNull(activityRef.get()) { "Activity 引用没有建立" }
        awaitCollected(activity, references)
        assertCollected(activity, references)
    }

    private fun targetName(page: Page): String = when (page) {
        is Page.Chat -> "ChatPage(${page.id})"
        Page.Settings -> "SettingPage"
        Page.Memory -> "MemoryCenterPage"
    }

    /**
     * 等页面把 ViewModel 建出来。`ViewModelProvider` 只会从 store 里取已有实例：
     * 页面没组合、或者 VM 建在别的 store 上，这里取不到（而不是悄悄新建一个，让断言恒真）。
     */
    private fun awaitViewModel(
        scenario: ActivityScenario<ComponentActivity>,
        owner: ViewModelStoreOwner,
        vmClass: Class<out ViewModel>,
    ): ViewModel {
        val found = AtomicReference<ViewModel?>()
        val deadline = System.currentTimeMillis() + VIEW_MODEL_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline && found.get() == null) {
            scenario.onActivity {
                found.set(runCatching { ViewModelProvider(owner)[vmClass] }.getOrNull())
            }
            if (found.get() == null) Thread.sleep(POLL_INTERVAL_MS)
        }
        found.get()?.let { return it }
        fail("${vmClass.simpleName} 没有被页面组合创建，泄漏断言无法成立")
        throw IllegalStateException("unreachable")
    }

    private fun awaitCollected(
        activity: WeakReference<ComponentActivity>,
        references: List<Pair<String, WeakReference<out ViewModel>>>,
    ) {
        val deadline = System.currentTimeMillis() + COLLECT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            forceGc()
            if (activity.get() == null && references.all { it.second.get() == null }) return
            Thread.sleep(POLL_INTERVAL_MS)
        }
    }

    private fun assertCollected(
        activity: WeakReference<ComponentActivity>,
        references: List<Pair<String, WeakReference<out ViewModel>>>,
    ) {
        val activityAlive = activity.get() != null
        val alive = references.filter { it.second.get() != null }.map { it.first }
        if (activityAlive) {
            fail("ComponentActivity 在页面全部退出后仍被持有，可能存在静态或应用级引用")
        }
        if (alive.isNotEmpty()) {
            fail("以下页面 ViewModel 在 store.clear() 后仍被持有：$alive")
        }
    }

    private fun forceGc() {
        Runtime.getRuntime().gc()
        System.runFinalization()
        // 触发一次主线程空闲，把 Compose 的挂起清理跑完
        instrumentation.waitForIdleSync()
    }

    private fun settle() {
        instrumentation.waitForIdleSync()
        Thread.sleep(SETTLE_MS)
    }

    private companion object {
        private const val ROUNDS = 3
        private const val SETTLE_MS = 200L
        private const val POLL_INTERVAL_MS = 100L
        private const val VIEW_MODEL_TIMEOUT_MS = 15_000L
        private const val COLLECT_TIMEOUT_MS = 20_000L
    }
}
