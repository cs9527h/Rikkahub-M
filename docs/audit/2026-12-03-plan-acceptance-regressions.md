# 计划书勾选回退与合并复核

以下记录以 master 提交中的正式清单为准。脚本按任务 ID 比较勾选，正文中的历史计数不影响结果。

| 变化 | 提交证据 | 实际原因 |
|---|---|---|
| 三项撤回，45 → 42 | [#309](https://github.com/cs9527h/Rikkahub-M/pull/309) 从 `de7d33f123d167596f6768e3f7e02b1635f50c39` 到 `0ddce3a2c35aa2a3296ce72d1230f2e20b03504b` | 该提交只改计划书。RM-019 原条件覆盖全页面对比度，当时只有配色与若干状态；RM-021 原条件包括 TalkBack，当时是自动化字号、语义与命中区域；RM-039 的证据是助手隔离及全局库开关，原条件要求项目隔离及授权共享。 |
| 新增 RM-028，42 → 43 | [#322](https://github.com/cs9527h/Rikkahub-M/pull/322) 从 `b5411bbef234c55a0846d4efb463c903e5d977cc` 到 `27e39b99639e801b42aabc3bf110ff698e6272c1` | 勾选随备用模型实现及证据更新，标题沿用 42。标题校对由 [#343](https://github.com/cs9527h/Rikkahub-M/pull/343) 跟踪。 |
| RM-003 无法解析 | [#199](https://github.com/cs9527h/Rikkahub-M/pull/199) 的 `b127aac4f6d7e5b89a7b3c59adfd2c578d8b4a82` | 追加 RM-002 记录时漏了换行，RM-003 失去列表行。格式修复由 [#285](https://github.com/cs9527h/Rikkahub-M/pull/285) 与 [#292](https://github.com/cs9527h/Rikkahub-M/pull/292) 留证。 |

在 GitHub 的 PR 合成合并提交上比较 `HEAD^1` 和 `HEAD`。第一父提交是本次合并实际采用的主线基线。合成合并也可能尚未包含最新 master，合并前仍需核对该基线。

```bash
python3 scripts/ci/plan_acceptance_delta.py HEAD^1 HEAD
```

输出包含两个完整 SHA 和增勾、撤回的任务 ID。同数交换仍会报告两项变化。格式损坏时退出码为 2。PR 预期保留现有勾选时，可加 `--fail-on-withdrawal`，检测到撤回即退出 1。对于证据复核明确要求撤回的 PR，按原始验收条件逐项核对输出。
