# 仪器化证据校验：「类跑过」不等于「用例跑全」

- 日期：2026-12-12
- master：`ce2245b75` → 本 PR
- 结论：`verify_android_test_results.py` 增加「按源码 `@Test` 条数核对实际执行数」，一个类少跑用例不再算通过；本 PR 在 CI 里把校验器自己的契约测试也跑起来。

## 1. 之前的口子

旧校验只做两件事：

1. 传入的每个类（或 `类#方法`）在 JUnit XML 里**至少有一条**完成用例；
2. 这条用例没有 `failure` / `error` / `skipped`。

于是一个类声明 9 条 `@Test`、XML 里只落 8 条时，校验仍然通过——少掉的那条没有人跑，也没有人知道。
本次巡检还顺带用真实产物做过全量对账（master `ce2245b75` 的 run `48878036209`）：
81 个已执行类的「源码声明数」与「XML 执行数」**当前完全一致**，说明这条规则现在就能无痛上线。

## 2. 改动

`scripts/ci/verify_android_test_results.py`：

- 新增 `declared_test_count(source_root, class_name)`：按 FQCN 找
  `app/src/androidTest/java/<包名>/<类名>.kt`，用花括号配对取出**类体**，数其中的 `@Test`；
- `verify()` 增加 `source_root` 参数：类形态的 spec 会与源码声明数比对，执行数少于声明数即失败，
  报错文案直接给出「声明 N 条、只记录 M 条」；
- `类#方法` 形态的 spec 不做这项比对（它本来就只期望一条）；包形态的选择器不比对；
- 找不到源码时跳过（防止路径约定变化把别的门禁一起打红）；
- 命令行新增 `--source-root`，默认用仓库内路径，传 `-` 可关闭。

`declared_test_count` 的实现刻意只数类体：同一个文件里若还有别的类、或注释里提到 `@Test`，
都不会算进来。实测 94 个仪器化类里没有任何 `@Test` 出现在注释或字符串里（`grep` 对账为 0）。

## 3. 兼容性验证（真实产物，不是构造数据）

用 master run `48878036209` 下载的四个仪器化作业产物，按 `daily-build.yml` 里每个批次的真实参数
（package + 显式类名清单）跑新版校验：

| 批次 | 用例 | 结果 |
|---|---|---|
| `memory` / `dao` / `schema` / `fts` / `files` / `sync` | 20/3/21/3/25/24 | 通过 |
| `chat-message` | 41 | 通过 |
| `file-guards` / `chat-pages` / `image-guards` / `startup-guards` | 6/16/4/3 | 通过 |
| `layout-guards` / `media-guards` | 16/15 | 通过 |
| `a11y-guards` / `draft-guards` / `adaptive-guards` / `ai-tools` | 18/9/3/2 | 通过 |

合计 19 个批次、229 条显式期望用例全部通过，无一条因为新规则误报。

反向探针（同一份真实 XML）：从 `LargeFontAccessibilityTest` 的 XML 里删掉一条用例后重跑校验

```
Instrumented test evidence failed: me.rerere.rikkahub.ui.a11y.LargeFontAccessibilityTest:
源码声明 9 条 @Test，XML 只记录 8 条执行（少跑的用例等于没人跑）
```

## 4. 守卫测试

新增 `scripts/test_verify_android_test_results.py`（7 项）：声明数只数类体、跑全才通过、
少跑被拒、`类#方法` 不比声明数、关闭开关生效、类缺失仍报错、`failure` 标记仍被拒。
CI 在 `Build, test and lint` 的 “Evidence gate hygiene” 步骤用
`python3 -m unittest scripts.test_verify_android_test_results -v` 强制执行。

## 5. 边界与风险

- `@SdkSuppress(minSdkVersion = N)` 会让方法在低版本设备上被 runner 直接过滤、XML 里没有该用例。
  当前只有 `ManagedFilePreviewDialogTest`（`minSdkVersion = 28`）一处，门禁跑 API 35，不受影响；
  以后若出现高于 35 的 suppress，需要改这条规则而不是绕过它。
- 本 PR 不改产品代码、不改任何断言或等待时长、不删用例；85 项验收状态不变。
