# 真实 Prompt Cache 实测工具（2.5.0）

结论先说：**工具已就绪，服务商数字仍为「待实测」**。没有用户自备的 Key 之前，仓库里不会出现任何
cached tokens / 命中率 / 成本数字。

## 为什么不是模拟

工具只读服务商返回的 `usage` 字段：

- OpenAI 兼容：`usage.prompt_tokens_details.cached_tokens`
- Anthropic：`usage.cache_read_input_tokens`、`usage.cache_creation_input_tokens`

字段缺失记 `null`（未报告），不当 0 命中；只要有一项缺失，进程退出码为 4 并在 JSON 里保留 `null`，
不会用估算值补位。成本按命令行给的单价换算，单价与模型价格表都写进输出，便于复核。

## 用法

```bash
chmod 600 ~/.config/rm/cache-key   # 只存 Key，不进仓库
python3 scripts/prompt_cache_probe.py \
  --provider openai --model gpt-4.1-mini \
  --key-file ~/.config/rm/cache-key \
  --out docs/perf/cache-probe-openai.json
```

`--scenario all`（默认）覆盖：

| id | 场景 |
| --- | --- |
| memory-off / memory-on | 关闭 / 开启记忆后连问两轮 |
| continuous | 开启记忆连续五轮 |
| branch | 同一起点分叉出两个不同问题 |
| restart | 换新连接（近似新进程）重放 |
| memory-add / memory-edit / memory-delete | 两轮之间新增 / 修改 / 删除记忆 |
| resume-5m / resume-10m / resume-15m | 后台 5 / 10 / 15 分钟后继续 |

每条请求记录：`inputTokens`、`cachedTokens`、`cacheWriteTokens`、`hitRate`、`costUsd`、
`prefixReusedMessages`（连续两次请求的公共前缀消息条数）、`firstDiffChar`（首个差异字符偏移）、
`reusablePrefixChars`（可复用前缀字符数）。前缀按生产装配顺序构造：稳定 system → 历史 →
最新真实用户消息 → 紧随其后的合成记忆消息（合成消息不写回历史）。

## 凭据边界

- 只从 `--key-file` 或 `RIKKAHUB_CACHE_PROBE_KEY` 读；文件权限必须 600，否则拒绝执行。
- 输出、日志、异常里不出现 Key；HTTP 失败只报状态码。
- CI 不配置 Key，因此 CI 里这项永远是 `unmeasured`，不会伪造「已实测」。

## 已知限制

- 这是「生产装配形状 + 真实服务商」的实测，不是在真机上驱动 App 的端到端请求；它证明装配出的
  消息序列在服务商侧的缓存行为，不能替代真机流量抓包。
- Anthropic 的缓存断点挂在 system 内容块；OpenAI 兼容端点由服务商自行决定前缀缓存策略。
