# Macrobenchmark 基线

目标：冷启动和聊天流式渲染的每次改动都有可重复的测量方法，而不是凭感觉判断「变快了」。

## 现有套件

`app/baselineprofile` 是 Macrobenchmark 模块，当前包含：

- `StartupBenchmarks`：冷启动，`StartupTimingMetric` + `FrameTimingMetric`。
- `StartupBenchmarks` 同时采集 `RM.AppOnCreate`、`RM.RestorePending`、`RM.Koin`、`RM.NotificationChannels` 四个 `TraceSectionMetric`，回退时能定位到具体阶段。
- 对比 `CompilationMode.None()` 和 `CompilationMode.Partial(BaselineProfileMode.Require)`。

发送消息、流式 Markdown、长列表滚动的基准需要 `app/baselineprofile/mock-provider.patch`，本轮未恢复为默认套件，避免没有应用补丁时误跑。

## 运行

物理设备优先：

```bash
./gradlew :app:baselineprofile:connectedBenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=me.rerere.baselineprofile.StartupBenchmarks
```

模拟器只用于趋势对比：

```bash
./gradlew :app:baselineprofile:connectedBenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=me.rerere.baselineprofile.StartupBenchmarks
```

`androidTest` 结果会输出 `timeToInitialDisplayMs`、帧耗时分布和 trace 段落耗时。把同一设备、同一构建类型、同一编译模式的 >=10 次样本写入 `docs/perf/baseline.json`，再计算 P50/P95；单次样本不写成基线。

## 记录规则

- `measured=false`：没有设备样本。
- `measured=partial`：有样本但不足 10 次，或只有模拟器。
- `measured=true`：物理设备 >=10 次，且记录设备、系统、构建类型、编译模式、运行链接。
- 对比门槛：启动 P50 回退 >10% 先排查；不能用模拟器数据直接否决发布。

## 当前状态（2026-12-01）

- 本轮增加了 trace 段和帧耗时指标，**没有运行新设备基准**。
- 指标 API 已按 `benchmark-macro:1.5.0` 校准：`TraceSectionMetric` 的模式对象是 `Mode.Sum`，不是 `Mode.SUM`；使用 `@OptIn(ExperimentalMetricApi::class)`。CI `46617332176` 的 `:app:baselineprofile:assemble` 已通过，说明基准模块可编译；这不等于已有 P50。
- `docs/perf/baseline.json` 仍是 1.2.6 的单次真机首帧样本 + 模拟器 `2004.2ms` 历史值，不能当作 1.2.19 的 P50。
- 冷启动改动（模型目录、头像监听、中断任务恢复推迟到首帧后；首帧统计写入移出主线程）需要下一次物理设备基准验证，当前只标记为「已改代码，待测量」。
