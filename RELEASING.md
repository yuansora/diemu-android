# 叠幕发布与在线更新

发布仓库是 [yuansora/diemu-android](https://github.com/yuansora/diemu-android)。客户端从该仓库正式 Release 的 `latest/download/update.json` 获取清单。叠幕 fork 自 [OOIUa/hongguo-android](https://github.com/OOIUa/hongguo-android)，上游的 Release、更新清单和签名记录属于原项目。

## 版本号规则

- 推送到 GitHub 的版本就是正式版，版本名去掉 `beta` 后缀，使用 `x.y.z`（例如 `0.0.12`）。
- 小改动版本号加 `0.0.1`：`0.0.10` → `0.0.11` → `0.0.12`……
- 大改动版本号加 `0.1`（例如 `0.0.12` → `0.1.0`）。
- `versionCode` 从 `100` 起只增不减（97/98/99 已被测试版占用），每次发布都要高于此前任何已安装版本，否则无法覆盖安装。默认值写在 `app/build.gradle.kts` 的 `diemu` flavor 里，可用 `-PdiemuVersionCode=…`、`-PdiemuVersionName=…` 临时覆盖。
- Git tag 与 `versionName` 一致，为 `v$versionName`（例如 `0.0.12` 对应 `v0.0.12`）。

## 构建前

- 叠幕正式版使用 `diemu` flavor，应用 ID 为 `com.diemu.android`，最低 API 33，构建需要 JDK 21 和 Android SDK 37。`hongguo` flavor 是原包名 `com.hongguo.android` 的桥接版，只用于从旧版迁移记录。
- 正式签名由 GitHub Actions 的 Release 工作流完成（见下文「自动发布」），密钥只存放在仓库 secrets 中，并由维护者在仓库之外另行备份 keystore 和密码。每次升级沿用同一签名；不同签名的同包名 APK 无法覆盖安装。`release-signing-coui.sha256` 记录叠幕当前的公开证书指纹（自 0.9.3-beta.4-COUI 起沿用，0.8.8-COUI 及以前的旧签名已无法找回）；`release-signing.sha256` 是上游的历史指纹。
- 钥匙库 / 钥匙密码与别名是写在 `app/build.gradle.kts` 里的固定公开值，真正需要保管的只有 keystore 文件本身。本地构建 release 时设置 `HONGGUO_KEYSTORE_FILE` 指向 keystore 即用正式签名；未设置则回落到本机 debug 签名，只能用于测试，不能发布（Release 工作流会校验证书指纹并拒绝 debug 签名的包）。
- 在实机检查手势导航与三键导航、页面转场、播放页横竖屏与画中画，并确认 APK 与对应源码一致。

## 自动构建

[Android build](https://github.com/yuansora/diemu-android/actions/workflows/android-build.yml) 在推送到 `main`、向 `main` 提交 PR 或手动运行时，构建叠幕调试 APK（`:app:assembleDiemuDebug`）和设备测试包（`:app:assembleDiemuDebugAndroidTest`），并运行 JVM 单测（`:app:testDiemuDebugUnitTest`）。调试 APK 输出在 `app/build/outputs/apk/diemu/debug/app-diemu-debug.apk`，可以在该次运行的 Artifacts 下载（调试包带 `.uipreview` 包名后缀，可与正式版共存）。该工作流不接触发布签名，也不会创建 Release。

## 自动发布

[Release](https://github.com/yuansora/diemu-android/actions/workflows/release.yml) 在推送 `v*` tag（例如 `v0.0.12`，须与 `versionName` 一致）或手动运行时：

1. 检查唯一的 secret `HONGGUO_KEYSTORE_BASE64`（keystore 文件的 base64），缺失就失败，不会发出 debug 签名的包；
2. 解码 keystore 到临时目录（`HONGGUO_KEYSTORE_FILE`），构建签名的 `diemu` release APK（`:app:assembleDiemuRelease`）并运行 JVM 单测（`:app:testDiemuDebugUnitTest`）；
3. 核对包名为 `com.diemu.android`、`versionName` 为 `x.y.z`（正式版不带 `beta`，预发布可带 `-beta.N`）、`versionCode >= 100`，并用 `apksigner` 校验证书 SHA-256 必须等于 `release-signing-coui.sha256` 中的指纹；
4. 以 `docs/releases/<tag>.md` 为说明生成 `update.json` 与 `SHA256SUMS`，创建 Release 并上传 `diemu-android-<versionName>.apk`、`update.json`、`SHA256SUMS`；
5. 无论成功与否都删除临时 keystore。

默认发布为正式版（`latest`），正式通道与测试版通道都能收到；手动运行时可勾选「预发布」，只推给开启了测试版更新的用户。

## 手工打包（旧版桥接包）

`scripts/prepare-release.ps1` 是调整前红果桥接包（`com.hongguo.android`、带 `-COUI` 后缀）的手工打包脚本，仅作历史参考；叠幕正式版请通过上面的 tag 触发 Release 工作流发布。

## 验证发布

先创建指向源码提交的 tag，并确认 Release 工作流的核对与签名校验全部通过。正式发布后匿名请求 `https://github.com/yuansora/diemu-android/releases/latest/download/update.json`，检查重定向、文件名、大小和 SHA-256，并从同签名旧版实机验证更新、系统安装和数据保留。应用只接受更高的 `versionCode`；下载和系统安装需用户确认，应用不会静默安装。
