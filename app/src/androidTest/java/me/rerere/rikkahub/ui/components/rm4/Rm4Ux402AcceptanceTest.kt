package me.rerere.rikkahub.ui.components.rm4

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.data.ai.rm4.Rm4DisplayMode
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 4.0.2 真实聊天场景验收：
 * - 同一知识点内计算与绘图共享参数，重复标题/滑块/图表不重复渲染；
 * - JSON、计算状态与采样说明默认折叠进技术详情；
 * - 简洁 / 舒适 / 专业三种展示模式切换后主参数数量与图表高度变化；
 * - 图表局部放大与轴标签/单位可见，深浅色、200% 字号与平板宽度不崩溃。
 */
@RunWith(AndroidJUnit4::class)
class Rm4Ux402AcceptanceTest {
    @get:Rule val compose = createComposeRule()

    private val content = """
        在串联电路中，保持电阻不变时，电压与电流成正比。
        计算状态：已完成 200 点采样。
        ```json
        {"blocks":[{"type":"science_plot"}]}
        ```
        ```rm4-ui
        {"version":1,"blocks":[
          {"type":"science_calc","id":"calc-1","group":"ohms","title":"欧姆定律联动","expression":"U = I · R","variables":[
            {"name":"R","label":"电阻","unit":"Ω","min":1,"max":20,"default":4,"step":1},
            {"name":"I","label":"电流","unit":"A","min":0.1,"max":5,"default":2,"step":0.1},
            {"name":"T","label":"温度","unit":"°C","min":0,"max":100,"default":25,"step":1},
            {"name":"k","label":"修正系数","min":0.5,"max":2,"default":1,"step":0.1},
            {"name":"n","label":"匝数","min":1,"max":100,"default":10,"step":1}
          ],"outputs":[{"name":"U","expression":"I*R","unit":"V","digits":3}],"xMin":0,"xMax":5,"xLabel":"电流 I","xUnit":"A","yLabel":"电压 U","yUnit":"V","plotExpressions":["I * x"]},
          {"type":"science_plot","id":"plot-1","group":"ohms","title":"欧姆定律联动","kind":"function","expression":"I * x","parameters":[
            {"name":"I","min":0.1,"max":5,"default":2,"step":0.1}
          ],"xMin":0,"xMax":5,"xLabel":"电流 I","xUnit":"A","yLabel":"电压 U","yUnit":"V"},
          {"type":"science_plot","id":"plot-dup","group":"ohms","title":"欧姆定律联动","kind":"function","expression":"I * x","parameters":[
            {"name":"I","min":0.1,"max":5,"default":2,"step":0.1}
          ],"xMin":0,"xMax":5,"xLabel":"电流 I","xUnit":"A","yLabel":"电压 U","yUnit":"V"},
          {"type":"tool_status","id":"status-1","title":"采样状态","text":"后台本地确定性采样 200 点"}
        ]}
        ```
    """.trimIndent()

    private fun saveScreenshot(name: String, tag: String = "rm4-ux-402-root") {
        val image = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "rm4-screens").also { it.mkdirs() }
        val file = File(dir, name)
        FileOutputStream(file).use { output -> image.compress(Bitmap.CompressFormat.PNG, 100, output) }
        assertTrue("screenshot not saved: ${file.absolutePath}", file.isFile && file.length() > 0L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RikkaM-RM4")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    image.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            }
        }
    }

    @Test
    fun semanticGroupsShareControlsFoldTechnicalInfoAndSupportThreeDisplayModes() {
        val parsed = Rm4RichProtocol.parse(content)
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        assertTrue(parsed.segments.any { it is Rm4RichSegment.Component })
        val modeState = mutableStateOf(Rm4DisplayMode.COMFORTABLE)
        compose.setContent {
            CompositionLocalProvider(
                LocalSettings provides Settings(displaySetting = DisplaySetting(richMediaDisplayMode = modeState.value)),
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme(colorScheme = lightColorScheme()) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .testTag("rm4-ux-402-root")
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Rm4MessageContent(content = content, displayMode = modeState.value)
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasContentDescription("科学绘图 function：I * x", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // 同一知识点只保留一次标题、一个共享参数面板与一张独立图表。
        compose.onNodeWithText("欧姆定律联动").performScrollTo().assertExists()
        assertEquals(
            1,
            compose.onAllNodesWithText("欧姆定律联动").fetchSemanticsNodes().size,
        )
        assertEquals(
            1,
            compose.onAllNodes(hasContentDescription("科学绘图 function：I * x", substring = true))
                .fetchSemanticsNodes().size,
        )
        assertEquals(
            1,
            compose.onAllNodes(hasContentDescription("电阻：", substring = true)).fetchSemanticsNodes().size,
        )
        compose.onAllNodes(hasContentDescription("电流：", substring = true)).fetchSemanticsNodes().single()

        // 舒适模式：3 个主参数 + 2 个高级参数。
        compose.onNodeWithText("高级参数（2）").performScrollTo().assertExists()
        saveScreenshot("rm4-ux-402-comfortable-top.png")

        // 技术信息默认收起，展开后可读且不含协议原文。
        compose.onNodeWithText("技术详情").performScrollTo().assertExists()
        assertTrue(
            compose.onAllNodesWithText("计算状态：已完成 200 点采样", substring = true)
                .fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            compose.onAllNodesWithText("后台本地确定性采样", substring = true)
                .fetchSemanticsNodes().isEmpty(),
        )
        compose.onNodeWithText("展开").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        assertTrue(
            compose.onAllNodesWithText("计算状态：已完成 200 点采样", substring = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue(
            compose.onAllNodesWithText("后台本地确定性采样", substring = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue(
            compose.onAllNodesWithText("\"blocks\"", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        compose.onNodeWithText("后台本地确定性采样", substring = true).performScrollTo()
        compose.waitForIdle()
        saveScreenshot("rm4-ux-402-technical-details.png")
        compose.onNodeWithText("收起").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()

        // 图表局部放大、重置与触摸语义保留。
        compose.onNodeWithContentDescription("科学绘图 function：I * x", substring = true).performScrollTo()
        compose.onNodeWithText("局部放大").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("缩小视图").assertExists()
        saveScreenshot("rm4-ux-402-chart-zoomed.png")
        compose.onNodeWithText("重置视图").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()

        // 切换简洁：2 个主参数 + 3 个高级参数。
        compose.runOnIdle { modeState.value = Rm4DisplayMode.CONCISE }
        compose.waitForIdle()
        compose.onNodeWithText("高级参数（3）").performScrollTo().assertExists()
        compose.onNodeWithText("在串联电路中", substring = true).performScrollTo()
        saveScreenshot("rm4-ux-402-concise.png")

        // 切换专业：4 个主参数；仅剩 1 个高级参数时不折叠，直接展示全部并显示更完整的行内状态。
        compose.runOnIdle { modeState.value = Rm4DisplayMode.PROFESSIONAL }
        compose.waitForIdle()
        assertTrue(
            "专业模式仅剩一个高级参数时不应折叠",
            compose.onAllNodesWithText("高级参数（", substring = true).fetchSemanticsNodes().isEmpty(),
        )
        compose.onNodeWithContentDescription("匝数：", substring = true).assertExists()
        compose.onNodeWithText("欧姆定律联动").performScrollTo()
        saveScreenshot("rm4-ux-402-professional.png")
    }

    @Test
    fun rendersAtTabletWidthDarkThemeAndDoubleFontScaleWithoutCrash() {
        val parsed = Rm4RichProtocol.parse(content)
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        // 320px 测试窗口 / density 0.5 = 640dp 宽屏，真实触发平板宽度布局。
        val densityState = mutableStateOf(0.5f)
        val fontScaleState = mutableStateOf(1f)
        val darkState = mutableStateOf(true)
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = densityState.value, fontScale = fontScaleState.value),
                LocalSettings provides Settings(displaySetting = DisplaySetting(richMediaDisplayMode = Rm4DisplayMode.COMFORTABLE)),
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme(
                    colorScheme = if (darkState.value) darkColorScheme() else lightColorScheme(),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .testTag("rm4-ux-402-wide-root")
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Rm4MessageContent(content = content)
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasContentDescription("科学绘图 function：I * x", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        // 平板宽度（约 640dp）深色主题：验证真实宽屏约束与控件拉伸，而不是把手机宽度当平板。
        val wideWidthDp = compose.onNodeWithTag("rm4-ux-402-wide-root").fetchSemanticsNode().size.width / densityState.value
        assertTrue("expected tablet width >= 600dp, got $wideWidthDp", wideWidthDp >= 600f)
        compose.onNodeWithText("欧姆定律联动").performScrollTo().assertExists()
        compose.onNodeWithText("高级参数（2）").assertExists()
        saveScreenshot("rm4-ux-402-tablet-dark.png", "rm4-ux-402-wide-root")

        // 200% 字号 + 浅色（保持 320dp 手机宽度，仅放大字体，避免不真实的 145dp 极端宽度）。
        compose.runOnIdle {
            darkState.value = false
            fontScaleState.value = 2f
            densityState.value = 1f
        }
        compose.waitForIdle()
        compose.onNodeWithText("高级参数（2）").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("电阻：", substring = true).assertExists()
        saveScreenshot("rm4-ux-402-200font-light.png", "rm4-ux-402-wide-root")
        compose.onNodeWithContentDescription("科学绘图 function：I * x", substring = true).performScrollTo().assertExists()
        assertTrue(parsed.segments.any { it is Rm4RichSegment.Component })
    }

    @Test
    fun genericChartRendersAxesLegendZoomAndTouchDataHint() {
        val chartContent = """
            ```rm4-ui
            {"version":1,"blocks":[
              {"type":"chart","id":"chart-1","title":"电阻随温度变化","kind":"line","labels":["0","1","2","3","4"],
               "series":[{"name":"电阻","values":[1,2,3,4,5]}],"xLabel":"序号","yLabel":"电阻","yUnit":"Ω"}
            ]}
            ```
        """.trimIndent()
        val parsed = Rm4RichProtocol.parse(chartContent)
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        compose.setContent {
            CompositionLocalProvider(
                LocalSettings provides Settings(displaySetting = DisplaySetting(richMediaDisplayMode = Rm4DisplayMode.COMFORTABLE)),
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme(colorScheme = lightColorScheme()) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .testTag("rm4-chart-root")
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Rm4MessageContent(content = chartContent)
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasContentDescription("通用图表 line", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("电阻随温度变化").assertExists()
        // 4.1.1 起通用图表图例使用语义名称+单位（电阻（Ω）），不再只显示裸系列名。
        compose.onNodeWithText("电阻（Ω）").assertExists()
        compose.onNodeWithContentDescription("横轴 序号", substring = true).assertExists()
        compose.onNodeWithContentDescription("纵轴 电阻（Ω）", substring = true).assertExists()

        // 触摸数据提示：点按图表中心附近的数据点后显示真实数值而不是 JSON/日志。
        compose.onNodeWithContentDescription("通用图表 line", substring = true)
            .performScrollTo()
            .performTouchInput { click(Offset(width / 2f, height / 2f)) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("图表触摸提示", substring = true).assertExists()
        compose.onAllNodesWithText("电阻（Ω） =", substring = true).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        saveScreenshot("rm4-ux-402-generic-chart.png", "rm4-chart-root")

        compose.onNodeWithText("局部放大").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("缩小视图").assertExists()
        compose.onNodeWithText("重置视图").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
    }
}
