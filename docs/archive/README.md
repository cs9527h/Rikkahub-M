# 历史架构文档归档说明

本目录收录的是**历史资料**，描述的是 0.3.x – 0.9.x 时期的 Mate 网关/AstrBot 云聊天架构。该架构已退出当前主线：

- 现行架构见 [`docs/STANDALONE_BACKUP_ONLY.md`](../STANDALONE_BACKUP_ONLY.md)：单一聊天系统、备份/恢复为主，不恢复强制网关或强制备份加密。
- 现行功能与差异见 [`docs/RM_VS_RB.md`](../RM_VS_RB.md)（SHA 于 2026-11-29 更新）。
- 现行质量与优化追踪见 [`QUALITY_LEDGER.md`](../QUALITY_LEDGER.md) 与 [`OPTIMIZATION_PLAN.md`](../OPTIMIZATION_PLAN.md)。

## 已归档（保留原文，仅作追溯）

| 文件 | 历史内容 | 现行替代 |
|---|---|---|
| [`MATE_FORK_MIGRATION.md`](./MATE_FORK_MIGRATION.md) | 从上游 fork 的迁移步骤 | `RM_VS_RB.md` |
| [`MATE_V1_STATUS.md`](./MATE_V1_STATUS.md) / [`MATE_V2_REFACTOR.md`](./MATE_V2_REFACTOR.md) | Mate 网关 v1/v2 状态与重构计划 | 不再适用，网关已退出 |
| [`CLOUD_GATEWAY_CONTRACT.md`](./CLOUD_GATEWAY_CONTRACT.md) | 云网关接口契约 | 不再适用 |
| `CHANGELOG_MATE.md` 的 0.3.x 段落 | 云端聊天/配对历史 | 仅供追溯 |
| [`LEGACY_BUG_FIX_CHECKLIST.md`](./LEGACY_BUG_FIX_CHECKLIST.md) | 早期缺陷清单 | 已修项见 `QUALITY_LEDGER.md` |

> 规则：这些文件**不得**被当作当前功能说明引用，也不应据此恢复已废弃的网关或加密体系。新增文档请写在现行目录，不要把过时结论搬回来。
