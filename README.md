# 叠幕

> **改名说明**：本项目原名「红果独立版 · COUI」，现更名为 **叠幕**（Android 包名 `com.diemu.android`）。叠幕仍是第三方开源客户端，与红果短剧平台及其运营方无关；它基于下方致谢中的上游项目修改，按 GPL-3.0-only 继续开源。从旧版红果独立版迁移：先覆盖安装最后一版红果独立版（桥接版），再安装叠幕，首次打开会自动导入观看记录、追剧进度、收藏、片单和设置（登录状态需重新登录）。

> 已同步上游 [OOIUa/hongguo-android](https://github.com/OOIUa/hongguo-android) 至 `da69d7b`（v0.9.3-beta.4 + #94 观看热力图）：逻辑与新功能取上游，界面保留本 fork 的 COUI。

**hongguo-android-COUI** 是 [hongguo-android](https://github.com/OOIUa/hongguo-android) 的 Android fork，基于上游 v0.8.7（现已同步到上游 v0.9.3-beta.4 之后的 da69d7b），使用 [COUI 2.1.0](https://github.com/suqi8/coui)。这个 fork 优先打磨日常找剧、切页、续播和横竖屏观看的体验，让控件、动效和视觉风格一致，再逐步加入适合日常使用的小功能。

## 目前的体验

- 提供「内容卡片」「暖白杂志」「沉浸暗场」三种页面布局，可搭配浅色、深色或跟随系统。新安装默认使用内容卡片布局，可在「我的 → 软件设置 → 外观设置」调整。
- 手机使用 COUI 悬浮底栏，列表可以从胶囊后面滚过；宽屏主页面使用 COUI 侧栏。顶栏在支持背景模糊的页面取样页面内容，回退时使用清晰的主题底色。
- 播放页统一控件圆角和图标比例，保留选集、清晰度、倍速、弹幕、横屏锁定和系统画中画。
- 后续功能包括可管理的搜索历史、片单整理、字幕和弹幕偏好、无障碍及大屏适配，详见[路线图](docs/ROADMAP.md)。

## 下载与本地构建

在 [本 fork 的 Releases](https://github.com/NHXXHNWAN/hongguo-android-COUI/releases) 查看已发布版本。手机、平板需要 Android 13（API 33）及以上；TV 界面随通用包构建，维持上游交互。

在 Windows 安装 JDK 21 和 Android SDK 37 后，从仓库根目录构建：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

APK 输出到 `app/build/outputs/apk/debug/`。COUI fork 的正式更新指向自己的发布仓库，见[发布流程](RELEASING.md)。[更新日志](CHANGELOG.md)汇总了七次界面预览。[移植记录](PORTING_NOTES.md)保留历史实现和取舍；上游原版用法见 [v0.8.7 文档](https://github.com/OOIUa/hongguo-android/tree/v0.8.7)。

## Star History

<a href="https://www.star-history.com/#NHXXHNWAN/hongguo-android-COUI&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=NHXXHNWAN/hongguo-android-COUI&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=NHXXHNWAN/hongguo-android-COUI&type=Date" />
    <img alt="hongguo-android-COUI Star History" src="https://api.star-history.com/svg?repos=NHXXHNWAN/hongguo-android-COUI&type=Date" />
  </picture>
</a>

## 致谢与许可

叠幕基于以下项目修改或参考了它们的实现，感谢各位维护者：

- [OOIUa/hongguo-android](https://github.com/OOIUa/hongguo-android)：原项目，本应用 fork 自它（GPL-3.0-only）
- [sunnysky123/hongguo-web](https://github.com/sunnysky123/hongguo-web)：协议与媒体核心（MIT，许可声明保留在 `app/src/main/assets/licenses/hongguo-web-MIT.txt`）
- [jackotom/hongguo-drama](https://github.com/jackotom/hongguo-drama)：PureSign / Sm3 / WebSource 的实现来源（GPL-3.0）
- [tsukiyo-zero/hongguoTV](https://github.com/tsukiyo-zero/hongguoTV)：账号协议（GPL-3.0-only）
- [charlie901208/HGTV](https://github.com/charlie901208/HGTV)：账号设备与登录参考（GPL-3.0-only）
- [pan8664716/HGTV](https://github.com/pan8664716/HGTV)：账号接口与解析参考（GPL-3.0-only）
- [suqi8/coui](https://github.com/suqi8/coui)：ColorOS 风格界面组件库

源码按 [GPL-3.0-only](LICENSE) 提供；第三方来源与许可的完整说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
