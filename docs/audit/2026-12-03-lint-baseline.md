# Lint 基线（2026-12-03，master `15718840`）

数据来源：CI run `46934737694` 产物中的 `app/build/reports/lint-results-githubDebug.xml`，不是估算。
修复后的数量由 CI 的 `CI-lint-results` 产物与 Job Summary 复核。

## 修复前

| 严重度 | 数量 |
|---|---|
| Error | 0 |
| Warning | 281 |
| Hint | 3 |

### 按规则分类（前 12）

| 规则 | 数量 | 性质 |
|---|---|---|
| `TypographyEllipsis` | 145 | 字符串里的 `...` 应为 `…` |
| `PluralsCandidate` | 37 | 数量文案应改用 `<plurals>` |
| `TypographyDashes` | 26 | 数字区间的 `-` 应为 `–` |
| `UnusedResources` | 17 | 需要确认是否被动态引用 |
| `UseKtx` | 17 | 建议用 KTX 扩展 |
| `IconLauncherShape` | 5 | 启动图标形状（品牌资源，不改） |
| `Typos` | 4 | 拼写 |
| `IconLocation` | 4 | 图标目录（品牌资源，不改） |
| `InlinedApi` | 3 | API 常量内联 |
| `SdCardPath` | 3 | 硬编码路径 |
| `AutoboxingStateCreation` | 3 | 状态创建装箱 |
| `UsableSpace` | 3 | 存储空间 API |

其中 213 条集中在 `strings.xml` 的排印问题，属于可机械修复、不影响行为的一类。

## 本轮修复

1. `TypographyEllipsis`：8 个语言目录共 145 处 `...` → `…`。
2. `TypographyDashes`：数字区间与并列文案的 ` - ` → ` – `（16 处；其余为不带空格的连字符，语义上是范围连接符，保留）。

## 修复后（CI run `47020904040`，同一份 XML 统计）

| 严重度 | 修复前 | 修复后 |
|---|---|---|
| Error | 0 | 0 |
| Warning | 281 | **120** |
| Hint | 3 | 3 |

`TypographyEllipsis` 145 → 0；`TypographyDashes` 26 → 10（剩下的 10 处是不带空格的区间连字符，如 `800-1000`，语义是范围连接符，保留）。
净减少 161 条 warning，没有新增其他规则告警。

## 明确不做的事

- 不添加 `lint.xml` 抑制规则，不提高 `abortOnError` 阈值，不删除检查。
- 不改 `ic_launcher` 与图标目录：这是 RM 品牌资源，用户明确要求保留。
- `UnusedResources` 需要逐个确认是否被反射/动态名称引用，留到下一批，避免误删。
- `PluralsCandidate` 涉及代码里 `stringResource` 的调用方式，需要按语言改文案结构，单独一批处理。

## 后续批次（按收益排序）

1. `PluralsCandidate` 37 条：改成 `<plurals>` 并在调用点用 `pluralStringResource`。
2. `UseKtx` 17 条：`SharedPreferences`、`Uri` 等换 KTX 扩展。
3. `UnusedResources` 17 条：先跑 `lint --check UnusedResources` 并人工确认引用。
4. 剩余零散规则按文件归属合并到对应模块的 PR。
