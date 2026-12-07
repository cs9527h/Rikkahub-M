# APK 体积实测与瘦身结论（RM-073）

本文件记录 2.0.0 周期内的 APK 体积基线、构成分析和「还能不能继续瘦」的判断依据。
数字全部来自 `apk-size.yml` 的真实构建产物，用 `scripts/ci/apk_size_report.py` 统计，
不是估算。

## 1. 测量方法

- 工作流：`.github/workflows/apk-size.yml`，同一份代码同时构建 `assembleGithubDebug`
  与 `assembleGithubRelease`（同 ABI `arm64-v8a` + `x86_64`、同签名配置、同 R8 规则）。
- release 没有正式密钥时用一次性自签证书（`measure-only`），只用于量体积，产物不上架。
- 报告口径：APK 文件字节数 + 按 `dex / so / res / assets / META-INF / other` 分类的
  未压缩与压缩后字节数；DEX 另给每个 dex 的类数量。
- 体积门禁：`docs/perf/apk-size-baseline.json` 记录同变体基线，release 增长超过 2%
  直接让 CI 失败。合理增长必须在同一个 PR 里更新基线文件，让变化可审阅。

## 2. 基线（2026-12-04，`master` @ `8785b2a58`）

| 变体 | 文件大小 | dex（压缩后） | so | assets | res | other | DEX 类数 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| githubRelease | 18,890,454 B（18.02 MiB） | 8,885,101 B / 47.2% | 5,559,705 B / 29.5% | 1,437,691 B / 7.6% | 722,135 B / 3.8% | 2,185,310 B / 11.6% | 16,785 |
| githubDebug | 64,067,590 B（61.10 MiB） | 49,660,367 B / 77.8% | 6,045,091 B / 9.5% | 1,667,086 B / 2.6% | 3,598,808 B / 5.6% | 2,845,659 B / 4.5% | 77,689 |

来源：[apk-size.yml 运行 47147873160](https://github.com/cs9527h/Rikkahub-M/actions/runs/47147873160)，
提交 `8785b2a5829e9907f9d597582857f79df3ed5df9`，github 渠道、双 ABI、一次性自签测量证书。

release 的 `res` 只有约 0.7 MB：`androidResources.localeFilters` 把依赖库语言收到 app
自己翻译过的 9 个语言，`res` 已经不构成体积问题。debug 体积大是因为不混淆、39 个 dex，
不是发布形态，不作为瘦身目标。

## 3. 已生效的瘦身项（前几轮已合入，此处只做基线确认）

| 项 | 依据 | 效果口径 |
| --- | --- | --- |
| R8 + `proguard-android-optimize.txt` + `-allowaccessmodification` | `app/build.gradle.kts` release `optimization`、`app/proguard-rules.pro` | release dex 16,785 类（debug 77,689 类） |
| 启用 `-repackageclasses 'o'`（2026-12-04 起） | 旧阻塞点「持久化多态判别符」已消除（见第 6 节）；document 模块的资源走绝对 classpath 路径 `RESOURCE_DIR`，挪包不影响 | 同 commit A/B 实测 −10,252 B |
| 排除 `kotlin-reflect` | 只由 ktor-server-core 传递引入，运行时用不到 | 约 0.7 MB dex |
| 排除 BouncyCastle `pqc/crypto/picnic` 查找表 | JSch 用不到 | 约 1.2 MB 未压缩 |
| 语言裁剪 + `generateLocaleConfig` | `androidResources.localeFilters` | res 3.8% |
| 排除 jar 索引 / GraalVM native-image / AAR version 文件 | `packaging.resources.excludes` | META-INF 0.2% |

## 4. 逐项核对：还有哪些「看起来能省」其实省不到

对 release APK 解包逐条目核对（不是凭经验判断）：

| 候选 | 实际数据 | 结论 |
| --- | --- | --- |
| `.so` 里的调试符号 | `libsqlite3x.so`/`libsimple.so`/`libproot_exec.so` 节表只有 `.dynsym`/`.rodata`/`.text`，**没有 `.symtab`/`.debug_*`** | AGP 已剥离，无可再省 |
| `assets/html/mermaid.min.js`（3.57 MB 未压缩） | `Mermaid.kt:213` 通过 `WEB_VIEW_ASSET_URL/html/mermaid.min.js` 本地加载，离线渲染依赖它 | 删掉会破坏 Mermaid 图表 |
| `static/assets/mermaid-*.js`（1.35 MB） | web-ui 构建产物，Web 服务的 Markdown 预览用 | 属功能，不删 |
| `assets/models_dev.json`（1.55 MB 未压缩） | 压缩后仅 100 KB，模型目录数据源 | 压缩率已很高，收益 < 0.1 MB |
| `assets/emoji/categories.with.modifiers.min.json`（738 KB） | `EmojiUtils.kt:10` 读取 | 压缩后 49 KB，且属功能 |
| `resources.arsc`（1.16 MB，APK 内不压缩） | 语言裁剪后仍保留 9 个语言的字符串与配置 | 再删语言违反「不删语言」约束 |
| 单 ABI（去掉 `x86_64`） | 计划书要求保留双 ABI | 禁止为体积牺牲设备支持 |
| `useLegacyPackaging=false`（不压缩 so） | 现在 so 13.1 MB 未压缩 / 5.5 MB 压缩；关掉会把压缩后的 so 直接塞进 APK | 体积反而变大，不采纳 |

结论：release 18.02 MiB（18,890,454 B）的构成里，dex 与 so 都是功能必需，剩下能省的部分都已在前面几轮
做过；继续压体积只能靠删语言、删 ABI 或删功能，全部与计划书的硬性约束冲突。
因此本轮的目标不是「再小一点」，而是**把体积固定在可审阅的基线上，并用 CI 门禁防止回退**。

## 5. RM-073 本轮实测（2026-12-04，`-repackageclasses` + 判别符兼容）

### 5.1 同 commit A/B

`-repackageclasses 'o'` 之前因为「持久化多态判别符会随全限定名漂移」被禁用。本轮先清掉这个阻塞点，
再做同 commit（`b36d1f6ba`）的 A/B：两条分支只差这一行规则，其余源码一致。

| 分支 | 构建 | release APK | dex（压缩后） | DEX 类数 |
| --- | --- | ---: | ---: | ---: |
| `perf/rm073-apk-size`（开启 repackage） | [47279058081](https://github.com/cs9527h/Rikkahub-M/actions/runs/47279058081) | **19,153,438 B** | 8,946,364 B | 16,903 |
| `measure/rm073-no-repackage`（关闭 repackage） | [47283363997](https://github.com/cs9527h/Rikkahub-M/actions/runs/47283363997) | 19,163,690 B | 8,955,690 B | 16,908 |
| 差值 | | **−10,252 B（−10.0 KiB，−0.05%）** | −9,326 B | −5 |

结论：这条规则的真实收益只有约 10 KiB，与「几十 KB」的预期同一个量级但更小，**不足以**影响达标判断。
A/B 两侧 `assets / so / res / other` 完全一致，差异全在 dex，说明它只动了常量池里的类描述符。

### 5.2 判别符兼容怎么保证的

判别符是**数据兼容契约**，不是实现细节：

1. `data/model/Avatar.kt` 的三个子类补了 `@SerialName("me.rerere.rikkahub.data.model.Avatar.X")`
   （历史默认全限定名），其余 17 个落库 / 进备份的多态层级（`UIMessagePart`、`ProviderSetting`、
   `SearchServiceOptions`、`TTSProviderSetting`、`ASRProviderSetting`、`MediaGeneration*`、
   `McpServerConfig`、`LocalToolOption`、`BuiltInTools`、`InputSchema`、`PromptInjection`、
   `ToolApprovalState`、`UIMessageAnnotation`、`StreamChunk`）原本就逐个写了 `@SerialName`。
2. `AvatarSerializationCompatTest`（JVM）钉住三件事：编码出的判别符仍是历史字符串、
   **旧版本写出的 JSON（判别符是全限定名）仍能解出分支**、新写出的 JSON 再读回一致。
3. 从**真实 release 产物**里验证：`classes.dex` 中仍能找到
   `me.rerere.rikkahub.data.model.Avatar.Dummy/Emoji/Image` 三个字面量，
   说明 R8 repackage 没有改动这些字符串，旧 DB / 备份的判别符依旧命中。
4. `scripts/check_polymorphic_serial_names.py`（含契约测试）在有人新增多态子类却忘写
   `@SerialName` 时直接失败，避免这条红线被再次踩到。

### 5.3 距离 19.0 MB 还差多少，以及为什么不再有安全空间

目标 19.0 MB = 19,000,000 B；本轮产物 19,153,438 B，**超出 153,438 B（约 0.8%）**。
逐个条目核对（下面每个数字都是 APK 里的压缩后字节，不是估算）：

| 条目 | 压缩后 | 能否再省 |
| --- | ---: | --- |
| `classes.dex` + `classes2.dex` | 8,946,364 | 已是 R8 混淆 + repackage 后的结果；再省只能删功能或关掉 null 断言/行号表，属行为与可诊断性取舍，不在本轮范围 |
| `lib/*/libsqlite3x.so`、`libink`、`libsimple`、`libquickjs`、`libtermux`、`libgraphics-core` 等（双 ABI） | 5,559,705 | 单 ABI = 删设备支持（禁止）；so 已无可剥调试段 |
| `resources.arsc`（不压缩存储） | 1,357,476 | 由 9 个语言 × 字符串/配置构成，删语言违反约束 |
| `assets/html/mermaid.min.js` | 974,841 | `Mermaid.kt:213` 本地加载，删了 Mermaid 图就没了 |
| `static/assets/*`（web-ui 产物，含 workbench chunk 412,742、KaTeX 字体约 250 KB） | 约 900,000 | 属内嵌 Web 服务功能 |
| `assets/icons/*`、`res/zy.ttf`（JetBrains Mono）、`res/*.mp3`（ASR 提示音/通知音） | 约 480,000 | 都是功能资产 |
| `assets/models_dev.json` | 102,641 | 压缩率 15:1，字段已按消费方裁剪过 |
| `me/rerere/document/pdf/cid-*.bin`、`glyphlist.txt` | 约 150,000 | PDF 文本提取要用的映射表 |

`docs/OPTIMIZATION_PLAN.md` 的硬性约束（不拆 ABI、不删语言、不删功能/许可）把可省空间压到 0，
**本轮达不到 19.0 MB，缺口 153,438 B（repackage 已包含在内）**。要继续压只能由产品决策改约束。

## 6. 复现

```bash
# 本地（需要 Android SDK；有 ndk 依赖时需能跑 CMake）
python3 scripts/ci/apk_size_report.py app/build/outputs/apk/github/release/app-github-release.apk

# 云端（推荐，和基线同配置）
gh workflow run apk-size.yml -R cs9527h/Rikkahub-M --ref master -f note="baseline"
```

门禁单元测试：`python3 -m unittest scripts.test_apk_size_report -v`（11 例）。

## 2.3.1 正式版实测（2026-12-07 记录）

| 项目 | 值 |
| --- | --- |
| 产物 | `Rikkahub-M-2.3.1.apk`（universal，arm64-v8a + x86_64） |
| 字节数 | 19,715,989 B |
| SHA-256 | `e7666312b758c269cb3f07a7bf21ee20265b7c72c309da5786362fb44b81e0f3` |
| 来源 | release.yml run https://github.com/cs9527h/Rikkahub-M/actions/runs/47761088548 的签名产物 |
| 相对基线 | `docs/perf/apk-size-baseline.json`（2.1.0：19,438,521 B）+1.43%，仍在 2% 容忍度内 |

本轮没有新增依赖或资产，体积变化只来自每日一句的量表/去重代码、媒体自定义请求头、Kimi 搜索服务与上游三处移植（合计约 +1.4%），没有触发 25 MB 上限。基线仍未指到最新正式版：下次发版前应把 `apk-size-baseline.json` 重新指向 2.3.1，否则门禁比较的又是两代之前的构建管线。

## 2.3.2 正式版实测（2026-12-07 记录）

| 项目 | 值 |
| --- | --- |
| 产物 | `Rikkahub-M-2.3.2.apk`（universal，arm64-v8a + x86_64） |
| 字节数 | 19,717,577 B（较 2.3.1 的 19,715,989 B +1,588 B） |
| SHA-256 | `cc0605f34457c4989aedb484fd1f70f8775f9101fef5ea7afdefa67fac5c2e94` |
| 来源 | release.yml run https://github.com/cs9527h/Rikkahub-M/actions/runs/47794057165 的签名产物 |
| 相对基线 | `docs/perf/apk-size-baseline.json`（2.1.0：19,438,521 B）+1.44%，仍在 2% 容忍度内 |

本轮没有新增依赖或资产，+1,588 B 来自元信息块的重排与新增测试资源。基线仍未指到最新正式版：下次发版前应把 `apk-size-baseline.json` 指向 2.3.1 或 2.3.2。

## 2.3.3 正式版实测（2026-12-07 记录）

| 项目 | 值 |
| --- | --- |
| 产物 | `Rikkahub-M-2.3.3.apk`（universal，arm64-v8a + x86_64） |
| 字节数 | 19,720,037 B（较 2.3.2 的 19,717,577 B **+2,460 B，+0.012%**） |
| SHA-256 | `b1b3e8ecb216e220d2868f5208daa9a5f1de7cc55c8ce558f368427b6140e969` |
| 来源 | release.yml run https://github.com/cs9527h/Rikkahub-M/actions/runs/47817453581 的签名产物（tag `v2.3.3` → `0044990b0`） |
| 相对 2.1.0 基线 | 19,438,521 B → **+281,516 B，+1.45%**，仍在 2% 容忍度内 |

本轮只把正文块从单槽 `Box` 换回竖排 `Column`，并新增一处规格字段与两个测试类；+2,460 B 主要是新增的
`ChatMessageReasoningOverlapTest` / `ChatMessageContentFlowContractTest` 方法数与常量，未新增依赖或资产。

同时把 `docs/perf/apk-size-baseline.json` 重指到 2.3.3（`0044990b0` 的签名产物），
自校验输出 `release：19,720,037 B → 19,720,037 B（+0 B，+0.00%，上限 20,114,437 B，容忍 2.0%）` ✅。
2.3.1 / 2.3.2 两版漏掉了这次重指，导致 2.3.3 的增长一直被按 2.1.0 的口径计算。

## 2.3.4 正式版实测（2026-12-08 记录）

| 项目 | 值 |
| --- | --- |
| 产物 | `Rikkahub-M-2.3.4.apk`（universal，arm64-v8a + x86_64） |
| 字节数 | 19,721,225 B（较 2.3.3 的 19,720,037 B **+1,188 B，+0.006%**） |
| SHA-256 | `315b2e8d2af1d16508b8e1c7807dcaa99501eea9cea8ba637adfc76228473c57` |
| 来源 | release.yml run https://github.com/cs9527h/Rikkahub-M/actions/runs/47887021707（tag `v2.3.4` → `5b96f05eb`） |
| 相对 2.1.0 基线 | 19,438,521 B → **+282,704 B，+1.45%**，仍在 2% 容忍度内 |

本轮是纯逻辑改动（时间候选表 + 宽度选档），没有新增依赖、资产或图片；增长主要来自新增的三个测试类与方法。
`docs/perf/apk-size-baseline.json` 同步重指到 2.3.4（自校验 +0 B）。
