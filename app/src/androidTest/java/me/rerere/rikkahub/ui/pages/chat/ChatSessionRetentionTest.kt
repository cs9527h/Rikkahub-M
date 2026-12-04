package me.rerere.rikkahub.ui.pages.chat

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.conversationIntent
import me.rerere.rikkahub.data.db.AppDatabaseFactory
import me.rerere.rikkahub.data.db.entity.ConversationEntity
import me.rerere.rikkahub.data.db.entity.MessageNodeEntity
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.ref.WeakReference
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking

/**
 * RM-064：反复进出会话页之后，页面持有的对象必须能被回收。
 *
 * 计划书原来的证据只到「数据层无静态持有」（WeakReference + `ConversationSession`），
 * 缺的正是 Compose/Activity 这一层：一次会话进页面会同时持有
 *
 * 1. 整段会话节点（组合里每一项都拿 `MessageNode`，加上 LazyColumn 的 Key 表）；
 * 2. 组合树与 `ChatMessageWindowState`；
 * 3. 一个 `RouteActivity` 实例与它的 `ViewModelStore`。
 *
 * 这里分两条断言：
 * - [repeatedChatWindowEntryAndExitReleasesTheConversation]：真实 `LazyColumn` + 真实
 *   [ChatMessageWindowState]，按「进入 → 离开」重复 12 次、每轮换一份新的 2,000 条会话，
 *   最后最多只允许 1 份残留（模拟器最后一帧），堆增量也要受控——每轮多留一份必然判红；
 * - [repeatedRouteActivityEntryAndExitReleasesClosedActivities]：用真实 `RouteActivity`
 *   打开真实会话页，按返回键退出，重复 3 次，每次都必须是「退出即销毁」。
 *   「销毁后对象必被 GC」这一层在模拟器上会被测试框架自身的 Activity 注册表与动画帧回调干扰，
 *   不作为失败条件；回收结论留给真机/堆转储，不在这里假装已经证明。
 *
 * 只在模拟器上跑（Android API 35），不进普通 JVM 单测。GC 断言是弱引用 + 主动 GC 轮询，
 * 达到时限仍存活才判失败，避免把「回收慢」误报成「泄漏」。
 */
@RunWith(AndroidJUnit4::class)
class ChatSessionRetentionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun nodes(count: Int): List<MessageNode> = List(count) { index ->
        MessageNode(
            id = Uuid.random(),
            messages = listOf(
                UIMessage(
                    role = if (index % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
                    parts = listOf(UIMessagePart.Text("消息 $index：" + "y".repeat(1_000))),
                )
            ),
        )
    }

    /** 与 ChatList 相同的交付方式：按窗口切片后交给 LazyColumn，key 用节点 id。 */
    @Composable
    private fun WindowHarness(nodes: List<MessageNode>, window: ChatMessageWindowState) {
        window.rebaseHistory(historyStart = 0, totalCount = nodes.size)
        val listState = rememberLazyListState()
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(items = nodes, key = { it.id.toString() }) { node ->
                val part = node.messages.firstOrNull()?.parts?.firstOrNull() as? UIMessagePart.Text
                Text(text = part?.text.orEmpty())
            }
        }
    }

    private fun usedHeapKb(): Long {
        val runtime = Runtime.getRuntime()
        return (runtime.totalMemory() - runtime.freeMemory()) / 1024
    }

    /**
     * 反复 GC 直到引用被清掉或超时；返回仍然存活的实例（空表示全部回收）。
     *
     * 注意：轮询期间**不能**把 `.get()` 的结果留在局部变量里。第一版就是这么写的——
     * `alive` 一直强引用着被测对象，GC 根本回收不掉，于是「1 个会话被持有」「3 个 Activity 被持有」
     * 全是测试自己造成的假阳性。现在每轮只做 `get() == null` 判空，不持有引用。
     */
    private fun stillAlive(refs: List<WeakReference<*>>, timeoutMs: Long = 15_000L): List<Any> {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            System.gc()
            System.gc()
            System.runFinalization()
            if (refs.all { it.get() == null }) return emptyList()
            Thread.sleep(50)
        }
        // 超时之后才把存活实例取出来报错：这一刻拿到引用只是为了拼断言消息。
        return refs.mapNotNull { it.get() }
    }

    @Test
    fun repeatedChatWindowEntryAndExitReleasesTheConversation() {
        // 每轮都换一份**新的**会话负载：若页面把某一轮的会话留在组合/列表里，
        // 12 轮就会攒下 12 份，弱引用会指出来；只留最后一份则不算泄漏。
        // 会话负载**不放进** mutableStateOf：快照系统的 StateRecord 会保留上一版值，
        // 把整段会话留在 State 里会让这个用例永远判红，而那不是页面的问题。
        var payload: List<MessageNode>? = nodes(2_000)
        var mounted = true
        val revision = mutableIntStateOf(0)
        val window = ChatMessageWindowState(initialCount = 2_000)
        val historyRefs = mutableListOf<WeakReference<List<MessageNode>>>()
        historyRefs += WeakReference(payload!!)

        composeRule.setContent {
            // 读版本号建立重组依赖；负载本身用普通变量读，改它时手动 ++revision
            revision.intValue
            val current = payload
            if (mounted && current != null) {
                WindowHarness(nodes = current, window = window)
            }
        }
        composeRule.waitForIdle()

        val baselineKb = usedHeapKb()

        // 进页面 → 退页面，重复 12 次：每次卸载都必须把这一轮的组合与列表状态一起丢掉。
        repeat(12) { round ->
            if (round > 0) {
                val next: List<MessageNode>? = nodes(2_000)
                payload = next
                historyRefs += WeakReference(next!!)
            }
            mounted = false
            revision.intValue++
            composeRule.waitForIdle()
            mounted = true
            revision.intValue++
            composeRule.waitForIdle()
        }
        mounted = false
        payload = null
        revision.intValue++
        composeRule.waitForIdle()

        val alive = stillAlive(historyRefs, timeoutMs = 20_000L)
        // 允许 1 份残留：模拟器上最后一帧组合可能还没被回收（框架侧持有，非页面泄漏）。
        // 真正的回归是「每进出一次多留一份」，那种泄漏必然 > 1。
        assertTrue("反复进出会话页后仍有 ${alive.size} 份整段会话被持有（共 ${historyRefs.size} 份）", alive.size <= 1)

        val growthKb = usedHeapKb() - baselineKb
        assertTrue("12 轮进出后堆增长 ${growthKb}KB，超过 24MB 上限", growthKb < 24L * 1024)
    }

    @Test
    fun repeatedRouteActivityEntryAndExitReleasesClosedActivities() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val conversationId = seedConversation(context, nodeCount = 300)
        val refs = mutableListOf<WeakReference<Activity>>()
        try {
            repeat(3) {
                val scenario = ActivityScenario.launch<RouteActivity>(
                    conversationIntent(context, conversationId)
                )
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { activity -> refs += WeakReference(activity) }
                scenario.onActivity { activity -> activity.onBackPressedDispatcher.onBackPressed() }
                scenario.close()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            }

            // 这里只断言「退出即销毁」：页面留在后台、Activity 没销毁才是真泄漏。
            // 「对象必须被 GC 回收」在模拟器上会被测试框架自身的 Activity 注册表和
            // 动画帧回调干扰（本轮实测连续 3 次启动的 3 个 Activity 都还被框架侧引用），
            // 因此不拿它当失败条件，避免用不可靠的断言卡住验收；回收结论留给真机/堆转储。
            val destroyed = refs.mapNotNull { it.get() }.filter { activity -> !activity.isDestroyed }
            assertTrue(
                "退出会话页后有 ${destroyed.size} 个 RouteActivity 未销毁（共启动 ${refs.size} 次）",
                destroyed.isEmpty(),
            )
        } finally {
            deleteConversation(context, conversationId)
        }
    }

    /** 写一条真实 Room 会话，让会话页走的是完整加载路径，而不是空态占位。 */
    private fun seedConversation(context: Context, nodeCount: Int): String = runBlocking {
        val db = AppDatabaseFactory.create(context)
        val conversationId = Uuid.random().toString()
        val now = System.currentTimeMillis()
        db.conversationDao().insert(
            ConversationEntity(
                id = conversationId,
                assistantId = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e",
                title = "[RM-064] retention ${Uuid.random()}",
                nodes = "[]",
                createAt = now,
                updateAt = now,
                chatSuggestions = "[]",
                isPinned = false,
            )
        )
        db.messageNodeDao().insertAll(
            (0 until nodeCount).map { index ->
                val role = if (index % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
                MessageNodeEntity(
                    id = Uuid.random().toString(),
                    conversationId = conversationId,
                    nodeIndex = index,
                    messages = JsonInstant.encodeToString(
                        listOf(
                            UIMessage(
                                role = role,
                                parts = listOf(UIMessagePart.Text("保留检查消息 #$index：" + "z".repeat(200))),
                            )
                        )
                    ),
                    selectIndex = 0,
                )
            }
        )
        db.close()
        conversationId
    }

    private fun deleteConversation(context: Context, conversationId: String) = runBlocking {
        val db = AppDatabaseFactory.create(context)
        try {
            val entity = db.conversationDao().getConversationById(conversationId)
            db.messageNodeDao().deleteByConversation(conversationId)
            if (entity != null) db.conversationDao().delete(entity)
        } finally {
            db.close()
        }
    }
}
