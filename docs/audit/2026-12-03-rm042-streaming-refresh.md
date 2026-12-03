# RM-042 · 主线大附件流式备份复验

[#155](https://github.com/cs9527h/Rikkahub-M/pull/155) 的 [API 35 模拟器任务](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058752201/job/144088625131) 检出 `7d00a81c407b65ae631b3e92be00c4ada9293fe2`。两份归档均含 `LargeBackupStreamingTest#generatedAttachmentRoundTrip` 的明确通过 XML（无失败、错误或跳过）。测试覆盖本地合成附件导出、流式读取约束、暂存不写入实时数据，以及应用恢复后的字节长度和 SHA-256。

| 合成附件 | ZIP 字节 | 导出 / 暂存 / 应用（ms） | 原始归档 |
|---|---:|---:|---|
| 200 MiB | 209,785,452 | 6,745 / 920 / 28 | [XML 与耗时日志](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058752201/artifacts/15697341401) |
| 1 GiB | 1,074,075,635 | 32,244 / 6,115 / 394 | [XML 与耗时日志](https://github.com/cs9527h/Rikkahub-M/actions/runs/47058752201/artifacts/15696532735) |

这些是模拟器单次实测，不代表真机耗时、峰值常驻内存、完整设置/数据库恢复或 WebDAV/S3 远端恢复。原始归档保留 7 天。

这次只退役 #155 的临时草稿分支专用工作流。正式复跑使用 [`rm042-streaming.yml`](../../.github/workflows/rm042-streaming.yml) 的手动触发参数 `rm042_large_backup=true`，执行脚本和测试不变。合并清理前，确认旧分支保护未把临时检查名称 `RM-042 draft synthetic 200 MiB and 1 GiB` 列为必需项。
