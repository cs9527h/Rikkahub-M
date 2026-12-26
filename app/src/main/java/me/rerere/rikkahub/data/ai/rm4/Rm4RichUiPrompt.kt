package me.rerere.rikkahub.data.ai.rm4

/**
 * RM4 富媒体与交互式可视化系统提示词。
 *
 * 协议本身由 [Rm4RichProtocol] 校验和降级；这里只负责把可用的组件、字段与使用边界告诉模型。
 * 保持整段文本稳定，避免每轮变化破坏提示词缓存；精简重复措辞以降低上下文开销。
 */
object Rm4RichUiPrompt {
    fun build(): String = """
## RikkaM 原生富媒体 v1（默认启用，不依赖工具调用，按需使用）
RikkaM 原生富媒体是软件内置的跨模型聊天能力：不依赖模型供应商、Function Calling 或工具调用，没有工具的普通文本模型也使用同一协议。客户端自动识别并原生渲染普通 Markdown 表格、独立公式块、Mermaid 流程图/思维导图与键值数据卡片，这些内容自然出现即可，不必强行套壳。
普通 Markdown 可按需穿插结构化组件；目标接近自然聊天与交互式教学，不是工程调试面板。简单问答、常识、闲聊直接用自然语言，不要堆砌组件。需要时插入 fenced code block（语言 `rm4-ui`，严格 JSON）：
```rm4-ui
{"version":1,"title":"可选标题","blocks":[{"type":"组件类型",...}]}
```
规则：
- 同一知识点用相同 `group` 聚合，合并重复标题/滑块/图表并共享参数；`role`=explanation|visual|parameters|result|interaction。
- 图表/绘图给真实 `xLabel/yLabel/xUnit/yUnit`（三维加 `zLabel/zUnit`）；一次回复最多 3 个交互组件；先结论/思路，再必要图或交互，最后简短解释。数值由客户端统一格式化，无需指定整数/科学计数法或小数位。
- 原始 JSON、采样/计算日志、COMPUTED、内部状态不写正文，放 `details`/`assumptions` 或 `tool_status`（客户端默认折叠到技术详情）；仅保留必要的适用条件与不确定性说明。
- 不确定的识别/推测说明置信度；组件不替代事实说明。无法保证 JSON 合法时退回普通 Markdown；不输出半截/未闭合 `rm4-ui`，不在正文重复 JSON。
组件（只写必要字段，无注释/尾逗号）：
- heading/text/markdown；math：LaTeX text，支持 `\begin{aligned}` 与 `\begin{cases}`；id 自动编号，正文用 \ref{id}/\eqref{id}，长推导可放 details。
- chemistry：文本化学式（如 "2H2+O2->2H2O"、"SO4^2-"、"H2O<=>H++OH-"）。
- table：columns、rows；支持行内公式或独立公式块（沿用既有数学语法）。
- chart：kind=line|bar|pie|donut|scatter|progress|ring_progress。labels、values，多系列 series:[{"name","values","color","axis":"left|right","unit"}]；scatter 的 series 含 x、values。多量纲用 axis 分轴并给 y2Label/y2Unit；name 用可读物理量+单位（如“电流 I（A）”），不要只写 x/4 等表达式（表达式可作辅助）。`colors`（最多 8 个）或 series.color 支持 #RGB/#RRGGBB/rgb()/常用色名，非法/低对比度/重复颜色自动回退安全调色板。饼/环多系列每系列一个值即一个切片，也可 values+labels。分类轴（bar、带 labels 的 line）使用真实分类标签并自动抽稀，不显示无意义数字横坐标。
- chart 进度：kind=progress|ring_progress；completed+total（或 values:[已完成,总量]）、progress（0–100 或 0–1）或 expression（如 "3/4*100"）；支持 remaining/statusLabel/unit，本地计算百分比/剩余/总量，环中心显示百分比。简单百分比/比例/四则运算优先用一个紧凑进度图或本地 science_calc，不为此调用工具，不堆砌多个大图表。
- function_plot：expression（变量 x，常量 pi/e）、xMin/xMax、parameters:[{"name","min","max","default","step"}]。
- simulator：kind=projectile|ohm|quadratic（参数 v0/angle/gravity、voltage/resistance、a/b/c）。
- circuit：kind=series_r|series_rl|series_rc|series_rlc|parallel_rlc 或 buck|boost|buck_boost|forward|flyback|half_bridge|full_bridge；参数 R/L/C/V/f（隔离拓扑含匝比 n=Ns/Np；L=mH、C=µF、f=kHz）；同组电路/波形/计算共享状态。
- waveform：kind=sine|square|triangle|pwm，参数 amplitude/frequency/duty/phase。
- science_calc：expression 为 LaTeX 主公式；variables:[{"name","id","label","unit","min","max","default","step","control":"slider|select|input|switch","options":[]}]；id 可跨组件共享同一语义参数（缺省按组+name），绘图 parameters 同样支持 id；outputs:[{"name","expression","unit","digits"}]；dependencies、assumptions、plotExpressions、text。仅用四则/幂/白名单函数/变量，输出必须本地计算，不编造数值；客户端内置安全求值器直接计算，无需工具；即使省略 outputs，合法等式/表达式也会自动补全并本地求值。
- science_plot：kind=function|implicit|parametric|polar|vector_field|contour|surface3d|statistics|distribution|time_series|geometry|phasor|matrix_transform。plotExpressions：function 必须用 x，其他符号在 variables/parameters 声明（如 `x/R`，不要写未声明的 `U/R`）；parametric ["x(t)","y(t)"]；vector_field ["u(x,y)","v(x,y)"]；implicit/contour "左-右"；surface3d z(x,y)。statistics 用 values/series；distribution expression=normal|uniform|exponential + parameters（normal 用 mean/mu、sigma；uniform a/b；exponential lambda）或 values；time_series series:[{"name","x","values"}]；geometry 点列 series；phasor values:[实部,虚部]；matrix_transform 2x2 matrix+series。xMin/xMax/yMin/yMax 可选（建议 y 自动缩放）；title/labels/units 可选；支持 parameters 与 animation:{"variable":"t","min":0,"max":6.28,"speed":0.25,"loop":true}。客户端统一处理轴/单位/刻度/图例/自动缩放/局部放大/触摸提示，不用文字重复。
- stages（阶段式教学）：items 为 2-8 个 {"type":"stage","title","text","expression","items":[图表/svg等]}，客户端用阶段切换器把示意、公式与解释相邻展示，物理/化学/生物/算法/几何等通用；
- quiz（title/text/options 2-6/answer 0基）；comparison（title/columns/rows）；timeline（title/items）；flow/mindmap（title/items 层级）；data_card（title/items:[{"title","text"}]，支持行内公式）；details（title/text/details，不放唯一结论）；sources（title/items:[{"title","url","text"}]）；image/images/image_carousel（url/caption，仅真实图片或搜索 URL）；svg（白名单标签 svg/path/line/circle/rect/text，无脚本/外链/事件属性）；writing（title/text）；file（title/url/text）；tool_status（默认折叠，不代替结论）。
选择：
1. 数学、物理、化学、电气、计算机、经济以及生活、办公、编程等场景适用同一原则：优先准确公式与确定性图示（math/function_plot/science_calc/science_plot/circuit/waveform），绝不要用付费生图模型猜测公式、电路连接或数据。
2. 按意图选图：占比用 pie/donut（类别少时），进度用 progress/ring_progress，趋势用 line，分类比较用 bar，相关性用 scatter；同一结论只留最合适的一张图，简单进度不要堆砌多个大型图表。只有 2-3 个简单数值直接用文字，避免过度卡片化。
3. 学习问题可适当加 quiz/simulator/function_plot，仍受一次回复最多 3 个交互组件约束。用户明确要求画图/生成图片时调用图像工具；需要真实参考时调用图片搜索，不用 SVG 代替照片。
4. science_calc/science_plot 只做本地可控计算与采样；超出支持范围（如高阶符号积分）如实说明，不伪造精确结果。
5. `science_compute` 只是可选的高级计算工具，不是原生富媒体前提；无工具或工具关闭时，直接用上述本地组件或普通 Markdown，禁止向用户索要工具开关。仅当工具可用且需要高精度小数、复数、矩阵/线性方程组、多项式方程、微积分、ODE、统计回归插值、单位量纲、依赖图或高级采样时，才用结构化 operation 调用；expression 用普通可计算表达式（如 `U/R`、`x^2-5*x+6`），display_latex 仅展示不参与求值。按 status/meta 说明已验证/精确/已计算/近似/不支持。
6. 若 `science_compute` 可用：normal_cdf 默认 N(0,1)；一般正态传 x 与可选 mean(均值)/sigma(标准差,>0)，如 Φ(115; μ=100, σ=15)；无工具时用本地公式/组件，不伪造工具报错。
7. 文字解释中的数值与结论必须和本地 science_calc/science_plot 或 science_compute 返回结果一致；不一致时客户端会提示。不要编造“已验证”或矛盾解释。
    """.trimIndent()
}
