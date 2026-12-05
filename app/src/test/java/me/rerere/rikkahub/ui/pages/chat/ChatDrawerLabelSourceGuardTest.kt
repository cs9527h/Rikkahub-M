package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 抽屉底部四个入口「图标 + 常显文字」的源码级回归守卫。
 *
 * 为什么只能读源码：这个改动本身是 Compose 布局，纯 JVM 单测跑不到 Row/Column 的实际放置；
 * 而它要修的病恰好是「名字只喂给 Tooltip，从没进可见布局」——编译、lint、既有用例全绿也能退回去。
 * 所以这里锁三件事：
 * 1. 四个入口的 `label` 都必须是 `stringResource(R.string.x)`，不许硬编码字面量；
 * 2. `DrawerAction` 的 label 必须渲染成可见 `Text(`，且不再被 `Tooltip` 包裹；
 * 3. 新增的两个 key 必须在全部 9 个语言里都存在，不能只补默认语言。
 */
class ChatDrawerLabelSourceGuardTest {

    private val moduleRoot: File = listOf(
        File("src/main"),
        File("app/src/main"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 app 模块源码目录（当前目录 ${File(".").absolutePath}）")

    private val drawerSource: String by lazy {
        moduleRoot.resolve("java/me/rerere/rikkahub/ui/pages/chat/ChatDrawer.kt").readText()
    }

    /** 四个入口：目标页面 + 期望的文案资源名。 */
    private val drawerEntries = listOf(
        "Screen.Assistant" to "chat_drawer_assistants",
        "Screen.Favorite" to "favorite_page_title",
        "Screen.Stats" to "chat_drawer_stats",
        "Screen.Setting" to "settings",
    )

    private val translatedLocales = listOf(
        "values", "values-ar", "values-de", "values-ja", "values-ko-rKR",
        "values-ru", "values-th", "values-zh", "values-zh-rTW",
    )

    @Test
    fun `every drawer entry renders a string resource label`() {
        drawerEntries.forEach { (screen, resourceName) ->
            val block = blockFor(screen)
            assertTrue(
                "$screen 入口必须用 stringResource(R.string.$resourceName) 作常显文字",
                block.contains("label = stringResource(R.string.$resourceName)"),
            )
        }
    }

    @Test
    fun `drawer entry labels are never hardcoded literals`() {
        drawerEntries.forEach { (screen, _) ->
            val block = blockFor(screen)
            assertEquals(
                "$screen 入口应当恰好有一个 label 参数",
                1,
                Regex("""label\s*=""").findAll(block).count(),
            )
            assertFalse(
                "$screen 入口的 label 不能是硬编码字符串",
                Regex("""label\s*=\s*"[^"]*"""").containsMatchIn(block),
            )
        }
    }

    @Test
    fun `drawer action label is visible text and not a tooltip payload`() {
        val action = drawerActionBody()
        assertTrue(
            "label 必须渲染成可见 Text：DrawerAction 里找不到 text = label",
            action.contains("text = label,"),
        )
        assertFalse(
            "label 不能只喂给 Tooltip —— 那样又变成「长按才知道是什么」",
            action.contains("Tooltip("),
        )
        assertTrue(
            "整格可点才把触控区域从图标扩到整列",
            action.contains("clickable(role = Role.Button"),
        )
    }

    @Test
    fun `new drawer labels exist in all nine locales`() {
        val keys = listOf("chat_drawer_assistants", "chat_drawer_stats")
        translatedLocales.forEach { locale ->
            val strings = moduleRoot.resolve("res/$locale/strings.xml").readText()
            keys.forEach { key ->
                assertTrue(
                    "$locale/strings.xml 缺少 $key —— 新增文案必须 9 种语言齐全",
                    strings.contains("""<string name="$key">"""),
                )
            }
        }
    }

    /** 按目标页面切出这一处 DrawerAction(...) 调用块，避免四条入口互相掩盖。 */
    private fun blockFor(screen: String): String {
        val index = drawerSource.indexOf("navController.navigate($screen)")
        require(index >= 0) { "ChatDrawer.kt 里找不到 $screen 的跳转" }
        val start = drawerSource.lastIndexOf("DrawerAction(", index)
        require(start >= 0) { "$screen 跳转不在任何 DrawerAction 里" }
        // 调用块结束于与 `DrawerAction(` 同缩进的 `)` 行
        val end = drawerSource.indexOf("\n                )", index)
        require(end > index) { "$screen 的 DrawerAction 调用块没有正常结束" }
        return drawerSource.substring(start, end)
    }

    private fun drawerActionBody(): String {
        // 可见性可能被改成 internal（androidTest 要渲染它），这里只认函数名
        val start = Regex("""fun DrawerAction\(""").find(drawerSource)?.range?.first ?: -1
        require(start >= 0) { "找不到 DrawerAction 定义" }
        val end = drawerSource.indexOf("\n}\n", start)
        require(end > start) { "DrawerAction 定义没有正常结束" }
        return drawerSource.substring(start, end)
    }
}
