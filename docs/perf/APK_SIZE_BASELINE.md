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
| `static/assets/mermaid-*.js` | ~0.41 MB | Web UI 共享代码块：含 Streamdown 的 Mermaid 界面及工作台预览代码，不是第二份渲染引擎 |
| `resources.arsc` | ~1.10 MB | 9 个语言的字符串与资源表 |

## 三、结论与目标

1. **不通过删功能、砍语言、砍 ABI 来降体积**（用户明确要求保留双 ABI 与全部语言）。
2. 现口径下的目标定为：**Release APK 不超过 19.0 MB**，后续每个 PR 由 `apk-size.yml` 在同一套
   Release 配置下测量；超过目标先查新增依赖/资源，而不是先动裁剪开关。
3. 唯一还有可观收益的结构性选项是 **按 ABI 拆包**（arm64 单包约可省 1.5～2MB），但这会改变下载/更新
   渠道的产物形态，属于产品决策，本次不擅自改。
4. Mermaid 资产复核：同名 Web 代码块不能当作引擎副本裁掉。没有证据表明合并这两条资产能减小 APK，详见下方产物核对。

## 四、#346 同口径改动前后实测

比较同一 GitHub Actions 体积工作流输出的原始 `app-github-release.apk` 文件字节数（不是下载工件外层 ZIP）。两个 APK 都是 `githubRelease`，ZIP 内均确认保留 `arm64-v8a` 与 `x86_64`。

| 对照 | 构建提交 | 原始 APK | CI 工件 |
| --- | --- | ---: | --- |
| 改动前（直接父提交） | [`b83a3718`](https://github.com/cs9527h/Rikkahub-M/commit/b83a3718be6706a6a8d73236247f6ad3f30d0c60) | 18,901,560 B | [run 47119808355](https://github.com/cs9527h/Rikkahub-M/actions/runs/47119808355/artifacts/15731797174) |
| [PR #346](https://github.com/cs9527h/Rikkahub-M/pull/346) 改动后 | [`9ae9563b`](https://github.com/cs9527h/Rikkahub-M/commit/9ae9563b8ca5f19697bd62951b165a6405f724c6) | 18,878,218 B | [run 47122123475](https://github.com/cs9527h/Rikkahub-M/actions/runs/47122123475/artifacts/15732507169) |

净减 **23,342 B（0.12%，以改动前 APK 为分母）**。PR 合并提交为 `c3de832`；表中测量对象是 PR 提交，而非合并后的另一次构建。两次 CI 各用一次性自签证书，仅比较体积；不是正式发布证书、升级验证或 1.3.0 候选包。v1.2.22 正式历史产物 **18,775,600 B** 仍是单列对照，不计入本次前后差值。

## 五、复现

```bash
# CI（推荐，和发布同口径）
gh workflow run apk-size.yml -f note="<说明>"
# 或本地：先准备 Android SDK 与一次性 keystore（见 .github/workflows/apk-size.yml）
python3 scripts/ci/apk_size_report.py app/build/outputs/apk/github/release/app-github-release.apk
```

## 六、Mermaid 资产产物核对

从 [v2.0.0 正式签名 APK](https://github.com/cs9527h/Rikkahub-M/releases/tag/v2.0.0)（**19,115,746 B**，
SHA-256 `8f10f9b3f98d01303eaedecec03cafc9e02c675371a95512e29a322733260a3f`）读取 APK 内的 ZIP 条目：

| 路径 | 原始字节 | 压缩后字节 | 用途 |
| --- | ---: | ---: | --- |
| `assets/html/mermaid.min.js` | 3,565,102 | 974,841 | 原生 `Mermaid.kt` 通过 WebView 本地资产加载的离线渲染引擎 |
| `static/assets/mermaid-GHXKKRXX-X-YTYZva.js` | 1,354,944 | 412,742 | Vite 生成的 Web UI 共享代码块，含 Streamdown Mermaid 界面及其他界面代码 |

主线 [CI 构建 47278803725 的 Debug 工件 15815377915](https://github.com/cs9527h/Rikkahub-M/actions/runs/47278803725/artifacts/15815377915)
也包含这两个条目。两条未压缩内容的 SHA-256 分别为 `74d7c46dabca328c2294733910a8aa1ed0c37451776e8d5295da38a2b758fb9b`
与 `d6ec746cab7da23370f9531a635ff96b9c62b9d0f296750e52ea909663f46c7a`，各自与正式包中的条目一致。
Debug 工件只用于确认内容归属，不用其体积对比 Release。

`pnpm-lock.yaml` 锁定的 Streamdown 2.5.0 懒加载模块 `dist/mermaid-GHXKKRXX.js` 仅重导出渲染界面组件；
真实渲染依赖调用端提供插件，而 RM Web Markdown 仅提供 CJK 插件。Web 工作台的 Mermaid 预览则在
`workbench-host.tsx` 的 iframe 中从 `https://esm.sh/mermaid@11` 动态导入引擎，未随这个 Web 代码块封装。
将工作台改为从本机资源加载会改变 Web 加载行为，不等于从 APK 移除一个引擎副本。

## 七、字体不是 Release 体积的杠杆（2026-12-04 实测，否定结论）

`app/src/main/res/font/google_sans_flex.ttf` 是 6 轴可变字体，仓库里 **4,153,300 B**，看起来是最大的单文件，
但**它不在 Release APK 里**：

| 证据 | 数字 |
| --- | --- |
| Release APK（`apk-size` run `47317631289`，commit `03b5a33`） | 19,186,450 B |
| 同口径基线（`docs/perf/apk-size-baseline.json`） | 19,153,438 B（+33,012 B，+0.17%） |
| Release 的 `res/` 合计（未压缩 / 压缩） | 1,116,928 B / 722,171 B，**与基线逐字节相同** |
| Release `res/` 里最大的字体条目 | `res/zy.ttf` 303,144 B（= `jetbrains_mono.ttf`），没有 569 KB 级的 `google_sans_flex` |
| Debug 的 `res/`（未压缩） | 6,064,044 B，带 `res/font/google_sans_flex.ttf` |

原因在 `ui/theme/Type.kt`：`Typography = RmTypeScale.applyTo(base)`，所有 `GoogleSansFlex.*` 写法都被注释，
注释写明「字体族保持产品默认……是既有产品决策」。没有活引用，R8 与资源压缩在 Release 里直接裁掉这个字体；
Debug 不裁剪，所以两边的资源体积差 4.9 MB。

推论（避免重复劳动）：

1. **字体实例化、字体子集化都改不动 Release 尺寸**。把 `wdth=100 / GRAD=0 / slnt=0` 固定掉可以把文件降到
   569,380 B（PIL 逐像素对比 400/500/700/900 × opsz 18/57、含字距对与扩展拉丁，除一处 6 像素抗锯齿外零差异），
   但 Release 本来就不到 1 MB，收益是 0。PR #653 因此关闭，结论留在这里。
2. RM-073 的 19.16 MB → 19.0 MB 缺口只能在别处找。Release 当前构成：dex 8,974,844 B（46.9%）、
   so 5,559,705 B（29.1%）、other 2,387,001 B、assets 1,442,181 B、res 722,171 B。
   assets 最大单项仍是 `assets/html/mermaid.min.js`（未压缩 3,565,102 B / 压缩 974,841 B）。
3. 如果产品以后决定恢复 Google Sans，再考虑实例化；门禁 `scripts/ci/check_font_variation.py` 可直接复用。
