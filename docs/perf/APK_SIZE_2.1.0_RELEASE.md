# RM-073 正式版体积取证（v2.1.0 已发布 APK）

日期：2026-12-05
对象：GitHub Release `v2.1.0` 的生产 APK（`Rikkahub-M-2.1.0.apk`）
校验：`sha256 = 72d5b971e90b617b5ddb42ba3d7e60481e6de22987892510e87c45ead3c31593`（与 Release 内 `SHA256SUMS.txt` 一致）
测量方式：直接解析 zip 条目（`compress_size` / `file_size`），不估算、不换算、不拿 debug 冒充 release

> 体积目标已于 2026-12-05 由仓库所有者批准为「通用双 ABI Release APK ≤ 19.5 MB 且相对上一版涨幅 ≤ 3%」
> （PR #743；出处：2026-12-05 会话内用户确认，原话「是的」，回答主代理的批准核实）。
> 本文按该口径复核合规性；19.0 MB 旧指标与拆 ABI 选项降级为附录，不再当成未结项重开。

## 1. 结论先行

| 项 | 值 |
| --- | ---: |
| 已发布 APK 字节数 | **19,438,521 B** |
| 折算 | 18.538 MiB / 19.439 MB（10⁶） |
| zip 条目合计（压缩后） | 19,376,259 B |
| 条目外的签名块 + 中央目录 | 62,262 B |

**按已批准口径（≤19.5 MB）复核**

| 判据 | 阈值 | 实测 | 结果 |
| --- | ---: | ---: | --- |
| 通用双 ABI Release APK | ≤ 19,500,000 B | 19,438,521 B | **通过**，余量 61,479 B（0.32%） |
| 相对上一版涨幅 | ≤ 3% | 19,115,746 → 19,438,521 = **+322,775 B / +1.689%** | **通过** |

上一版基线取 Release `v2.0.0` 的 `Rikkahub-M-2.0.0.apk`（Release 资产实测 **19,115,746 B**），
不是本地工作副本（那份 19,115,618 B，差 128 B）。

**最大风险是余量只有 61,479 B**：上一版的增长量是 322,775 B，也就是说**下一次中等规模功能合入就会破线**。
`apk-size.yml` 目前只做测量、不做阈值断言，建议补成硬门禁（见第 5.2 节），否则「已结项」只对 2.1.0 这一次成立。

**另一件必须先说清的事**：`docs/perf/APK_SIZE_2.1.0.md` 里的 **19,153,438 B** 不是这个 APK。那是
`perf/rm073-apk-size` @ `b36d1f6ba` 的测量分支产物；正式版是在其之后 **352 个文件、35,600 行新增**
（反馈中心 #713、诊断接线 #711/#638、预制 MCP/Skills #675、RM-014/RM-011 多轮 UI）合入后构建的，
见第 3 节。拿 19,153,438 当"当前体积"会把增长少算 285,083 B。

## 2. 逐条目构成（19,438,521 B，294 个条目）

| 分组 | 压缩后 | 未压缩 | 占比 | 说明 |
| --- | ---: | ---: | ---: | --- |
| `dex`（classes / classes2 / classes3） | 9,159,285 | 20,450,632 | 47.3% | R8 + `-repackageclasses 'o'` 之后的结果 |
| `lib/x86_64/*.so` | 2,829,355 | 6,609,056 | 14.6% | 双 ABI 的一半 |
| `lib/arm64-v8a/*.so` | 2,730,350 | 6,499,808 | 14.1% | 双 ABI 的另一半 |
| `assets/*` | 1,451,579 | 6,418,502 | 7.5% | Mermaid、模型目录、图标、emoji、内置 Skill |
| `resources.arsc` | 1,417,464 | 1,417,464 | 7.3% | stored，不压缩；9 个语言的字符串都在这里 |
| `static/*`（web-ui 产物） | 865,440 | 2,289,804 | 4.5% | 内嵌 Web 工作台前端 |
| `res/*`（除 arsc） | 722,169 | 1,116,928 | 3.7% | 字体/图标/提示音/布局 |
| `me/rerere/document/pdf/*` | 128,658 | 196,152 | 0.7% | PDF CID / glyphlist 映射表 |
| `META-INF/*` | 40,114 | 109,586 | 0.2% | 许可与索引（jar 元数据已排除） |
| 其他 | 31,845 | 174,459 | 0.2% | manifest 等 |

单条目 Top 12（压缩后）：

| 条目 | 压缩后 | 未压缩 |
| --- | ---: | ---: |
| `classes2.dex` | 5,830,469 | 13,247,276 |
| `classes.dex` | 3,100,919 | 6,686,760 |
| `resources.arsc` | 1,417,464 | 1,417,464 |
| `assets/html/mermaid.min.js` | 974,841 | 3,565,102 |
| `lib/x86_64/libsqlite3x.so` | 950,997 | 1,847,920 |
| `lib/arm64-v8a/libsqlite3x.so` | 913,625 | 1,844,104 |
| `lib/x86_64/libink.so` | 639,716 | 1,490,344 |
| `lib/arm64-v8a/libink.so` | 621,845 | 1,444,344 |
| `lib/x86_64/libsimple.so` | 520,711 | 1,570,632 |
| `lib/arm64-v8a/libsimple.so` | 512,798 | 1,587,784 |
| `static/assets/mermaid-GHXKKRXX-X-YTYZva.js` | 412,742 | 1,354,944 |
| `classes3.dex` | 227,897 | 516,596 |

### 2.1 两个结构性事实

1. **2.1.0 跨过了"第 3 个 dex"的边界**：`b36d1f6ba` 的测量产物是 2 个 dex（8,946,364 B），正式版是 3 个（9,159,285 B，多出 `classes3.dex` 227,897 B）。这是"代码量增长跨过 dex 切分线"的结果，不是某条规则失效；但它意味着**再省 dex 只能靠删代码/R8 规则，不能靠"合并 dex"**。
2. **同一引擎存在两份 Mermaid**：`assets/html/mermaid.min.js`（974,841 B，供 App 内离线渲染，`ui/components/richtext/Mermaid.kt:213` 用本地文件）与 `static/assets/mermaid-*.js`（412,742 B，web-ui 工作台打包进去的 chunk）。两者是同一引擎的两个消费方，不是误提交。

### 2.2 字体：三处，别混算

| 位置 | 内容 | 压缩后 | 消费方 |
| --- | --- | ---: | --- |
| `res/*.ttf` | KaTeX 字体 20 个 + JetBrains Mono + Roboto Medium numbers | 456,271（其中 KaTeX 306,909） | Compose 侧数学渲染 |
| `static/assets/KaTeX_*.woff2` | KaTeX 字体 19 个 | 256,291 | web-ui 数学渲染 |
| `res/zy.ttf` | JetBrains Mono | 147,068 | 代码块字体 |

KaTeX 在两侧各有一套（TTF / WOFF2），是因为**两个渲染器**各自需要，删任一侧会打断对应场景的公式渲染。

## 3. 与 `docs/perf/APK_SIZE_2.1.0.md`（19,153,438 B）的 285,083 B 差异，来自哪里

同一把尺子逐组对比（左：`b36d1f6ba` 测量分支；右：正式版）：

| 分组 | 19,153,438 B 产物 | 正式版 | 差 |
| --- | ---: | ---: | ---: |
| dex | 8,946,364（2 个） | 9,159,285（3 个） | **+212,921** |
| `resources.arsc` | 1,357,476 | 1,417,464 | **+59,988** |
| `assets` | 1,441,233 | 1,451,579 | +10,346 |
| `META-INF` | 40,113 | 40,114 | +1 |
| `res` | 722,171 | 722,169 | −2 |
| `lib`（双 ABI） | 5,559,705 | 5,559,705 | 0 |
| `static` | 865,440 | 865,440 | 0 |
| `pdf` 表 | 128,658 | 128,658 | 0 |
| 合计 | 19,153,438 | 19,438,521 | **+285,083** |

`git diff --stat b36d1f6ba 3fa9ec1bf` = **352 files, +35,600 / −1,862**。主要是反馈中心（#713/#733 新增整套 UI + 文案 → arsc +60 KB）、诊断打点接线（#638 系列）、预制 MCP/Skills（#675）、RM-014 用量面板与 RM-011 多轮 token 收敛。

结论：**285,083 B 是功能增长的正常代价，不是构建配置回退**。两条反证：
- `-repackageclasses 'o'` 在 tag 里确实生效：正式版 `classes.dex` 里有 7,174 个 `Lo/...;` 描述符（repackage 后的形态），`Lme/rerere/rikkahub...` 只剩 650 个（被 keep 规则保留的）；
- `lib`、`static`、`res`、`pdf` 四组字节级不变，说明 ABI 配置、web-ui 产物、资源裁剪都没变。

## 4. 约束内可回收空间台账（现在不需要，但以后要用时照着取）

| 杠杆 | 实测可回收 | 是否零代价 | 备注 |
| --- | ---: | --- | --- |
| 重复内容资源（5 对同字节 PNG，如 `res/_q.png`≡`res/as.png`） | 23,829 | ≈零代价 | 唯一"纯浪费"的部分 |
| `META-INF` 里 10 份同字节 Apache-2.0 LICENSE | 32,067 | 有许可风险 | 合并成一份 + 索引可行，但要确认"逐模块保留许可"的要求 |
| 58 个提供商图标 PNG（225,295）转 WebP | 估 60–110 KB | 有观感代价 | **未实测**，图标是品牌 logo |
| 4 个提示音（144,402）降码率/单声道 | 估 60–90 KB | 有听感代价 | **未实测** |
| web-ui KaTeX woff2 只留 Main/AMS | 估 60–80 KB | 有公式退化 | **未实测**，需重打 web-ui 产物 |
| `assets/models_dev.json`（102,641）裁字段 | 估 40–60 KB | 有功能风险 | **未实测** |
| 两份 Mermaid 合一 | 412,742 | 功能/离线取舍 | 需重打 web-ui 并把 mermaid 外置到 assets |

结论：在「双 ABI + 保留语言/功能/许可」的约束下，**唯一零代价空间约 24 KB**；其余都要动功能或发布形态。
这正是 19.0 MB 指标被放弃的原因，不是"没找到办法"。

## 5. 口径记录与脆弱点

### 5.1 已批准的口径（2026-12-05，PR #743）

「通用双 ABI Release APK **≤ 19.5 MB** 且相对上一版涨幅 **≤ 3%**」，批准来源是仓库所有者对
"接受体积增加"的明确答复；原 ≤19.0 MB 是文档自定指标，与"arm64-v8a + x86_64 单一通用 APK"红线冲突
（双 ABI 的 `lib` 本身就有 5,559,705 B，占 28.6%）。按该口径：**合规**。

### 5.2 这个结项的脆弱点（建议下一步补门禁）

| 风险 | 量级 | 说明 |
| --- | ---: | --- |
| 余量耗尽 | 61,479 B | 上一版涨幅 322,775 B；再合入一个中等功能就破线 |
| 第 4 个 dex | ~200 KB/次 | 2.1.0 刚跨到第 3 个 dex（+227,897 B） |
| 新增 UI 文案 | arsc 线性增长 | 2.1.0 的 arsc 已 +59,988 B，多语言 UI 每加一套都会涨 |
| 新预制资产 | 视资产 | 预制 MCP/Skills/Mermaid 直接进 `assets`，R8 管不到 |

建议把 `≤19,500,000 B` 与 `相对基线上限 +3%` 写进 `scripts/ci/apk_size_report.py`（`--max-bytes` / `--max-growth`）
并在 `apk-size.yml` 里断言，否则"结项"只对 2.1.0 这一次成立。

### 5.3 旧选项（19.0 MB 时代的备选，留档）

- **拆 ABI**：arm64 单包 16,609,166 B / x86_64 单包 16,708,171 B（由实测 lib 分项推算）；代价是分发形态变成两个包，违反当前双 ABI 红线 → 未采纳。
- **内容裁剪组合**：Mermaid 去重（−412,742，实测）+ 图标/音频/KaTeX 子集（估算约 −0.2~0.35 MB）；代价是离线 Mermaid、观感与罕见公式 → 未采纳。
- **字面 19,000,000 B**：缺口 438,521 B，约束内零代价空间只有 23,829 B → 不可达，改口径。

## 6. 复现

```bash
gh release download v2.1.0 -R cs9527h/Rikkahub-M -p "Rikkahub-M-2.1.0.apk" -p "SHA256SUMS.txt"
sha256sum -c SHA256SUMS.txt          # 必须与本节开头一致

python3 - <<'PY'
import zipfile, collections
z = zipfile.ZipFile("Rikkahub-M-2.1.0.apk")
g = collections.defaultdict(lambda: [0, 0])
def group(n):
    if n.startswith("classes") and n.endswith(".dex"): return "dex"
    if n.startswith("lib/"): return "lib/" + n.split("/")[1]
    if n.startswith("assets/"): return "assets"
    if n.startswith("static/"): return "static"
    if n == "resources.arsc": return "resources.arsc"
    if n.startswith("res/"): return "res"
    return "other"
for i in z.infolist():
    if i.is_dir(): continue
    e = g[group(i.filename)]; e[0] += i.compress_size; e[1] += i.file_size
for k, (c, u) in sorted(g.items(), key=lambda x: -x[1][0]):
    print(f"{k:18s} {c:>10d} {u:>12d}")
PY
```

差异来源（第 3 节）：
```bash
git diff --stat b36d1f6ba 3fa9ec1bf | tail -1
git show 3fa9ec1bf:app/proguard-rules.pro | grep -n repackageclasses
```
