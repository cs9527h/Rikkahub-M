package me.rerere.rikkahub.ui.pages.chat

import android.os.Debug
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.ref.WeakReference

/**
 * RM-006 / RM-064：Activity / Compose 级反复进出的对象释放回归。
 *
 * 既有 `ChatHistoryRetentionTest` 只看数据层（窗口坐标 + 堆内会话列表可回收），
 * `ChatSessionMemoryPssTest` 只采样进程 PSS；这里补上缺失的一层：
 * 一个被 Composition `remember` 持有的会话负载，在子树离开（条件卸载）之后
 * 必须能被 GC 回收——没有 Compose 快照、Modifier 或全局缓存把它抓住。
 *
 * 口径：
 * - 整个测试只 `setContent` 一次（重复 setContent 会让 Activity 报
 *   "already set content"）；进出通过内部 `mounted` 状态条件挂载/卸载子树完成。
 * - 每轮装载一份 20k 节点的合成负载，随后卸载；记录对负载的 WeakReference。
 * - 全部轮次结束后强制 GC，任一引用仍存活即判定泄漏。
 * - 另跑一组反复进出的 PSS 采样，稳定态到末轮涨幅低于 40MB（与既有 PSS 用例同阈值）。
 *
 * 注意：这里不接真实 ChatPage/ChatVM（需要 Koin 与数据库）；覆盖的是 Composition 释放契约。
 * 真实 ViewModel 生命周期释放仍需真机/仪器化页面路由验收。
 */
@ChatWindowGate
@RunWith(AndroidJUnit4::class)
class ComposeCompositionLeakTest {

    @get:Rule
    val compose = createComposeRule()

    private class ConversationPayload(val nodes: List<String>)

    private fun pssKb(): Long {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss.toLong()
    }

    @Test
    fun unmountedCompositionReleasesConversationPayload() {
        var mounted by mutableStateOf(true)
        val references = ArrayList<WeakReference<ConversationPayload>>(6)

        compose.setContent {
            if (mounted) {
                val payload = remember {
                    ConversationPayload(List(20_000) { index -> "node $index:" + "y".repeat(120) })
                }
                references += WeakReference(payload)
                Box(Modifier.testTag("host"))
            } else {
                Box(Modifier.testTag("empty"))
            }
        }

        repeat(6) {
            compose.runOnIdle { mounted = false }
            compose.waitForIdle()
            compose.runOnIdle { mounted = true }
            compose.waitForIdle()
        }
        // 最后一轮结束后卸载。
        compose.runOnIdle { mounted = false }
        compose.waitForIdle()

        repeat(4) {
            System.gc()
            Thread.sleep(40)
        }

        references.forEachIndexed { round, reference ->
            assertTrue(
                "第 $round 轮会话负载在子树卸载后仍被持有，存在 Compose/快照/缓存泄漏",
                reference.get() == null,
            )
        }
    }

    @Test
    fun repeatedEnterLeaveDoesNotGrowPss() {
        var mounted by mutableStateOf(true)
        compose.setContent {
            if (mounted) Box(Modifier.testTag("host")) else Box(Modifier.testTag("empty"))
        }

        val samples = ArrayList<Long>(6)
        repeat(6) {
            compose.runOnIdle { mounted = true }
            compose.waitForIdle()
            compose.runOnIdle { mounted = false }
            compose.waitForIdle()
            System.gc()
            Thread.sleep(120)
            samples.add(pssKb())
        }

        println("RM-064 composition enter/leave PSS samples (KB): " + samples.joinToString(", "))
        val growth = samples.last() - samples[2]
        assertTrue(
            "反复进出页面 PSS 从 ${samples[2]}KB 涨到 ${samples.last()}KB，持续增长 ${growth}KB（上限 40MB）",
            growth < 40L * 1024,
        )
        assertTrue("PSS 采样异常：${samples.last()}KB", samples.last() > 20_000)
    }
}
