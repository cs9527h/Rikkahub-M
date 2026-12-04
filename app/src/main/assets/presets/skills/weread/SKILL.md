---
name: weread
description: 微信读书助手：书架、阅读进度、划线笔记、阅读统计与书籍搜索。调用官方 Agent API，凭用户自己的 WEREAD_API_KEY。
---
# 微信读书

## 何时使用
用户问「我的书架 / 我读到哪了 / 这本书的笔记 / 我这个月读了多久 / 搜一本书」时。

## 工具（Kotlin 原生，不需要 MCP 或 Linux）
优先用下面这些工具，不要自己拼 curl：
- `weread_shelf`：书架（电子书 + 有声书/专辑），支持 `limit`。
- `weread_progress`：某本书的阅读进度，参数 `bookId`。
- `weread_notes`：某本书的划线/想法/书签，参数 `bookId`、`limit`、`type`(highlight|thought|bookmark)。
- `weread_stats`：阅读统计（时长、天数、读完本数），参数 `period`(week|month|year|all)。
- `weread_search`：书城搜索，参数 `keyword`、`count`。

## 凭据
工具使用用户在「设置 → 扩展 → 预制 → 微信读书」里填的 `WEREAD_API_KEY`（格式 `wrk-…`，在 weread.qq.com/r/weread-skills 扫码获取）。
没有配置时工具会返回明确错误。**直接告诉用户去配置，不要编造书架或笔记内容。**

## 输出规矩
- 书名、作者、进度、时长按接口原值转述；数字缺失就说缺失，不估算。
- 笔记引用要标书名与章节；一次最多展示 20 条，其余提示「还有 N 条」。
- 私人阅读数据只在本次回答中使用，不写进记忆、不写进诊断。
