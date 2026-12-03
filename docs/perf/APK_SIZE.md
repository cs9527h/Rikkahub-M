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
| 不启用 `-repackageclasses` | `document` 模块按包相对路径读 `cid-*.bin`/`glyphlist.txt`，挪包会静默失效 | 主动放弃这几十 KB |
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

## 5. 复现

```bash
# 本地（需要 Android SDK；有 ndk 依赖时需能跑 CMake）
python3 scripts/ci/apk_size_report.py app/build/outputs/apk/github/release/app-github-release.apk

# 云端（推荐，和基线同配置）
gh workflow run apk-size.yml -R cs9527h/Rikkahub-M --ref master -f note="baseline"
```

门禁单元测试：`python3 -m unittest scripts.test_apk_size_report -v`（11 例）。
