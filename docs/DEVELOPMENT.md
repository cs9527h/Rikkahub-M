# 开发环境与调试编译

目标：**没有正式签名密钥**也能编译、跑单测、跑 Lint。正式 Release 的签名只在发布流水线里注入。

## 1. 环境要求

| 项 | 版本 |
|---|---|
| JDK | 17（`temurin`） |
| Android SDK | `platforms;android-37.0`（或 CI 使用的 37.2）、`build-tools;37.0.0`、`platform-tools` |
| Node | 22（仅构建 `web-ui` 时需要） |
| 最低系统 | Android 8.0（API 26） |
| ABI | `arm64-v8a`、`x86_64` |

## 2. 首次准备

```bash
git clone https://github.com/cs9527h/Rikkahub-M.git
cd Rikkahub-M
echo "sdk.dir=$ANDROID_HOME" > local.properties     # 只在本机，不入库
```

`local.properties` 已在 `.gitignore` 中。Debug 构建使用 SDK 默认 debug keystore，**不需要** `MATE_KEYSTORE_PATH` 等变量。

如果修改了 `web-ui/`，先：

```bash
corepack enable && corepack prepare pnpm@10.15.0 --activate
pnpm --dir web-ui install --frozen-lockfile
pnpm --dir web-ui build
```

## 3. 常用命令

```bash
# JVM 单测（不需要模拟器；与 CI 的 daily-build 一致）
./gradlew :ai:testDebugUnitTest :app:testGithubDebugUnitTest --no-daemon

# Debug APK（github 渠道）
./gradlew :app:assembleGithubDebug --no-daemon

# Lint
./gradlew :app:lintGithubDebug --no-daemon

# 脚本契约测试（发布链、APK 校验、备份契约、无 Firebase 等）
python3 -m pytest scripts -q
```

输出：`app/build/outputs/apk/github/debug/`。

## 4. 正式签名（仅发布）

签名参数按顺序读取：`local.properties` 的 `storeFile/storePassword/keyAlias/keyPassword`，或环境变量 `MATE_KEYSTORE_PATH` 等。两者都没有时，`release` 构建会退回未签名，`release.yml` 会拒绝发布。**密钥、`local.properties` 不得提交。**

## 5. 调试要点

- 日志统一用 `formatExceptionForLog`，不要直接打印异常原文（可能带 API Key / 路径）。
- 数据库改动必须加 Room 迁移与迁移测试；不要在 `fallbackToDestructiveMigration` 上偷懒。
- 备份/恢复改动必须同时覆盖「成功」与「中途失败回滚」。
- 没有真机时，性能结论写「待真机验收」，`docs/perf/baseline.json` 保持 `measured=false`。

## 6. 常见问题

| 现象 | 处理 |
|---|---|
| `google-services.json` 缺失报错 | 已移除 Firebase 依赖；若仍报错，说明依赖被回退，跑 `scripts/test_no_firebase.py` |
| `SDK location not found` | 检查 `local.properties` 的 `sdk.dir` |
| 单测因 Compose/Android 类失败 | 用 `testGithubDebugUnitTest`（Robolectric 变体），不要用 `testRelease` |
| 模拟器迁移测试 | 仅 CI 有 KVM；本地无 KVM 时跳过，不冒充通过 |

更多规则见 [CONTRIBUTING.md](../CONTRIBUTING.md) 与 [质量台账](QUALITY_LEDGER.md)。
