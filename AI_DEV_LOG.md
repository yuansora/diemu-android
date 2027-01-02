# 叠幕 · AI 自主迭代日志（`ai/auto-dev`）

> 这文件只在 `ai/auto-dev` 分支维护，记录每一轮 AI 自主迭代的基线、改动、测试命令和回滚方法。**不碰 `main`，不创建 tag / Release，不推正式版**（用户规矩：非正式版不往 `main` 推 Release）。

## 基线与安全边界

- **基线源码**：`Diemu-0.0.12-COUI-navigation-r2-source-ab39ef310deb4b549902f7af38da4fd5.zip`（用户 2027-01-02 发来的 0.0.12 COUI 导航 r2 源码包）。
- **基线提交**：`2c4b6c3` `chore(ai-dev): sync baseline Diemu 0.0.12 COUI navigation r2`（覆盖旧 `ai/auto-dev` 的 `5dad9cd`）。
- **本地工作副本**：`/workspace/work/diemu-auto-dev`（独立克隆；原 `/workspace/work/diemu-android` 的 `feat/builtin-sources` @ `1a69b4c` 不动）。
- **版本**：`diemu` flavor `versionName = 0.0.12`、`versionCode = 100`（`app/build.gradle.kts` 的 `diemuVersionName` / `diemuVersionCode` 默认值）。`hongguo` flavor 仍为上游桥接版。
- **绝不入库**：keystore / `local.properties` / `build/` / 任何 Token、Key、个人凭据。基线包已扫描：无上述文件；仅 `scripts/self_audit.py` 里有一条用于自检的密钥正则（非真实密钥）。
- **只动 `ai/auto-dev`**：严禁合并/推送到 `main` 或 `feat/builtin-sources`，严禁 `--force`，不创建 tag / Release；不动线上管理后台的 KV 与数据。

## 基线现状（0.0.12 同步后核实）

- **应用内更新**：`BuildConfig.UPDATE_MANIFEST_URL = https://github.com/yuansora/diemu-android/releases/latest/download/update.json`（已指向叠幕仓库，不是旧的 `0.9.3-beta.4-COUI` 红果清单），`UPDATE_REPOSITORY = yuansora/diemu-android`。`UpdateRepository` 支持 GitHub 直连 + 3 条代理线路、正式/Beta 渠道、`UpdateManifestCodec` 严格校验十字段、下载后 SHA-256 / 大小校验。
- **内置源**：`app/src/main/assets/builtin_sources/manifest.json`（`version=7`、`vodVersion=8`，4 个影视站 + 4 个 Kazumi 规则仓库快照），逻辑在 `plugin/BuiltinSources.kt`（首启导入 / 版本升级只替换内置项，不动用户自己的源）。
- **公告/维护模式**：仓库里**没有**接入线上管理后台的 `public/config.json` / `public/manifest.json` / `public/update.json`，也没有远端公告与维护模式模型（只有短提示胶囊 `AppNotice` 和旧红果记录导入提示 `LegacyImportNotice`）。
- **管理后台公开只读契约**：`/workspace/work/diemu-admin/docs/API.md` §3（公开读取）、§5（update 十字段）、§7（notice / flags）、§10（客户端接入建议）。
  - `https://admin.tqv8z3mn.us.ci/public/config.json`（`version=1`、`updatedAt`、`notice{...}`、`flags{recommendEnabled, episodeReminderEnabled, webdavSyncEnabled, animeApiSearchEnabled, maintenanceMode}`）
  - `https://admin.tqv8z3mn.us.ci/public/update.json`（与 `UpdateManifestCodec` 完全同形的十字段；未发布时 404 `UPDATE_NOT_PUBLISHED`）
  - `https://admin.tqv8z3mn.us.ci/public/manifest.json`（与内置 `BuiltinManifest` 同形的干净清单：`version` / `generatedAt` / `sites[]` / `ruleRepos[]`）
  - 全部公开读取支持 `ETag` + `If-None-Match` → `304`，服务端 `Cache-Control: public, max-age=60`。

## 迭代路线图

| 轮次 | 状态 | 目标 |
| --- | --- | --- |
| R1 | 已完成（2027-01-02） | 远端公开配置客户端：`update.json` / `manifest.json` / `config.json` 接入（ETag 条件请求 + 304 复用 + 本地缓存 + 断网静默回退），公告 `notice` / 维护模式 `maintenanceMode` 解析与可测试状态模型，克制的 COUI 提示入口（浅色通透、不写死深色），纯 JVM 单测。 |
| R2 | 待办 | 开关生效：`recommendEnabled` / `episodeReminderEnabled` / `webdavSyncEnabled` / `animeApiSearchEnabled` 在对应功能入口尊重后台开关（默认 true，离线用缓存/默认值）。 |
| R3 | 待办 | 远端 `manifest.json` 在应用内即时生效（刷新后按 `planVodUpdate` / `planRuleUpdate` 触发内置源升级，而不是等下次冷启动）；记录来源与失败回滚。 |
| R4 | 待办 | 后台公告 CTA 深链 / 内置页面路由、公告级别视觉（info / warning / maintenance）与无障碍；刷新节流与后台周期刷新（WorkManager 或前台回到时按 TTL 刷新）。 |
| R5 | 待办 | 更新页展示远端更新服务的来源/回退状态；离线时有缓存更新包清单时的下载线路选择与错误提示打磨。 |

## R1 记录（2027-01-02，提交即本文件所在 commit）

### 实现（用 `codex exec` 在 `/workspace/work/diemu-auto-dev` 完成，主控复核并跑单测；会话 `01a2d710-93df-71a0-83ee-2026c8b77cd9`）

**新文件**
- `app/src/main/java/com/hongguo/android/RemoteAdmin.kt`：公开只读端点常量（`https://admin.tqv8z3mn.us.ci/public/{config,update,manifest}.json`）、资源大小上限（CONFIG 256 KiB / UPDATE 128 KiB / MANIFEST 512 KiB）、`RemoteNotice` / `RemoteFlags` / `RemoteConfig` / `RemoteNoticeCard` / `RemoteNoticeLevel`，以及 `RemoteAdminCodec`：
  - `parseConfig`：严格 `version == 1`；`title/message/id/updatedAt/ctaLabel` trim；`level` 未知回退 `INFO`；`ctaUrl` 仅接受 http(s) 绝对地址（否则清空，`ctaLabel` 随之清空）；缺字段/类型错误回退默认（五个开关默认 true，`maintenanceMode` 默认 false）。
  - `parseUpdate`：仅 `BuildConfig.DIEMU_BRAND` 时用现有 `UpdateManifestCodec.parse(json, "yuansora/diemu-android")` 解析十字段，并拒绝 beta 版本名、空 notes、非法 `publishedAt`；非叠幕 flavor 一律返回 null（回退 GitHub 清单）。
  - `parseManifest`：复用 `BuiltinSources.parseManifest`，拒绝 `version <= 0` 或 `sites` 与 `ruleRepos` 同时为空。
  - `visibleNotice` / `maintenanceActive` / `normalizeCtaUrl` 纯函数，便于单测。
- `app/src/main/java/com/hongguo/android/RemoteAdminClient.kt`：
  - `FileRemoteAdminCacheStore`：缓存放在 `noBackupFilesDir/remote_admin/<key>.json` 与 `<key>.etag`，临时文件 + rename，删除旧 ETag 后再换正文。
  - `HttpUrlConnectionTransport`：5s 连接 / 7s 读取、不跟重定向、`Accept: application/json`、`Cache-Control: no-cache`、`Accept-Encoding: identity`、`User-Agent: diemu-android/<versionName>`，**绝不带 Authorization / Cookie**；声明或实际超出上限抛 `REMOTE_ADMIN_BODY_TOO_LARGE`；200 才读正文，其他状态只读状态码与 ETag。
  - `RemoteAdminClient.fetch`：有可用缓存才带 `If-None-Match`；304 复用缓存；200 解析成功才替换缓存与 ETag；断网 / 超时 / 5xx / 坏 JSON 静默回退缓存；缓存损坏或缺失遇 304 只去条件头重试一次；update 收到 404 清空 update 缓存；存储读写失败不影响已拿到的网络结果；任何异常（除协程取消）不外抛。
  - `RemoteAdminCache` / `RemoteAdminRuntime`：`init()` 同步读缓存 config（立即可用）再在 IO 协程刷新 config 与 manifest；公告关闭 id 存在 `SharedPreferences("remote_admin")` 的 `dismissed_notice_id`。
- `app/src/main/java/com/hongguo/android/RemoteNoticeUi.kt`：`RemoteNoticeHost()`，COUI `OverlayDialog` + `panelBlur(MaterialBlurDefaults::dialog)` + `DialogButtonBar`（与 `LegacyImportNotice` 同套写法，不写死颜色/深色）；可关闭公告关闭后记住 id，不可关闭公告只能通过后台停用/更新；CTA 仅 http(s)，用系统浏览器打开。
- `app/src/test/java/com/hongguo/android/RemoteAdminTest.kt`：19 个纯 JVM 单测（端点、codec、公告可见性/可关闭规则、manifest 选择、ETag/304/断网/404/坏 JSON/缓存损坏重试/文件缓存/大小上限、MockWebServer 验证匿名条件请求头、preferManifest）。

**修改**
- `app/src/main/java/com/hongguo/android/HongguoApplication.kt`：主进程 `RemoteAdminRuntime.init(this)`（不进入爬虫插件进程）。
- `app/src/main/java/com/hongguo/android/MainActivity.kt`：开屏与新手指引结束后在 `LegacyImportNotice()` 旁渲染 `RemoteNoticeHost()`。
- `app/src/main/java/com/hongguo/android/UpdateViewModel.kt`：AUTO 渠道先查后台 `public/update.json`（带 ETag 缓存 / 断网缓存回退）；404 未发布、解析失败、无缓存不可达时回退现有 GitHub `releases/latest/download/update.json`；用户手动选 DIRECT / 代理线路时保持原逻辑；叠加 Beta 渠道逻辑不变。
- `app/src/main/java/com/hongguo/android/plugin/BuiltinSources.kt`：新增纯函数 `preferManifest(bundled, remote)`；`readManifest` 在缓存远端 manifest 版本更高且可用时优先用它，同版本/更低/无效一律用随包 assets（同版本优先随包以保留随包单独提升的 `vodVersion`）。
- `app/src/main/java/com/hongguo/android/MyScreen.kt`：设置页顶部维护模式卡（`testTag = maintenance_banner`，`DiemuCard` + `labelPrimary/labelSecondary`，浅色/暗色随 COUI 主题），仅 `flags.maintenanceMode == true` 时显示，关闭时零占位。

### 测试命令与结果
- 定向：`/workspace/tools/autodev-gradle.sh :app:testDiemuDebugUnitTest --tests "com.hongguo.android.RemoteAdminTest" --tests "com.hongguo.android.UpdateModelsTest" --tests "com.hongguo.android.UpdateHttpTest" --tests "com.hongguo.android.UpdateSourcesTest" --tests "com.hongguo.android.plugin.BuiltinSourcesTest" --tests "com.hongguo.android.StartupUpdateCheckTest"`
  - 6 个类 92 项全部通过（`RemoteAdminTest` 19 项 0 失败 1 跳过＝仅非叠幕 flavor 那条 `assumeTrue`）。
- 全量：`/workspace/tools/autodev-gradle.sh :app:testDiemuDebugUnitTest --init-script /workspace/tools/skip-shots.gradle`
  - 149 个测试类 1272 项，0 失败 0 错误 1 跳过。
  - 不带 `skip-shots.gradle` 时唯一失败 `PageViewShots`：Robolectric 需要联网下载 `android-all-instrumented:15-robolectric-13954326-i7`（沙箱无 Maven 出口），与本次改动无关。
- 编译：`:app:compileDiemuDebugUnitTestKotlin` 通过（基线编译亦通过）。

### 线上数据现状（2027-01-02 23:33 实测，仅只读）
- `config.json` 200：`notice.enabled=true`（`id=welcome-2027`、`title=公告`、`message=测试`、`ctaLabel` 为空格、`ctaUrl` 空、`dismissible=true`、`level=info`）；`flags` 五项中 `maintenanceMode=false`，其余 true。
- `manifest.json` 200：`version=7`（与随包清单同版本，因此当前不会覆盖随包清单）。
- `update.json` 404 `UPDATE_NOT_PUBLISHED`（应用内更新检查自动回退 GitHub releases 清单）。

### 回滚 / cherry-pick
- 整天轮次回滚：`git revert <R1 commit>`（线性提交，无强推）。
- 挑到其它分支：`git cherry-pick <R1 commit>`。
- 只想临时关功能（不改代码）：线上 `config.json` 把 `notice.enabled=false`、`flags.maintenanceMode=false`，客户端即静默；`update.json` 保持 404 即走 GitHub 清单。
- 只想撤更新通道：把 `UpdateViewModel` 默认构造的 `checkManifest` 改回 `UpdateRepository().check(BuildConfig.UPDATE_MANIFEST_URL, BuildConfig.UPDATE_REPOSITORY, source, onSource)`；只想撤 UI：移除 `MainActivity` 的 `RemoteNoticeHost()` 与 `MyScreen` 维护模式卡。

### 已知边界（留给后续轮次）
- `recommendEnabled` / `episodeReminderEnabled` / `webdavSyncEnabled` / `animeApiSearchEnabled` 本轮只解析，尚未接入对应功能入口（R2）。
- 远端 manifest 仅在下次冷启动经 `BuiltinSources.readManifest` 生效，刷新后不即时触发内置源升级（R3）。
- 公告 CTA 用系统浏览器打开；未做深链；未在真机验证 UI（R4）。
