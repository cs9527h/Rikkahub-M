package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 抽屉底部四个入口的源码级回归守卫。
 *
 * 产品决策（2026-12-05，用户最新要求）：**四个入口保持纯图标**，整体美观与信息密度优先，
 * 不给每个图标配常显文字。此前一轮把这里改成「图标 + 常显文字」并加了本用例锁住它，
 * 与用户要求相反，按最新决策把断言翻过来——不是放宽，而是锁住相反的方向：
 *
 * 1. 四个入口的 `label` 仍必须是 `stringResource(R.string.x)`，不许硬编码字面量
 *    （它现在只作为无障碍名称，但一旦硬编码，读屏在 9 种语言下都会念中文）；
 * 2. `DrawerAction` 不得渲染可见 `Text(text = label)`，必须把 label 写进 `contentDescription`，
 *    保留整格 `clickable(role = Role.Button)`；
 * 3. 用到的两个 key 必须在全部 9 个语言里都存在，不能只补默认语言。
 *
 * 为什么只能读源码：Compose 布局在纯 JVM 单测里跑不到，而「又给图标加上文字」这种回退
 * 编译、lint、既有用例全绿也能发生。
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
    fun `every drawer entry still carries a string resource name`() {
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
    fun `drawer action stays icon only and keeps an accessible name`() {
        val action = drawerActionBody()
        assertFalse(
            "四个入口必须是纯图标：DrawerAction 里又出现了可见文字 text = label",
            action.contains("text = label"),
        )
        assertTrue(
            "纯图标不等于没名字：label 必须写进 contentDescription，读屏要念得出来",
            action.contains("contentDescription = label"),
        )
        assertTrue(
            "整格可点才把触控区域从图标扩到整列",
            action.contains("clickable(role = Role.Button"),
        )
        // 纯图标之后最容易悄悄退化的两点：命中区域缩回图标本身、长按不再有任何提示。
        assertTrue(
            "命中区域必须撑到 48dp：minimumInteractiveComponentSize 是 Material 的最小交互尺寸",
            action.contains("minimumInteractiveComponentSize()"),
        )
        assertTrue(
            "纯图标仍要能长按看到名字：Tooltip(tooltip = { Text(label) }) 不能丢",
            action.contains("Tooltip(tooltip = { Text(label) })"),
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
