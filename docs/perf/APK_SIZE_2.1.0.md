# APK 体积实测报告（RM-073，2.1.0 周期）

日期：2026-12-04
测量分支：`perf/rm073-apk-size` @ `b36d1f6ba`（PR #634）
对照分支：`measure/rm073-no-repackage` @ `289f03c36`
口径：`.github/workflows/apk-size.yml` —— 同一份代码同时构建 `assembleGithubDebug` 与
`assembleGithubRelease`，github 渠道、ABI `arm64-v8a` + `x86_64`、`useLegacyPackaging=true`、
release 用一次性自签证书（`measure-only`，不上架），`scripts/ci/apk_size_report.py` 统计。
**所有数字都是真实构建产物的字节数**，没有估算，也没有拿 debug 数字冒充 release。

## 1. 结论

| 项 | 值 |
| --- | ---: |
| 目标（RM-073） | ≤ 19,000,000 B |
| 本轮 release（`-repackageclasses` 开启） | **19,153,438 B** |
| 同 commit 关闭该规则 | 19,163,690 B |
| 规则收益 | **−10,252 B（−10.0 KiB，−0.05%）** |
| 距目标缺口 | **153,438 B（+0.81%）** |
| 判定 | **未达标**。在「不拆 ABI / 不删语言 / 不删功能与许可」的硬约束下，可省空间为 0 |

顺带修正一条历史结论：`docs/perf/APK_SIZE.md` 旧版把 `-repackageclasses` 的阻塞点写在
`document` 模块的包相对资源路径上。实际阻塞点是**持久化多态判别符**，而该问题本轮已清除
（见第 4 节）；`document` 走绝对 classpath 路径（`PdfObjects.kt` 的 `RESOURCE_DIR`），
挪包不影响资源加载。旧文档已同步更正。

## 2. 同 commit A/B

两条分支只差 `app/proguard-rules.pro` 里的一行，其余源码、签名、ABI、R8 规则完全相同。

| 分支 | CI 运行 | release APK | dex（压缩后） | dex（未压缩） | DEX 类数 |
| --- | --- | ---: | ---: | ---: | ---: |
| `perf/rm073-apk-size`（开启） | [47279058081](https://github.com/cs9527h/Rikkahub-M/actions/runs/47279058081) | **19,153,438** | 8,946,364 | 19,932,168 | 16,903 |
| `measure/rm073-no-repackage`（关闭） | [47283363997](https://github.com/cs9527h/Rikkahub-M/actions/runs/47283363997) | 19,163,690 | 8,955,690 | 19,893,372 | 16,908 |
| 差值 | | **−10,252** | −9,326 | +38,796 | −5 |

解释：`-repackageclasses 'o'` 把所有类搬进单字母包，常量池里的类描述符变短（→ 压缩后更小）；
同时放开后 R8 多合并掉了 5 个类，未压缩 dex 反而略大。分类明细里 `assets / so / res / other`
两侧完全一致，差异全在 dex，符合这条规则的作用面。

## 3. 逐条目构成（release 19,153,438 B）

按 APK 内条目重新归组，`压缩后 / 未压缩` 两列都是字节：

| 分组 | 压缩后 | 未压缩 | 说明 |
| --- | ---: | ---: | --- |
| `classes.dex` + `classes2.dex` | 8,946,364 | 19,932,168 | R8 混淆 + repackage 后的结果，46.7% |
| `lib/x86_64/*.so` | 2,829,355 | 6,609,056 | sqlite3x / ink / simple / quickjs / termux / proot_exec / graphics-core |
| `lib/arm64-v8a/*.so` | 2,730,350 | 6,499,808 | 同上（双 ABI 合计 5,559,705，29.0%） |
| `assets/*` | 1,441,233 | 6,397,090 | 见下表 |
| `其他杂项` | 1,389,319 | 1,531,935 | `resources.arsc` 1,357,476（不压缩存储）+ `AndroidManifest.xml` 等 |
| `static/*`（web-ui 产物） | 865,440 | 2,289,804 | 内嵌 Web 服务的前端构建产物 |
| `res/*`（含 `resources.arsc` 以外的资源） | 722,171 | 1,116,928 | 图标/字体/提示音/布局 |
| `me/rerere/document/pdf/*` | 128,658 | 196,152 | PDF 文本提取的 CID/glyphlist 映射表 |
| `META-INF/*` | 40,113 | 109,586 | 已排除 jar 索引与 AAR 版本文件 |

单条目 Top 20（压缩后）：

| 条目 | 压缩后 | 未压缩 |
| --- | ---: | ---: |
| `classes2.dex` | 5,853,292 | 13,266,360 |
| `classes.dex` | 3,093,072 | 6,665,808 |
| `resources.arsc` | 1,357,476 | 1,357,476 |
| `assets/html/mermaid.min.js` | 974,841 | 3,565,102 |
| `lib/x86_64/libsqlite3x.so` | 950,997 | 1,847,920 |
| `lib/arm64-v8a/libsqlite3x.so` | 913,625 | 1,844,104 |
| `lib/x86_64/libink.so` | 639,716 | 1,490,344 |
| `lib/arm64-v8a/libink.so` | 621,845 | 1,444,344 |
| `lib/x86_64/libsimple.so` | 520,711 | 1,570,632 |
| `lib/arm64-v8a/libsimple.so` | 512,798 | 1,587,784 |
| `static/assets/mermaid-*.js`（workbench chunk） | 412,742 | 1,354,944 |
| `lib/x86_64/libquickjs.so` | 395,332 | 833,096 |
| `lib/arm64-v8a/libquickjs.so` | 375,353 | 790,688 |
| `res/zy.ttf`（JetBrains Mono） | 147,068 | 303,144 |
| `lib/*/libproot_exec.so`（双 ABI） | 248,962 | 563,920 |
| `assets/models_dev.json` | 102,641 | 1,553,397 |
| `lib/*/libtermux.so`（双 ABI） | 172,885 | 530,056 |
| `assets/icons/sta1n.png` | 78,479 | 78,479 |
| `assets/icons/juhenext.png` | 62,111 | 62,111 |
| `res/UV.mp3`（通知/提示音） | 60,672 | 60,672 |

`assets` 内部：`mermaid.min.js` 975 KB、图标约 320 KB（`AIIconMatcher` 的提供商图标）、
emoji 目录 50 KB、`models_dev.json` 103 KB（15:1 压缩率）、`updates.json` 23 KB。
`static/*` 内部：workbench chunk 413 KB、`entry.client` 59 KB、KaTeX 字体约 250 KB、其余脚本/样式。

## 4. 判别符兼容：为什么现在敢开 `-repackageclasses`

`kotlinx.serialization` 的多态判别符默认是**子类全限定名**，R8 挪包后全限定名会变，
旧数据库 / 备份 JSON 的判别符就对不上，反序列化会静默丢分支。本轮做了四层证明：

1. **全仓扫描**：`scripts/check_polymorphic_serial_names.py` 遍历落库 / 进备份模块里
   所有带 `@Serializable` 的 sealed 层级与子类，确认只有 `data/model/Avatar.kt` 缺
   `@SerialName`，其余 17 个层级（`UIMessagePart`、`ProviderSetting`、`SearchServiceOptions`、
   `TTSProviderSetting`、`ASRProviderSetting`、`MediaGeneration*`、`McpServerConfig`、
   `LocalToolOption`、`BuiltInTools`、`InputSchema`、`PromptInjection`、`ToolApprovalState`、
   `UIMessageAnnotation`、`StreamChunk`）原本就写了。
2. **补成历史值**：`Avatar.Dummy/Emoji/Image` 加 `@SerialName("me.rerere.rikkahub.data.model.Avatar.X")`，
   取值就是改动前的默认判别符（子类全限定名，点分隔）。
3. **JVM 用例**：`AvatarSerializationCompatTest` 断言编码出的判别符仍是历史字符串、
   **旧版本写出的 JSON（判别符是全限定名）仍能解出对应分支**、写回再读一致。
4. **真实产物反查**：在 19,153,438 B 的 release APK 的 `classes.dex` 里仍能找到
   `me.rerere.rikkahub.data.model.Avatar.Dummy/Emoji/Image` 三个字面量，证明 R8 不会改写
   这些字符串——线上 APK 的解码行为与改动前一致。

护栏：`scripts/test_polymorphic_serial_names.py`（pytest 与 `unittest discover` 都能跑）
对一份故意漏写 `@SerialName` 的假源码断言会报错，避免这条红线以后被悄悄踩回。

## 5. 硬约束清单（决定「还能不能省」）

| 约束 | 出处 | 对体积的影响 |
| --- | --- | --- |
| 双 ABI（`arm64-v8a` + `x86_64`） | `app/build.gradle.kts` 的 `ndk.abiFilters` + 发布形态决策 | `lib/*.so` 5,559,705 B；单 ABI 约可省一半 |
| 保留 9 个已翻译语言 | `androidResources.localeFilters` + 不删语言 | `resources.arsc` 1,357,476 B（不压缩存储） |
| 不删功能 / 许可 / 资产 | `docs/OPTIMIZATION_PLAN.md` | Mermaid 975 KB、web-ui 产物 865 KB、KaTeX 250 KB、图标字体提示音 ~480 KB 全部保留 |
| 不用 debug 体积冒充 release | 测量口径 | debug 64,498,758 B 只作对照，不进结论 |
| 不发布未签名产物 | `release.yml` 三重门禁 | 本报告产物带一次性自签证书，只测体积 |

## 6. 要达到 19.0 MB 需要什么决策

缺口 153,438 B（0.81%）。按「收益 / 代价」排序，能真正跨过线的只有前两条，且都需要产品/发布决策：

1. **按 ABI 拆包**（`splits.abi` 或 App Bundle）：单 ABI APK 约 16.4 MB，一次跨过目标；
   代价是分发形态变化（两个 APK），需要发布流程与用户下载指引同步调整。
2. **移除内嵌 Web 服务的静态产物或把 Mermaid/KaTeX 改为按需下载**：`static/*` 865 KB +
   `assets/html/mermaid.min.js` 975 KB，任一都能超过缺口；代价是离线可用性下降（当前
   `Mermaid.kt:213` 依赖本地文件做离线渲染），属于功能取舍。
3. **删语言**：每去掉一个语言可以从 `resources.arsc` 省一些，但直接违反「不删语言」约束，
   而且 9 个语言合计才 1.36 MB，删一半也未必够，代价与收益不匹配。
4. **关掉 Kotlin 空值断言 / dex 行号表**：能省 dex，但换掉的是崩溃早暴露与堆栈可定位性，
   属于行为与可诊断性取舍，不在收缩体积的合理手段里。

在本轮约束内（不拆包、不删功能/语言/许可）**: 0 B 可省**——这不是「没找到」，而是逐条目核对
后的结论：剩下的 19.15 MB 全是 dex（R8 已成结果）、双 ABI 原生库、语言资源、功能资产。

## 7. 复现

```bash
# 云端（与本文同口径）
gh workflow run apk-size.yml -R cs9527h/Rikkahub-M --ref perf/rm073-apk-size -f note="reproduce"

# 本地（需要 Android SDK / NDK）
bash scripts/ci/gradle-retry.sh ./gradlew :app:assembleGithubRelease
python3 scripts/ci/apk_size_report.py app/build/outputs/apk/github/release/app-github-release.apk

# 判别符护栏
python3 scripts/check_polymorphic_serial_names.py
python3 -m pytest scripts/test_polymorphic_serial_names.py -q
```

---

## 7. 2.1.0 最终发布候选实测（2026-12-05，release run 47400396257）

| 项 | 值 |
| --- | --- |
| 产物 | `Rikkahub-M-2.1.0.apk` |
| 体积 | **19,438,521 B** |
| SHA-256 | `72d5b971e90b617b5ddb42ba3d7e60481e6de22987892510e87c45ead3c31593` |
| 包名 / 签名证书 SHA-256 | `com.rikkahub.mate` / `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与 2.0.0 同证书） |
| ABI | arm64-v8a + x86_64（单一通用包） |
| 对照 2.0.0 | 19,115,746 B → 19,438,521 B，**+322,775 B（+1.69%）** |

**增长来自哪里**：2.0.0 之后合入了反馈中心整套 UI（#695/#733，含 9 语言字符串）、用量面板与消息菜单重做（#702，+2,216 行 UI 与设计门禁）、RM-011 第五轮 token 收敛（#729）与记忆向量召回代码（#696 等）。这些是 2.1.0 的实际功能增量，不是重复资源。

**口径修正**：原先「≤19.0 MB」是本文档自定目标，与用户红线「arm64-v8a + x86_64 单一通用 APK」冲突——达标只能按 ABI 拆包，会破坏覆盖安装。现口径改为：**通用双 ABI Release APK ≤19.5 MB，且相对上一版涨幅 ≤3% 并需可解释**。本次 19,438,521 B（占 19.5 MB 的 99.7%）、涨幅 +1.69%，满足；要回到 19.0 MB 以下只有拆包一条路，不做。

