# 外部阻塞清单（2026-12-04）

用户决策：**真机验收暂缓**。本表列出因为「没有真机 / 没有真实供应商凭据」而无法在本仓库 CI
内完成的验收项。它们不是没实现，也不是没测试；缺的是**只能在真机上跑出来的那份证据**。

处理原则：

- 计划书 `docs/OPTIMIZATION_PLAN.md` 里这些项保持 `- [ ]`，条目正文写明阻塞原因，不勾选。
- 模拟器、合成数据、JVM 用例只作为「实现已完成」的旁证，不冒充真机验收。
- 拿到条件后按本表最后一列取证，再补勾选与证据链接。

## 总览

| 项 | 缺什么 | 代码/测试到哪一步 | 阻塞类别 | 达标条件（拿到就能验收） |
| --- | --- | --- | --- | --- |
| RM-001 冷启动 | 同一台真机上「基线 v1.1.8」与「当前 master」的 P50/P95 对比样本 | 初始化已推迟到首帧后（#528 `56045bc`）；有模拟器 TTID 回填 | benchmark / device | 一台 API 33+ 真机 + 可安装的 v1.1.8 与当前 Debug/Release APK，采集启动 TTID 各 ≥30 次 |
| RM-002 长对话 | 万条会话在真机上的发送/编辑/删除/分支/搜索/导出 往返，以及滚动帧耗时 | 窗口坐标系与分页修复已合（#165 `c3179b87d`、#508 `a1710a9b7`）；JVM 1 万/2 万节点断言 + 模拟器 LazyColumn 回归 4/4 | device / benchmark | 同上一台真机，导入 10,000 条会话语料，跑完七条路径并录 Perfetto/`FrameMetrics` |
| RM-003 流式输出与 Markdown | 真机掉帧与帧率实测（增量解析已有 ~20fps 采样实现，#513 `85b9f10`） | 停止生成回填完整原文、未闭合语法交给 BetterText streaming | benchmark / device | 真机上录一段长回复流式渲染的 `FrameMetrics`，给出 jank% 与 P95 帧耗时 |
| RM-004 键盘动画 | 录屏级动画流畅度 + 各厂商 IME 变体（小米/华为/三星等）弹出收起 | IME insets 统一、跟随态与窗口换数组解耦（#516 `4b431d68c`）；`ChatComposerOcclusionTest` 模拟器 2/2 | device / uiflow | 至少 2 个厂商真机各录一次键盘弹出/收起，确认输入框无遮挡、列表不漂移 |
| RM-005 图片加载与缓存 | 重复解码/重复加载的真机内存曲线 | 长边上限 8000px、Coil 缓存上限已调（#520、#455） | device | 真机上连续加载同一批图片 50 次，给出 `totalPss` 序列证明无持续增长 |
| RM-010 真机基准 | Macrobenchmark/Perfetto 的真机样本（设备、P50/P95、掉帧、内存、耗电） | 基准模块与 trace 段已就绪，CI 只证明能编译（`46617332176`，`docs/perf/MACROBENCHMARK.md`） | device / benchmark | 真机跑 `:benchmark:connectedCheck`，产出 P50/P95/jank/PSS 与电量差 |
| RM-046 跨设备恢复 | 两台真机之间全量数据的备份→恢复往返 | 备份/恢复链路已实现（#345 `eaab0d2`），有 JVM 与模拟器用例 | device | 两台真机（不同 Android 版本更好）各装同一 Release APK，A 备份、B 恢复后逐项比对会话/助手/文件 |

## 「真实供应商凭据」阻塞

以下项依赖真实 API Key 才能产生可信数据；没有 Key 时只记录实现与本地夹具结果，不勾选：

- RM-033 召回标注集：需要真实模型对标注集打分（`g` 组负责，标注集已在仓库内，缺一次真实评分留出）。
- RM-054 / RM-058 上游链路对照：需要真实上游接口行为对齐，本地只做契约级比对。

拿到 Key 后在一次独立的机器测量 PR 里补数据，不在本清单范围内擅自勾选。

## 取证模板（拿到条件后照这个填）

```text
设备：<厂商 型号>，Android <版本>（API <level>），ABI <abi>
APK：<channel>-<versionName>（versionCode <code>），commit <sha>
场景：<RM-00x 的具体路径>
原始产物：Perfetto trace / FrameMetrics / logcat / PSS 序列（上传为 artifact，附链接）
结论：满足验收条件时把 - [ ] 改成 - [x]，并在条目里附本段
```

7 项保持未勾选期间，`docs/acceptance/rm85-manifest.json` 的 `blockers` 字段仍然可查
（`device` / `benchmark` / `credentials`），`docs/acceptance/rm85-status-matrix.md` 同步显示为
「实现已合、验收缺真机」。
