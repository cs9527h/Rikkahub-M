# RM-021 大字号与无障碍：从输入区扩到设置页 / 会话列表 / 聊天页 / 记忆页

日期：2026-12-04
范围：`ui/a11y/AccessibilityPolicy.kt`、`ui/components/ui/CardGroup.kt`、
`ui/pages/chat/ConversationList.kt`、`ui/pages/memory/MemoryCenterPage.kt`、
`app/src/test/.../AccessibilityPolicyTest.kt`、
`app/src/androidTest/.../LargeFontPageCoverageTest.kt`、`rm021-accessibility.yml`

## 之前的状态（#219 覆盖到哪）

`82a6111f4` 引入了 `AccessibilityPolicy`（48dp 命中区域、选项组换行）与
`LargeFontAccessibilityTest`，但范围只到：聊天输入区的发送/更多按钮、模型选择器、
主题页选项组、凭据显示按钮与空态按钮。设置页行、会话列表行、记忆条目这些**整行可点**
的入口没有被纳入；它们的问题也不是同一个：

| 位置 | 问题 |
| --- | --- |
| 会话列表行（`ConversationItem`） | 标题 `maxLines = 1` + `Ellipsis`；行内边距只有 6dp，整行命中高度约 32dp |
| 记忆条目（`MemoryRow`） | 标题 `maxLines = 1`，200% 字号下中文标题只剩十来个字 |
| 设置页行（`CardGroup` 可点项） | 命中高度由 `ListItem` 兜住（≥56dp），但语义里只有一句标题，没有 `Role.Button` |
| 记忆条目（同上，`CardGroup`） | 同上，读屏听不出「可以点」 |

## 改动

1. **`AccessibilityPolicy.titleMaxLines(fontScale, normal = 1, large = 2)`**
   大字号（≥ 150%，沿用已有的 `STACKED_CHOICE_FONT_SCALE` 断点）时放宽标题行数，
   默认字号保持原来的单行密度；`normal/large` 都为 0 时也不会低于 1 行。
2. **会话列表行**：加 `Modifier.minimumTouchTarget()`（视觉不变，命中高度补到 48dp），
   标题改用 `titleMaxLines(fontScale)`；`ConversationItem` 由 `private` 改为 `internal`，
   让 instrumented 用例能直接渲染生产组件。
3. **记忆条目**：标题改用 `titleMaxLines(fontScale, large = 3)`；`MemoryRow` 同样改为
   `internal`。
4. **`CardGroup` 可点行**：`clickable` 之后补 `semantics { role = Role.Button }`，
   读屏会把整行念成按钮，而不是「可点击区域」。
5. **门禁**：`rm021-accessibility.yml` 路径过滤补上上述组件与 `app/src/test/.../a11y/**`；
   `A11Y_TEST_CLASS` → `A11Y_TEST_CLASSES`（两个类一起跑），判定改为逐类要求
   `LargeFontAccessibilityTest` + `LargeFontPageCoverageTest` 的全部用例通过。

## 用例

`AccessibilityPolicyTest`（JVM，新增 3 例）：默认字号单行、150% 起放宽、行数不会低于 1。

`LargeFontPageCoverageTest`（API 35 模拟器，5 例）：

| 用例 | 断言 |
| --- | --- |
| `conversationRowMeetsTheTouchTargetAndAnnouncesItselfAsAButton` | 会话列表整行命中 ≥48dp，语义 `Role.Button` |
| `conversationTitleWrapsInsteadOfEllipsizingAtTwoHundredPercent` | 200% 字号下长标题文字高度 ≥ 短标题 1.7 倍（换行，不是被省略号截成一行） |
| `memoryRowMeetsTheTouchTargetAndWrapsAtTwoHundredPercent` | 记忆条目命中 ≥48dp + `Role.Button` + 标题换行 |
| `settingRowsMeetTheTargetAndWrapLongLabelsAtTwoHundredPercent` | 设置页行命中 ≥48dp + `Role.Button` + 标题换行 |
| `chatComposerActionsStayLabelledAndLargeAtTwoHundredPercent` | 200% 字号下发送 / 更多按钮仍有 `contentDescription` 且命中 ≥48dp |

判定手法说明：Compose 的语义文本不受省略号影响（`Text` 的语义仍是完整字符串），
所以「没被截断」不能靠文本比较，只能量**排版结果**。这里把同一组件的短标题与长标题放在
同一次合成里（同一 fontScale、同一宽度），长标题若仍被限制成一行，其文字高度与短标题相同；
换行后高度翻倍。阈值取 1.7 倍，留出行高取整的余量。

## 判定入口（补记：三合一跑法实测只执行了第一个类）

把两个类用逗号塞进一次 `-Pandroid.testInstrumentationRunnerArguments.class` 时，
AGP 只把第一个类名交给 AndroidJUnitRunner：首次真跑（run 47280628150 / job 144865068645）
`CONNECTED_TEST_EVIDENCE cases=9 failed=0`——正好只有 `LargeFontAccessibilityTest` 的 9 条，
`LargeFontPageCoverageTest` 一条都没跑，证据步骤报
`required case or class not executed: me.rerere.rikkahub.ui.a11y.LargeFontPageCoverageTest`。
静默漏跑比判红更危险，所以改成逐类执行：

- 新增 `scripts/ci/run-rm021-accessibility.sh`：按 `A11Y_TEST_CLASSES` 逐类跑
  `:app:connectedGithubDebugAndroidTest`，每类结束后把 `androidTest-results`/`reports`
  归档进 `rm021-evidence/androidTest-results/<类名>/`（后一次 Gradle 调用会重写 outputs，必须先归档）；
- workflow 的 emulator `script:` 变成单行调用该脚本，证据步骤校验归档目录
  `rm021-evidence/androidTest-results`，判定仍是两个类全部用例 passed；
- 新增 `scripts/test_rm021_accessibility_gate.py`（4 例，纯 Python）：禁止整串类名进 `-P`、
  要求脚本逐类传参并归档、类清单与两个测试源码一一对应、证据步骤不接受 `|| true`。

## 证据

- `python3 -m pytest scripts -q`：321 passed；5 failed 全部来自
  `scripts/test_chat_window_shared_classpath.py`，在未改动的 `origin/master` 检出上实测同样 5 failed。
- 仪器化用例的实际结论以本 PR 的 `RM-021 accessibility evidence` 运行结果为准；
  本地没有 JDK / Android SDK，无法在手机上编译或运行 instrumented 测试。

## 证据边界（如实标注）

- 覆盖的是**组件级的自动化语义断言与排版断言**：命中区域、`role`、`contentDescription`、
  200% 字号下的换行结果。**不是** TalkBack 真机人工验收：焦点顺序、朗读文案语气、
  手势导航与读屏组合下的实际体验仍需人工过一遍。
- 「主要控件」指上述四类入口：设置页行、会话列表行、聊天输入区动作、记忆条目。
  页面里的次级控件（下拉菜单项、对话框按钮）本次没有逐个断言。
- 200% 字号用 `LocalDensity` 覆盖 `fontScale` 模拟，不是真的改系统「字体大小」设置；
  系统级字体缩放与显示大小叠加的极端组合未覆盖。
- 没有改任何断言口径去迁就组件：48dp 与「换行」两条要求保持原样，不达标改的是组件。
