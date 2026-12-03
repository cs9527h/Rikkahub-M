# Macrobenchmark 基线

目标：冷启动和聊天流式渲染的每次改动都有可重复的测量方法，而不是凭感觉判断「变快了」。

## 现有套件

`app/baselineprofile` 是 Macrobenchmark 模块，当前包含：

- `StartupBenchmarks`：冷启动，`StartupTimingMetric` + `FrameTimingMetric`。
- `StartupBenchmarks` 同时采集 `RM.AppOnCreate`、`RM.RestorePending`、`RM.Koin`、`RM.NotificationChannels` 四个 `TraceSectionMetric`，回退时能定位到具体阶段。
- 对比 `CompilationMode.None()` 和 `CompilationMode.Partial(BaselineProfileMode.Require)`。

发送消息、流式 Markdown、长列表滚动的基准需要 `app/baselineprofile/mock-provider.patch`，本轮未恢复为默认套件，避免没有应用补丁时误跑。

## 云端自动采集（RM-010）

`.github/workflows/rm010-startup-benchmark.yml` 在 CI 的 API 35 模拟器上跑
`StartupBenchmarks`（`scripts/ci/run-startup-benchmark.sh`），再用
`startup_distribution.py --device-kind emulator` 生成分位数报告并上传
`startup-distribution.json` 与原始 `*-benchmarkData.json`。

- 触发：手动 `workflow_dispatch`，或改动 `app/baselineprofile/**`、
  `scripts/perf/startup_distribution.py`、该工作流自身的 PR。
- 口径：报告里 `deviceKind=emulator`，只用于趋势与回归对比；样本不足会标 `partial`。
  **它不产出真机 P50，也不写 `docs/perf/baseline.json`。**
- 真机 P50/P95 仍按 `docs/internal/DEVICE_ACCEPTANCE_2.0.0.md` 的 RM-001 / RM-010 条目采集，
  采集后把 JSON 与 trace 一起归档。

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

`androidTest` 结果会输出 `timeToInitialDisplayMs`、帧耗时分布和 trace 段落耗时。用同一次运行的原始 AndroidX `*-benchmarkData.json` 和 **目标 app** 构建的 `app/build/outputs/apk/github/benchmarkRelease/output-metadata.json` 生成首帧分布：

```bash
python3 scripts/perf/startup_distribution.py /path/to/app-benchmarkData.json \
  --apk-metadata /path/to/target-app/output-metadata.json \
  --device-kind physical --git-sha "$TESTED_COMMIT" --source "$RUN_OR_COLLECTION_REFERENCE" \
  > startup-distribution.json
```

只连接已确认的单台物理设备，或把 `--device-kind` 改为 `emulator`。设备类型由采集者记录（JSON 中的型号并非硬件证明），脚本会拒绝明显模拟器被标为真机。报告保留设备/系统指纹、目标 app 变体和版本、两份输入文件的 SHA-256 和测试提交来源。两个编译模式分别读取原始 `runs`，不合并设备或运行；P50 是中位数，P95 是 nearest-rank（10 次时为最大值，须结合原始样本解读）。每个模式不足 10 次会标记样本不足；模拟器仅标为趋势，即使样本数足够。

将报告连同原始 JSON 和 Perfetto trace 存档。真机验收还需要核对同设备、同场景的对比、帧/内存等指标；此工具不写入 `docs/perf/baseline.json`，也不判定发布或性能达标。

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
