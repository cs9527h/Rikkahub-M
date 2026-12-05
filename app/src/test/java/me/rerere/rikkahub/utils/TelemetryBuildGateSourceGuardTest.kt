package me.rerere.rikkahub.utils

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #817 的源码级守卫：统计上报必须被构建闸门挡住。
 *
 * 为什么读源码而不是跑行为：`TELEMETRY_ALLOWED` 是 BuildConfig 常量，JVM 单测里
 * 恒为 debug 值（false），根本走不到"release 会怎样"的分支。而这条闸门一旦被回退，
 * 编译、lint、既有用例全绿也能发生——正是 2.1.1 之前 3567 条安装里 97% 来自 API 35
 * 模拟器的那种回退。
 */
class TelemetryBuildGateSourceGuardTest {
    private val moduleRoot: File = listOf(File("src/main"), File("app/src/main"))
        .firstOrNull { it.isDirectory }
        ?: error("找不到 app 模块源码目录（当前目录 ${File(".").absolutePath}）")

    private fun source(relative: String) = moduleRoot.resolve(relative).readText()

    @Test
    fun `telemetry initialization is guarded by the build gate`() {
        val app = source("java/me/rerere/rikkahub/RikkaHubApp.kt")
        assertTrue(
            "RikkaHubApp 里的 Telemetry.initialize 必须包在 BuildConfig.TELEMETRY_ALLOWED 判断里",
            app.contains("if (BuildConfig.TELEMETRY_ALLOWED)") &&
                app.contains("Telemetry.initialize("),
        )
    }

    @Test
    fun `diagnostics auto upload is guarded by the build gate`() {
        val diagnostics = source("java/me/rerere/rikkahub/utils/Diagnostics.kt")
        val upload = diagnostics.substringAfter("fun uploadIfDue(")
        val head = upload.substringBefore("val app = context.applicationContext")
        assertTrue(
            "uploadIfDue 必须在函数开头就检查 BuildConfig.TELEMETRY_ALLOWED",
            head.contains("if (!BuildConfig.TELEMETRY_ALLOWED) return"),
        )
    }

    @Test
    fun `debug build type disables telemetry in gradle`() {
        // moduleRoot 是 app/src/main，构建脚本在 app/build.gradle.kts
        val build = File(moduleRoot.parentFile.parentFile, "build.gradle.kts").takeIf { it.isFile }
            ?: File("build.gradle.kts")
        val text = build.readText()
        val debugBlock = text.substringAfter("debug {").substringBefore("productFlavors")
        assertTrue(
            "debug 构建必须把 TELEMETRY_ALLOWED 关掉",
            debugBlock.contains("buildConfigField(\"boolean\", \"TELEMETRY_ALLOWED\", \"false\")"),
        )
        val releaseBlock = text.substringAfter("release {").substringBefore("debug {")
        assertTrue(
            "release 构建必须把 TELEMETRY_ALLOWED 打开",
            releaseBlock.contains("buildConfigField(\"boolean\", \"TELEMETRY_ALLOWED\", \"true\")"),
        )
    }
}
