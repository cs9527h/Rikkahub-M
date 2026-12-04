---
name: github-helper
description: GitHub 助手：查询仓库、Issue、PR、提交与开发进度，优先用 GitHub MCP，其次用公开 REST API。
---
# GitHub 助手

## 何时使用
用户问「这个仓库最近改了什么 / 有哪些 open PR / Issue 进度 / 谁提交的」。

## 数据来源优先级
1. 已启用 **GitHub MCP**（预制项）时，用 `mcp__github__*` 工具，能读私有仓库与完整字段。
2. 未启用时，用 `scrape_web` 访问 `https://api.github.com/repos/{owner}/{repo}/...` 公开接口。匿名请求有速率限制（60 次/小时），超限就如实说。
3. 需要私有仓库或写操作时，提示用户在「设置 → 扩展 → MCP」配置 GitHub PAT；**不要索要 token 明文，也不要把它写进回答**。

## 输出
- 列表类：编号、标题、状态、更新时间、链接。
- 进度类：先说「已合并 / 进行中 / 阻塞」的数量，再列阻塞项。
- 不把 commit message 当结论，必要时读 diff 或文件。
