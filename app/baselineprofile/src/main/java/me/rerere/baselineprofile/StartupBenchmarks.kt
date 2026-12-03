package me.rerere.baselineprofile

import android.os.Build
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.Metric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * This test class benchmarks the speed of app startup.
 * Run this benchmark to verify how effective a Baseline Profile is.
 * It does this by comparing [CompilationMode.None], which represents the app with no Baseline
 * Profiles optimizations, and [CompilationMode.Partial], which uses Baseline Profiles.
 *
 * Run this benchmark to see startup measurements and captured system traces for verifying
 * the effectiveness of your Baseline Profiles. You can run it directly from Android
 * Studio as an instrumentation test, or run all benchmarks for a variant, for example benchmarkRelease,
 * with this Gradle task:
 * ```
 * ./gradlew :app:baselineprofile:connectedBenchmarkReleaseAndroidTest
 * ```
 *
 * You should run the benchmarks on a physical device, not an Android emulator, because the
 * emulator doesn't represent real world performance and shares system resources with its host.
 *
 * For more information, see the [Macrobenchmark documentation](https://d.android.com/macrobenchmark#create-macrobenchmark)
 * and the [instrumentation arguments documentation](https://d.android.com/topic/performance/benchmarking/macrobenchmark-instrumentation-args).
 **/
@RunWith(AndroidJUnit4::class)
@LargeTest
class StartupBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun startupCompilationNone() =
        benchmark(CompilationMode.None())

    @Test
    fun startupCompilationBaselineProfiles() =
        benchmark(CompilationMode.Partial(BaselineProfileMode.Require))


    /**
     * 启动基准的指标集。
     *
     * 不只看总耗时：把 Application.onCreate 的关键阶段拆开，回退时能直接定位到 Koin、
     * 通知通道还是备份恢复。段名在 RikkaHubApp 里用 android.os.Trace 打点。
     *
     * [FrameTimingMetric] 在模拟器上必须去掉：模拟器（SwiftShader 软件渲染）的 Perfetto
     * trace 里没有 expect/actual 帧切片，macrobenchmark 会直接抛
     * `IllegalStateException: Observed no expect/actual slices in trace`，让整轮基准
     * 在已经采到 TTID 的情况下列为失败（实测 CI run 47156359037）。真机上它照常启用。
     */
    @OptIn(ExperimentalMetricApi::class)
    private fun startupMetrics(): List<Metric> = buildList {
        add(StartupTimingMetric())
        if (!isEmulator()) {
            add(FrameTimingMetric())
        }
        add(TraceSectionMetric("RM.AppOnCreate", TraceSectionMetric.Mode.Sum))
        add(TraceSectionMetric("RM.RestorePending", TraceSectionMetric.Mode.Sum))
        add(TraceSectionMetric("RM.Koin", TraceSectionMetric.Mode.Sum))
        add(TraceSectionMetric("RM.NotificationChannels", TraceSectionMetric.Mode.Sum))
    }

    /** 模拟器判定：与 macrobenchmark 自己的 `EMULATOR` 检查同口径（google 系镜像的 fingerprint）。 */
    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.contains("generic") ||
            Build.FINGERPRINT.contains("emulator") ||
            Build.MODEL.contains("sdk_gphone") ||
            Build.HARDWARE.contains("ranchu") ||
            Build.HARDWARE.contains("goldfish")

    @OptIn(ExperimentalMetricApi::class)
    private fun benchmark(compilationMode: CompilationMode) {
        // The application id for the running build variant is read from the instrumentation arguments.
        rule.measureRepeated(
            packageName = InstrumentationRegistry.getArguments().getString("targetAppId")
                ?: throw Exception("targetAppId not passed as instrumentation runner arg"),
            metrics = startupMetrics(),
            compilationMode = compilationMode,
            startupMode = StartupMode.COLD,
            iterations = 10,
            setupBlock = {
                pressHome()
            },
            measureBlock = {
                startActivityAndWait()

                // TODO Add interactions to wait for when your app is fully drawn.
                // The app is fully drawn when Activity.reportFullyDrawn is called.
                // For Jetpack Compose, you can use ReportDrawn, ReportDrawnWhen and ReportDrawnAfter
                // from the AndroidX Activity library.

                // Check the UiAutomator documentation for more information on how to
                // interact with the app.
                // https://d.android.com/training/testing/other-components/ui-automator
            }
        )
    }
}
