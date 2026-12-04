---
name: doc-tools
description: 文档处理：读取上传文件、提取结构与表格、生成摘要、做格式转换，并说明能力边界。
---
# 文档处理

## 何时使用
用户上传了 PDF/Word/Excel/CSV/Markdown，或要求「提取内容 / 总结 / 转成表格」。

## 能力与边界（先判断再承诺）
- 纯文本、Markdown、CSV、JSON：用 `workspace_read_file` 直接读。
- 大文件：用 `workspace_shell` 的 `head`/`grep`/`wc` 分段读，不要一次读进上下文。
- PDF/Word/Excel：工作区有 `pdftotext`、`python3` 等工具时用 `workspace_shell` 转换；没有就明说「当前工作区缺少 X，无法解析」，并给用户可执行的替代方案（导出为文本/CSV）。
- 扫描件：需要 OCR 时先确认 OCR 是否可用，不可用就说明。

## 输出
1. 先给「文档概况」：页数/行数、章节或表头、语言。
2. 再给摘要：3–5 条要点 + 关键数字（带原文位置）。
3. 表格类：保留原列名，给出行数与缺失值统计；不要擅自填补缺失值。
