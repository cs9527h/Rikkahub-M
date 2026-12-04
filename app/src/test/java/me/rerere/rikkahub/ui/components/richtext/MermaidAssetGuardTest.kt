package me.rerere.rikkahub.ui.components.richtext

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RM-073 体积审计护栏：原生 WebView 的离线 Mermaid 渲染依赖随包发布的本地
 * `assets/html/mermaid.min.js`。资产清理 / 瘦身时不能把它当成重复文件删掉；
 * web 模式的 Mermaid 走 web-ui 自己的懒加载 chunk，与这份本地文件是两条独立
 * 运行时，本轮不做合并（离线能力属产品决策）。
 */
class MermaidAssetGuardTest {

    @Test
    fun offlineMermaidAssetIsBundled() {
        val asset = File("src/main/assets/html/mermaid.min.js")
        assertTrue("离线 Mermaid 脚本必须随包发布: ${asset.absolutePath}", asset.exists())
        assertTrue(
            "mermaid.min.js 体积异常偏小，疑似被替换成占位文件",
            asset.length() > 1_000_000,
        )
    }

    @Test
    fun nativeMermaidComposableReferencesBundledAsset() {
        val source = File(
            "src/main/java/me/rerere/rikkahub/ui/components/richtext/Mermaid.kt",
        )
        val text = source.readText()
        assertTrue("Mermaid.kt 必须注入本地 mermaid.min.js", text.contains("/html/mermaid.min.js"))
    }
}
