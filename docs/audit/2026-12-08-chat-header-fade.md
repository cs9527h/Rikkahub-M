# 聊天页顶部「正文透出来」：是渐隐设计，不是越界（2.3.4 核对）

日期：2026-12-08
触发：用户反馈 2.3.3 实机截图里，「自习室背单词烦 / 李鱼 / deepseek-flash (DeepSeek)」标题与副标题下方
能看到淡淡的正文，怀疑正文滚进了标题区域。

截图：`docs/audit/assets/2026-12-08-chat-header-fade.png`（1200×2670，原图来自用户实机 2026-12-07 00:38）

## 结论

**是既有设计（透明标题栏 + 渐隐），不是正文越界。** 不需要改布局，也不需要给列表加内边距；
需要的是把它写清楚，避免下一次被当成缺陷「修」掉，或者反过来被误判成"标题压住正文"。

## 证据（代码事实）

| 环节 | 代码位置 | 事实 |
| --- | --- | --- |
| 标题栏样式 | `ui/pages/chat/ChatPage.kt` `TopAppBar` | `TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)`：标题栏本身不铺底色 |
| 背景 | 同文件 `AssistantBackground(modifier = Modifier.hazeSource(hazeState))` | 背景图/渐隐背景是 Haze 的 source，只有左右两个 `ChatTopBarCapsule` 做 `hazeEffect` 模糊 |
| 列表留白 | `ui/pages/chat/ChatList.kt` `contentPadding` | 注释原文：「顶部留白放进 contentPadding，让消息可以滚动到透明标题栏下面」——这是**故意的** |
| 顶部渐隐 | 同文件 `Modifier.topFadingEdge(height)` | `Brush.verticalGradient(0f → Transparent, 0.6f → Black@15%, 1f → Black)` + `BlendMode.DstIn`，高度取 `innerPadding.calculateTopPadding() + 24.dp`；高度从状态栏一路淡出到标题栏下沿之外 |

也就是说：消息会**滚到**标题栏下方，但在到达标题栏之前已经被 alpha 掩膜淡到看不见，
标题区看到的是「快要消失的尾巴」，不是被裁掉一半的正文行。

## 副标题贴得很近

副标题是 `labelSmall` + `RmTextScale.Badge`（8sp）的单行文本，标题是 `bodyMedium`，两者在
`Column` 里上下相邻，本身没有重叠、没有互相压字——这是既有视觉（副标题用小字级弱化），
本轮不改。若以后要拉开距离，应该在 `RmSpacingTokens` 里定一个 `chatHeaderTitleGap` 再改，
不要在 `TopAppBar` 里随手加 `padding`。

## 判定规则（写给下一次）

1. 标题区出现淡淡正文 → 先看 `topFadingEdge` 是否生效（alpha 掩膜存在），再看 `TopAppBar`
   是否仍是 `Color.Transparent`；两项都在，属于设计。
2. 只有当正文在**标题文字**上以完全不透明的方式叠字、且与渐隐边界无关时，才算越界缺陷；
   那种情况应改 `ChatList` 的 `contentPadding`，而不是给标题栏加不透明底色。
3. 任何把标题栏改成不透明、或给列表加固定内边距的改动，都会破坏玻璃头效果，需要在 PR 里说明理由。
