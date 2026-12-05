# #817 统计污染：取证、隔离与闸门（2.1.2）

日期：2026-12-06。所有数字来自生产 `telemetry.db` 的只读查询，查询在容器内执行，未改一行数据。

## 1. 现象复核

2.1.1 正式发布（2026-12-05T13:09:22Z）之前，统计页已显示 2.1.1 有 68 条安装（不是 61，统计页可能是缓存值）。全库当时的总量是 **3,567 条安装**。

| 版本 | 安装数 | 首见日期 | 其中 API 35 | 该版本发布时间 |
| --- | ---: | --- | ---: | --- |
| 1.2.22 | 976 | 2026-12-02 ~ 12-03 | 973 | 2026-12-02T03:36Z |
| 2.0.0 | 1,827 | **2026-12-03** ~ 12-04 | 1,757 | **2026-12-04T01:20Z** |
| 2.1.0 | 593 | **2026-11-29** ~ 12-05 | 570 | **2026-12-04T20:32Z** |
| 2.1.1 | 68 | 2026-12-05 | 68 | 2026-12-05T13:09Z |
| 1.2.1 / 1.2.2 … 1.3.0 | 每个版本 2~8 条 | 全部集中在同一天 | 全部 API 35 | 各版本发布日 |

总库 **3,469 / 3,567 = 97.3% 的安装自报 API 35**，而 API 35 正是仓库 CI 仪器测试使用的模拟器镜像级别；每个 1.2.x 版本恰好 5 条、全部落在同一天，是批量跑测试的指纹。

## 2. 根因（代码证据，不是推断）

1. `app/src/main/java/me/rerere/rikkahub/RikkaHubApp.kt` 在 `onCreate` 里无条件调用
   `Telemetry.initialize(this, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT)`。
   没有 `BuildConfig.DEBUG` 判断，也没有渠道判断。
2. `telemetry/src/main/kotlin/me/rerere/telemetry/TelemetryConfigUpdater.kt` 的配置地址写死为
   生产：`https://8.133.167.195/updates/telemetry/config.json`。debug 包也拉同一份配置。
3. 仪器测试用默认 `AndroidJUnitRunner`，被测应用的 `Application.onCreate` 会真实执行；
   每次 CI 跑仪器测试都是一台全新模拟器 = 一个新 `install_id` + 一次 `/v1/ping`。
4. 服务端 `POST /v1/ping` 只校验 `app_version` 格式（`APP_VERSION` 正则），**不校验这个版本是否真的发布过**；
   `installs` 的主键是随机 `install_id`，`version_distribution` 按安装分组，于是每个测试实例都成为一条"安装"。

2.0.0 有 1,827 条安装的首见日期（2026-12-03）早于它自己的发布时间（2026-12-04T01:20Z），
这是"版本号存在但包还没发"的直接证据：开发构建、候选构建与 CI 都在用同一个 `versionName` 上报。

## 3. 修法

### 3.1 客户端：构建闸门（新构建才生效）

- `app/build.gradle.kts`：新增 `BuildConfig.TELEMETRY_ALLOWED`，`release` 为 `true`，`debug` 为 `false`。
- `RikkaHubApp`：`Telemetry.initialize` 包在 `if (BuildConfig.TELEMETRY_ALLOWED)` 里，debug 包连配置都不拉。
- `Diagnostics.uploadIfDue`：函数第一行 `if (!BuildConfig.TELEMETRY_ALLOWED) return`，技术诊断同样是生产数据。
- `SettingDeveloperPage`：手动"立即上报"在 debug 下直接不触发。
- 源码守卫 `TelemetryBuildGateSourceGuardTest`（JVM 单测）钉住上面三处，回退即红。

### 3.2 服务端：发布登记表（历史与将来的权威口径）

- 新表 `released_versions(version PRIMARY KEY, released_at)`；只有登记过的版本才允许写 `installs`。
- `/v1/ping` 遇到未登记版本：**静默丢弃并返回 204**（不给客户端重试信号），只累加一个按天的
  `unreleased_ping:<day>` 计数用于观测，不落任何实例信息。
- 管理接口：`GET/POST /admin/api/releases`（登记只接受三段式版本号 + UTC 时间，重复登记幂等）、
  `GET /admin/api/data-quality`、`POST /admin/api/quarantine`。
- 因此 release 包在 CI 升级测试里跑起来也不会污染：那时它的版本还没登记。

### 3.3 历史数据：只标记，不删除

- `installs` 新增 `excluded_reason`、`first_seen_at` 两列（`ALTER TABLE` 迁移，旧行可读）。
- `pre_release_build`：`first_seen < 该版本 released_at 的日期`，唯一不需要猜测的判据。2.0.0 的 1,827 条、
  2.1.0 的 11-29~12-03 部分属于这一类。
- `release_day_emulator_suspected`：发布当天 + API 35 + 只活跃过一天，用于 2.1.1 的 68 条。这条是
  "可疑"而不是"确证"（真实 Android 15 用户也可能只活跃一天），所以只标记、可一键 `clear` 回滚。
- 所有统计查询（`installs_total`、`new_installs_*`、DAU/WAU/MAU、版本/API 分布、导出）统一
  `WHERE excluded_reason IS NULL`，口径一致；`data_quality` 同时给出原始量与隔离量。

## 3.4 生产部署与真实联调（2026-12-06 00:17Z 完成）

- 部署前用 sqlite 在线备份 API 落了一份 `/data/backups/telemetry-pre-817-20261205-161715.db`（1,798,144 B，
  sha256 `ddc5e47e…`），迁移随容器启动执行，`installs` 新列与 `released_versions` 表就位，旧行全部可读。
- 用 GitHub Release 的真实 `published_at` 登记了 72 个已发布版本（三段式），`0.1.0-preview.*` 这类
  预发行按设计永不登记。
- 真实请求（全部打到公网 `https://8.133.167.195/telemetry`）：

| 用例 | 结果 |
| --- | --- |
| 未登记 `9.9.9` ping | 204，`installs_total` 3567 → 3567，库中零新增行 |
| 已登记 `2.1.1` ping | 204，3567 → 3568，`versions.2.1.1` 68 → 69 |
| 老版本 `1.2.5` ping | 204，3568 → 3569（升级后老客户端不被丢） |
| 走 `/v1/delete` 撤回上面两条 | 两条均 204，总量回到 3567 |
| 未登记 `9.9.9` 诊断批次 | 204，`diagnostics_batches` 行数不变，`unreleased_diagnostics` 计数 +1 |
| 已登记 `2.1.1` 诊断批次 | 204，入库 1 行（验证后已删除，行数回到 48） |

- 历史隔离（先备份、只改标记）：`pre_release` 命中 25 条；`release_day_emulator` 对 2.0.0 / 2.1.0 /
  2.1.1 / 1.2.22 / 1.2.19 / 1.2.21 共命中 1,903 条。`installs_raw` 仍为 3,567，`installs_total` 3,567 → 1,639，
  DAU 608 → 539。
- 仍有 1,639 条在册：主体是 1.2.22（941）与 2.1.0（537），它们的首见日期在发布时间之后、但同样是
  API 35 单日活跃——按"发布当天"判据抓不到，按"明确证据"标准也不该算确证，因此保留在统计里，
  由 `data_quality.api35_share`（94%）明示这批历史数据掺了 CI 噪声，不作为真实用户数引用。
  需要更严格口径时可用 `POST /admin/api/quarantine` 的 `clear` 反向恢复任何一批。

```bash
# 复现（只读）
curl -s -H "Authorization: Bearer $TELEMETRY_ADMIN_TOKEN" https://8.133.167.195/telemetry/admin/api/data-quality
```

## 4. 验收

- `telemetry-server/tests/test_stats_isolation.py`：7 个用例（未登记丢弃、登记入库、登记幂等与格式校验、
  发布前隔离可回滚、发布当天 API 35 单日标记、统计与导出口径一致、管理接口鉴权）。
- `telemetry-server` 全量 174 个测试通过；`app` 模块新增源码守卫 3 个用例。
- 生产部署后用真实请求验证：未登记版本 204 且库中零新增；登记后同一请求正常入库；
  历史隔离前后 `installs_total` 与 `data_quality` 同步变化，行数不变。

## 5. 口径说明（写给以后看统计的人）

- 统计单位是**随机安装实例**，不是自然人；同一人多设备会重复计数。
- 历史数据在被隔离前不可作为"用户数"引用；`data_quality.excluded` 里写清楚了每类隔离多少条。
- 自 2.1.2 起，任何未在 `released_versions` 登记的版本上报都不会进入统计。
