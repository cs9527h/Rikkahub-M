# 已合并 PR 的一次性 Android 验收记录

以下工作流只允许仓库内特定 PR 编号和 head 分支执行，在对应 PR 合并后退役。测试源文件仍保留；`daily-build.yml` 和其他共享门禁不变。共享模拟器任务并不自动运行下表的专用测试。

| 验收范围 | 受测 PR head | 验收日志 | XML / HTML 归档 |
|---|---|---|---|
| [#123](https://github.com/cs9527h/Rikkahub-M/pull/123) 删除确认，`ChatMessageDeletionTest` 3/3 | `9a772386` | [47048069269](https://github.com/cs9527h/Rikkahub-M/actions/runs/47048069269/job/144052716353) | [CI-RM-014-delete-confirmation](https://github.com/cs9527h/Rikkahub-M/actions/runs/47048069269/artifacts/15692106147) |
| [#125](https://github.com/cs9527h/Rikkahub-M/pull/125) 跨设备头像引用、缺失头像隔离、纯设置归档恢复记忆，`BackupManagerTest` 指定 3/3 | `24c1c4b2` | [47051795503](https://github.com/cs9527h/Rikkahub-M/actions/runs/47051795503/job/144065298094) | [CI-restore-reference-evidence](https://github.com/cs9527h/Rikkahub-M/actions/runs/47051795503/artifacts/15692834538) |
| [#128](https://github.com/cs9527h/Rikkahub-M/pull/128) PDF 双向导航、失败页退出、无效 PDF 失败态，`ManagedPdfNavigationTest` 3/3 | `1f6e4c29` | [47051740039](https://github.com/cs9527h/Rikkahub-M/actions/runs/47051740039/job/144065113024) | [CI-RM-049-pdf-navigation](https://github.com/cs9527h/Rikkahub-M/actions/runs/47051740039/artifacts/15691964871) |
| [#131](https://github.com/cs9527h/Rikkahub-M/pull/131) 聊天输入区 IME 布局，`ChatComposerInsetsTest` 1/1 | `239adde5` | [47052210851](https://github.com/cs9527h/Rikkahub-M/actions/runs/47052210851/job/144066679767) | [CI-RM-004-chat-ime](https://github.com/cs9527h/Rikkahub-M/actions/runs/47052210851/artifacts/15692579594) |
| [#134](https://github.com/cs9527h/Rikkahub-M/pull/134) 网格背景可见性与恢复渲染，`MeshGradientVisibilityTest` 2/2 | `d6a79b45` | [47052386707](https://github.com/cs9527h/Rikkahub-M/actions/runs/47052386707/job/144067269051) | [CI-RM-008-mesh-background](https://github.com/cs9527h/Rikkahub-M/actions/runs/47052386707/artifacts/15693108671) |

这是 API 35 模拟器上的合成用例结果，不表示真机、完整恢复测试套件或下一版本已验收。归档保留 7 天，过期后仍可用运行记录和链接中的历史代码核对范围。

有 Android 模拟器时可以用 `./gradlew :app:connectedGithubDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=<完整测试类名>` 重跑单类。恢复专项按 [历史脚本](https://github.com/cs9527h/Rikkahub-M/blob/24c1c4b204b1f995ded11264a871170f141c23cc/scripts/ci/run_restore_reference_tests.sh) 的做法，逐个使用 `完整测试类名#方法名` 并在下一次运行前保存 XML，避免逗号列表只执行第一条。
