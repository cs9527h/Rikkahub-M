# RM-001 / RM-010 冷启动模拟器趋势记录

> **口径警告**：本表所有数字来自 **API 35 模拟器**（CI `ubuntu-latest` runner，SwiftShader 软件渲染），
> 只用于趋势与回归对照，**不是真机 P50/P95**。真机冷启动 TTID/TTD、帧耗时、耗电均未在此测量。
> 模拟器上 `FrameTimingMetric` 已在 `StartupBenchmarks.startupMetrics()` 中关闭
> （无 expect/actual 帧切片，会抛 `IllegalStateException`）；本表只记录 `StartupTimingMetric`。

## 采集环境（每次基准运行固定）

| 项 | 值 |
| --- | --- |
| 镜像 | Android 15 / API 35，`system-images;android-35;default;x86_64` |
| AVD 配置 | pixel_6，关闭动画，`-no-window -gpu swiftshader_indirect -no-snapshot -noaudio` |
| 编译模式 | `CompilationMode.None()` 与 `CompilationMode.Partial(BaselineProfileMode.Require)` 各 10 次冷启动 |
| 指标 | `timeToInitialDisplayMs`（TTID）；Trace 段：`RM.AppOnCreate` / `RM.RestorePending` / `RM.Koin` / `RM.NotificationChannels` |
| 分位数 | 由 `scripts/perf/startup_distribution.py --device-kind emulator` 计算 P50 / P95；样本不足标 `partial` |
| 耗电 | 未测量（模拟器不代表真机功耗） |

## 结果记录

> 每一行对应一次 `rm010-startup-benchmark` 工作流运行；数字以产物 `startup-distribution.json`
> 为准，source 列填 run URL。尚无产物时保持「待采集」，不得填造。

> 以下为 **模拟器实测，真机未测**；数字以产物 `startup-distribution.json` 为准。

| 采集日期 | Git SHA | 编译模式 | TTID P50 (ms) | TTID P95 (ms) | 样本数 | 设备 | 来源 run |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-04 | 047364231 | None | 1884.59 | 1925.17 | 10 | 模拟器 API 35 / emu64x / x86_64（pixel_6 镜像，SwiftShader） | [run 47254363327](https://github.com/cs9527h/Rikkahub-M/actions/runs/47254363327) |
| 2026-12-04 | 047364231 | Partial(BaselineProfile) | 1921.20 | 2375.46 | 10 | 模拟器 API 35 / emu64x / x86_64（pixel_6 镜像，SwiftShader） | [run 47254363327](https://github.com/cs9527h/Rikkahub-M/actions/runs/47254363327) |
| 2026-12-04 | 2173c1f4 | None | 1892.68 | 2281.97 | 10 | 模拟器 API 35 / emu64x / x86_64（pixel_6 镜像，SwiftShader） | [run 47265306538](https://github.com/cs9527h/Rikkahub-M/actions/runs/47265306538) |
| 2026-12-04 | 2173c1f4 | Partial(BaselineProfile) | 1830.10 | 2708.40 | 10 | 模拟器 API 35 / emu64x / x86_64（pixel_6 镜像，SwiftShader） | [run 47265306538](https://github.com/cs9527h/Rikkahub-M/actions/runs/47265306538) |

读数说明：
- 指标为冷启动 `timeToInitialDisplayMs`（TTID）；模拟器上 `FrameTimingMetric` 已关闭，无掉帧/帧耗时数字。
- 2026-12-04 2173c1f4 这轮 BaselineProfile 的 P50 比 None 低 3.3%，但 P95 高 18.7%（单次最大值受 runner 负载影响）；仍属噪声范围，不能据此判定 BP 有效/无效。
- 两次运行（047364231 / 2173c1f4）的 P50 都在 1.83~1.92s，未出现 >10% 回退；这是模拟器趋势，不构成真机 P50 或 15% 降幅结论。
- 设备内存（RAM）未在基准元数据中记录；runner 默认规格。耗电未测量。

## 对照说明

- 同镜像、同 AVD、同编译参数前后对照；跨运行比较只看同一编译模式内的分位数。
- 模拟器受 runner 负载与软件渲染影响，单次波动可能大于真机优化收益，因此趋势结论需多次运行复核。
- `docs/perf/baseline.json` 记录的是发布基线（真机口径），模拟器趋势数字**不写入**该文件。

## 未完成 / 阻塞

- 真机冷启动 TTID/TTD P50/P95、首屏帧耗时、同场景耗电（mAh / wakelock）未采集。
- 发送消息、流式 Markdown、长列表滚动的 Macrobenchmark 套件待 `mock-provider.patch` 恢复后纳入。
