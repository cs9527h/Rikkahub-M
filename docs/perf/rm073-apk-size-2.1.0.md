# RM-073 APK 体积实测与归因（2.1.0）

日期：2026-12-05
仓库：`cs9527h/Rikkahub-M`，基线提交 `0cd804d684d85abd8116b773687763e39a64bb9f`（`origin/master`）
口径：对**真实 Release APK** 做只读拆解；不拆包重打包、不删语言 / ABI / 功能、不估算 method-level 体积。
本机无 Android SDK / aapt2 / dexdump，分类统计用纯 Python `zipfile` 读 `ZipInfo.file_size` /
`compress_size`；DEX 类数用仓库脚本 `scripts/ci/apk_size_report.py` 的 DEX 解析器读取，
不编造方法级数字。

## 1. 结论速览

验收口径（2026-12-05 用户批准）：通用双 ABI APK ≤ 19.5 MB，且相对上一版 v2.0.0 涨幅 ≤ 3% 且可解释；
不拆包、不砍离线能力 / 语言 / ABI。

| 判定项 | 阈值 | 2.1.0 实测 | 结论 | 余量 |
| --- | ---: | ---: | --- | ---: |
| ≤ 19.5 MB（十进制，19,500,000 B） | 19,500,000 B | 19,438,521 B | **满足** | 61,479 B（0.32%） |
| ≤ 19.5 MiB（19.5 × 1048576） | 20,447,232 B | 19,438,521 B | **满足** | 1,008,711 B（4.93%） |
| 相对 v2.0.0 涨幅 ≤ 3% | 19,689,218 B（19,115,746 × 1.03） | 19,438,521 B（**+1.689%**） | **满足** | 250,697 B |

增量归因：相对 v2.0.0 增加 **322,775 B（+1.689%）**，其中 dex +242,109 B（压缩后）、
`resources.arsc` +69,380 B、assets +9,426 B，原生库（so）**零增长**，res 基本持平。
增量对应本周期合入的反馈中心、技术诊断采集、记忆检索、预制 Skills 等功能代码与其界面字符串，
归因可解释（见第 4 节）。

**无损可落地的新增配置项：无。** 现有构建配置在前几轮已收敛；剩余重复条目要么受发布合规约束，
要么属于依赖资源，不能靠改构建配置无损去除（见第 7 节）。

## 2. 数据来源与校验

| 版本 | 文件 | 磁盘字节 | SHA-256 | 来源 |
| --- | --- | ---: | --- | --- |
| 2.1.0 | `Rikkahub-M-2.1.0.apk` | 19,438,521 | `72d5b971e90b617b5ddb42ba3d7e60481e6de22987892510e87c45ead3c31593` | Release tag `v2.1.0` 资产；与发布包内 `SHA256SUMS.txt` 一致；另经 `https://8.133.167.195/updates/Rikkahub-M-2.1.0.apk` 下载复核，字节数一致 |
| 2.0.0 | `Rikkahub-M-2.0.0.apk` | 19,115,746 | `8f10f9b3f98d01303eaedecec03cafc9e02c675371a95512e29a322733260a3f` | Release tag `v2.0.0` 资产；与发布包内 `SHA256SUMS.txt` 一致 |

校验方式：

```bash
sha256sum Rikkahub-M-2.1.0.apk   # 72d5b971…31593
sha256sum Rikkahub-M-2.0.0.apk   # 8f10f9b3…260a3f
```

## 3. 2.1.0 静态拆解（全部来自真实 APK）

### 3.1 总量与分类汇总

- 磁盘大小：**19,438,521 B**；条目数：**294**
- 条目未压缩合计：45,282,391 B；条目压缩后合计：19,376,259 B
- zip 中央目录 + 本地文件头开销：19,438,521 − 19,376,259 = **62,262 B**

| 分类 | 压缩后 (B) | 未压缩 (B) | 条目数 | 占压缩后 |
| --- | ---: | ---: | ---: | ---: |
| `classes*.dex` | 9,159,285 | 20,450,632 | 3 | 47.3% |
| `lib/<abi>/*.so` | 5,559,705 | 13,108,864 | 26 | 28.7% |
| `assets/` | 1,451,579 | 6,418,502 | 78 | 7.5% |
| `resources.arsc` | 1,417,464 | 1,417,464 | 1 | 7.3% |
| 其他（`static/` web 产物、PDF 映射表、BC 文案、Manifest 等） | 1,013,518 | 2,606,408 | 45 | 5.2% |
| `res/` | 722,169 | 1,116,928 | 109 | 3.7% |
| `META-INF/` | 40,114 | 109,586 | 24 | 0.2% |
| `kotlin/` | 12,425 | 54,007 | 8 | 0.1% |
| **条目合计** | **19,376,259** | **45,282,391** | **294** | 100% |

对账：各类压缩后之和 19,376,259 B + zip 开销 62,262 B = 19,438,521 B，与磁盘字节一致。
`resources.arsc` 以 `compress_type=0`（不压缩）存储，压缩后 = 未压缩。

### 3.2 DEX 明细

| DEX | 未压缩 (B) | 压缩后 (B) | 类数 |
| --- | ---: | ---: | ---: |
| `classes.dex` | 6,686,760 | 3,100,919 | 5,438 |
| `classes2.dex` | 13,247,276 | 5,830,469 | 11,439 |
| `classes3.dex` | 516,596 | 227,897 | 301 |
| **合计** | **20,450,632** | **9,159,285** | **17,178** |

无 dexdump / Android SDK，未提供方法级、字段级拆分；类数来自仓库脚本的 DEX 头解析。

### 3.3 原生库（双 ABI）

ABI：`arm64-v8a` 2,730,350 B（压缩后）、`x86_64` 2,829,355 B，合计 5,559,705 B / 未压缩 13,108,864 B。
无 `armeabi-v7a`。

| 库 | arm64 压缩后 | x86_64 压缩后 | 双 ABI 压缩后 | 双 ABI 未压缩 | 来源归属 |
| --- | ---: | ---: | ---: | ---: | --- |
| `libsqlite3x.so` | 913,625 | 950,997 | 1,864,622 | 3,692,024 | sqlite-android（requery） |
| `libink.so` | 621,845 | 639,716 | 1,261,561 | 2,934,688 | androidx ink brush 原生层（`Java_androidx_ink_brush_*`） |
| `libsimple.so` | 512,798 | 520,711 | 1,033,509 | 3,158,416 | 内置拼音分词器（`app/src/main/jniLibs` 预编译，`simple_tokenizer::PinYin*`） |
| `libquickjs.so` | 375,353 | 395,332 | 770,685 | 1,623,784 | quickjs-kt |
| `libproot_exec.so` | 122,259 | 126,703 | 248,962 | 563,920 | workspace 模块 proot |
| `libtermux.so` | 85,929 | 86,956 | 172,885 | 530,056 | terminal 模块 CMake 构建 |
| `libgraphics-core.so` | 70,005 | 74,315 | 144,320 | 431,440 | androidx graphics surface |
| `libimage_processing_util_jni.so` | 15,588 | 22,752 | 38,340 | 81,944 | androidx.camera.core |
| `libandroidx.graphics.path.so` | 4,386 | 4,614 | 9,000 | 20,856 | androidx.graphics.path |
| `libdatastore_shared_counter.so` | 4,253 | 2,810 | 7,063 | 17,792 | DataStore |
| `libsurface_util_jni.so` | 1,759 | 1,793 | 3,552 | 9,808 | androidx.camera.core |
| `libproot_loader.so` | 1,292 | 1,394 | 2,686 | 36,504 | workspace 模块 proot |
| `libworkspace.so` | 1,258 | 1,262 | 2,520 | 7,632 | workspace 模块原生层 |
| **合计** | **2,730,350** | **2,829,355** | **5,559,705** | **13,108,864** | |

核对结论：APK 内**没有** ML Kit、ffmpeg、pdfium 的 `.so`。Mermaid 是 JS 资产（见 3.5）；
PDF 相关是 `me/rerere/document/pdf/` 下的 CID 字符表 / glyphlist 纯文本映射，不是原生库。

### 3.4 Top 30 条目（按压缩后）

| # | 条目 | 压缩后 (B) | 未压缩 (B) |
| ---: | --- | ---: | ---: |
| 1 | `classes2.dex` | 5,830,469 | 13,247,276 |
| 2 | `classes.dex` | 3,100,919 | 6,686,760 |
| 3 | `resources.arsc` | 1,417,464 | 1,417,464 |
| 4 | `assets/html/mermaid.min.js` | 974,841 | 3,565,102 |
| 5 | `lib/x86_64/libsqlite3x.so` | 950,997 | 1,847,920 |
| 6 | `lib/arm64-v8a/libsqlite3x.so` | 913,625 | 1,844,104 |
| 7 | `lib/x86_64/libink.so` | 639,716 | 1,490,344 |
| 8 | `lib/arm64-v8a/libink.so` | 621,845 | 1,444,344 |
| 9 | `lib/x86_64/libsimple.so` | 520,711 | 1,570,632 |
| 10 | `lib/arm64-v8a/libsimple.so` | 512,798 | 1,587,784 |
| 11 | `static/assets/mermaid-GHXKKRXX-X-YTYZva.js` | 412,742 | 1,354,944 |
| 12 | `lib/x86_64/libquickjs.so` | 395,332 | 833,096 |
| 13 | `lib/arm64-v8a/libquickjs.so` | 375,353 | 790,688 |
| 14 | `classes3.dex` | 227,897 | 516,596 |
| 15 | `res/zy.ttf` | 147,068 | 303,144 |
| 16 | `lib/x86_64/libproot_exec.so` | 126,703 | 289,568 |
| 17 | `lib/arm64-v8a/libproot_exec.so` | 122,259 | 274,352 |
| 18 | `assets/models_dev.json` | 102,641 | 1,553,397 |
| 19 | `lib/x86_64/libtermux.so` | 86,956 | 263,760 |
| 20 | `lib/arm64-v8a/libtermux.so` | 85,929 | 266,296 |
| 21 | `assets/icons/sta1n.png` | 78,479 | 78,479 |
| 22 | `lib/x86_64/libgraphics-core.so` | 74,315 | 219,048 |
| 23 | `lib/arm64-v8a/libgraphics-core.so` | 70,005 | 212,392 |
| 24 | `assets/icons/juhenext.png` | 62,111 | 62,111 |
| 25 | `res/UV.mp3` | 60,672 | 60,672 |
| 26 | `static/assets/entry.client-ykuVUMf8.js` | 58,946 | 186,729 |
| 27 | `static/assets/input-DB4boOrb.js` | 55,617 | 174,799 |
| 28 | `assets/emoji/categories.with.modifiers.min.json` | 49,780 | 738,579 |
| 29 | `static/assets/index-DA3N0fFE.js` | 42,785 | 127,361 |
| 30 | `assets/PublicSuffixDatabase.list` | 42,484 | 132,737 |

### 3.5 资产明细（assets / static-web / 字体 / 音频）

**`assets/`（压缩后 1,451,579 B / 未压缩 6,418,502 B，78 项）**

| 子类 | 压缩后 (B) | 说明 |
| --- | ---: | --- |
| `assets/html/mermaid.min.js` | 974,841 | Mermaid 离线渲染脚本，WebView 本地加载 |
| `assets/models_dev.json` | 102,641 | 模型目录数据源（未压缩 1,553,397 B，压缩率约 15:1） |
| `assets/icons/*.png`（8 个） | 176,114 | 提供商/入口图标（`sta1n.png` 78,479、`juhenext.png` 62,111、`ling.png` 23,198 等；PNG 存储不二次压缩，压缩后 = 未压缩） |
| `assets/icons/*.svg` | 49,181 | 提供商 SVG 图标 50 个 |
| `assets/emoji/categories.with.modifiers.min.json` | 49,780 | Emoji 分类表（未压缩 738,579 B） |
| `assets/PublicSuffixDatabase.list` | 42,484 | 域名后缀表 |
| `assets/updates.json` | 23,867 | 自更新元数据 |
| `assets/dexopt/baseline.prof` + `.profm` | 17,113 | Baseline Profile |
| `assets/presets/`（catalog.json + 10 个 `SKILL.md`） | 约 9,426 | 预制 Skills 清单与说明 |
| 其余（markdown、html、`.prof` 等） | 余量 | 内置技能文档、页面模板 |

**`static/`（内嵌 Web 服务前端构建产物，32 项，压缩后 865,440 B / 未压缩 2,289,804 B）**

- JS 合计 577,416 B（压缩后）：workbench mermaid chunk 412,742、`entry.client` 58,946、`input` 55,617、
  `index` 42,785 等；CSS 合计 28,853 B；KaTeX woff2 字体合计 256,291 B；其余为 favicon / html / manifest。
- Mermaid 相关三处合计压缩后 1,398,082 B：`assets/html/mermaid.min.js` 974,841 +
  `static/assets/mermaid-*.js` 412,742 + `static/assets/mermaid-*.css` 10,499。两处 JS 分别服务
  WebView 离线渲染与内嵌 Web 服务预览，不是同一份文件的重复打包。

**`res/`（压缩后 722,169 B / 未压缩 1,116,928 B，109 项）**

- 字体 22 个 `.ttf`：压缩后 456,271 B / 未压缩 820,124 B；其中 `res/zy.ttf`（JetBrains Mono）147,068 B，
  其余 20 个来自依赖库（排版/公式字体），仓库源码自带字体仅 `google_sans_flex.ttf`、`jetbrains_mono.ttf`。
- 提示音 4 个 `.mp3`：压缩后 144,402 B（`UV.mp3` 60,672、`xu.mp3` 41,472、`XM.mp3` 28,416、`kw.mp3` 13,842）。
- 图片 27 个 `.png` + 3 个 `.webp`；XML 53 个（布局 / 矢量图 / 图标描述）。

**PDF 文本提取映射表（`me/rerere/document/pdf/`，7 项，压缩后 128,658 B / 未压缩 196,152 B）**：
`cid-CNS1/GB1/Japan1/Korea1.bin`、`glyphlist.txt`、`core14-widths.txt`、`texglyphs.txt`。

### 3.6 重复条目（按解压后 MD5 归组）

| 组 | 份数 | 组内压缩后 (B) | 冗余压缩后 (B) | 备注 |
| --- | ---: | ---: | ---: | --- |
| `META-INF/androidx/*/LICENSE.txt`（10 份相同文本） | 10 | 35,630 | 32,067 | 见第 7 节合规约束 |
| `res/` 相同 PNG 5 对（`_q.png`/`as.png`、`Lf.png`/`mU.png`、`Em.png`/`Ul.png`、`Yt.png`/`zr.png`、`Me.png`/`QZ.png`） | 10 | 36,668 | 23,829 | 依赖资源，打包期不能按内容去重 |
| `static/assets/c._id-*.js` 与 `home-*.js` | 2 | 234 | 117 | 体积可忽略 |

### 3.7 `resources.arsc` / `META-INF` / `kotlin`

- `resources.arsc`：1,417,464 B，不压缩存储；包含 10 个已过滤语言（`en, ar, de, ja, ko, ko-rKR, ru, th, zh, zh-rTW`）
  的字符串与配置。无 aapt2，未逐条枚举语言条目。
- `META-INF/`：24 项，压缩后 40,114 B。含 10 份 androidx LICENSE.txt、若干三方 LICENSE/NOTICE、
  6 个 `services/` ServiceLoader 注册文件、`version-control-info.textproto` 等。
- `kotlin/`：8 个 `*.kotlin_builtins`，压缩后 12,425 B。

## 4. 2.1.0 相对 2.0.0 的增量归因

### 4.1 分类对比（压缩后 / 未压缩，字节）

| 分类 | 2.0.0 压缩后 | 2.1.0 压缩后 | Δ 压缩后 | 2.0.0 未压缩 | 2.1.0 未压缩 | Δ 未压缩 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| dex | 8,917,176 | 9,159,285 | **+242,109** | 19,813,308 | 20,450,632 | +637,324 |
| lib（so） | 5,559,705 | 5,559,705 | **0** | 13,108,864 | 13,108,864 | 0 |
| assets | 1,442,153 | 1,451,579 | **+9,426** | 6,398,010 | 6,418,502 | +20,492 |
| `resources.arsc` | 1,348,084 | 1,417,464 | **+69,380** | 1,348,084 | 1,417,464 | +69,380 |
| res | 722,172 | 722,169 | −3 | 1,116,928 | 1,116,928 | 0 |
| META-INF | 40,102 | 40,114 | +12 | 109,572 | 109,586 | +14 |
| kotlin | 12,425 | 12,425 | 0 | 54,007 | 54,007 | 0 |
| 其他 | 1,013,516 | 1,013,518 | +2 | 2,606,408 | 2,606,408 | 0 |
| **条目压缩后合计** | **19,055,333** | **19,376,259** | **+320,926** | **44,555,181** | **45,282,391** | +727,210 |
| **磁盘文件** | **19,115,746** | **19,438,521** | **+322,775** | — | — | — |

对账：压缩后条目增量 320,926 B + zip 中央目录/文件头开销增量 1,849 B = 磁盘增量 322,775 B。
DEX：2.0.0 为 2 个 dex / 16,849 类；2.1.0 为 3 个 dex / 17,178 类（**+329 类**），
新增 `classes3.dex`（301 类，227,897 B 压缩后）。

### 4.2 条目级增量

新增条目 18 个，删除 6 个（删除项均为 `META-INF/services/` 注册文件，类名随 R8 repackage 加 `o.` 前缀后改名，
不是功能删减）。压缩后有变化的同名条目：

| 条目 | 2.0.0 压缩后 | 2.1.0 压缩后 | Δ |
| --- | ---: | ---: | ---: |
| `resources.arsc` | 1,348,084 | 1,417,464 | +69,380 |
| `classes.dex` | 3,086,279 | 3,100,919 | +14,640 |
| `assets/updates.json` | 23,043 | 23,867 | +824 |
| `assets/dexopt/baseline.profm` | 733 | 770 | +37 |
| `AndroidManifest.xml` | 5,053 | 5,055 | +2 |
| `res/Eq.xml` | 656 | 653 | −3 |
| `classes2.dex` | 5,830,897 | 5,830,469 | −428 |
| `assets/dexopt/baseline.prof` | 17,227 | 16,343 | −884 |

新增 assets 条目：`assets/presets/catalog.json`（2,179 B）与 10 个预制技能 `SKILL.md`
（weread、study-coach、doc-tools、github-helper、deep-research、data-analysis、code-review、writer、
memory-curator、web-reader）。

### 4.3 功能归因

区间：tag `v2.0.0`（`cba75cad8`）.. `0cd804d68`，共 279 个提交。增量按可核对的合入功能归并：

| 增量来源 | 对应功能（PR / 编号） | 落到体积的位置 |
| --- | --- | --- |
| 应用内反馈中心 + 管理端闭环 | #713、#719、#724、#733（反馈标题/置顶、截图去元数据、请求体上限、列表刷新） | dex（页面/ViewModel/网络层）；arsc（反馈相关界面字符串） |
| 技术诊断采集 | #669、#705、#726、#731（#638：首 Token/生成速度/错误分类/工具成败/帧与内存/崩溃跨进程补报/分页耗时打点、指标去重） | dex（采集点与上报通道）；arsc（诊断页字符串） |
| 记忆检索改进 | RM-033 / RM-038：#682、#691、#696、#699、#709、#716、#717、#721、#727、#729（Embedding 生产路径与有界缓存、批次长度修复、属性-取值门、盲测语料） | dex（检索/缓存/属性判定代码） |
| 预制 MCP/Skills 体系 | #654、#675、#683（合并去重、批量启停、隔离/升级/备份断言） | dex（管理逻辑）；assets（catalog.json + 10 个 SKILL.md，约 9.4 KB 压缩后） |
| 其余 UI 收敛与缺陷修复 | RM-011 等界面收敛、图标/排版微调 | 体积影响并入 dex / arsc，res 持平 |

核对项：

- **so 零增长**：双 ABI 全部 `.so` 字节与 2.0.0 完全一致（5,559,705 B 压缩后），本周期没有引入新原生依赖、
  没有变动 ABI。
- **res 持平**：图片/字体/提示音资源压缩后 −3 B，无新增大资源。
- **arsc +69,380 B**：新功能界面字符串随 10 个已翻译语言打包；未删任何语言。

## 5. 现有构建配置核对（`app/build.gradle.kts` / `gradle.properties`，master @ `0cd804d68`）

| 项 | 现状 | 依据 |
| --- | --- | --- |
| 代码压缩 / R8 | release `optimization { enable = true }`；规则 `proguard-android-optimize.txt` + `proguard-rules.pro`（`-allowaccessmodification`、`-repackageclasses 'o'`） | `app/build.gradle.kts` buildTypes.release |
| R8 fullMode | **自 AGP 8.0 起默认开启**；`gradle.properties` 未设置 `android.enableR8.fullMode`，该属性只能用于关闭，不存在"再打开一档"的收益 | AGP 官方文档；本仓库 AGP 9.4.0 |
| 资源缩减（shrinkResources） | **未显式设置**（AGP 默认关闭）；配置中无 `isShrinkResources = true` | 全仓 kts / properties 检索 |
| 语言过滤 | `androidResources.localeFilters` = `en, ar, de, ja, ko, ko-rKR, ru, th, zh, zh-rTW`；无 `resConfigs` | `app/build.gradle.kts` androidResources |
| ABI | `abiFilters` = `arm64-v8a`, `x86_64`；`useLegacyPackaging = true` | defaultConfig / packaging.jniLibs |
| 打包排除 | `org/bouncycastle/pqc/crypto/picnic/**`、`META-INF/INDEX.LIST`、`META-INF/version-control-info.textproto`、`META-INF/com/android/build/gradle/app-metadata.properties`、`META-INF/native-image/**`、`META-INF/*.version`；LICENSE/NOTICE 按策略保留 | packaging.resources.excludes |
| 依赖裁剪 | `kotlin-reflect` 在 RuntimeClasspath 排除（ktor-server-core 传递引入，运行时用不到） | configurations 块 |

## 6. A/B 实测记录

### 6.1 控制构建（真实 CI，配置未改动）

为核对"线上 APK 是否对应当前 master 配置"，在 CI 上用未改动任何构建参数的分支跑了同一条
`apk-size.yml` 构建链路：

| 项 | 值 |
| --- | --- |
| CI 运行 | [47452840562](https://github.com/cs9527h/Rikkahub-M/actions/runs/47452840562) |
| 分支 / 提交 | `measure/rm073-control` @ `0cd804d684d85abd8116b773687763e39a64bb9f` |
| 触发方式 | `workflow_dispatch`，仅构建测量，未发布、未建 Release、未打 tag |
| CI 结论 | **success** |
| CI 构建 release APK | 19,438,037 B（debug 63,009,707 B，仅对照，不作结论） |
| 与线上 2.1.0 APK 差 | −484 B；分类字节一致：so 5,559,705、res 722,169、META-INF 40,114 完全相同 |

484 B 差异来自签名证书（测量用一次性自签证书 vs 正式发布签名）与 zip 时间戳 / 对齐元数据，
不构成体积口径差异。

### 6.2 未做的变体及原因

| 候选变体 | 是否实测 | 原因 |
| --- | --- | --- |
| `isShrinkResources = true` | **未做 A/B** | 资源缩减依赖 R8 静态引用分析；动态加载 / 按反射名取用的资源可能被误删，需要全套界面回归验证。本任务不具备验证条件，不为凑收益改配置。 |
| 排除 `META-INF/**/LICENSE*`、`NOTICE*` | **未做 A/B** | 仓库既定策略是"第三方 LICENSE/NOTICE 一律保留"（`app/build.gradle.kts` 打包排除注释）；是否剔除属于发布合规决策，不在体积优化口径内。 |
| 再裁语言（`resConfigs` / 收窄 `localeFilters`） | **未构建，不建议** | 违反"不删语言"红线；测量型数据不作为可采纳建议。 |
| 拆 ABI / 只留单 ABI | **未构建，不建议** | 违反"不砍 ABI / 设备支持"红线。 |
| `android.enableR8.fullMode=true` | 无需构建 | fullMode 自 AGP 8.0 默认开启，显式写 `true` 是 no-op。 |

说明：本周期口径是"实测 + 归因"，不是"优化"。上表未实测的变体不给出收益数字，也不写入建议。

## 7. 无损可选项评估

**可落地的无损新增配置项：无。**

前几轮已落地的收敛（基线确认，不在本轮重复改动）：R8 混淆 + `-allowaccessmodification` +
`-repackageclasses 'o'`、排除 `kotlin-reflect`、排除 BC picnic 查找表、语言过滤、
排除 jar 索引 / GraalVM native-image / AAR version 文件、字体轴裁剪。

静态观察项（仅记录，不构成建议）：

| 观察项 | 冗余压缩后 (B) | 为什么不能无损去除 |
| --- | ---: | --- |
| 10 份相同 androidx LICENSE.txt | 32,067 | 许可文本保留是既定合规策略；剔除需合规复核 |
| 5 对相同 res PNG | 23,829 | 来自依赖资源，AGP 打包期按资源名合并，不能按内容哈希去重；替换资源属功能/视觉改动 |
| 2 个相同 static JS chunk | 117 | 体积可忽略 |

## 8. 复现命令

```bash
# 1) 取真实 Release APK 并校验
curl -kO https://8.133.167.195/updates/Rikkahub-M-2.1.0.apk
sha256sum Rikkahub-M-2.1.0.apk
# 期望：72d5b971e90b617b5ddb42ba3d7e60481e6de22987892510e87c45ead3c31593

gh release download v2.0.0 -R cs9527h/Rikkahub-M --pattern "Rikkahub-M-2.0.0.apk"
sha256sum Rikkahub-M-2.0.0.apk
# 期望：8f10f9b3f98d01303eaedecec03cafc9e02c675371a95512e29a322733260a3f

# 2) 分类统计（仓库脚本，纯 Python，无需 Android SDK）
python3 scripts/ci/apk_size_report.py Rikkahub-M-2.1.0.apk
python3 scripts/ci/apk_size_report.py Rikkahub-M-2.0.0.apk

# 3) 云端对照构建（与基线同链路；只产测量产物，不发布）
gh workflow run apk-size.yml -R cs9527h/Rikkahub-M --ref <branch> -f note="rm073 control"
```

## 9. 口径与边界声明

- 本报告所有体积数字均来自上述两个真实 APK 的逐条 zip 读取，以及 CI 控制构建产物；未使用 debug 体积冒充 release。
- 未拆包重打包、未删语言 / ABI / 功能 / 许可；未打 tag、未触发 `publish_release`。
- 未在真机上验证任何行为；报告不含"真机通过 / 已验证真机"类结论。
- DEX 仅提供总量与类数，未提供方法级拆分（本机无 dexdump / SDK）。
