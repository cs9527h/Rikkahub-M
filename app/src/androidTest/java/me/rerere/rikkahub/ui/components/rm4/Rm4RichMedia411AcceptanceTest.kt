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
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
 * 4.1.1 原生富媒体体验验收：
 * - 阅读进度整数不科学计数法、百分数按有效数字显示；
 * - 双纵轴图例语义化、单位/颜色标注与轴语义；
 * - 通用 stages 阶段式教学切换；
 * - 公式轻量复制入口可点按且有无障碍语义。
 */
@RunWith(AndroidJUnit4::class)
class Rm4RichMedia411AcceptanceTest {
    @get:Rule val compose = createComposeRule()

    private val content = """
        ```rm4-ui
        {"version":1,"blocks":[
          {"type":"chart","id":"reading-progress","kind":"progress","title":"阅读进度","completed":1195,"total":2446,"unit":"章","statusLabel":"已读 1195 章"},
          {"type":"chart","id":"dual-axis","kind":"line","title":"电压与电流联动","labels":["1","2","3"],"xLabel":"时间","xUnit":"s","yLabel":"电压","yUnit":"V","y2Label":"电流","y2Unit":"A","series":[
            {"name":"电压 U","values":[12,10,8],"axis":"left","unit":"V"},
            {"name":"电流 I","values":[3,2.5,2],"axis":"right","unit":"A"}
          ]},
          {"type":"stages","id":"teaching","title":"Buck 电路阶段","items":[
            {"type":"stage","title":"导通","text":"开关导通，电感充电。","expression":"V_L = V_{in} - V_{out}"},
            {"type":"stage","title":"关断","text":"开关关断，电感续流。","expression":"V_L = -V_{out}"}
          ]},
          {"type":"math","id":"ohm","title":"欧姆定律","text":"I = U/R"}
        ]}
        ```
    """.trimIndent()

    private fun saveScreenshot(name: String) {
        val image = compose.onNodeWithTag("rm4-411-root").captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "rm4-screens").also { it.mkdirs() }
        val file = File(dir, name)
        FileOutputStream(file).use { output -> image.compress(Bitmap.CompressFormat.PNG, 100, output) }
        assertTrue("screenshot not saved: ${file.absolutePath}", file.isFile && file.length() > 0L)
        // connectedAndroidTest 结束会卸载应用并清理 filesDir；同步写入公共 Pictures，供 CI 归档与逐张审查。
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
    fun progressDualAxisStagesAndFormulaCopyWorkOnProductionPath() {
        compose.setContent {
            CompositionLocalProvider(
                LocalSettings provides Settings(),
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme(colorScheme = lightColorScheme()) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .testTag("rm4-411-root")
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Rm4MessageContent(content = content)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        // 48.855...% -> 48.9%，1195 章 => 1195，不使用科学计数法。
        compose.onNodeWithText("48.9%").performScrollTo().assertExists()
        compose.onNodeWithText("已读 1195 章").assertExists()
        assertTrue(compose.onAllNodesWithText("1.195E3", substring = true).fetchSemanticsNodes().isEmpty())

        // 双纵轴图例使用语义名称与单位，并标注右轴。
        compose.onNodeWithText("电压 U（V）").performScrollTo().assertExists()
        compose.onNodeWithText("电流 I（A） · 右轴").assertExists()
        compose.onNodeWithContentDescription("左纵轴 电压 (V)，右纵轴 电流 (A)", substring = true).assertExists()

        // 通用阶段式教学：阶段标题只展示在切换标签一次，内容区使用“阶段 1/2”进度标记，避免重复标题。
        fun contentDescriptionOf(selectorTag: String): String =
            compose.onNodeWithTag(selectorTag).fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")
        fun selectedStateOf(text: String): Boolean? =
            compose.onNodeWithText(text).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected)
        assertEquals("阶段式教学：共 2 个阶段，当前 1：导通", contentDescriptionOf("rm4-stages-teaching"))
        assertEquals("当前阶段 1/2：导通", contentDescriptionOf("rm4-stage-content-teaching"))
        assertEquals(1, compose.onAllNodesWithText("1. 导通").fetchSemanticsNodes().size)
        compose.onNodeWithText("阶段 1/2").assertExists()
        compose.onNodeWithText("开关导通，电感充电。").performScrollTo().assertExists()
        assertEquals(true, selectedStateOf("1. 导通"))
        assertEquals(false, selectedStateOf("2. 关断"))
        compose.onNodeWithText("2. 关断").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        assertEquals("阶段式教学：共 2 个阶段，当前 2：关断", contentDescriptionOf("rm4-stages-teaching"))
        assertEquals("当前阶段 2/2：关断", contentDescriptionOf("rm4-stage-content-teaching"))
        assertEquals(1, compose.onAllNodesWithText("2. 关断").fetchSemanticsNodes().size)
        compose.onNodeWithText("阶段 2/2").assertExists()
        compose.onNodeWithText("开关关断，电感续流。").performScrollTo().assertExists()
        assertEquals(false, selectedStateOf("1. 导通"))
        assertEquals(true, selectedStateOf("2. 关断"))
        saveScreenshot("rm4-411-stages.png")

        // 轻量公式复制入口：语义仍为“复制 LaTeX”，点按后有状态反馈。
        compose.onNodeWithContentDescription("复制 LaTeX").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("已复制").performScrollTo().assertExists()
        saveScreenshot("rm4-411-formula.png")
    }
}
