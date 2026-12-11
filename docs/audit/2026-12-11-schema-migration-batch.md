# 2026-12-11 仪器化门禁补齐：Room 迁移与 FTS 批次

## 现象

`daily-build.yml` 的 `Instrumented tests` 作业在 master push / dispatch 上只跑固定批次：

- `memory`（`me.rerere.rikkahub.data.ai.memory` 包）
- `dao`（`me.rerere.rikkahub.data.db.dao` 包）
- `page-leak`、`feedback-paging`，以及按路径触发的 `richtext` / `file-catalog` / `message-menu`

`app/src/androidTest` 下 `data/db/migrations`（11 个类、21 个用例）与 `data/db/fts/MessageFtsManagerTest`（3 个用例）不在任何 workflow 或 `scripts/ci/*` 的类/包选择器里：

- 只有 `run_rm_android26_compat.sh` 跑 `FullMigrationMatrixTest`（且只在 API 26 专项作业里）
- 其余迁移用例（`Migration_11_12_Test`、`Migration_30_31_Test`、`Migration_32_33_Test`、`MemoryTwoMigrationTest`、`MemoryTrashMigrationTest`、`MemoryTaskLogMigrationTest`、`MemoryRecallDiagnosticsMigrationTest`、`MemoryFailureColumnsMigrationTest`、`MemoryCandidateScopeMigrationTest`、`MessageMigrationRetentionTest`）自加入仓库起从未在 CI 执行
- `MessageFtsManagerTest` 同理，FTS 检索行为在 CI 无执行证据

结论：**数据库 schema 迁移可以零 CI 执行合入 master**，与 #294 记录的“门禁不覆盖实际用例”属同一类缺口。

## 改动

1. `scripts/ci/run_instrumented_test_batch.sh`：批次白名单增加 `schema`、`fts`，二者与 `memory`/`dao` 一样用 `package` 选择器，避免逗号类列表只命中第一个类的历史坑。
2. `.github/workflows/daily-build.yml`：`Instrumented tests` 作业在 `dao` 批次之后追加两次调用，显式列出 11 个迁移类与 `MessageFtsManagerTest` 作为期望用例，交给 `verify_android_test_results.py` 逐类校验（跳过或缺失都算失败）。

## 判据

- 不新增/不修改任何被测代码，只增加执行面，不放宽任何既有断言。
- 校验方式沿用既有证据脚本：`verify_android_test_results.py` 要求每个传入的类都有 `status=run` 的完成用例，`skipped` 视为失败。
- 触发条件：`data/db/*`、`app/src/androidTest/*` 或 `daily-build.yml` 变更的 PR 会启动模拟器；master push / dispatch 必跑完整批次。

## 未覆盖（保持原状）

`data/files`（`AvatarStorageTest`、`FilesManagerDeleteTest`、`ImageEncodingBoundsTest`）、`data/sync`（`DatabaseBackupTest`）、`stress` 等类仍未纳入常规批次；它们与迁移批次分开评估，避免一次性把作业时长顶到 timeout。
