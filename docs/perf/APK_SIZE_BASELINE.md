# APK 体积基线（RM-073）

本文件记录 **Release 口径**的实测体积与构成，供后续瘦身对比。历史上的 63MB 数字来自
`githubDebug`（不裁剪、39 个 dex），和上架/发布用的 Release 包不是一回事，不能混用。

## 一、口径

| 项 | 值 |
|---|---|
| 变体 | `githubRelease`（`assembleGithubRelease`，双 ABI：arm64-v8a + x86_64） |
| 构建方式 | GitHub Actions `APK size` 工作流（`.github/workflows/apk-size.yml`），release 用一次性自签证书，仅测体积 |
| 报告脚本 | `scripts/ci/apk_size_report.py`（只读 APK，按 zip 条目统计，不需要 SDK） |
| 已发布对照 | Release v1.2.22 的 `Rikkahub-M-1.2.22.apk` = **18,775,600 B** |

## 二、master `5f89488` 实测（CI run `47074462460`，job `144141971453`）

Release APK：**18,839,212 B**（条目未压缩合计 44,150,796 B，压缩后 18,756,717 B；2 个 dex，16,691 个类）

| 分类 | 未压缩 | 压缩后 | 占压缩后 |
| --- | ---: | ---: | ---: |
| dex | 19,612,924 B | 8,820,923 B | 47.0% |
| so | 13,108,864 B | 5,559,705 B | 29.6% |
| other | 3,806,115 B | 2,171,646 B | 11.6% |
| assets | 6,394,906 B | 1,440,776 B | 7.7% |
| res | 1,116,744 B | 722,135 B | 3.9% |
| META-INF | 111,243 B | 41,532 B | 0.2% |

Debug 同轮对照：`app-github-debug.apk` = 63,189,186 B（39 个 dex / 76,134 个类 / dex 占 77.7%）。

### 已核对过的“不是问题”

- **native 调试符号已由 AGP 剥掉**：仓库里 `app/src/main/jniLibs/*/libsimple.so` 是 7.59MB 的未剥离文件，
  进 APK 后只剩 1.58MB（`.debug_*` / `.symtab` 全被移除）。仓库体积大不等于 APK 大。
- **资源裁剪已生效**：Release 里 `res/` 只有 109 个条目、压缩后 722KB；`androidResources.localeFilters`
  已把依赖库的其它语言资源排除。
- **R8 已开启**：`app/build.gradle.kts` 的 `buildTypes.release.optimization { enable = true }`（AGP 9.4.0），
  Release dex 从 Debug 的 137MB 降到 19.6MB。
- **kotlin-reflect 已排除**：`configurations` 里对 RuntimeClasspath 的 exclude，省掉约 0.7MB dex。

### 剩余体积的大头（都在用）

| 条目 | 压缩后 | 用途 |
| --- | ---: | --- |
| `libsqlite3x.so` ×2 | ~1.86 MB | 会话/文件库的 SQLite（含 FTS） |
| `assets/html/mermaid.min.js` | ~0.97 MB | 离线渲染 Mermaid 图 |
| `libink.so` ×2 | ~1.26 MB | 手写画板（`ui/sketch/`，androidx.ink） |
| `libsimple.so` ×2 | ~1.03 MB | 中文分词/拼音 FTS tokenizer |
| `libquickjs.so` ×2 | ~0.78 MB | Workspace JS 运行时 |
| `libproot_exec.so`/`libtermux.so` ×2 | ~0.21 MB | 内置终端（PRoot） |
| `static/assets/mermaid-*.js` | ~0.41 MB | Web 模式的同一套 Mermaid（与 app assets 重复） |
| `resources.arsc` | ~1.10 MB | 9 个语言的字符串与资源表 |

## 三、结论与目标

1. **不通过删功能、砍语言、砍 ABI 来降体积**（用户明确要求保留双 ABI 与全部语言）。
2. 现口径下的目标定为：**Release APK 不超过 19.0 MB**，后续每个 PR 由 `apk-size.yml` 在同一套
   Release 配置下测量；超过目标先查新增依赖/资源，而不是先动裁剪开关。
3. 唯一还有可观收益的结构性选项是 **按 ABI 拆包**（arm64 单包约可省 1.5～2MB），但这会改变下载/更新
   渠道的产物形态，属于产品决策，本次不擅自改。
4. 次要选项（未做）：把 `assets/html/mermaid.min.js` 与 Web 模式的 `static/assets/mermaid-*.js`
   合成一份，预计省 ~0.4MB；需要 web 模式改走同一份资源的路由，属于后续独立任务。

## 四、复现

```bash
# CI（推荐，和发布同口径）
gh workflow run apk-size.yml -f note="<说明>"
# 或本地：先准备 Android SDK 与一次性 keystore（见 .github/workflows/apk-size.yml）
python3 scripts/ci/apk_size_report.py app/build/outputs/apk/github/release/app-github-release.apk
```
