# 提交说明

感谢为 Rikkahub-M 提交改动。这是一个基于 [RikkaHub](https://github.com/rikkahub/rikkahub) 的独立维护分支（AGPL-3.0），产品身份、包名 `com.rikkahub.mate`、签名与更新渠道都由本项目自己维护。

## 先看这些

- [开发环境与 Debug 编译](docs/DEVELOPMENT.md)：不需要正式签名密钥，也能编译 Debug 包并跑单测。
- [质量台账](docs/QUALITY_LEDGER.md)：长期铁则、未完成事项与每版必跑项。
- [85 项优化清单](docs/OPTIMIZATION_PLAN.md)：任务编号与验收标准。
- [RM/RB 差异](docs/RM_VS_RB.md)：定制边界与上游同步规则。

## 提交前自查

1. **不破坏用户数据**：聊天、记忆、助手、头像、附件、提示词、API Key、OAuth 凭据、模型配置不得被删除或覆盖；数据库迁移必须可回滚。
2. **不造假**：不做假开关、静态占位接口、空实现、伪造性能数据。功能未真机验证时，文档写「待真机验收」，不要写「已优化」。
3. **不提交秘密**：`google-services.json`、`keystore`、`*.jks`、`local.properties`、token、聊天正文、个人记忆都不得入库。日志里也不能带 API Key。
4. **不删测试换绿灯**：修 bug 必须补用例；不允许删除失败测试、调低断言或关闭 Lint 规则。
5. **UI 保持 M3 Expressive**：默认简体中文、无广告/赞助位；保留 AGPL 版权与上游署名。

## 分支与提交

- 从 `master` 拉短分支：`fix/…`、`feat/…`、`chore/…`，一个分支只做一件事。
- 提交信息用中文或英文均可，但必须说清「改了什么、为什么」。
  例：`fix(sync): keep local tombstone out of cross-device delete`
- 一个提交只包含一个可解释的变更；格式化提交尽量与功能提交分开。

## 必须附带的验证

| 改动类型 | 至少提供 |
| --- | --- |
| Kotlin/Compose 逻辑 | JVM 单测（`:ai:testDebugUnitTest`、`:app:testGithubDebugUnitTest`） |
| Room schema / 迁移 | 迁移测试 + 旧库 fixture |
| 备份 / 恢复 | 单测 + 失败回滚用例 |
| Web / 文件接口 | 鉴权与路径校验用例 |
| 性能相关 | `docs/perf/` 的记录方式；没有真机数据就写「待真机」 |
| 依赖升级 | 说明体积/行为影响，附 CI 结果 |

提交 PR 时请在模板里逐项填写，CI（编译 + 单测 + Lint + 模拟器迁移）必须通过。

## 上游同步

不要整支合并上游。按 `docs/RM_VS_RB.md` 的规则逐提交分类：移植 / 等价已实现 / 明确拒绝（附理由）。不得覆盖 RM 的包名、签名、无广告策略与备份体系。

## 许可

提交即表示同意以 AGPL-3.0 授权你的贡献，并保留上游版权声明。
