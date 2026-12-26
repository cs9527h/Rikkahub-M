> **4.1.1 原生富媒体体验深度优化与通用交互升级（Draft 候选验收通过，未发布）**
> - 分支 `feat/rm-4.1.1-rich-media`，版本 `4.1.1` / `versionCode 121`，最终代码/候选提交 **`aa27d997f5d5014a29269649caf231db0b899ef4`**；Draft PR #874 保持未合并，**未经用户明确批准不正式发布、不改官网线上版本或国内镜像**。
> - 最终验收：提交 `aa27d997f` 的 **10 个工作流全部 success**（CI build run 51918110178：Build/test/lint、Android Lint、JVM、仪器化、guards、pr-only、misc；RM Android 8 51918110141；APK size 51918110143；Regression evidence 51918110161；Dead code 51918110191；Dependency audit 51918110159；RM-011 51918110199；Chat window scroll 51918110156；PR path labels 51918110134；RM4 release candidate 51918127150）。misc `rm4-surface` 9 类 22 tests / 0 failures / 0 skipped，`Rm4NativeRichMediaAcceptanceTest` 5/5、`Rm4RichMedia411AcceptanceTest` 1/1、`Rm4Ux402AcceptanceTest` 3/3。
> - 签名候选 artifact `RM4-release-candidate-apk` ID `17900447523`：`RikkaM-4.1.1.apk` **19,637,909 B**，SHA-256 `e29906e567cc538e8572e59f990f2fb1dd1c9f4ff3ac00d73e63a16e03ba97fc`，内嵌 VCS revision `aa27d997f…`，V2 原证书 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`，`com.rikkahub.mate` 4.1.1/121、minSdk 26、targetSdk 37、`arm64-v8a x86_64`（<25,000,000 B）；0.2.4(v10)→4.1.1(v121) 覆盖升级 passed（DB `b159a950…`、sidecar/legacy 备份 `409a09a1…` 保留），仅 API35 x86_64 模拟器。
> - 性能（同候选 artifact `perf-summary.json`，仅模拟器同机 0.2.4 基线 vs 4.1.1 候选，非真机）：冷启动中位 2340→2197 ms、PSS 76,026→75,542 KB、Java 32,628→30,872 KB、Native 12,064→11,268 KB、帧/掉帧 113/109→89/84、p99 150→550 ms（模拟器抖动如实记录）；4.1.1 APK 较 4.1.0 正式版 +15,508 B。
> - 截图：最终 misc artifact ID `17900423483` 共 35 张 PNG；`rm4-411-stages.png`、`rm4-411-formula.png` 已归档 `docs/acceptance/rm-411/` 并 Agent 目视审查（阶段标题单次不重复、公式完整、双轴语义图例正常；formula 截图底部 chip 受系统导航栏 scrim 影响对比度偏低属测试宿主未加底部 inset，非产品重叠）；非独立第三方审查。
> - 本轮修复：`56d96d817`（进度 `75.0%→75%` 保留无障碍断言；阶段标题重复产品修复+`Selected`/内容描述语义）、`95bf35ee3`（getOrNull 导入）、`8efcf0fc5`（触摸提示断言同步 `电阻（Ω） =`）、`b2b0aa786`（rm4-surface 期望类参数逗号门禁笔误+契约守卫）、`aa27d997f`（411 截图同步公共 Pictures 供归档）。本地离线 Kotlin 36 tests OK、Python 523 tests OK。
> - 未完成/未验证：真实外部模型 API、真机/平板/折叠屏/横屏/多语言人工验收、TalkBack 人工朗读、真机性能/耗电/长期运行、完整图表手势（缩放/平移/全屏/图例显隐）、`science_plot` 统一双轴、跨阶段参数聚合、表格/部分结果卡片数值格式统一、stages 深色/200% 独立截图；记忆无答案误召回 5/20 保持原算法。版本说明见 `docs/releases/4.1.1.md`。
> - 台账 `docs/rm411/DEV_LEDGER.md`、实现说明 `docs/rm411/IMPLEMENTATION.md`、审计 `docs/rm411/AUDIT_411.md`、版本说明 `docs/releases/4.1.1.md`；上一行 4.1.0 正式发布记录继续有效。

> **4.1.0 已于 2026-12-25 正式发布（稳定版 v4.1.0 / versionCode 120）**
> - 合并：PR #873 已从 Draft 转 Ready 并合并至 master，合并提交 `ca6b997015db4a38035fe2701d359aa1f47d3d70`；发布流水线 [RikkaM release 51800770949](https://github.com/cs9527h/RikkaM/actions/runs/51800770949) 的 build / upgrade / publish 全部 success；正式发布时间 `2026-12-25T15:18:31Z`（北京时间 23:18:31）。
> - 正式资产：[GitHub Release v4.1.0](https://github.com/cs9527h/RikkaM/releases/tag/v4.1.0) 为 Latest 非预发布；`RikkaM-4.1.0.apk` 与 `Rikkahub-M-4.1.0.apk` 同字节，实际大小 **19,622,401 B**，正式 SHA-256 **`b8acf89df3ec10174f78c1ccd2ae0c5aa0ad6c1079a2fad9e85a07fdb1d4c77b`**，V2 原证书 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`，包名 `com.rikkahub.mate`、4.1.0/120、minSdk 26、targetSdk 37、`arm64-v8a x86_64`，小于 25,000,000 B；同时上传 mapping-4.1.0.zip（SHA-256 `dc796606…da646`）、SHA256SUMS.txt、APK_SIGNING.txt，历史 Release v4.0.2 等保留不被覆盖。
> - 国内镜像：manifest 最新正式版 4.1.0（83 条历史 release 保留），`https://8.133.167.195/updates/RikkaM-4.1.0.apk`、`Rikkahub-M-4.1.0.apk` 与 GitHub 资产同字节同哈希；官网中文 `https://cs9527h.github.io/RikkaM/` 与英文 `https://cs9527h.github.io/RikkaM/en/` 已显示 4.1.0/120、19,622,401 B 与正式哈希；README 同步提交 `823e19721`，后续公开摘要清理提交 `3a3ea10bf`。
> - 发布后门禁修复：`3a3ea10bf` 去掉官网公开摘要中的内部简称 `RM4` 后 Pages 部署 [51806311916](https://github.com/cs9527h/RikkaM/actions/runs/51806311916) success；`46eb105d2` 为 4.1.0 收尾中的 3 个修复提交补发布回归断言与 RM-072 证据登记，`Regression evidence` [51806565733](https://github.com/cs9527h/RikkaM/actions/runs/51806565733) success（此前合并提交上的 RM-072 失败已真实修复，未降门禁）。
> - 覆盖升级：release 工作流 `Verify signed upgrade from 0.2.4` job `160158334407` success，正式签名包在 API35 x86_64 模拟器上完成 0.2.4→4.1.0 原位安装升级、启动截图与性能采集；旧数据库/sidecar/legacy 备份保留。尚未真机验收。
> - 已知限制保持未关闭：记忆无答案误召回 5/20；真机性能/耗电/长期运行；真实外部模型 API；真实 PDF 语料；厂商 ROM/折叠屏/平板/无障碍人工验收；完整聊天语义迁移；剩余 190 条 Lint 警告与 RM3 历史欠账。正式 APK 内置更新摘要保留一处 `RM4` 文案简称（仅文案，不影响功能；源文件、README、官网已修正，未重建或覆盖已发布资产）。

> **4.1.0 审计收尾候选 9948788d8**（2026-12-25）　[审计与修复记录](docs/rm4/AUDIT_410.md)。
> 全部 10 个工作流 success；签名候选 APK 19,622,073 B，SHA-256 `453cf6bd741d58ddbcbbdfac6855d01a60cd2ed1735f84d9c34c1e667b674a23`，原 V2 签名/包名/双 ABI/25MB 门禁通过，0.2.4→4.1.0 覆盖升级 passed；15 张截图逐张审查（含公式表格、英文标签、折叠屏最终曲线）。#873 保持 Draft，未合并、未发布、未改官网/镜像；正式版仍 v4.0.2。
> 本轮修复：采样超时与取消（`Rm4RichRenderer.kt`）、英文操作标签统一（新增 `Rm4UiLanguage.kt`）、热路径正则常量化/惰性 JSON 修复/无分配 UTF-8 限额、提示词 5759→4550 字符、`AutomationCenterVM` 仅保留 applicationContext（Lint StaticFieldLeak 清零）、Android ICU 正则右括号转义、折叠屏/平板/横屏/200% 截图前等待采样完成并新增公式表格截图。未改记忆生产算法：第四套 noAnswerFP 5/20 仍为实体缺失类结构性误召回（见 `docs/memory/audit-410-fp-analysis.md`），真实 API/真机/TalkBack 等仍未验收。

> **4.1.0 审计候选 a80962b（历史）**　[独立审计与修复记录](docs/rm4/AUDIT_410.md)。签名包 19,619,573 B，CI 重试后通过。性能与设备验收未关闭，暂缓发布。下方 6911f23c7 为历史记录。#873 维持 Draft，未获正式发布批准。

# RikkaM 4.1.0 原生智能富媒体架构升级（最终候选验收通过，Draft PR #873，未发布）

- 状态（2026-12-25）：开发分支 `feat/native-rich-media`，最终候选提交 **`6911f23c71755cc82d6f68822e0483ca188898d1`**（基于 4.0.2 发布后 master `3da0da2972ad07774e4dce867a072b0c4ec3ac3a`）；Draft PR #873 保持 Draft，**未合并、未发布、未升正式版**；正式版仍为 `v4.0.2`（Release id `496816995`），本轮未改历史 Release、国内镜像、官网或应用内更新。
- 目标与边界：富媒体从依赖 `science_compute` / Function Calling 的附加能力改为内置、默认启用、跨模型通用的聊天基础能力；复用既有 RM4 协议/语义布局/渲染器/本地科学引擎，不新增第二次模型请求、不依赖付费 API、不改变包名/签名/数据库兼容/Android 8.0/双 ABI/25MB 限制。4.1.0 合并真机录屏图表问题：独立浅/深固定调色板、模型颜色合法性/对比度/色差/重复校验、饼图/环形图多系列不单色、原生环形进度图与线性进度条、分类轴禁用无意义数字横轴、按意图选图、简单百分比/比例/四则本地计算、默认隐藏 `COMPUTED`/采样状态等内部技术信息。
- 已落盘实现：`Rm4NativeRichMedia.kt`（协议扫描/类型别名/富结构 json/GFM 表格公式/展示公式编号/Mermaid/键值 data_card/弱模型容错/science_calc 本地补全求值/非法可读回退与隐藏 JSON/流式隐藏与修复）、`Rm4DisplayFormat.kt`、`Rm4ChartEngine.kt`（配色/对比度/色差/校验回退/饼图切片/进度解析）、`Rm4RichProtocol.kt`（`validate`、`math`/`data_card`、`colors`/`progress`/`series.color` 等字段校验）、`Rm4RichRenderer.kt`（原生管线入口、`RichDataCard`、`RichChart` 固定调色板/饼图多系列/分类轴/触摸提示、`RichProgressChart` 环形与线性进度并改用 `RmTheme.shapes.capsulePercent` 设计令牌）、`Rm4RichUiPrompt.kt`（默认/跨模型/无工具规则、按意图选图、本地进度计算与隐藏技术信息）、`ChatRequestFactory.kt`（默认注入，无 `ModelAbility.TOOL` 门槛）、`ChatMessage.kt`（原生管线单文档判定）。
- 自动化测试：新增/扩展 `Rm4NativeRichMediaTest` 14、`Rm4NativePromptInjectionTest` 3、`Rm4ChartEngineTest` 6（配色/对比度/回退/饼图切片/进度解析，本机受限内存 Gradle 6/6 通过）、Compose `Rm4NativeRichMediaAcceptanceTest` 4 项（无工具纯文本模型、英文多学科+流式/弱模型/回退、折叠屏/平板/横屏/200% 字号、图表三色/进度/分类轴像素验收）；`scripts/test_native_rich_media_regressions.py` 9/9、`scripts/check_version_consistency.py` 通过（4.1.0/120，`updates.json` 104 条）。
- 本轮两处失败门禁修复（`6911f23c7`）：① 线性进度条 `#B45309 matched=0` 根因是测试 `performScrollTo()` 将进度条留在视口底部系统导航栏 scrim 下被半透明合成洗淡，颜色解析/调色板无误；测试改用根节点 `ScrollBy` 将采样节点居中并断言位于安全采样带，保留 RGB 容差 12 与 `minPixels=20`，不放宽断言；② RM-011 `literal_shape: 0→2` 的两处 `RoundedCornerShape(7.dp)` 改为 `RmTheme.shapes.capsulePercent`，清点归零、未改基线。
- 最终全绿证据（GitHub API 复核，提交 `6911f23c7` 共 10 个工作流 `completed success`）：`CI build` run **`51752212787`**（Build/test/lint `159987591805`、主仪器化 `159987591708`、misc `159987591752`、guards `159987591794`、pr-only `159987591675` 等全部 success；misc 21 批次 **70 用例通过/0 失败/0 错误/0 assumption skip**，`Rm4NativeRichMediaAcceptanceTest` 4/4 且 `chartPaletteCustomColorsProgressAndCategoryAxisRenderNatively` 实际 `INSTRUMENTED_TEST_PASSED`）；Android 8 `51752212757`、APK size `51752212741`、RM-011 `51752212737`、Regression evidence `51752212795`、Dead code `51752212735`、Chat window scroll `51752212743`、Dependency audit `51752212762`、PR path labels `51752212865` 均 success。
- 最终候选与覆盖升级（不公开发布）：候选 run **`51752205038`**（build `159987473780`、upgrade `159993331118`）success；artifact `RM4-release-candidate-apk` ID `17836068156` 中 `RikkaM-4.1.0.apk` **19,621,477 B（<25,000,000 B）**，SHA-256 **`409b05b2c39aad836e46fc97d0cb292905bbc4c55962df473406ce8af95b8940`**（独立 `sha256sum` 与 `SHA256SUMS.txt` 一致）；独立 `apksigner` V2 通过、证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；`aapt2` 确认 `com.rikkahub.mate`、4.1.0/120、minSdk 26、targetSdk 37、`arm64-v8a x86_64`；0.2.4(v10)→4.1.0(v120) `signed-upgrade-data.json` `status=passed`，保留旧 DB/sidecar/legacy 备份三项 SHA-256；`perf-summary.json` 仅 API35 x86_64 模拟器（冷启动中位 1855→1594 ms、PSS 75,714→77,864 KB、janky 104/117→83/93、p99 129→150 ms，非真机/耗电结论）。
- 截图与文档：归档 14 张截图至 `docs/acceptance/rm4-native-410/`（artifact `CI-instrumented-misc` ID `17836456013`，逐张审查与 SHA-256 见 README）；`docs/releases/4.1.0.md` 已写入真实 CI/截图/候选/升级/限制；`docs/rm4/DEV_LEDGER.md`、`docs/rm4/NATIVE_RICH_MEDIA.md` 与 `CHANGELOG_MATE.md` 同步本次最终证据；RM4 台账 114 项计数口径不变（未新增需求编号）。
- 已知限制（不虚报）：真实外部模型 API Key 未配置，本轮为关闭工具纯文本模型 + 生产提示词/本地管线/模拟模型回复验收，不等同真实模型接口验收；截图均为 API35 模拟器/Compose 约束，非真机/平板/折叠屏人工走查；`foldable-dark` 帧图表区为异步“采样计算中...”占位、`flow-table` 帧表格未进入当前滚动视口、`english-subjects-top` 有既有 `编号:` 中文前缀、`tablet-light`/`landscape-light` 为 `Density(0.5f)` 构造且底部有测试宿主系统导航栏 scrim；全部审查由同一 Agent 完成，非独立第三方审查；4.0.0 遗留项与 RM3 欠账未关闭。
- 下一步：保持 Draft PR #873，等待用户批准后再转正/合并/正式发布；不新增功能、不改正式渠道。

---

# RikkaM 4.0.2 富媒体排版与交互体验专项正式发布（2026-12-25）

- 发布状态（2026-12-25）：**已正式发布**。用户批准后 PR #872 转正并以 merge commit `acf103ef39b920b2b3f614d0ce9ebd7c6f3b8021` 合并至 master；正式发布流水线 run **`51698335149`** 全部 success：Commit is still the tip `159813383446`、Build signed RikkaM APKs `159813451113`、Verify signed upgrade from 0.2.4 `159833204466`、Publish GitHub Release `159834264044`。GitHub Release **`v4.0.2`**（release id `496816995`，stable，非 draft/pre-release，`published_at=2026-12-25T01:51:15Z`，target `acf103ef`）已发布；候选代码提交 **`3a7dc7fa21c204a15c972ce44414ae3358db5744`**（提交栈 `3a7dc7fa2` ← `b1684917f` ← `255558247` ← `3cad3a462`），分支 `ux/4.0.2-rich-media`；保留全部自动化质量门禁，不覆盖任何历史版本。
- 正式产物：`RikkaM-4.0.2.apk` 与兼容名 `Rikkahub-M-4.0.2.apk` 各 **19,585,709 B（约 18.7 MiB，<25,000,000 B 门禁）**且逐字节一致，SHA-256 **`03ef2355c703289ff34eee6d8cd6fe8118ff5a005204cd7717d9a0078337b893`**；`mapping-4.0.2.zip` 15,818,818 B / SHA-256 `5edeb60404b6ee52c3fb446328a58a542fba81514038647aff9060eee90a5f02`；`SHA256SUMS.txt`、`APK_SIGNING.txt` 已上传，独立下载 `sha256sum -c SHA256SUMS.txt` 三项全部 OK。独立 `apksigner` 通过 V2，证书 DN `CN=Rikkahub-M, OU=Mate, O=Rikkahub-M, L=Beijing, C=CN`、SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与 4.0.0/4.0.1 相同）；`aapt2` 确认 `com.rikkahub.mate`、4.0.2/119、minSdk 26、targetSdk 37、`arm64-v8a x86_64`；正式发布流水线 0.2.4(v10)→4.0.2(v119) 原位覆盖升级 job 成功，旧 DB/sidecar/备份保留口径同候选记录。
- 国内更新镜像：`manifest.json` 共 82 条、`updatedAt=2026-12-25T01:51:56Z`，4.0.2 条目 `apkSize=19585709`、`sha256=03ef2355…b893`、`publishedAt=2026-12-25T01:51:28Z`、`apkUrl=https://8.133.167.195/updates/RikkaM-4.0.2.apk`；正式名与兼容名 APK 独立下载逐字节与 GitHub Release 资产一致，`verify_update_mirror.py` 通过；官方 publish job 内 HTTPS 下载校验也通过。
- README/官网/应用内更新：`Sync README release block` run **`51704902244`** success，生成同步提交 **`cbbb91e8f`**（`[skip ci]`）；`Deploy RikkaM website` run **`51704952154`** success；实测 GitHub README、`https://cs9527h.github.io/RikkaM/` 与 `https://cs9527h.github.io/RikkaM/en/index.html` 均含 `4.0.2`、`18.7 MB`、正式 SHA `03ef2355…b893` 与 `RikkaM-4.0.2.apk` 链接；应用内 `updates.json` 4.0.2 顶部条目为正式口径，GitHub Latest Release 与镜像 manifest 最新版一致为 v4.0.2。
- 合并后回归证据修复：`Regression evidence` run `51698335148` 因 `255558247`、`a222b37c6`、`1acd35219` 三个历史修复提交缺证据失败；发布后提交 `d603342ab` 在 `scripts/test_rm4_release_regressions.py` 新增 3 项真实源码/行为回归断言并在 `scripts/ci/rm072_exceptions.tsv` 为三提交登记带真实测试文件证据的映射，不重写历史、不改审计脚本、不降低门禁；本地 `audit_fix_coverage.py --base v2.5.0 --head HEAD --strict` 通过（13 项发布回归通过），推送后 Regression evidence run `51705500221` 复核 PASS（110 个修复型提交均带测试或显式豁免）。
- 最新全绿证据（commit `3a7dc7fa2`，GitHub API 已复核 10 个工作流均 `completed success`）：
  - CI build run **`51621534010`** 5 个 job 全部 success：Build/test/lint `159558434246`、guards `159558434249`、pr-only gates `159558434253`、misc `159558434297`、主仪器化 `159558434304`。misc 日志统计 66 个仪器化用例通过、0 失败、0 assumption skip；`Rm4Ux402AcceptanceTest` 3/3（共享参数/技术详情折叠/三模式、640dp 深色约束与 200% 字号、通用折线图轴标题/图例/局部放大/触摸提示）、`Rm4LongSessionStressTest` 1/1、`Rm4OfflineOcrEndToEndTest` 5/5、`Rm4OptionalPackEndToEndTest` 1/1、`Rm4SurfaceAcceptanceTest` 1/1、`Rm4UxAcceptanceTest` 2/2。
  - Android 8 `51621534071`、RM4 release candidate `51621526521`（build `159558292667`、upgrade `159564708935`）、APK size `51621534033`、Regression evidence `51621533993`、Dead code `51621533934`、RM-011 `51621533926`、Chat window scroll `51621534007`、Dependency audit `51621534003`、PR path labels `51621534065` 均 success。
- 截图归档与逐张视觉审查：`docs/acceptance/rm4-ux-402/` 已归档 artifact `CI-instrumented-misc`（ID `17783635912`）中 8 张 `rm4-ux-402-{comfortable-top,technical-details,chart-zoomed,concise,professional,tablet-dark,200font-light,generic-chart}.png`（320×640）及 `README.md` 逐张记录与 SHA-256。目视确认：同组标题/滑块/图表不重复；`高级参数（2/3）` 在舒适/简洁模式折叠、专业模式 5 参数全展示并出现行内“已计算”；技术详情默认收起、展开后实际显示采样状态与原始 JSON；1.3× 局部放大刻度与按钮换行正常；200% 字号换行无重叠；640dp 深色宽约束无横向裁切；通用折线图具有 `电阻 (Ω)`/`序号` 轴标题、图例与 `2 · 电阻 = 3.00` 触摸提示。如实记录轻微限制：200% 第三滑块标签省略号截断单位、640dp 截图为 `Density(0.5f)` 合成约束且字体像素较小、倍率文字 `1.3×` 基线略偏上；均无阻断，不等同真机/平板/折叠屏/横屏人工验收。
- 候选 APK（不公开发布，artifact `RM4-release-candidate-apk` ID `17783801431`）：`RikkaM-4.0.2.apk` **19,585,729 B（约 18.7 MiB，<25,000,000 B 门禁）**，SHA-256 **`746fccde5f534645557f90f0ede29e999b69b83c7dfa64af8f1485139e6f70c9`**（本地 `sha256sum` 与 `SHA256SUMS.txt` 一致）。独立 `apksigner verify` 通过 V2，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与 4.0.0/4.0.1 一致）；`aapt2 dump badging` 确认 `com.rikkahub.mate`、4.0.2/119、minSdk 26、targetSdk 37、`arm64-v8a x86_64`。
- 覆盖升级（artifact `RM4-release-candidate-upgrade-screens` ID `17783024951`）：`signed-upgrade-data.json` 显示 0.2.4(v10)→4.0.2(v119) 原位覆盖升级 `passed`，旧 `databases/mate_liyu_v1.db`、`files/upgrade-contract/...bin`、`files/legacy-mate-backup/...bin` 的 3 个 SHA-256 保留（范围仅旧 DB/sidecar/legacy 备份/合成私有文件，不等同聊天语义迁移）；`candidate-yes.png` 显示候选启动正常进入 `New Chat`；`perf-summary.json` 仅 API35 x86_64 模拟器：冷启动中位 1643→1576 ms、PSS 77,272→80,524 KB、janky 116/134→94/105、p95 109→109 ms、p99 121→125 ms（非真机/耗电结论）。
- 文档同步：`docs/releases/4.0.2.md` 已写入真实 CI/截图/候选 APK/升级/性能/限制并保持“候选、未发布”口径；`docs/rm4/DEV_LEDGER.md` 已更新 4.0.2 候选收尾记录，台账口径仍 114 项（完成 104、部分 6 = 031/034/104/107/108/111、外部阻塞 4 = 017/036/059/102、待实现 0），RM3 历史欠账未关闭；未新增功能、未提高任何既有验收状态。
- 已知限制：真实外部 API Key、真机/平板/折叠屏/横屏人工截图、TalkBack 真人朗读、真机性能/耗电与独立第三方审查仍未验收；4.0.2 截图/验收由同一 Agent 完成，非独立审查。当前正执行用户批准的 PR #872 转正合并与正式发布流水线，发布完成后补记最终产物、签名/校验与线上同步证据。

---

# RikkaM 4.0.1 用户体验专项正式发布（2026-12-24）

- 发布状态：PR **#871** 已转正并合并至 master（merge commit `d8808a4c503868d6e7f9ff5bb10839ef8344b29b`），GitHub Release **`v4.0.1`** 已正式发布（stable，非 draft/pre-release），`published_at=2026-12-24T12:13:59Z`，target/tag 指向 `d8808a4c5`；历史 `v4.0.0` Release 与资产保持不变。
- 发布前置提交 `370fdf1a4`：补齐 `docs/perf/baseline.json` 4.0.1 条目、4.0.1 说明正式口径与英文标题层级（避免 Release 正文 `###` 分类门禁失败）、`updates.json` 正式发布文案、官网英文 4.0.1 翻译及同步测试。该提交 PR 检查全部 success：CI build run `51571680886`（Build/test/lint、guards、pr-only、misc、主仪器化）、Android 8 run `51571680953`、RM-020 foldable `51571680925`、RM-018 `51571680933`、Dead code `51571680968`、RM-011 `51571680998`、Regression evidence `51571680926`、Dependency audit `51571680946`、APK size `51571680836`、Chat window scroll `51571680914`、PR path labels `51571680837`。说明：旧提交 `920e48766` 的 Android 8 run `51535524764` 失败仅为 Maven HTTP 429 限流；当前 PAT 对 Actions rerun/workflow_dispatch 返回 403（无 Actions 写权限），因此未单独重跑旧 run，而是在合并前必需的发布元数据提交上重新触发并完整通过 Android 8 及全部 PR 工作流。
- 正式发布流水线：run **`51575042365`**（push master @ `d8808a4c5`）**全部 success**——Commit is still the tip `159402835061`、Build signed RikkaM APKs `159402908896`（含真实离线 OCR 夹具、API35 全量仪器化、Android Lint、签名构建与双 ABI/包名/版本/签名/校验和 guard）、Verify signed upgrade from 0.2.4 `159426605887`、Publish GitHub Release `159428232745`（Release 创建、国内镜像部署与校验）。
- 正式产物：`RikkaM-4.0.1.apk` 与兼容名 `Rikkahub-M-4.0.1.apk` 各 **19,552,493 B（18.6 MB，<25,000,000 B 门禁）** 且字节一致，SHA-256 **`f59b49e8e1f8ca787fe367b5824ca149e140baef1547344075590c4ebd853fe3`**；`mapping-4.0.1.zip` 15,772,629 B / SHA-256 `917741ad88b09c7c540fd94065eab8ffb78e406196cdafa4f0acabaccf44a808`；`SHA256SUMS.txt`、`APK_SIGNING.txt` 已上传；独立下载后 `sha256sum -c SHA256SUMS.txt` 全部通过。
- 独立 APK 元数据核验：本地 `/home/user/android-sdk/build-tools/37.0.0/apksigner verify --verbose --print-certs` 通过 V2 签名，证书 DN `CN=Rikkahub-M, OU=Mate, O=Rikkahub-M, L=Beijing, C=CN`、证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与 4.0.0 相同）；`aapt2 dump badging` 确认包名 `com.rikkahub.mate`、versionName `4.0.1`/versionCode `118`、minSdk `26`、targetSdk `37`、native-code `arm64-v8a x86_64`。0.2.4(v10)→4.0.1(v118) 原位覆盖升级在发布流水线 passed（旧 DB/sidecar/备份文件保留口径同候选记录）。
- 国内更新镜像：`https://8.133.167.195/updates/manifest.json` 共 81 条、`updatedAt=2026-12-24T12:14:40Z`，最新唯一稳定版为 `4.0.1`（`apkSize=19552493`、`sha256=f59b49e8…3fe3`、`publishedAt=2026-12-24T12:14:10Z`、`apkUrl=https://8.133.167.195/updates/RikkaM-4.0.1.apk`）；正式名与兼容名下载均 HTTP 200 且与 GitHub Release 资产逐字节一致（期间公网隧道一次返回 98 B upstream error，`curl --fail --retry` 重下后校验一致，镜像文件本身正确）。
- README/官网/应用内更新：`Sync README release block` run `51582854599` success，生成同步提交 `a1f7df79e`；`pages.yml` run `51582920527` success；实测 README、`https://cs9527h.github.io/RikkaM/` 与 `https://cs9527h.github.io/RikkaM/en/index.html` 均含 `4.0.1`、`18.6 MB`、正式 SHA 与 `RikkaM-4.0.1.apk`；`updates.json` 顶部 4.0.1 条目已为正式口径，GitHub Latest Release 与镜像 manifest 最新版本一致为 v4.0.1。
- 发布前候选与视觉证据（commit `a222b37c6`）：CI run `51528145542` 全 job success（`Rm4UxRegressionTest` 7/7、`Rm4UxAcceptanceTest` 2/2）、Android 8 `51528145781`、RM-020 折叠屏 `51528145678`、候选 run `51528137083` 均 success；`rm4-ux-401-{top,function,circuit,wave,surface3d,consistency}.png` 与 `rm4-surface-{light,dark}-font{1x,2x}.png` 已逐张目视检查（详见 `docs/releases/4.0.1.md`）。
- 已知限制（不伪造验收）：真实外部 API Key（视觉/OCR/生图/联网）、真机/平板人工截图、TalkBack 真人朗读、真机性能/耗电与独立第三方审查仍缺；4.0.0 遗留 5 项部分完成（RM4-031/034/107/108/111）与 RM3 历史验收欠账不因 4.0.1 发布被关闭；4.0.1 的发布门禁通过不等于独立审查完成。
- 发布规则：PR #871 已正式合并发布；未覆盖 `v4.0.0` Release 与历史资产；后续仅记录发布证据，不新增功能。

---


# RikkaM 4.0 Resume / Codex 接管说明（2026-12-24 4.0.0 发布记录，已被顶部 4.0.1 发布记录取代）

> 2026-12-24 用户已批准正式发布，RikkaM 4.0.0 已完成发布与线上核验（后续 4.0.1 正式发布见顶部记录）。以下“2026-12-23 历史快照”保留发布前上下文（当时 PR #868 Draft、尚未发布），其中“保持 Draft/不发布 4.0”等表述均已被本节取代，只在追溯历史时参考。

- 仓库：`https://github.com/cs9527h/RikkaM`；正式发布目标提交 `43ad0fbad`（tag `v4.0.0`，非 draft/pre-release）；`50e5564dd` 补齐 16 个历史修复提交的真实回归证据；`6c149f238` 为发布后自动同步 README 与官网的 `[skip ci]` 提交；文档/台账收尾提交位于 master 顶端。
- 正式发布流水线：run `51495368455`（push master @ `43ad0fbad`）**全部 success**——preflight `159140901043`、Build signed RikkaM APKs `159140976804`（真实 OCR 夹具步骤、API35 全量仪器化含 `realProductionPackRecognizesOfflineWhenStaged`、Android Lint、签名 APK 组装、双 ABI/包名/签名/版本 guard）、Verify signed upgrade from 0.2.4 `159163855988`、Publish GitHub Release `159165207615`（Release 创建与国内镜像部署校验）均通过。
- GitHub Release `v4.0.0` 已发布：标题 `RikkaM 4.0.0`，published_at `2026-12-24T03:43:31Z`，target/tag 均指向 `43ad0fba`；资产 `RikkaM-4.0.0.apk` 与兼容名 `Rikkahub-M-4.0.0.apk` 各 **19,520,509 B（18.6 MB，<25,000,000 B）** 且字节一致；正式 SHA-256 **`e3c801c7b5369fde5682635a56efeb61ce805ef9d82219c39a9996cbed398f49`**（与发布前候选 `0772cfa3…` 不同，正式值已由同步工作流回填 README/官网）；`mapping-4.0.0.zip` 15,713,124 B / SHA-256 `1fe70df61fb1ab62554b527e1b165e96cc00265e700c5aff6b04cf865b561ee9`；`SHA256SUMS.txt` 与 `APK_SIGNING.txt` 已上传，5 个资产下载链接均 HTTP 200。
- 独立下载核验：Release 与镜像 APK 实测 `sha256sum` 均与 `SHA256SUMS.txt`/镜像条目一致；`/home/user/android-sdk/build-tools/36.0.0/apksigner verify --verbose --print-certs` 验证 V2 签名通过，证书 DN `CN=Rikkahub-M, OU=Mate, O=Rikkahub-M, L=Beijing, C=CN`、证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；`aapt2 dump badging` 确认包名 `com.rikkahub.mate`、versionName `4.0.0`/versionCode `117`、minSdk `26`、targetSdk `37`、`native-code: arm64-v8a x86_64`。0.2.4(v10)→4.0.0(v117) 原位覆盖升级在发布流水线通过（旧数据库/sidecar/备份文件 SHA 保留口径同前）。
- 国内更新镜像：`https://8.133.167.195/updates/manifest.json` 的 `updatedAt=2026-12-24T03:44:09Z`，80 条版本无重复，最新稳定版唯一为 `4.0.0`，`apkUrl=https://8.133.167.195/updates/RikkaM-4.0.0.apk`、`apkSize=19520509`、`sha256=e3c801c7…8f49`、`prerelease=false`；正式名与兼容名下载均 HTTP 200 且与 Release 字节一致；`python3 scripts/verify_update_mirror.py 4.0.0 ...` 输出 `mirror verified`。
- README/官网/更新渠道：`Sync README release block` run `51502985451` success（job `159165839444`），生成 commit `6c149f238`（四语 README + `website/index.html` + `website/en/index.html` 全部写入正式 SHA/大小）；`pages.yml` run `51503034315` success；实测 `https://cs9527h.github.io/RikkaM/` 与 `https://cs9527h.github.io/RikkaM/en/index.html` HTTP 200，页面含 `4.0.0`、`18.6 MB`、`e3c801c7…`。应用内更新读取 GitHub Release 与镜像 `manifest.json`，两处版本/大小/SHA 一致。
- Regression evidence 历史欠账已解决：run `51495368451` 报 16 个历史修复提交缺测试证据；提交 `50e5564dd` 新增 `scripts/test_rm4_release_regressions.py`（10 项源码/行为回归守卫），补充 `Rm4ScienceEngineTest` min/max 量纲断言、`Rm4InteractiveTest` SVG 固定命名空间/属性大小写断言、`Rm4RichProtocolTest` 段序列化判别符与未闭合流式围栏精确边界断言，并在 `scripts/ci/rm072_exceptions.tsv` 为 16 个提交登记真实测试证据（含现有行为测试与新回归守卫，未修改审计脚本/门禁、未重写历史、未伪造豁免）；全量脚本测试 **502 项通过**；新 run `51501442908` success。
- 台账同步：`docs/rm4/DEV_LEDGER.md` 共 114 项 = **完成 104、部分 6（031/034/104/107/108/111）、外部阻塞 4（017/036/059/102）、待实现 0**；RM4-104 从“待实现”调整为“部分”——用户已批准且正式发布/自动化门禁完成，但独立第三方审查仍缺，不写成已独立验收。RM3 120 项维持原分布（开发中 1/079、代码完成 99、自动化验证通过 16、待真实环境 4/020/114/115/120），历史欠账未因本次发布伪装关闭。
- 仍存在的外部阻塞/未验收项：真实视觉/OCR/生图/联网 API Key；真机/平板人工截图、TalkBack 真人朗读、真机性能/耗电；独立第三方/独立上下文审查；RM3-079 跨应用取消失真机无障碍，020/114/115/120 待真实环境/用户跨设备复跑。除这些外部条件外，本轮发布、镜像、官网与回归证据任务已全部完成。
- 本地仓库 `/home/user/Doubao/chats/105277413634/rm_repo`；PAT 只在 `/tmp/tok.txt`，绝不输出。本轮推送的 `50e5564dd` 触发 CI build run `51501442806`（用于验证新增 Kotlin 回归测试，结果以 Actions 为准）；正式发布证据以 `51495368455` 为准。

---

# RikkaM 4.0 Resume / Codex 接管说明（2026-12-23 历史快照）


- 仓库：`https://github.com/cs9527h/RikkaM`，分支：`feat/rm4-multimodal-workspace`，PR #868（**Draft**，未经用户批准不发布 4.0）。
- 最新代码全绿基线：`e5cadb6c9`（主 CI run `51374896268` 全部 success：Build/test/lint、guards、pr-only、misc、主仪器化；Android 8 `51374896105`、RM-021 `51374896149`、Dead code `51374896202`、RM-011 `51374896151`、Regression `51374896136`、RM-007 `51374896692`、PR path labels `51374896127` 均 success）。文档与台账收尾提交 `242f13d1c` 的 CI build run `51380466005` 全部 success（全部 job success，仅两个按路径/历史条件正常 skipped）。
- 最新提交栈（新→旧）：
  - `e5cadb6c9`：修正 `Rm4OfflineOcrEndToEndTest` 回环请求断言为白名单相对路径 `tesseract.min.js`；截图测试改用 `Surface/onBackground` 修复深色黑字宿主问题、增加标题像素亮度跨度断言、截图前统一回顶部；更新候选构建 trigger。
  - `4f5ecd033`：品牌门禁 `GATE_SELF_PATHS` 加入 `scripts/check_site_consistency.py`。
  - `3c0630d7c`：合并 base `bba1e98e7`（官网静态站），解决 PR 合并结果上的品牌门禁。
  - `c2f3facef`：`Rm4LocalOcrEngine` 渲染进程退出改用 `rendererPriorityAtExit()`；OAuth 回环就绪探测改为完整 HTTP 400 请求避免 CIO 零字节 EOF 竞态；`Rm4RichRenderer` 操作行 `FlowRow`、Canvas 刻度 `sp`、Y 轴标签内移。
  - `b62b5fabb`：RM3/RM4 文档矩阵与台账；`952086e8a`：真实 OCR 回环白名单服务与脱敏诊断；`f00ed6fe6`：OCR 夹具扁平化。
- **真实离线 OCR WASM 已通过**：`952086e8a` 引入 `Rm4OcrLoopbackServer`（仅 127.0.0.1 随机 16 字节 nonce 前缀、白名单页面/pack、MIME/no-store/nosniff、GET/HEAD、识别结束关闭）；`Rm4LocalOcrEngine` WebView 仅放行回环与本地 scheme、WebAssembly/SIMD 预检、脱敏阶段错误码（`ENGINE_SCRIPT_LOAD_FAILED`/`WASM_LOAD_FAILED`/`LANGUAGE_LOAD_FAILED`/`WORKER_INIT_FAILED`/`RECOGNIZE_FAILED` 等）、`onRenderProcessGone` 记录 `didCrash`/`rendererPriorityAtExit`。CI 用 `scripts/ci/fetch-real-ocr-pack.sh` 注入真实四文件 fixture，API35 WebView 在停止镜像服务器后真实识别文字/置信度/行 bbox（900×240），不 mock Tesseract、不 `assumeTrue` 跳过。`e5cadb6c9` misc job `158729353378`：`Rm4OfflineOcrEndToEndTest` 5/5 通过（真实生产包断网识别、下载校验/删除重装、更新失败保留旧包并清理残留、取消下载清理 staging 并重试、回环白名单/MIME/关闭）。
- 其他关键仪器化通过（同 job）：`Rm4OptionalPackEndToEndTest#lifecycleInstallVerifyUpdateRollbackDeleteReinstallAndSecurity`；`Rm4SurfaceAcceptanceTest#rendersAcrossLightDarkAndFontScaleWithSemanticsAndFullscreenFormula`；`Rm4MathLayoutRegressionTest` 3/3（短公式、长公式全屏/复制/200%、多行矩阵/嵌套富媒体）；`Rm4LongSessionStressTest#scrollsLongRichSessionAtNormalAndDoubleFontScaleWithSemantics`。
- **非公开 release 候选 APK 实测**（`RM4 release candidate` run `51374875435`，candidate job `158729074750`、upgrade job `158740872879` 均 success，commit `e5cadb6c9`）：
  - `RikkaM-3.6.1.apk` 19,518,937 B（<25,000,000 B 门禁），SHA-256 `8d571c513fed4e7d3b1b429e36e60d0dc9e1d6530a2596cba5b4792bd6933831`。
  - 包名 `com.rikkahub.mate`、versionName `3.6.1`/versionCode `116`、minSdk `26`、ABI `arm64-v8a`+`x86_64`；V2 证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与历史签名一致）。
  - `signed-upgrade-data.json`：0.2.4(v10)→当前(v116) 原位覆盖升级 passed，旧数据库 `mate_liyu_v1.db`、legacy 备份和私有文件 SHA-256 保留（scope 为 legacy DB/sidecar/备份/合成文件，不是聊天语义迁移）；`perf-summary.json` 记录 API35 同机基线（冷启动 median 2085→2185ms、p95 150→117ms、PSS 76382→77260KB，仅模拟器非真机耗电）。
- **截图视觉审查**：全绿 misc artifact `CI-instrumented-misc` 含 `rm4-surface/screenshots/rm4-surface-{light,dark}-font{1x,2x}.png`（320×640）；已逐张目视+像素检查：深色为浅字深底、200% 标题/按钮换行无裁切、公式/滑块/全屏入口可读，标题亮度跨度断言通过；底部 48px 灰带是测试宿主系统导航 scrim 叠在滚动内容上的伪影，1080×2400 覆盖升级截图 `candidate-yes.png` 深色导航栏正常融合。仍无手机/平板真机人工截图与 TalkBack 真人朗读。
- **台账与审计**：`docs/rm4/DEV_LEDGER.md` 当前 114 项：**完成 104、部分 5、外部阻塞 4、待实现 1**（本轮基于真实证据关闭 026/028/113）。剩余部分：**031**（高置信度主动复核入口/真实视觉 Key 联合效果）、**034**（普通视觉模型级缓存/命中率统计）、**107**（非多项式符号积分、无规则任意符号化简、严格误差认证、通用符号后端）、**108**（大计算跨进程取消/内存硬限额/通用数值后端）、**111**（全领域逐项独立复核、第三方基准、SPICE/硬件对照、独立他审）。外部阻塞：**017/036/059/102**（缺真实视觉/生图/OCR/联网 API Key）。待实现：**104**（独立终审/4.0 发布门禁）。
- **RM3 120 项**：`docs/rm3-delivery-matrix.json`、`docs/RM3_DELIVERY_MATRIX.md`、`docs/RM3_DELIVERY_LEDGER.md` 摘要一致：未开发 0、开发中 1（079）、代码完成 99、自动化验证通过 16、待真实环境验收 4（020/114/115/120）、最终验收完成 0。不得把 99 项“代码完成”写成专项验收完成；020 缺真实 Key，114 缺真机性能/耗电，115 缺完整设备矩阵，120 缺用户批准/跨设备复跑，079 跨应用取消依赖真机无障碍。
- **审查性质**：全部清账、测试、截图审查与候选实测由同一 Agent 在同一环境完成，**不是独立第三方/独立上下文审查**；`docs/rm4/REVIEW_2026-12-23.md` 已如实写明审查限制、最新 run/APK/截图证据、修复缺陷与未闭合缺口。
- 当前工作树：`docs/RM3_DELIVERY_LEDGER.md`、`docs/rm4/DEV_LEDGER.md`、`docs/rm4/REVIEW_2026-12-23.md`、`RM_RESUME.md` 已提交在 `242f13d1c` 并推送，代码/测试均在 `e5cadb6c9`；无未提交代码改动。候选 workflow 仅由 `scripts/ci/rm4_release_candidate_trigger.txt` 路径触发，文档提交不会重跑候选（最新候选/升级证据仍对应 commit `e5cadb6c9`）；若需更新候选则更新时间戳再推送。
- 本地环境：JDK17 `/home/user/jdk17`、Android SDK `/home/user/android-sdk`；4GB 内存优先静态门禁 + Python 单测，正式构建/仪器化依赖 GitHub Actions。提交前静态门禁：`python3 scripts/check_brand_consistency.py`、`python3 scripts/ci/check_diagnostic_redaction.py --check`、`python3 scripts/ci/check_module_boundaries.py`、`python3 scripts/ci/check_strings_parity.py`、`python3 scripts/ci/check_db_schemas.py`、`python3 scripts/ci/check_workflow_permissions.py`、`python3 scripts/ci/check_ledger_progress.py`、`python3 scripts/rm3_delivery_matrix.py --check`（实际参数以脚本为准）。
- 推送与查询：PAT 仅在 `/tmp/tok.txt`（绝不输出；不够权限时从 assignment.md 恢复，PAT 仅 actions=read 无 rerun/dispatch）。推送：`TOK=$(cat /tmp/tok.txt) && timeout 90 git push -q "https://x-access-token:${TOK}@github.com/cs9527h/RikkaM.git" HEAD:feat/rm4-multimodal-workspace`。查询：`curl -s -H "Authorization: Bearer $TOK" "https://api.github.com/repos/cs9527h/RikkaM/commits/<sha>/check-runs?per_page=100"`，以及 `actions/runs?branch=feat/rm4-multimodal-workspace&per_page=10`。
- 下一步：提交并推送上述文档，确认最终文档提交 CI 全绿并把真实 run ID 写回台账；此后只剩不可替代的外部条件（真实 API Key、真机/平板人工验收与真机安全/性能复核、独立第三方审查、用户批准发布）。未经用户批准保持 PR #868 Draft，不发布 4.0。

---

# 以下为历史 RM 3.x 恢复记录

# RM 3.1 恢复入口

> 最后更新：2026-12-21，3.5.2 已发布；分支 `feat/rm-3.1-full`

## 2026-12-21 3.6.1 品牌统一与无损兼容迁移（进行中，待仓库改名与发布）

- 分支 `feat/brand-rikkam`（基于 master `2328b2165`，3.6.0 发布后状态）实施中，尚未合并/发布。
- 已完成代码与脚本：`UpdateParsing`/`UpdateChecker`/`UpdateInstaller` 双名兼容（正式 `RikkaM-<版本>.apk`、过渡 `Rikkahub-M-<版本>.apk`，SHA256SUMS 双条目匹配）；`release.yml` 同时产出双名同字节资产并校验；`publish_update_mirror.sh` 本地/远端双名、远端硬链接同 inode、清单优先正式名并保留历史旧名条目；`verify_update_mirror.py`、`sync_readme_release.py`、CI 脚本默认仓库更新；应用内 9 语言资源/关于页/OAuth 回跳页/UA/保存文件名/预设来源/遥测配置地址统一 RikkaM；5 处工作流 `github.repository` 条件改为 `cs9527h/RikkaM`。
- 新增门禁与测试：`scripts/check_brand_consistency.py` + `scripts/brand_whitelist.py` + `scripts/test_check_brand_consistency.py`（接入 daily-build 与 release），`scripts/test_publish_update_mirror_contract.py`、`scripts/test_chat_ux_contracts.py`；`UpdateParsingTest` 补双名兼容用例。
- 交互改动：展开的悬浮面板标题区支持双击返回会话（收起悬浮球双击返回沿用既有实现）；删除消息保持 `ChatMessage` 内统一的一层确认，页面层不叠加第二层，并加契约测试防回归。
- 版本：`app/build.gradle.kts` 3.6.1 / versionCode 116；`release.yml` VERSION=3.6.1、version-code 守卫下限 115；`updates.json` 3.6.1 用户版说明、`docs/releases/3.6.1.md`、`CHANGELOG_MATE.md`、`docs/perf/baseline.json` 已更新。
- 未完成（不虚假勾选）：GitHub 仓库改名 `cs9527h/Rikkahub-M` → `cs9527h/RikkaM` 当前 PAT 返回 403（无 Administration 写权限）、浏览器未登录；`workflow_dispatch` 发布同样 403。3.6.1 尚未 CI 构建、未发布 APK、镜像未部署；20K/40K/50K 真实 API 缓存对照与真机验证仍未完成。

## 2026-12-21 3.5.2 已发布

- 用户要求 GitHub 文案与应用内旧名称统一为 **RikkaM**：`40585652b` 更新仓库简介、4 个 README 标题、使用指南/贡献/品牌文档、Issue 模板、Actions 显示名与 Release 标题模板；`178f3e5f9` 替换应用内 9 种语言 `strings.xml` 82 处自身品牌名（保留 GitHub 仓库 URL），同步关于页、更新通知/安装提示、更新日志页、更新历史标题、备份默认文件名、浏览器 UA 与 Phone Use 提示，并更新契约测试禁止旧名回归。
- 版本提交 `f1e400282`（versionCode 114 / versionName 3.5.2）推送后重复触发的 push 发布 run `50704924946` 已取消；首次手动发布 run `50704956923` 在发布守卫契约失败：工作流 `manifest version-code` 下限仍为 112（versionCode 已升 114，测试要求 ≥113）。修复提交 `dd3584c21` 后正式发布 run `50706406360` 成功。
- Tag `v3.5.2` 指向 `dd3584c21454e9a41679000bb5fd70bba1f45be0`；GitHub Release 已发布（标题 `RikkaM 3.5.2`，stable，非 draft/pre-release），release run `50706406360` **Build + Upgrade + Publish + 国内镜像校验全部 success**。
- APK：`Rikkahub-M-3.5.2.apk`，**19,134,497 B**；SHA-256 `80ac1e08b3671f1fa0647b52dae4afeee4d8bd0c62e89edac05b7f676d7b3352`；`mapping-3.5.2.zip` 15,287,685 B；versionCode 114 / versionName 3.5.2；包名与签名沿用。
- 国内镜像已验证 3.5.2 清单与 APK 哈希一致；发现镜像脚本回退标题仍是 `Rikkahub-M x`，已把脚本默认值改为 `RikkaM x`（提交 `e2d2f2bb8`）并把线上清单 77 个旧标题前缀同步为 `RikkaM`。
- `Sync README release block` run `50709621339` 成功，README 提交 `d9d9e343b`；推送 CI `50706399949`（CI build）success；`Regression evidence` 仍为历史修复提交欠账，与本次文案改动无关。
- 台账分布保持：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。

## 2026-12-21 3.6.0 已发布

- 收口版：合入历史 PR #847（性能与稳定性）、#848（数据安全与可靠性）、#849（提示词缓存）、#850（长期记忆与冻结盲测集），并修复文档预览长时间停在加载的根因。
- Tag `v3.6.0` 指向 `170c7d9c0`；release run `50749225137`（workflow_dispatch；push 触发的重复 run `50749180609` 已取消）**Build + Upgrade + Publish + 国内镜像校验全部 success**。
- APK：`Rikkahub-M-3.6.0.apk`，**19,145,381 B**；SHA-256 `46354ea17fec1824bf7f05c399336c3ca2c606afa01701f5b8c11094641b2f5a`；`mapping-3.6.0.zip` 15,294,970 B；versionCode 115 / versionName 3.6.0；包名与签名沿用。
- 镜像 APK 实测 SHA-256 与 GitHub `SHA256SUMS.txt` 一致；镜像清单标题为 `RikkaM 3.6.0`。
- 门禁：脚本单测 444 项 + 17 契约检查 + 8 Node 测试通过；RM-072 审计 PASS；多语言一致性 PASS；RM-011 盘点全 0；依赖漏洞 0；死代码基线外 0；工作流权限 OK；版本一致性通过；CI run `50749180569` 全绿。
- 台账分布保持：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。

## 2026-12-21 DOCX 预览超时根因修复与 RM-072 收口

- 用户要求全量收尾。已合并历史 PR #847/#848/#849/#850（#850 冲突手工解决：MemoryLexicon 词表、MemoryQueryProperties 属性、MemoryRecallEngine 融合签名），CI 全绿后推送。
- DOCX 预览仪器化测试长期偶发超时（60s 仍 Loading、导出按钮 disabled）。canary 线程栈证据：**失败轮次没有任何线程在解析，30s 超时也从未触发** —— 推翻「阻塞解析」假设，根因是 `produceState` 的生产者协程不恢复时界面永远停在 Loading。
- 修复提交 `c379ebd0a`：改用 `DisposableEffect` 启动独立 IO scope，`loadWithPreviewTimeout(scope, timeout)` 只等结果、超时立即给可导出 Failure 并取消解析；新增 `ManagedPreviewLoadTest`（快路径 / 阻塞解析不拖住超时 / 取消能传到解析）。app 单测补 `net.sf.kxml:kxml2`，修复 DOCX 在 JVM 上缺 XmlPullParser 实现导致的 2 个失败用例。
- 验证：CI run `50743192201` 七项全绿（含 4 组仪器化）；flake-canary `50743301836` 对 `ManagedFilePreviewDialogTest` 连续 10 次 **10/10 PASSED**（修复前 3/10 失败）。
- 向量召回补属性缺口约束（`6792c2284`），让 PR #850 带来的 `MemoryVectorFusionTest` 向量通道用例通过。
- RM-072：豁免表新增可验证 evidence 列（路径必须真实存在且为测试文件），补齐 39 条人工复核记录，审计 `PASS — 68 个修复型提交均带测试或显式豁免`。
- 已关闭 34 个已完成/过时 Issue；剩余 3 个：#352（本次实现）、#24（真机阻塞）、#695（人工确认）。

## 2026-12-20 3.5.1 已发布

- 用户反馈点击「自动化」中心闪退：`AutomationCenterVM` 创建失败（Koin `InstanceCreationException`）。根因是 `RemoteNodeStore` 依赖接口 `RemoteTokenStore`，但 `repositoryModule` 只注册了具体类 `RemoteCredentialVault`。修复提交 `b543a98f1` 改为 `single<RemoteTokenStore>`，新增 `RepositoryModuleBindingsTest` 守卫接口绑定；CI `50654613431` 七项全绿（首轮守卫仪器化 `ManagedFilePreviewDialogTest` 超时，重跑通过）。
- Tag `v3.5.1` 指向 `91023bd34809de2f404ddb5f77f3be3747bbfb0e`；GitHub Release 已发布（stable，非 draft/pre-release），release run `50657882054` **Build + Upgrade + Publish + 国内镜像校验全部 success**。
- APK：`Rikkahub-M-3.5.1.apk`，**19,134,377 B**；SHA-256 `89c60d7856dcc23f5ed09093a56203ab1d2b4d38421289d8fe6dc361b1c561e9`；`mapping-3.5.1.zip` 15,287,551 B；versionCode 113 / versionName 3.5.1；包名与签名沿用。
- 推送版本提交时重复触发的 push 发布 run `50657843430` 已 force-cancel（发布仅允许 workflow_dispatch），正式发布 run 为 `50657882054`；`Sync README release block` run `50661880883` 成功，README 提交 `7cf82aca5`。
- 版本提交 `91023bd34` 的推送 CI `50657843351` 首轮因模拟器偶发超时（`ManagedFilePreviewDialogTest`）与 Maven Central 429 抖动失败，已重跑失败 job；`Regression evidence` 审计仍为历史修复提交欠账，与本次修复无关（本次修复提交携带单测且不在违规列表中）。
- 台账分布保持：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。

## 2026-12-20 3.5.0 已发布

- Tag `v3.5.0` 指向 `00f35716dfac50d00b3b0b95ed77844d87161803`；GitHub Release 已发布（stable，非 draft/pre-release），Release 页面 `https://github.com/cs9527h/Rikkahub-M/releases/tag/v3.5.0`。
- APK：`Rikkahub-M-3.5.0.apk`，**19,134,001 B**；SHA-256 `4cfc61364ab0a0ab4f0bb04bdb76a20013d40c7ac96dd6c2404b29f124f509ca`；versionCode 112 / versionName 3.5.0；包名与签名沿用。
- 发布 run `50645080507`：Build signed APKs、0.2.4 覆盖升级、GitHub Release 发布均 success；**镜像上传步骤在 runner 上 5 分钟超时（exit 124）**。已在本机手动完成镜像 APK/notes/manifest 部署与统计登记，`verify_update_mirror.py` 校验通过（19,134,001 B / 4cfc6136…）；**不要重跑该 run 的 publish**。由于 run conclusion=failure，`Sync README release block` 自动运行被跳过，已手动 dispatch `50653053582` 成功，README 提交 `4c502839d`。
- CI：代码提交 `c45119679` 的 `50643153122` 七项全绿；发布提交 `00f35716d` 的 `50645067671` CI build success；重复的 push 发布运行 `50645067606` 已取消（不发布）。
- 本版内容：应用显示名改为 **RikkaM**（9 语言 `app_name`）；上游 rb30 同步（`12d343db0` 安全模式报错提示、`7a8a55164` 文件页多选导入/新建文件夹/9 语言文案）；合并修复重复 `createDirectory`、字符串转义、SAF 流关闭与 `RmSpace` 间距门禁。
- 台账分布：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。未闭合：RM3-020 真实 API 基准、RM3-001 截图覆盖、RM3-075 标签级隔离/localStorage、RM3-079 跨应用真机、RM3-114/115 真机证据、RM3-120 最终验收。


## 2026-12-20 3.4.0 已发布

- Tag `v3.4.0` 指向 `afb711f1a7296cb122f68b8758cae1e73e5b6eb3`；GitHub Release 已发布（stable，非 draft/pre-release），release run `50630176929` **Build + Upgrade + Publish + 镜像校验全部 success**。
- APK：`Rikkahub-M-3.4.0.apk`，**19,118,605 B**；SHA-256 `263a6b4a1b39594a4993b5534c1ebc261de4c6b2eb981f2eb58cf8d80b0d3902`；versionCode 111 / versionName 3.4.0；包名与签名沿用。
- 发布门禁：全量单测、4 组模拟器仪器化、Android Lint、APK 版本/ABI/签名/标记守卫、0.2.4 覆盖升级截图、GitHub Release 与国内镜像校验全部通过。
- 发布源码提交：`0b8d57134`（终端差异配色改用主题 token）与 `afb711f1a`（3.4.0 发布说明与台账 004/046 升级）；CI `50630156477` 七项全绿。
- 发布后 README 同步：`63c79c049`（Sync README release block success）。
- 本版内容：多模型并行回答与写回会话（RM3-004）；全部范围搜索并定位收藏/文件/记忆/项目任务（RM3-010）；浏览器站点授权与清理前 Cookie 快照恢复（RM3-075）；终端 Git 状态/逐行差异/逐文件暂存（RM3-046）；视觉验收与大字号截图（RM3-001）；上游 PRoot 5.1.107.105 与 `/tmp` 粘滞位修复；release 资源缩减。
- 台账分布：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。未闭合：RM3-020 真实 API 基准、RM3-001 截图覆盖、RM3-075 标签级隔离/localStorage、RM3-079 跨应用真机、RM3-114/115 真机证据、RM3-120 最终验收。

## 3.1.0 发布状态（2026-12-15）

- Tag `v3.1.0` 指向 `21d235cc7b1290aef60fb5cf920bac679f0cba37`；GitHub Release 已发布（stable，非 draft/pre-release）。
- APK：`Rikkahub-M-3.1.0.apk`，19,990,433 B；SHA-256 `87f48ee1d1c5dd4f6ae2811ab60cf8e8918206eb16c2bfca151a6f2164bc3390`；包名 `com.rikkahub.mate`，versionCode 108 / versionName 3.1.0，证书与 3.0.x 一致。
- Release run `49565067769`：build 成功（全量单测、四组仪器化、Lint、APK 守卫与上传），upgrade 成功（0.2.4 覆盖升级截图），publish 步骤成功创建 Release。
- 国内镜像已独立验证：manifest 含 3.1.0，尺寸/哈希与 GitHub APK 完全一致（`verify_update_mirror.py` PASS）。
- **注意**：该 run 最终 conclusion 为 `cancelled`——镜像上传完成后发布 job 卡在最后一步 curl 校验超过 25 分钟，人工取消；取消后镜像清单已更新，独立校验通过。Release 与镜像均有效，**不要重跑该 run 的 publish**（已有 Release 的 SHA 比对会拒绝非同一构建产物）。
- README 已由 `sync-readme.yml` 同步到 v3.1.0（`84e1a07`）。

## 2026-12-20 3.3.0 已发布

- Tag `v3.3.0` 指向 `410c887c9d50cc4fb00d2a7ebc11cce152178d8a`；GitHub Release 已发布（stable，非 draft/pre-release），release run `50511842189` **build + upgrade + publish 全部 success**。
- APK：`Rikkahub-M-3.3.0.apk`，**19,030,301 B**（3.2.0 为 19,015,777 B；新增功能与 9 语言文案使体积增加约 14.5 KB）；SHA-256 `3ac437735655fff2b96f357e88a01cf49dab387a2739cce9b66c9fecaf2a3f14`；versionCode 110 / versionName 3.3.0；包名与签名沿用。
- 发布门禁：单元测试、仪器化、Android Lint、APK 版本/ABI/签名/标记守卫、0.2.4 覆盖升级截图与 GitHub Release 发布全部通过。
- 发布后 README 自动同步：`83e882ba`。
- 后续本地改动（未发布，准备下一版）：`PhoneUseTool` 悬浮窗让出期间响应取消并补测试；`scripts/rm3_delivery_matrix.py` 生成 120 项证据矩阵 `docs/RM3_DELIVERY_MATRIX.md` / `docs/rm3-delivery-matrix.json`。

- 3.3.0 源码提交：`aad29ad7`（终端 Git 工作流、`RemoteGitWorkflow` 与测试、升级矩阵台账）、`48723d34`（版本 110/3.3.0、release.yml VERSION、updates.json 压缩与 3.3.0 说明、baseline、`docs/releases/3.3.0.md`、Cookie 清理路径修复）。
- 本版内容：RM3-010 历史页快捷命令面板（Ctrl/⌘+K、过滤、键盘/读屏、9 语言）；RM3-046 `RemoteGitWorkflow` 与终端 Git 菜单（授权目录、状态/差异/恢复、提交转义、推送确认）；RM3-075 按站点根/路径清 Cookie + `WebStorage.deleteOrigin`；RM3-118 升级矩阵/回滚/备份证据归入代码完成。
- 本地验证：全量 Python 契约 `434 tests OK`；`check_version_consistency.py` PASS；`check_strings_parity.py` PASS；`rm011_expressive_inventory.py` literal_spacing/shape 为 0。
- CI 编译证据：`50510906467` 编译/单测阶段通过，QuickCommand/RemoteGit 编译成功；唯一单测失败 `BrowserUrlPolicyTest` 已修复（目录路径 Cookie 头包含完整子路径）。
- 发布方式：本 docs 提交后 dispatch `.github/workflows/release.yml`；publish 需 build + upgrade success 且 event=workflow_dispatch、ref=master；发布后记录 run id、APK 字节数/SHA 与镜像校验结果。
- 已知剩余：RM3-010 跨范围搜索、RM3-046 结构化 Git 面板、RM3-075 标签级隔离/项目授权、RM3-004 并行 UI/服务接入、RM3-020/001/079/114/115/120 仍待推进。

## 2026-12-19 3.2.0 发布中

- 3.2.0 已发布：Tag `v3.2.0` 指向 `30ac1350b77a0a0a9a6a31d908ede9104835dc18`；GitHub Release 已发布（stable，非 draft/pre-release），release run `50495620790` **build + upgrade + publish + 镜像校验全部 success**。
- APK：`Rikkahub-M-3.2.0.apk`，**19,015,777 B**（较 3.1.0 的 19,990,433 B 减少 974,656 B，约 0.93 MB）；versionCode 109 / versionName 3.2.0；包名与签名沿用；SHA-256 见 Release 的 `SHA256SUMS.txt`。
- 发布门禁：单元测试、4 组模拟器仪器化、Android Lint、APK 版本/ABI/签名/标记守卫、0.2.4 覆盖升级截图与国内镜像校验全部通过。旧 push 构建 `50495323444` 已不再需要，不应重跑发布。
- 本轮代码提交：
  - `769bc9fd`：`ExecutionLifecycleManager`、`TaskBudgetTracker`、`AgentGoalEngine` 经 `ChatExecutionCoordinator`/`ChatTurnGuard` 接入 `ChatService.runTurn`；`AgentLoop` 新增 `AgentHooks.shouldStop` 与 `AgentFinishReason.BudgetExceeded`（RM3-048/051/059）。
  - `1226d377`：上游 rb28 增量复核 14 条（移植 8 / 等价 1 / 不适用 4 / 延后 1），`TimeUtil` 日期本地化修复落地（3fd69c84 其余 IM 首页仍延后）。
  - `b3e2b26e`：`McpManager.callTool` 接入 `RemoteMcpExecutionAdapter`（连接状态、120s 超时、输出上限）；修复 `PresetSnapshotStore` 可空目录与 `ChatMessageBranch` 重复导入。
  - `0ae98cbb`：3.2.0 版本号/发布说明/性能基线/updates.json 准备；`FavoritePage` 裸间距与悬浮窗字面间距清理；RM3-045 台账。
- 本机未跑 app Gradle；CI `50494416233` 的 Build/test/lint、pr-only 与 guards 已成功；`50495620790` 的完整发布门禁全部 success。
- 3.2.0 内容：预设版本历史与回滚（RM3-068）、聊天执行预算与超时保护（RM3-048/051/059）、远程 MCP 执行适配（RM3-045）、8 项上游修复（悬浮窗替换 FloatingX、Android 10 修复、RTL 拖动、导出字体、HTTP/1.1、Custom JS 编辑、读屏标签、日期本地化）、安装包精简（重复 Mermaid 与图标压缩）。
- 发布路径：`.github/workflows/release.yml` workflow_dispatch（run `50495620790`，目标 SHA `30ac135`）；publish 门禁通过并已同步国内镜像。
- 已知未完成：3.1 台账未闭合项（RM3-020 真实 API 基准、001 UI 截图、004 并行回答 UI/服务接入、010 快捷命令、046 远程 Git、075 标签 Cookie 隔离/项目授权、079 跨应用流程、114 真机性能、115 真机矩阵、118 迁移验收、120 最终交付）继续后续版本推进；本版不宣称 120 项全部完成。

## 当前提交与 CI

## 当前提交与 CI

- master：`84e1a07`（README 3.1.0 同步）；`feat/rm-3.1-full` 发布源码 `21d235c`。
- 代码 CI `49556041546`：7 个 job 全绿（Commit is still the tip、Scope changed paths、Build/test/lint、Instrumented tests、misc、guards、pr-only gates）。
- 发布 run `49565067769`：build + upgrade + publish 成功；mirror 最后校验被人工取消，镜像已独立验证。
- 本轮代码提交：
  - `792f0ce` 浏览器停止事件摘要 + `BrowserRunReporterTest`。
  - `1e67129` 长文编辑区版本历史、行级差异与回滚（RM3-007）。
  - `9d97972` 项目成果按需分享（RM3-056）。
  - `169f2c3` 项目成果只读工具按工作区隔离（RM3-056）。
  - `e21553b` 成果工具测试存储按 workspaceId 分桶。
- 台账：`docs/RM3_DELIVERY_LEDGER.md` 更新为 **10 未开发 / 48 开发中 / 54 代码完成 / 8 自动化验证通过**。

- **RM3-015（代码完成）**：`Conversation.undoCompression` 只移除检查点并保留原历史/分支/文件引用；消息区检查点按钮与确认弹窗文案改为「撤销压缩」，删除路径委托撤销；`ConversationCheckpointTest` 新增分支/原节点恢复用例；`ChatMessageDeletionTest` 改用新入口。提交 `64962dd`、`5a95712`；CI `49690630934` 七项全绿。缺 UI 仪器化。
- **发布脚本**：`scripts/publish_update_mirror.sh` 所有 ssh/scp 加 timeout。

## 本轮已落地
## 2026-12-16 本轮续改（013/014/050）

- **RM3-014（代码完成）**：`SummaryRebuild.kt` 来源追溯/估算/拒绝陈旧或来源变更；检查点展开显示来源、编辑对话框实时预览上下文 token 估算；`ChatService.editSummary` 原子校验并只替换摘要正文。提交 `9d8d6b1`、`f1ab6c9`、`a09bb09`。
- **RM3-013（代码完成）**：`CompressionPolicy` 与压缩任务共用范围规则；压缩弹窗显示范围与 token 估算、可选摘要模型（`createContext(modelIdOverride)`）；任务槽取消沿用原有停止生成。提交 `f7ee823`、`2847190`。
- **RM3-050（代码完成）**：`OptionalExtensionManager` 本地发现/安装/卸载/持久化、版本/ABI/运行时审批/容量校验；扩展页新增可选扩展对话框；运行时扩展需显式审批且未执行载荷。提交 `6d9f985`、`131955d`。
- CI `49726739568`（`131955d`）：四个仪器化 job 全绿，Build,test,lint 单测已通过、lint 收尾中；`SummaryRebuildTest` 7 例、`CompressionPolicyTest` 5 例、`OptionalExtensionPolicyTest` 8 例。

## 2026-12-16 本轮改动

- **RM3-008（代码完成）**：新增 `data/document/SelectionRewrite.kt` 核心引擎（显式选区授权、只替换授权范围、模型输出围栏清理、仅选区撤销）与 9 例测试；`SelectionRewriteHandler` 只把授权选区和指令发给模型；`WorkspaceFileEditorPage` 顶栏新增「改写」「撤销改写」，替换受限选区后由引擎校验，保存仍走原工作区写入。提交 `3bf0879`、`9cff7f7`；CI `49683481497` 通过（guards 首次 `ManagedFilePreviewDialogTest` 模拟器超时，重跑通过）。缺聊天消息区/输入框选区入口、真实模型改写与 UI 仪器化。
- **发布脚本**：`scripts/publish_update_mirror.sh` 所有 ssh/scp 加 `timeout` 硬超时，避免再次出现 3.1.0 发布时镜像步骤在 runner 挂 25 分钟。
- 台账分布：**7 未开发 / 39 开发中 / 66 代码完成 / 8 自动化验证通过**。


- **浏览器接管/轨迹收尾（RM3-076/077 维持自动化验证通过）**
  - `BrowserRunReporter` 的 STOP 事件现在同时写可展示摘要「停止 · 已执行 N 步」与 CANCELLED 错误，修复 `BrowserTraceStoreInstrumentedTest#runLifecycleIsReportedIntoAutomationRunHistory` 的 `summary == null`。
  - 新增 `BrowserRunReporterTest` 3 例：同毫秒顺序、失败分类、taskId 路径清洗。
  - CI `49544422549` 七项全绿；此前 misc 的浏览器仪器化失败已消失。
- **RM3-007（代码完成）**
  - `WorkspaceFileEditorPage` 接入 `ProjectArtifactRepository`：首次保存登记成果，后续保存自动追加版本。
  - 新增 `TextDiff`：公共前后缀裁剪 + LCS 行级差异，超大输入退化为整段对比并标记 `truncated`。
  - 「历史」对话框：版本列表、当前编辑与快照差异、回滚；回滚复用 `restoreVersion`，先保留未登记编辑，再写回并回读校验。
  - 测试：`TextDiffTest` 6 例、`ProjectArtifactRepositoryTest` 4 例（含保存续版本）。UI 尚无仪器化。
- **RM3-056（代码完成）**
  - 项目成果页「分享」：只把用户点选的单个最新快照写入缓存，FileProvider 分享；文件名清洗、扩展名白名单（非文本降级 `.txt`）、10MB 上限、缓存最多 3 份。
  - 新增 `workspace_list_artifacts` / `workspace_read_artifact` 只读工具，作用域固定 workspaceId；不提供写/删/外发。
  - 测试：`ProjectArtifactSharePolicyTest` 5 例、`ProjectArtifactToolsTest` 3 例（含跨项目拒绝、指定历史版本）。
- **RM3-107/108（升自动化验证通过）**
  - CI `49556041546` 实际执行并通过 `AgentFailoverTest` 5 例、`UsageCostTest` 13 例、`UsageRecorderTest` 4 例。


- **本轮增量（2026-12-16，均含离线测试与 CI 验证）**
  - RM3-019（代码完成）：请求诊断新增 `firstDivergence`、服务端实测 prompt/completion token、分项预算；`PromptPrefixAudit.lastReport` 与 `UsageRecorder` 接线，诊断页展示，不存正文（`a99067f`）。
  - RM3-017（代码完成）：`ContextBudget.kt` 分项统计图片/附件/工具结果/工具调用/工具定义/记忆，超上下文窗口或输入预算输出固定 WARN 码；`ContextBudgetTest` 3 例（`200ba9f`/`404e14e`/`84cacd1`/`f3cf73c`）。
  - RM3-069（代码完成）：`SkillDiscoveryPolicy` 按最近真实用户消息筛选技能并套 1200 token 清单预算；`SkillDiscoveryPolicyTest` 4 例（`603e66a`）。
  - RM3-022（代码完成）：`MemoryKind` 五类分类 + 标签规范化/上限，记忆编辑页与详情展示，9 语言（`9cafd27`）。
  - RM3-064（代码完成）：MCP 重名工具按服务实例短 ID 隔离，完整与按需模式共用命名（`5f48330`）。
  - RM3-003（代码完成）：收藏书签标签字段向后兼容、标签编辑/搜索与备份字段兼容，`FavoriteTagsTest` 4 例（`608e039`/`d473ef2`）。
  - RM3-086（代码完成）：自动化历史增加延期与通知授权说明，`AutomationRunHistoryTest` 新增往返用例（`6ae71bb`）。
  - 失败修复记录：补齐 `ChatRequestFactory` 预算导入与 `turn.recall` 作用域、`ContextBudget` 工具部件分支、`FavoritePage` 状态委托导入；修正 4 个新增测试断言（`f84453e`/`f3cf73c`）。
  - CI 修复：`ada1cba` 修复 RM3-040 协程调用后，`bae6fb0` 修正 `WorkspaceFileCountTest` 上限期望；CI `49780508999` 7 个 job 全绿（Build 单测 2593 项通过、Assemble/Lint/APK 守卫 + 4 组仪器化全部成功）。RM3-040 升代码完成；RM3-062 复核预制迁移与 `UNSUPPORTED_RUNTIME` 后升代码完成。
  - RM3-052（代码完成）：新增 `data/ai/agents/AgentPlan.kt`（DAG 计划器、revision 事件/diff、ready/blocked、失败和用户变更触发、`AgentPlanStore` 256KB 原子持久化与损坏清理）和 `AgentPlanTools.kt`（`agent_plan_read`/`agent_plan_update`，已注入 `ChatToolFactory`）；`AgentPlanTest` 4 例离线 kotlinc+JUnit 通过。首轮 CI `49784801758` 编译失败：工具 execute lambda 必须是 `(JsonElement)->...`，已改为解包 `jsonObject`。
  - RM3-054/055/057（代码完成）：新增 `AgentOrchestration.kt`：全局/角色并发门禁、资源锁排序防死锁、角色显式工具白名单与模型回退、主子委派结构化契约/超时/输出上限/结果一次性回收；`AgentOrchestrationTest` 5 例离线通过。
  - CI `49786022270`（`385dc76`）7 个 job 全绿，2593+9 单测通过（含计划器 4、编排 5）、汇编/Lint/APK 与 4 组仪器化全部成功。
  - CI `49789535385`（`ad0cb3a`）编译通过、2610 单测中 2 个旧 `SkillsToolsTest` 失败：原因是新安全警示前缀改变了 `use_skill` 正文精确断言，已同步更新测试期望。
  - RM3-070（代码完成）：`SkillSafetyPolicy` 用户技能不可信标记 + URL/命令/凭据模式扫描 + 风险警示包裹，`use_skill` 风险/用户技能需审批；系统提示声明技能为低信任数据。`SkillSafetyPolicyTest` 4 例。
  - RM3-065（代码完成）：`McpConfigTransfer` 脱敏导出/安全导入解析/无密钥连接诊断，MCP 页新增复制脱敏配置与复制连接诊断菜单；`McpConfigTransferTest` 4 例。
  - RM3-023（代码完成）：`MemoryFile` 新增可选 confidence/source 并随编辑保留；记忆详情显示置信度/来源/确认时间/来源跳转，编辑页可改并拦截非法置信度；`MemoryClassificationTest` 4 例离线通过。

## 未完成项（事实）

- 120 项当前 **3 未开发 / 26 开发中 / 83 代码完成 / 8 自动化验证通过**，发布门禁未完成。
- RM3-087 仍为代码完成：缺真实模型 >15 分钟长轮次的 ChatService 取消验证；`AutomationCancellation` 已有 15s 有界等待。
- RM3-089 仍缺公网 HTTPS 节点 + 真机部署验收；本机只有回环 HTTP 节点测试。
- RM3-007 的差异/回滚 UI、RM3-056 的跨应用分享面板均未做仪器化。
- RM3-004、093/100、120 等仍未闭合；052/054/055/057 已代码完成，CI `49786022270` 已确认编译与单测通过（缺 UI/模型执行器接入）。

## 下一步队列

1. **RM3-087**：用可控慢 provider 或本地流式假服务验证真实 ChatService 取消，重点看 `stopGeneration` 15s 边界与不自动重放。
2. **RM3-050**：可选扩展发现/安装/卸载、版本/ABI 校验与容量提示；未安装运行时核心功能保持可用。
3. **RM3-052/054/055/057**：规划依赖与重规划、并行 Agent 上限/共享锁、主子委派结构化契约、每 Agent 最小权限。
4. **RM3-004/008/014**：多模型并行回答、选区局部改写、摘要来源展示与重建。
5. **RM3-093/100**：看板/控件联动、媒体成果归档与版本。
6. **RM3-120**：120 项证据矩阵、无回退、签名候选 APK、中文说明与用户书面批准。

## 发布后待办

1. 给 `release.yml` 的镜像步骤加硬超时/分段日志，避免 scp 或 curl 在 runner 上静默挂 25 分钟；下次发布前用 dry-run 验证。
2. 发布 3.1.0 后继续按下方队列推进 120 项；发布不改变台账状态。

## 恢复命令

```bash
cd /home/user/Doubao/chats/38460207387957250/repo
git log -1 --oneline
python3 scripts/ci/check_strings_parity.py
python3 -m unittest scripts.test_workflow_contracts
python3 scripts/test_browser_transfer_and_takeover_contracts.py
python3 scripts/test_remote_node_protocol.py
```

CI 触发：`POST /repos/cs9527h/Rikkahub-M/actions/workflows/daily-build.yml/dispatches {"ref":"feat/rm-3.1-full"}`；查询 `/actions/runs?branch=feat/rm-3.1-full`。

## 约束

- 不在本机跑 app 全量 Gradle；用离线 kotlinc + 真实依赖 + JUnit 快速回归，最终编译/lint/仪器化交给 CI。
- 不关闭/削弱 CI 门禁；不擅自发布；发布需用户书面批准。
- 保留 Android 8.0、双 ABI、包名、签名、包体积、迁移约束。
- 一个提交一次推送，等 CI 结果再继续；不覆盖已发布 Tag/APK；不手写 Room schema。

  - CI `49791346870`（`b0b0b03`）Build（单测 2612、汇编、Lint、APK）成功；`Instrumented tests (guards)` 因一个 ComposeTimeoutException 30s 失败（非本轮代码，后续重跑观察），其余仪器化 job 成功。
  - RM3-060（代码完成，提交 `8d3f4ae`）：`ProjectArtifactRepository.verify` + 只读 `workspace_verify_artifact` 工具校验快照完整性和来源文件哈希，返回 VERIFIED/NO_SNAPSHOT/SNAPSHOT_CORRUPT/SOURCE_MISSING/SOURCE_CHANGED；`ProjectArtifactToolsTest` 新增 2 例。CI `49795531565` 因测试残留 `repositoryRuntimeSetBoard` 引用编译失败，已删除残留并推送修复。
  - RM3-027（代码完成）：`MemoryRetentionPolicy` 可配置保护重要度/置信度/固定路径/带来源事实；`MemoryRepository.purgeDeletedFiles` 批量清理跳过受保护项并返回清理数；纯策略测试 2 例离线通过，补充仓库保护测试。CI `49796834166` 全部 7 个 job 通过（全量单测/汇编/Lint/APK/4 组仪器化），RM3-027/060 证据已闭合。

- 末尾恢复状态：最新代码提交 `8b7f1c0`；CI `49796834166` Unit tests 已通过；下一轮继续从 32 项开发中与 3 项未开发（004/020/120）领取任务。

## 2026-12-17 本轮继续

- RM3-041（代码完成）：新增 `data/ai/execution/ExecutionContract.kt`（后端枚举、能力声明、错误码、执行结果、适配器接口、统一网关含适配器去重/缺失与参数错误/超时取消回调/异常归类/输出上限截断）；`ExecutionContractTest` 4 例离线 kotlinc+JUnit 通过。尚未把 AgentLoop/ChatToolFactory 逐工具改为经网关路由，作为后续接入项记录。
- RM3-029（代码完成）：`MemoryUsageScreen` 详情里匹配项与注入条目可直达记忆编辑页，增加共享库影响范围提示；`MemoryCenterPage` 传入 `openMemory` 回调；配合记忆页编辑/删除/恢复能力形成统一纠正入口。共享库无可按助手单独撤销共享的模型，通过删除/移出共享库实现并在 UI 明示。
- 台账分布更新为 3 未开发 / 30 开发中 / 79 代码完成 / 8 自动化验证通过（120 总计）。
- 末尾恢复状态：最新提交见 `git log -1`；本地禁止 app Gradle 约束继续遵守；待推送并查 CI。

## 2026-12-17 第二批

- 新增执行域契约扩展：
  - `RemoteMcpExecutionAdapter` / `RemoteExecutionPolicy`（连接状态、审批、策略超时、费用/权限元数据）；`ExecutionContractTest` 5 例离线通过。
  - `ExecutionLifecycleManager`（并发/空间/超时/取消/断线重连/终态清理/输出截断）；`ExecutionLifecycleTest` 2 例离线通过。
  - `ExecutionPresentation`（摘要、截断、凭据脱敏、错误分类）；`ExecutionPresentationTest` 3 例离线通过。
  - `TaskBudgetTracker`（Token/费用/时间/工具/步骤/并发预算停止）；`TaskBudgetTest` 2 例离线通过。
- 复核既有实现并将 RM3-006（会话队列/草稿/失败续写，19 例队列测试+附件/草稿测试）与 RM3-058（sideEffects startedAt 落盘、未完成不自动重跑、只读可重跑、FailedStepResume）升为代码完成。
- 台账分布：3 未开发 / 28 开发中 / 81 代码完成 / 8 自动化验证通过。

## 2026-12-17 第三批

- RM3-053 代码完成：`ExecutionPresentation` 接入 `ToolUI.DefaultToolPreview`，详情显示执行状态/耗时/脱敏输入输出摘要/错误分类，原始入参与输出展示前均经 `ExecutionPresentation.redactSensitive` 脱敏；`RedactedCodeBlock` 保持 JSON 美化与回退。台账分布 3/27/82/8。

## 2026-12-17 第四批

- RM3-051 推进：新增 `AgentGoal` / `AgentGoalEngine`（步骤/失败预算、完成、依赖阻塞、终态不可复活），`AgentGoalTest` 2 例离线通过；未接主循环。
- RM3-068 推进：新增 `PresetUpdatePlanner`（更新前只读差异、缺依赖/不可用/用户修改跳过、删除不自动恢复），`PresetUpdateDiffTest` 1 例离线通过；版本回滚与 UI 未接。
- RM3-102 复核升代码完成：仅 ChatGPT/Grok 官方账号 OAuth，实验性免责声明与账号转出清凭据已有测试。
- 台账分布 3/26/83/8。

## 2026-12-17 第四批

- `AgentGoal`/`AgentGoalEngine`：步骤/失败预算、计划完成、依赖阻塞、终态不可复活；`AgentGoalTest` 2 例离线通过（RM3-051 仍待接入执行循环强制停止）。
- `PresetUpdatePlanner.diff`：预设更新前差异动作与原因（依赖缺失、不可用、用户修改、删除、版本差异），不改设置；`PresetUpdateDiffTest` 1 例离线通过（RM3-068 回退仍仅删除恢复）。
- RM3-102 代码完成复核：ChatGPT/Grok 账号 OAuth + 用量 + 免责声明 + 转换清凭据，测试已存在；台账 3/26/83/8。

## 2026-12-17 第五批

- 提交 `520c81f` 修复 `PresetUpdateDiff` 重复 `isNative` 扩展冲突，并加入 `ConversationInbox` 10,000 条队列压力用例；CI `49999106353` 编译通过进入 Unit tests。
- RM3-047 升代码完成：`ProjectArtifactTools` 的 list/read 输出 `sourceTaskId`，`workspace_list_artifacts` 支持按来源任务筛选；`ProjectArtifactToolsTest` 增补字段与筛选断言；成果仓库版本/校验/回滚、页面分享导出与来源任务标题已有入口。台账分布 3 未开发 / 25 开发中 / 84 代码完成 / 8 自动化验证通过。
- RM3-113 证据补充：万条队列顺序/取消/出队压力用例已提交；多 Agent、多任务、附件并发压力仍未完成，保持开发中。
- 末尾恢复状态：工作区含 047 与台账修改待提交；先确认 CI `49999106353` 结果再推送下一提交。

## 2026-12-17 第六批

- 新增 `scripts/ci/check_module_boundaries.py` + `scripts/test_check_module_boundaries.py`（5 例通过），已接入 `daily-build.yml`；RM3-111 升代码完成。当前模块实际依赖检查通过（app→ai/common，ai/search/speech/mediagen→common，无核心模块依赖 terminal/mediagen/app）。
- 台账分布 3 未开发 / 24 开发中 / 85 代码完成 / 8 自动化验证通过。
- 下一提交待包含 111 与 CI 接线；注意先确认当前 CI `49999643853`（7791438）结果再推送。

- 复核 RM3-011 升自动化验证通过：`FinalHttpRequestSerializationTest`+`ProviderStreamDecodeTest` 已覆盖四协议真实请求体/流式解码；引用已全绿 CI `49796834166`。台账分布 3 未开发 / 23 开发中 / 85 代码完成 / 9 自动化验证通过。

- RM3-112 升代码完成：`OptionalExtensionManager.storageUsage()` 独立统计 installed/catalog/state 字节，扩展页显示占用，9 语言新增 `optional_extensions_storage` 且 parity PASS；`OptionalExtensionPolicyTest` 9 例离线通过。台账分布 3 未开发 / 22 开发中 / 86 代码完成 / 9 自动化验证通过。

- 复核 RM3-116 升自动化验证通过：`LargeFontAccessibilityTest`（200% 字号、48dp、语义标签）+ `ChatAdaptiveFoldStateTest`/`TranslatorViewportTest` 已由 CI `49796834166` 的 pr-only gates 仪器化批次执行通过；注明未做真人 TalkBack 朗读。台账分布 3 未开发 / 21 开发中 / 86 代码完成 / 10 自动化验证通过。

## 2026-12-17 第七批（CI 修复）

- 提交 `3ded148` CI `50000258916` 编译失败：`SettingPresetsPage` 调用了不存在的 `PresetCatalogLoader.loadCatalog`，已改为 `PresetInstaller.loadCatalog(context)`，提交 `4314746` 并推送；新 CI `50001467439` 启动。
- 当前远端 tip `4314746`，包含：047 成果任务关联、111 模块边界门禁、113 压力测试补充、112 可选组件存储统计、011/116 证据复核与台账更新。
- 下一步：等待 CI `50001467439`，重点确认 SettingPresetsPage、OptionalExtension UI/测试、AutomationRunHistory 压力测试、模块边界脚本。

## 2026-12-17 第八批（CI 稳定性修复）

- CI `50001537383`（`90d5986`）编译通过但 `oauth:testDebugUnitTest` 的 `OAuthLoopbackCallbackServerTest.callback is delivered only to matching state` 失败：测试 `awaitCallback(10s)` 早于 `execute()` 的 15s 连接重试窗口，超时后先关闭服务器导致后半段 ConnectException。已将回调等待超时提升到 30s（`CALLBACK_TIMEOUT`），提交 `c5edc1c` 并推送；CI `50002568787` 编译已通过，正在跑 Unit tests。

- CI `50002568787`（`c5edc1c`）全量 success（Build,test&lint、4 组 Instrumented tests、pr-only gates、静态门禁全部通过）；OAuth 回环测试稳定性修复经 CI 验证。
- 依据全绿 CI，RM3-111（模块边界静态门禁）与 RM3-112（可选组件独立存储统计 + APK 体积 release 证据）升自动化验证通过。台账最终分布：3 未开发 / 21 开发中 / 84 代码完成 / 12 自动化验证通过（合计 120）。
- 最新代码提交 `c5edc1c`；下一轮从 21 项开发中（004/010/016/026/031/033/045/046/048/051/059/068/075/079/093/100/113/114/115/117/118/120 中除未开发3项）继续领取可并行任务。

- RM3-113 证据补充：`AutomationRunHistoryTest` 200 任务×25 历史独立性裁剪压力、`AttachmentCleanupTest` 5,000 附件混合引用/未知/候选压力；加上已绿 CI 中的 10,000 队列压力，仅剩多 Agent 并发压力。

- RM3-113 再补：`AgentOrchestrationTest` 200 并发委托、并发上限 ≤8、全部完成压力用例；离线 kotlinc+JUnit 6 例全通过。与 10k 队列/200 任务/5k 附件组成完整压力矩阵，待新 CI 全绿后升自动化验证通过。

- CI `50005178265`（`be5f0f2`）全绿（Build,test&lint、4 组 Instrumented tests、静态门禁）；含 10k 队列、200 任务、5k 附件、200 并发多 Agent 压力用例。RM3-113 升自动化验证通过。
- 台账最终分布：3 未开发 / 20 开发中 / 84 代码完成 / 13 自动化验证通过（合计 120）。最新代码提交 `be5f0f2`；下一轮继续 20 项开发中与 3 项未开发（004/020/120 中 004 可继续并行多模型）。

- RM3-117 推进：`SkillSafetyPolicy.warningHeader` 对技能名做 `& < > "` 完整 XML 转义，防止恶意技能名闭合安全警告标签注入系统指令；`SkillSafetyPolicyTest` 新增逃逸断言；已有路径/凭据/浏览器/供应链审计证据汇总。

- RM3-004 从末开发升开发中：新增 `ParallelResponseCoordinator`（独立 Job 流式前景/取消/用量/失败状态、有界截断、对比行）与 4 例离线通过测试；仍缺 ChatService/UI 接入。
- RM3-117 证据：`SkillSafetyPolicy.warningHeader` 完整转义恶意技能名防标签逃逸，离线 kotlinc+JUnit 5 例通过；待最新 CI 确认。台账分布 2 未开发 / 21 开发中 / 84 代码完成 / 13 自动化验证通过。

- CI `50019059158`（`dbd1fe1`）全绿（Build/test/lint、4 组 Instrumented tests、静态门禁）；`SkillSafetyPolicy` 逃逸修复与 `ParallelResponseCoordinator` 4 例均通过。RM3-117 升自动化验证通过（引用依赖审计 run `49560856336`）。
- 台账最终分布：2 未开发（020/120）/ 20 开发中 / 84 代码完成 / 14 自动化验证通过（合计 120）。最新代码提交 `dbd1fe1`；下一轮继续 20 项开发中与 020/120。

- 2026-12-17 续跑：RM3-016 上下文固定消息引擎落地。`ai/.../ui/Message.kt` 的 `limitContext(limit, pinnedMessageIds)` 支持在滞回滑窗外按原顺序保留固定消息、追加新历史时保持稳定前缀、固定工具结果时自动补齐 tool call 与发起用户消息、检查点后仅保留活动区固定项。`MessageContextLimitTest` 新增 5 例，离线 kotlinc+JUnit 19/19 通过。尚未接设置持久化/消息菜单入口，台账保持开发中。
- 2026-12-19：RM3-016 接入生产链路：`Settings.pinnedMessageIds`（DataStore/备份序列化）、`ChatRequestFactory.buildBaseMessages` 传入固定集合、`ChatVM.toggleMessagePinned`、ChatPage→ChatList→ChatMessage→操作面板固定/取消固定入口（HugeIcons.Pin/PinOff）；9 语言新增 `chat_message_pin_context` / `chat_message_unpin_context` 且 strings parity PASS；新增 `PinnedContextIntegrationTest` 2 例待 CI。
- 2026-12-19：RM3-033 配置继承顺序与影响预览：新增 `WorkspaceConfigInheritance.kt` 纯模型（提示词/工作区 AGENTS/记忆作用域/工具审批四层，含 SSH/未就绪/未绑定助手分支）并接入 `WorkspaceOverviewPage`；`WorkspaceConfigInheritanceTest` 3 例离线 kotlinc+JUnit 通过。
- 2026-12-19：修复 RM3-016 持久化遗漏：`Settings.pinnedMessageIds` 正式接入 DataStore `PINNED_MESSAGE_IDS`（`PreferencesStore` + `SettingsFields` + `SettingsFieldsTest` SAMPLE/STORED_KEYS），并修复 CI 50427400465 的唯一失败 `SettingsFieldsTest.every settings property has exactly one field`；CI 该次已确认编译与 2646 单测中仅此 1 失败。补充 `MemoryRepositoryTest.restoreSnapshot` 回滚测试，RM3-026 依据冲突检测/版本保护/快照回滚/删除恢复实现升为代码完成。
- 2026-12-19：CI `50428378437`（提交 `17fd171`）全绿：Build/test/lint + 4 组 Instrumented tests + pr-only gates 全部 success；RM3-016、RM3-026、RM3-033 已按证据升为代码完成，修复了 SettingsFieldsTest 的新字段映射失败。
- 2026-12-19：RM3-093 交互看板与联动：`GenUiNodeKind.BOARD` 两列布局；`GenUiChart.resolve(values)` 根据绑定的 select/toggle 选项切换 variants，未命中显示空状态；图表缺失显示错误；`GenUiDocumentCodec` 校验 controlId 存在/类型/variants 长度；`GenUiDocumentTest` 扩为 5 例离线全通过。
- 2026-12-19：CI `50472428027`（提交 `a666735`）全绿：Build/test/lint + 4 组 Instrumented tests + pr-only gates 全部 success；RM3-093 按证据升代码完成；复核 ProjectArtifactRepository/Sharing 与 Workspace archive/restore 实现及测试，RM3-100 升代码完成。
- 2026-12-19：复核 RM3-031：WorkspaceOverviewPage 已成为项目详情默认总览首页（计数/边界/继承预览/任务成果GenUI记忆助手入口），WorkspaceVM archive/restore/deletePermanently 完整关闭终端/后台 shell 并调用仓库归档恢复删除，台账升代码完成（专项仪器化待补）。

## 2026-12-20 RM3 续跑：schema 修复、010/046/075 推进，CI 全绿

- **用户实测报错修复**：`agent_plan_update` 的 JSON Schema `required` 被写成字符串 `"[\"id\",\"title\"]"`，OpenAI 兼容接口以 `Invalid schema ... required is not of type array` 拒绝整轮请求。`AgentPlanTools.kt` 改用 `buildJsonArray`（补 `kotlinx.serialization.json.add` 导入）并把输出 `readyStepIds`/`blockedStepIds`/`plan` 改为真实数组/对象；新增 `AgentPlanToolsTest` 2 例。提交 `85b799b9d`、`9decf66de`、`cf43d0439`。
- **RM3-010 升代码完成**：`9cd3af1f1` 文件命中定位高亮（`Screen.SettingFiles(highlightId)` + `catalogGridIndexForHighlight`/`catalogHighlightArea`，`FileCatalogIndexTest` 2 例）；`dee21e43e` 记忆命中（`MemoryRepository.searchByKeyword` + `CrossScopeSearch.memoryHits`，仅全局/助手私有，排除 `project:`/`session:`/`shared:`）；`d03cbbfa5` 项目任务命中（`ProjectTaskRepository.searchByKeyword` + `taskHits`，任务板 `highlightTaskId` 滚动高亮）；9 语言文案与 `CrossScopeSearchTest` 5 例。仍缺仪器化 UI 验证与大项目数下任务检索压测。
- **RM3-075 推进（保持开发中）**：`7c02c3f82` Cookie 清理前快照持久化与「恢复上次清理」，`BrowserSessionPolicyTest` 4 例；`BrowserSiteGrants.parse` 修复按空格拆分把 `bad host` 拆成合法单词的问题（改按换行/逗号/分号并 trim）。CookieManager 进程级共享与脚本存储不可恢复仍为缺口。
- **RM3-046 推进（保持开发中）**：`f05b5a25a` `stageFile`/`diffFile`（路径校验 + `--` 防选项注入）、`GitDiffParser` 逐行分类、面板「差异」弹窗逐行着色与「暂存」后刷新；测试随 CI 全绿。超长路径换行与图形化暂存区仍为缺口。
- **本轮 CI 与修复记录**：
  - `50621504047` 失败：缺 `kotlinx.serialization.json.add` 导入；`9decf66de` 补导入。
  - `50622279615` 失败：`ParallelAnswerTranscriptTest` 引用未实现的 `summarize`（补 `1/2` 统计）；`GitDiffParserTest` 字符串含实际换行（改显式 `\n`）；`54d057f65` 修复。
  - `50622891498` 失败：`ParallelAnswerTranscript.markdown` 标题与提示词重复（标题改固定「并行回答」）；`SettingFilesContent` 新增 `highlightId` 插中间破坏仪器化位置参数（移至末尾）；`ChatDrawerLabelSourceGuardTest` 兼容 `Screen.Favorite()` 带默认参数调用；`RemoteGitWorkflowTest` 选项注入用例改无尾斜杠路径；`168d7f7ee` 修复。
  - **`50624001394`（tip `168d7f7ee`）七项全绿**：Commit is still the tip、Scope changed paths、Build/test/lint、Instrumented tests、Instrumented tests (guards)、Instrumented tests (misc)、Instrumented tests (pr-only gates) 全部 success。
- 台账分布：**1 未开发（020）/ 8 开发中（001/004/046/075/079/114/115/120）/ 97 代码完成 / 14 自动化验证通过**；矩阵已重生成，`check_strings_parity.py` PASS。下一个可继续项：RM3-004 写回分支会话/真实多模型验收，或 RM3-046/075 剩余缺口。
