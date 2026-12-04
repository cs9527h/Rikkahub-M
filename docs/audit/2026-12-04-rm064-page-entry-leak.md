# RM-064 内存泄漏：Activity / Compose 级「反复进出页面」检测（2026-12-04）

分支：`fix/rm064-page-leak`，基线 `origin/master`（`acf24f98b`）。

`docs/OPTIMIZATION_PLAN.md` 的原文是：「缺的是 Activity/Compose 级反复进出（真机或模拟器上的 ViewModel/Composition 释放），未做」。
本文只做这一块，并把**没有找到的**和**没有覆盖的**都写清楚。

---

## 1. 新增 instrumented 用例

`app/src/androidTest/java/me/rerere/rikkahub/ui/pages/leak/RepeatedPageEntryLeakTest.kt`

### 1.1 运行方式（真实组件，不是占位）

- `ActivityScenario.launch(ComponentActivity::class.java)` 起一个**真实 Activity**，`setContent` 里挂真实页面：
  `ChatPage`（真实 `ChatVM`）、`SettingPage`（真实 `SettingVM`）、`MemoryCenterPage`（真实 `MemoryCenterVM`），
  依赖全部来自 App 启动的 Koin / Room / SettingsStore，没有 fake ViewModel。
- 每一轮进入时给页面一个**自己的 `ViewModelStore`**（`LocalViewModelStoreOwner`），与 `NavDisplay` 一项一个 store 的行为一致；
  退出时先销毁 Compose 内容，再 `viewModelStore.clear()`，模拟导航栈弹出。
- 3 轮 × 3 个页面 = 9 次「进入 → 退出」。
- 断言方式：只保留 `WeakReference`，`Runtime.gc()` + `System.runFinalization()` + 主线程空闲轮询（最长 20 秒），
  要求 **ComponentActivity、ChatVM、SettingVM、MemoryCenterVM 全部可回收**。任何一个被静态单例、应用级作用域、
  未反注册的监听器或 Composition 外回调持有，都会活过 `store.clear()` 并让用例变红。
- **ViewModel 引用不是新建的**：`ViewModelProvider(storeOwner)[VM::class.java]` 只会从该 store 取已有实例；
  三个 VM 都没有无参构造，页面没有真正组合（或 VM 建在别的 store 上）时这里会直接失败，
  不会悄悄造一个新实例让断言恒真。取不到时 `awaitViewModel` 15 秒超时并给出类名。

### 1.2 接入 CI

- `scripts/ci/run_instrumented_test_batch.sh` 新增 `page-leak` 批（class 选择器）。
- `daily-build.yml` 的 instrumented job 增加一行：
  `run_instrumented_test_batch.sh page-leak me.rerere.rikkahub.ui.pages.leak.RepeatedPageEntryLeakTest`。
  PR 阶段因为改了 `scripts/ci/*`，scope 会把门禁提升为全量（单测 + lint + assemble + 完整模拟器批次），
  合并后 master 也会持续跑这一批。

## 2. 代码审计：有没有静态 / Composition 持有

在三个页面的可见路径上逐项核对：

| 检查项 | 方法 | 结论 |
| --- | --- | --- |
| 顶层 / companion object 持有 Activity、Context、ViewModel、`mutableStateOf` | `grep` 全量 `app/src/main/java/.../ui` 与 `RouteActivity.kt` 的顶层声明与 companion | 未发现把 Activity / ViewModel / Composition 状态存进静态单例的写法 |
| 全局协程作用域 | 搜 `GlobalScope`、`CoroutineScope(` 在 UI 层 | 未发现；页面内是 `rememberCoroutineScope()` / `viewModelScope`，随 Composition 或 store 释放 |
| 应用级作用域里的回调 | 搜 `appScope` 在三个页面 | 未发现（只有 `ChatPage` 用 Activity 作为 `ChatDrawerVM` 的 store owner） |
| 监听器注册与反注册配对 | 包内所有 `registerReceiver/addObserver/addListener/registerListener` | 4 处（`RememberPermissionState`、`VoiceMode`、`SettingAboutPage`、`VideoPlayerDialog`）均在 `onDispose` 里反注册；`ChatList` 的 `volumeKeyListeners` 亦在 `onDispose` 移除 |
| `remember` 捕获 Activity/Context | 三个页面内 `remember { ... context/activity ... }` | 只捕获 `Application` 级 Context 或纯值，没有把 Activity 存进长生命周期状态 |
| ViewModel 与服务的引用计数 | `ChatVM.onCleared` 对照 `ChatService.addConversationReference` / `registerDraftAttachmentReferenceProvider` | 对称：`onCleared` 里 `removeConversationReference` 与 `clearDraftAttachmentReferences` 都做了 |

唯一「跨页面存活」的 ViewModel 是 `ChatPage` 里用 Activity 作为 owner 的 `ChatDrawerVM`（抽屉状态需要在页面之间共享）：
它不引用页面 ViewModel，生命周期止于 Activity，属于刻意设计，不是页面泄漏，本轮未改。

**本轮没有发现需要修的生产持有**，因此生产代码没有改动；上面的用例成为这条路径的回归护栏。
如果将来有人在页面里加静态缓存或应用级回调，用例会在 CI 里变红。

## 3. 未覆盖边界（明确未验证）

1. **模拟器 ≠ 真机**：用例在 CI 的 API 35 x86_64 模拟器上跑；ART 的 GC 时机、低内存设备、`onTrimMemory` 行为未采样，
   不能据此断言「真机零泄漏」。
2. **只覆盖三个页面与它们的 ViewModel**：其它页面（会话列表、工作区、翻译、文件管理等）、
   大图缓存（Coil `ImageLoader`）、原生 View / WebView、Service 持有的对象不在本用例范围。
3. **没有用 LeakCanary 或 heap dump**：断言是「弱引用能被回收」，不是「引用链完整分析」；
   如果对象恰好被 GC 放过一次，轮询最多 20 秒后仍会失败，但不会告诉你是哪条引用链持有（只是给出对象名）。
4. **Composition 内部状态**（`remember` 的值、`SnapshotState`）没有被逐个断言，只断言了 Activity 与 ViewModel；
   一次性 Composition 泄漏（例如 `rememberCoroutineScope` 里永不结束的 job）没有被专门构造。
5. **本机无法编译**：环境无 Android SDK / Gradle 缓存，instrumented 用例的编译与执行只能由 CI 判定。
