# 叠幕

叠幕（Diemu）是一个第三方开源 Android 影视 / 短剧客户端，界面用 [suqi8/COUI](https://github.com/suqi8/coui) 按 ColorOS 的风格做，重视顺滑的动效和真机手感。

> 叠幕原名「红果独立版 · COUI」（hongguo-android-COUI），是 [OOIUa/hongguo-android](https://github.com/OOIUa/hongguo-android) 的 fork。改名后包名为 `com.diemu.android`。叠幕与红果短剧平台及其运营方没有任何关系。

## 关于内容来源

**叠幕内置了一批精选片源，开箱即用，也支持自行导入。** 首次启动会自动添加以下内置源，所有内置项都可以在「源管理」里单独开关或删除，删掉后不会再自动加回来：

- 内置 26 个精选苹果CMS（JSON）影视接口：只收公开直连接口，不内置任何 jar 爬虫；打包前逐一实测过列表与搜索可用，并剔除了失效、成人 / 赌博和明显带广告的站点。
- 内置 2 个 Kazumi 动漫规则仓库的快照（官方 Predidit/KazumiRules 与第三方 AzlmZ-del/Kazumi-Plus-Rules），已剔除 R18 / 成人 / 引流规则；规则文件随 App 打包，不依赖首次启动时访问 GitHub，当前 XPath 引擎支持的规则会自动装好。
- 仍支持自行导入 Kazumi 规则、苹果CMS（JSON / XML）接口、TVBox 配置（含多仓、多站点选择与聚合搜索去重）。
- 「推荐」页用公开的元数据接口（如 Bangumi、TVmaze、B 站番剧榜单）展示条目信息和海报，不提供播放地址。搜索会在已启用 / 已添加的资源里查找。
- 遇到验证码页面会交给用户自己处理，不会自动破解。

内置源来自第三方公开接口，叠幕不保证其长期可用或内容合规；请只观看 / 导入你有权使用的内容。

## 主要特性

- 内置精选片源：首次启动自带 26 个精选苹果CMS 影视接口和 2 个 Kazumi 动漫规则仓库（已过滤成人 / 引流内容），可在「源管理」里单独开关或删除。
- COUI 界面：悬浮底栏、设置页照 ColorOS 17 设置布局、统一材质和 16dp 边距。
- 全局海报取色：主题色跟随首页轮播当前海报，所有页面同步变化，深色模式同样适配。
- 「观看」页：继续观看、收藏、追更、观看统计；按「作品 + 集号」记进度，换线路或换源能接着播。
- 换源对集与搜索纠错：「第十集 / EP10」「第二季 / S2」、简繁、拼音首字母等写法能互相匹配。
- 可自定义的首页卡片（编辑页面）。
- 崩溃上报（Sentry，可在设置里关闭）：只上报源类型、阶段、耗时和域名，不上报网址、搜索词和账号。

## 下载

测试版和正式版见本仓库的 [Releases](https://github.com/yuansora/diemu-android/releases)。需要 Android 13（API 33）及以上。

从旧版「红果独立版 · COUI」迁移：先覆盖安装最后一版红果独立版（桥接版），再安装叠幕，首次打开会自动导入观看记录、追剧进度、收藏、片单和设置（登录状态需要重新登录）。

## 本地构建

需要 JDK 21 和 Android SDK 37。在仓库根目录：

```bash
./gradlew :app:assembleDiemuDebug :app:testDiemuDebugUnitTest
```

APK 输出在 `app/build/outputs/apk/diemu/`。仓库同时保留 `hongguo` 和 `diemu` 两个 flavor。发布流程见 [RELEASING.md](RELEASING.md)，更新记录见 [CHANGELOG.md](CHANGELOG.md)。

崩溃上报的 DSN 等本机配置只放在 `local.properties`，不进仓库。

## 致谢

叠幕基于以下项目修改，或参考了它们的实现，感谢各位维护者：

- [OOIUa/hongguo-android](https://github.com/OOIUa/hongguo-android)：原项目，叠幕 fork 自它（GPL-3.0-only）
- [sunnysky123/hongguo-web](https://github.com/sunnysky123/hongguo-web)：协议与媒体核心（MIT，许可文本在 `app/src/main/assets/licenses/hongguo-web-MIT.txt`）
- [jackotom/hongguo-drama](https://github.com/jackotom/hongguo-drama)：PureSign / Sm3 / WebSource 的实现来源（GPL-3.0）
- [tsukiyo-zero/hongguoTV](https://github.com/tsukiyo-zero/hongguoTV)：账号协议、评论接口参考（GPL-3.0-only）
- [charlie901208/HGTV](https://github.com/charlie901208/HGTV)：账号设备与登录参考（GPL-3.0-only）
- [pan8664716/HGTV](https://github.com/pan8664716/HGTV)：账号接口与解析参考（GPL-3.0-only）
- [Amor5207/lvguo-core](https://github.com/Amor5207/lvguo-core)：分集请求与评论字段参考（GPL-3.0）
- [suqi8/coui](https://github.com/suqi8/coui)：ColorOS 风格 Compose 组件库
- [Predidit/Kazumi](https://github.com/Predidit/Kazumi)：规则格式与解析行为参考，叠幕用 Kotlin 重新实现，未复制 Dart 代码（GPL-3.0）
- [jsoup](https://jsoup.org/)：HTML 解析（MIT，许可文本在 `app/src/main/assets/licenses/jsoup-MIT.txt`）
- [Bangumi 番组计划 API](https://github.com/bangumi/api)、[TVmaze API](https://www.tvmaze.com/api)：「推荐」页的条目元数据与海报
- AndroidX Media3 / ExoPlayer、Coil、OkHttp、Gson、Sentry Android SDK 等开源库（各自许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）

## 许可

叠幕按 [GPL-3.0-only](LICENSE) 开源。第三方来源和许可的完整说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
