# 真机性能报告模板

> 只填实际采集到的数据。模拟器数据、单次样本和手工估算不能写进真机结论；没有跑就写“未采集”。

## 1. 环境与构建

| 字段 | 值 |
|---|---|
| 设备型号 | |
| Android / SDK | |
| fingerprint | |
| 是否物理设备 | |
| Git SHA | |
| variant / versionName / versionCode | |
| 安装包 SHA-256 | |
| 测试时间（含时区） | |
| 电量 / 充电状态 / 温度 | |
| 数据规模（100 / 1000 / 10000） | |
| 生成器输出 JSON | |

## 2. 冷启动

| 指标 | 原始样本 | P50 | P95 |
|---|---|---|---|
| timeToInitialDisplayMs | | | |
| RM.AppOnCreate | | | |
| RM.RestorePending | | | |
| RM.Koin | | | |
| RM.NotificationChannels | | | |

## 3. 聊天列表滚动

| 指标 | 数值 |
|---|---|
| 总帧数 | |
| Janky 帧数 / 比例 | |
| P50 / P90 / P95 / P99 | |
| 是否有 ANR / OOM | |

## 4. 内存

| 指标 | 打开后 | 滚动后 | 返回后 |
|---|---|---|---|
| TOTAL PSS | | | |
| Java Heap | | | |
| Native Heap | | | |

## 5. 流式 Markdown

| 场景 | 结果 | 证据 |
|---|---|---|
| 高速文本（>100 chunk/s） | | 帧/日志 |
| 未闭合公式 | | 截图 |
| 表格逐行输出 | | 截图 |
| 超长代码块 | | 截图 |
| 结束帧完整 | | 与最终文本 diff |

## 6. 结论边界

- 已实现：
- 自动化验证：
- 真机验收：
- 未验证 / 下一轮：

## 7. 原始附件

- `docs/perf/runs/...json`
- Perfetto：
- gfxinfo：
- meminfo：
- 截图 / 录屏：
