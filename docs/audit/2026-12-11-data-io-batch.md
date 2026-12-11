# 2026-12-11 仪器化门禁补齐（二）：文件存储与备份/恢复批次

## 现象

接 `2026-12-11-schema-migration-batch.md`，#857 合入后仍有零执行面的用例：

| 类 | 用例数 | 此前 CI 执行 |
|---|---|---|
| `data/files/AvatarStorageTest` | 20 | 无 |
| `data/files/FilesManagerDeleteTest` | 1 | 无 |
| `data/files/ImageEncodingBoundsTest` | 4 | 无 |
| `data/sync/BackupManagerTest` | 17 | 无（仅出现在 `scripts/ci/evidence_targets.py` 的 RM 映射里，不执行） |
| `data/sync/DatabaseBackupTest` | 6 | 无 |
| `data/sync/IndependentInstallBackupRestoreTest` | 1 | 无（同上，仅映射） |

合计 49 例。这几个类覆盖头像落盘、受管文件删除、图片编码边界、备份包读写、跨安装恢复，属 2.4.0 数据安全与 RM-046 跨设备恢复的领域，却从未在 CI 跑过——`evidence_targets.py` 里登记为证据源但不执行，等于证据链缺一环。

`LargeBackupStreamingTest` 已由 `scripts/ci/run-rm042-streaming.sh` 覆盖，本批次不重复纳入。

## 改动

1. `scripts/ci/run_instrumented_test_batch.sh`：批次白名单增加 `files`、`sync`（package 选择器，与 `memory`/`dao`/`schema`/`fts` 一致）。
2. `.github/workflows/daily-build.yml`：`fts` 批次后追加两次调用，显式列出 6 个类作为期望用例，交给 `verify_android_test_results.py` 逐类校验。
3. 本文件作为缺口与判据记录。

## 判据

- 只增加执行面，不修改任何被测代码，不改任何断言。
- `verify_android_test_results.py` 要求每个传入类都有 `status=run` 的完成用例；`failure`、`error`、`skipped` 一律判失败。
- 触发面：`app/src/androidTest/*`、`data/files/*`、`data/sync/*`、`daily-build.yml` 变更的 PR 会启动模拟器；master push / dispatch 必跑完整批次。

## 执行结果（2026-12-11，PR #858 run 48736132003）

- `files` 批次：`cases=25 failed=0 errors=0 assumptions=0`（20 + 1 + 4，逐类 `INSTRUMENTED_TEST_PASSED`）
- `sync` 批次：`cases=25 failed=0 errors=0 assumptions=1`。25 = 17 + 6 + 1 共 24 条实际执行 + `LargeBackupStreamingTest` 1 条由 `assumeTrue("Opt in with rm042_mib=200 or rm042_mib=1024")` 主动放弃——package 选择器会顺带扫到它。该类的真实取证走 `run-rm042-streaming.sh`（RM-042 专项，带 `rm042_mib` 参数），本批次不把它算作执行证据。

## 仍未纳入

`data/repository/MediaCreationRepositoryTest`（7 例）、`ui/a11y/NarrowViewportLayoutTest`、`ui/pages/chat` 下若干布局类（`ChatComposerInsetsTest`、`ChatComposerOcclusionTest`、`ConversationItemAlignmentTest` 等）与 `stress/*`。它们要么属于界面手感类、要么属压力/基准，单独评估，避免把作业顶到 45 分钟上限。
