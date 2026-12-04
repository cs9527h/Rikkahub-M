# RM-056～RM-059 智能体生产链路复核（2026-12-04）

基线：`origin/master` `18a6561e4`；上游 `rikkahub/rikkahub` `refs/upstream/head` `496c6311`（2026-12-03）。
范围：RM-056 MCP/Skills、RM-058 Phone Use、RM-059 图像视频生成；RM-057 Workspace 已在 `#417` / `128ce3af` 收口，本轮复核无回退。

## 1. 与上游的真实差异

对五个功能域做了文件级 diff（`git diff refs/upstream/head -- <paths>`）：

| 域 | 差异结论 |
| --- | --- |
| MCP（`data/ai/mcp`） | RM 新增 20+ 文件：会话注册表、状态机、OAuth 协调、工具目录分页、状态存储；上游仅有基础 SDK 封装。上游可移植项 2 条已分别在 `#360`（目录分页）与 `#349`（回调时序）落地。 |
| Skills（`data/skills`） | RM 新增 `SkillManager` / `SkillPaths` / `use_skill` 工具与前端导入；上游无对应实现。 |
| Workspace | 双方均以 `workspace` 模块为后端；RM 增加路径守卫、终端生命周期、后台命令归属（`#417`）。 |
| Phone Use（`phoneuse` + 工具） | RM 独有：元素树读取、敏感词表、审批、悬浮窗、被禁应用与包名可见性。上游无此能力。本轮把敏感词表之外的新增词（退款/打赏/借款/注销/解绑等）与坐标守卫补齐。 |
| 图像视频生成（`mediagen` + `MediaCreationService`） | RM 独有异步提交/轮询/落盘链路；上游无对应服务。 |

结论：五个域 RM 均领先上游；本轮不再引入上游代码，只修 RM 自身生产链路缺陷。

## 2. 本轮修复的真实缺陷

### 2.1 MCP 断线重连在生产中是死代码（高）

`McpSessionRegistry` 在 `sdkClient.connect(transport)` 之前注册 `transport.onClose/onError`，
但 MCP Kotlin SDK 的 `Protocol.connect()` 会用同一个 setter 写入自己的回调，覆盖注册表那份。
后果：传输层报错/关闭时 `requestReconnect` 永远不被调用，状态停留在 `Connected`，只能等下一次
工具调用失败才暴露。

修复：新增 `TransportCallbackFanout`，把 `onClose`/`onError` 变成广播，SDK 与注册表都能收到；
`createTransport` 统一包装（真实 SSE / Streamable HTTP 与测试接缝一致）。

证据：`McpSessionRegistryIntegrationTest > a transport failure reconnects with a fresh client`
修复前 5s 超时失败（`Reconnecting` 从未出现），修复后 1s 退避后自动建立第二个连接、状态回到
`Connected`，旧 Client 被替换。新增 `TransportCallbackFanoutTest` 3 例锁定广播语义。

### 2.2 副作用工具可能被重复执行（高）

工具执行时先写 `startedAt`，结果写回前进程被杀/用户停止，恢复后 `AgentLoop` 只按
`isExecuted` 判断，会把同一次写文件、MCP 远端调用或手机点击重跑一遍。

修复：
- `Tool` 增加 `sideEffects`；MCP 工具、`phone_use`、`workspace_write_file/edit_file/shell/shell_kill`、
  记忆写/替换/追加/删除为 `true`，读类保持 `false`。
- `AgentLoop` 在副作用工具执行前调用 `hooks.onToolExecutionStarted`；`ChatService` 在这里同步落盘
  （`saveTurnCheckpoint`），把「已开始」写进消息。
- 恢复时对 `startedAt != null && !isExecuted && sideEffects` 的工具不再执行，写入
  `toolInterruptedMessage` 并结束计时；读类工具仍可直接重跑。
- 落盘失败只记日志，不阻塞本次调用；用户取消（`CancellationException`）仍然中断执行。

证据：`AgentLoopTest` 新增 4 例（中断副作用不重放、读类可重跑、落盘发生在执行前、读类不落盘），
共 30 例通过。

### 2.3 Phone Use 坐标点击绕过敏感操作守卫（中高）

原实现只在 `element` 下标路径检查按钮文字；模型可以照截图直接按 `x/y` 点「立即支付」中心，
完全绕过。修复：坐标点击按最新元素树做命中测试，取包含该点、面积最小且带文字的元素，
命中支付/删除词表即拒绝，且不发手势；空白区域/画布仍可点击。`tap` 与 `long_press` 同样处理。

证据：`PhoneUseToolTest` 新增 2 例（坐标命中「立即支付」两种手势都拒绝、空白坐标可点），共 24 例通过。

## 3. 生产链路覆盖（代码层）

- **MCP**：设置变更 → `reconcile`/`addClient` → 握手 → 分页目录写回设置 → ChatToolFactory 暴露工具 →
  审批（可配置）→ `callTool`（120s 超时）→ 失败分类（401/403、429、5xx、超时、网络、未知工具、坏 JSON）
  → 断线重连（1/2/4/8/16s，上限 5 次）→ 取消向上传播。错误结果经 `ChatMessageTools` 解析为错误卡片。
- **Skills**：设置导入/目录扫描 → 提示词注入清单 → `use_skill` 读 `SKILL.md` 与目录内文件 →
  路径必须落在技能根内（越界/软链拒绝）→ 调用计数落库。
- **Workspace**：文件工具走 PRoot 后端，`resolvePath` 拒绝越界与软链；`/proc` 等伪文件系统词法拒绝；
  终端会话绑定 Conversation，后台命令随会话/进程终止，`workspace_shell` 默认审批。
- **Phone Use**：无障碍服务检查 → 悬浮窗开启 → 前台/被禁应用拦截 → 元素读取/坐标换算 → 敏感词与审批
  → 手势/输入/按键 → 执行后重新描述屏幕（被禁应用只提示离开）。
- **图像视频生成**：提交 → 轮询（退避封顶 60s）→ 状态映射 → 下载（可取消）→ `.partial` 落盘后 rename →
  失败分类（提交/轮询/下载/空结果/落盘）→ 重启恢复未完成任务 → 重试门禁 → 取消。

## 4. 未验证项与阻塞（不勾选验收）

| 项 | 阻塞 | 说明 |
| --- | --- | --- |
| 真实 MCP 服务端到端 | 无外部服务/凭据 | HTTP 线协议（SSE/Streamable HTTP 帧）、真实 401 与慢超时需真实服务器；本轮用真实 SDK Client + 进程内 Transport 服务器覆盖协议与状态机。 |
| Phone Use 真机 | 无设备/模拟器 | 无障碍服务授权、悬浮窗、被系统停掉后的恢复、真实支付应用跳转、画布坐标无法读标签，均需真机录屏。 |
| 图像视频真实生成 | 无供应商 Key | 提交/轮询/下载的真实延迟、限流与失败码需真机 + 真实 Key；本地已覆盖状态机、取消与落盘策略。 |
| UI 视觉 | 无设备 | MCP 错误卡片、Phone Use 悬浮窗、生成进度页的视觉与交互未做设备截图验收。 |

本轮不修改版本号，不产出 Release/APK。
