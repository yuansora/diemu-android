# 叠幕（Diemu）质量闸门 · QUALITY GATE

> 落库自第 4 波（Capy 精修终包 + 自我递进审查系统），第 5 波（settings-polish 最终收尾包）全面升级。
> 每次出包（`assembleDiemuDebug` / 任何正式包）**必须先跑** `python3 scripts/self_audit.py`，退出码必须为 `0`（全绿）。红灯一律不准出包。

---

## 一、铁律（不可协商）

1. **不 push、不跑 R8**：本地只 `assembleDiemuDebug`，固定签名证书 `preview-debug.keystore`，
   证书 SHA-256 必须为 `9ca50db4f3d111f3423328134c064d00e621c43d9627fc4aec454e7027f6fa92`。
2. **`local.properties` 禁区**：只允许构建脚本读取并注入 `BuildConfig`（`SENTRY_DSN / TMDB_ACCESS_TOKEN / SUPABASE_URL / SUPABASE_ANON_KEY`）；
   **严禁改动、覆盖、打印、提交，或复制进快照 / bundle**。同禁 `*.keystore / *.jks`。
3. **零废话文案铁律**：绝不写说明小字 / footer 说明书 / 来源署名角标（如「封面与评分来自 XXX」「数据来自 XXX」）。
   能用图标与状态说清的，绝不写说明小字。
4. **观看记录红线**：
   - 播放中每 5 秒记一次 + 换集 / 退出（`DisposableEffect(episodeKey)`）必存；
   - `WatchTimeEffect(model, player)` 时长统计不断链（动漫 / 影视两个播放页都接）；
   - 跨源续播进度按「作品 + 集」记（`EpisodeProgress.key(work, episode, count)`），换线 / 换源回退 3 秒，不绑某个源；
   - 无痕模式下不写历史。
5. **零 ML Kit**：`build.gradle.kts` 一律禁止 ML Kit / 条码 / 文字识别依赖。
6. **所有网络请求强制 `Dispatchers.IO`**：`runInterruptible {` 必须显式带 `Dispatchers.IO`（`runInterruptible(Dispatchers.IO) { ... }`），
   不允许主线程网络崩（历史真坑：体检主线程网络）。
7. **内置源 assets 路径**：`assets.open(...)` 读 `builtin_sources` 下清单 / 规则 / 索引时**必须带 `builtin_sources/` 前缀**
   （统一走 `BuiltinSources.bundledAssetPath(path)`）。历史真坑：v7 漏前缀导致内置规则一条都装不上。
   根目录的 `upstream.json` 和许可页通过 `licenseFiles` 限定的 `licenses/$file` 不属于内置源；许可清单须覆盖全部随包许可原文。
8. **内置清单校验**：`assets/builtin_sources/manifest.json` 必须合法，声明的所有规则 / 索引文件真实存在；
   `囧次元` 必须在清单里且 `rank == 0`（动漫规则最顶部第一条）。
9. **残余「片单」旧字样零容忍**：用户可见字符串里不允许再出现「片单」（独立片单壳页已清理，底栏只有首页 / 观看 / 设置）。

---

## 二、播放器与详情页（第 5 波 · settings-polish）

### 1. 跳过片头片尾 UI 已彻底移除（用户 2027-01-01 明确「不需要了，UI 不好看」）
- 详情页不再有 `跳过设置` 圆钮 / 弹窗（`DetailSkipDialog` / `detail_skip` 全删）；
- 播放器底栏不再有「跳过」按钮 / 浮窗 / `plugin_player_skip_*` 标签，两个播放页不再读 / 写 / 执行片头片尾跳过；
- 设置页不再有 `跳过片头片尾` 分组（`settings_intro_skip` / `settings_outro_skip` 全删）；
- **底层 `PluginPlayerPrefs` / `PlaybackSkipPolicy` 保留兼容读空**（旧数据不崩不报错）；
- 自审规则 `check_skip_ui_removed` 永久拦截任何跳过 UI 回潮。

### 2. 详情页自适应明暗（根治「浅色模式下详情页深底黑字 + 顶栏白糊条」）
- **根因**：详情页 `PosterTintedTheme(forceDark = true)` 把子树涂成深色，但弹出的 COUI `OverlayBottomSheet` / `OverlayDialog`
  画在根 Scaffold 弹窗层，继承外层浅色主题 → 深底画黑字；`TopAppBarGlow` 在浅色 App 下发白成糊条。
- **根治**：`PosterTintedTheme(forceDark = true)` 改为**按海报平均色亮度自适应**：`PosterColorMath.detailIsDark`
  （luma < 0.52 判深海报）→ 深海报用 `darkColorScheme()` + `PosterColorMath.detailBackdrop(dark=true)` 深炭底 + 亮字；
  浅海报用 `lightColorScheme()` + `detailBackdrop(dark=false)` **浅底深字**（柔和浅米底，相对亮度 ≥ 0.72，深字对比 ≥ 7）。
  **底色与字色永远从同一套 COUI `Colors` 成对派生**，并同时提供 `LocalDetailTone`（`DetailTone`）给子树。
- **整棵子树统一**：页面底色 / 吸顶顶栏 / 月历卡 / ··· 菜单全部读 `LocalDetailTone`（`tone.background` / `tone.ink` / `tone.inkSecondary`）；
  `DetailTitleBar` 使用详情主题的 `topBarGlowFor`，关闭材质时回退到 `tone.background` 同色渐变，字色 `tone.ink`。
- **根弹窗层的 BottomSheet**：全季、月历、线路弹层均在 `COUITheme(colors = tone.colors)` 内绘制标题（`tone.ink`）和内容。
  使用 COUI 原生面板材质，模糊不可用时回退到详情主题的 `surface = page.value`；不要覆盖材质或从根宿主取标题字色。
  3 个详情页（影视 / 动漫 / 推荐）全部走这套 `PluginCinemaDetail`。
- **上拉不露底**：可拖动的 `OverlayBottomSheet` 和 `WindowBottomSheet` 明确传 `enablePullUp = false`。
  COUI 2.3.0 上拉时只用底色延伸面板，毛玻璃底色为透明。保持下拉关闭和内容滚动，不用额外底部留白补缝。
- 资源空提示 `DetailEmptyResourceNotice` 跟随 `LocalDetailTone` 成对配色；不可播胶囊仍用浅灰半透明亮字。

### 3. 详情页按需显示操作 + 右上 ··· 菜单
- **收藏 / 已观看**；有可靠排期或能查询日程时显示唯一的 **追更日历** 圆钮；有进度时显示 **从头播放**（`detail_play_from_start`）。
  不再有「跳过 / 隐藏 / 换线路」圆钮。
- 右上 `···`（`detail_more`）只显示可用的 **切换线路 / 刷新播放源 / 复制片名**。`DropdownImpl` 必须直接放在 `ListPopupColumn` 内，
  不可外包标签布局；用 `DetailActionsTest` 的真实触摸事件检查触发和收起，不以语义点击代替。
  深浅海报下分别看打开前的按钮和打开后的列表，不应有高光白圈；菜单保留背景模糊、入退场动画。
- **追更月历卡**（`detail_calendar_card`）：按来源日期标注剧集和播出状态，不根据星期虚构排期。支持加载失败重试、
  有追更目标时加入追更、右侧 `×` 关闭（`calendar_close`）。
- 全季列表双向批量切换：`标记为已观看: X/Y` ↔ `标记为未观看: X/Y`（实时刷新右上绿圆对勾）；
- 退出播放器回详情页：主按钮立即更新为 `续播 S1 E1 mm:ss`；
- 外部链接小胶囊（有 TMDB ID / IMDb ID 时显示，点击外跳浏览器）；下拉海报等比微放大（`CinemaHeroGeometry.pullScale`，最多 1.12×）。

### 4. 详情页标题零重影 + 深底可读（第 4.1 刀沿用）
- **Logo 与文字标题互斥**：`RecDetail.logo` 来自 TMDB `images.logos`（PNG，语言优先级 zh > ja > en > null）；
  `CinemaTitleBlock` 在透明剧名 Logo 加载成功时**只渲染 Logo**（`cinema_title_logo`），**绝不**同时渲染白色大字标题（`cinema_title`）；
  只有 Logo URL 为空或加载失败（`logoFailed`）才退回 `CinemaTitleText` 文字标题；
- **不可播胶囊高对比**：`CinemaPlayPill` 的白色胶囊禁用态改浅灰半透明底 `Color(0x40FFFFFF)` + 亮白字 `Color(0xFFF2F5F9)`，严禁深字压深底。

### 5. 播放器精简（第 5 波收尾）
- 右上角**不再重复放锁屏图标**：只保留左边缘一枚锁屏钮（`plugin_player_lock` / 解锁 `plugin_player_unlock`）；
- 亮度 / 音量手势 HUD 不再挡在画面正中（主角脸）：`PlayerGestureHud(compact = true)` 轻薄单行胶囊，放在顶部提示下方（偏上位置）；
- 互斥浮窗（选集 / 切线 / 比例 / 倍速 / 字幕 / 设置）最多 1 个；选集 = 底部 16:9 剧照带；切线 = 底部资源横卡带；
- 播放器整体深色 COUI 主题；长按 2.0× 临时快进不改默认倍速；保留 PiP、字幕、睡眠定时与自动连播倒计时，不再提供截屏功能。

---

## 三、Capy 极简设置体系（第 5 波）

1. **顶层 `设置` 页零松散开关**：所有开关收进二级子页；顶层只留 **4 组 1–2 字短标题** +
   **统一 24dp COUI 主题色图标（两两不撞车）** + 可用时显示的当前值 + 右箭头：
   - `常规`：`外观`（跟随系统 / 浅色 / 深色 >）、`通用`、`隐私与安全`
   - `播放`：`字幕`、`音频`、`播放`
   - `数据`：`缓存`、`下载`、`源与订阅`、`备份与还原`、`年度报告`
   - `其它`：`检查更新`（`my_update`，显示当前版本并直达独立更新页）、`关于`（`my_about`）
2. **同组图标一致 + 禁止撞图标**：设置首页的 13 行统一用 `SettingsEntry` → `ArrowPreference`，
   `COUIIcons.*` 两两不同，颜色取 `COUITheme.colorScheme.primary`；二级页开关用 `SwitchPreference`。
3. **外观主题弹窗**（`my_theme` → `theme_mode`）：`跟随系统 / 浅色模式 / 深色模式` 三张小预览卡片（`theme_preview_*`）+
   8 颗可点选的主题色球（`theme_accent_*`）+ `OLED 纯黑` 开关（`oled_black`）。点选后立即生效，重进保留；
   色球提供颜色名称和单选状态，仅选中项显示高对比度对勾。外观页保留 `DiemuTintSettings` 海报取色组。
4. **隐私与安全**（二级子页）：无痕模式（`incognito_mode`）/ 应用锁（`app_lock`）/ 隐藏的作品（`my_hidden_works`）/ 追更提醒（`my_chase_reminder`）。
5. **字幕 / 音频**（二级子页）：字幕字号 / 描边 / 底色（`settings_subtitle_*`）；夜间音量（`settings_night_volume`）/ 后台播放（`settings_background_playback`）。
6. **播放**（`AppTab.PLAYBACK_SETTINGS`）：自动连播 / 预加载 / 省流量 / 软解硬解 / 动漫超清锐化（Anime4K）/ 默认画质与倍速 /
   自动画中画 / 播放界面（状态栏、弹幕）/ 横屏手势；**不再有跳过片头片尾**。
7. **缓存管理**（`storage_screen`）：顶部**横向彩色占用比例条**（`storage_ratio_bar`：图片 / 接口 / 下载 / 其他）+
   分类明细列表（`CacheSnapshot.imageBytes/apiBytes/downloadBytes/otherBytes`）+ 一键 `清除全部缓存`（`storage_clear_all`）。
8. **下载**（`downloads_screen`）：顶部 COUI `SegmentButton`（`downloads_segmented`）可切换 `正在下载 / 已下载`。
9. **备份与还原**（`backup_sync_screen`）：用 COUI `SegmentButton` 切换 `本地备份 / WebDAV`（`backup_segmented`）。
   滑块和卡片高度双向过渡，新表单淡入；中途折返不叠字，切换后保留尚未保存的表单输入。取消导入时，确认框应播放退场动画。
10. **关于**（`settings_about_page`）：展示应用图标、名称、版本、使用引导、隐私说明、开源许可与致谢、项目主页；
    不重复提供检查更新。隐私说明（`my_privacy_about`）和开源许可与致谢（`my_licenses_about`）只从关于页进入。
11. **顶部吸顶栏**：`CouiPageScaffold` 录制页面背景并传给顶栏凝光；需要遮罩的页面只在背景不可用时回退到遮罩。
12. **底部轻提示（第 4.1 刀 · 自定义非触摸胶囊，禁止原生 Toast）**：
    - COUI `SnackbarHost` 即使 `canSwipeToDismiss = false` 依旧吞底部点击和滑动 → **禁止**拿会吞点击的全宽 `SnackbarHost` 替代轻提示；
    - **严禁 `android.widget.Toast` / `Toast.makeText`**：全仓源码不得出现原生 Toast；
    - `MainActivity.appNotice` 必须走自定义毛玻璃悬浮胶囊 `AppNoticeCapsule`（独立 `PopupWindow`，`isTouchable = false` / `isFocusable = false`，
      显式给窗口 LayoutParams 加 `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`）；`WRAP_CONTENT` 紧凑圆角，柔和淡入淡出，单实例顶掉旧提示。
13. **隐私说明 / 开源许可与致谢**：隐私正文和许可原文共用 `PolicyLinePadding = 20.dp`（`PolicyPages.kt`）。
    致谢按组逐项目列出名称、用途、已知许可和项目链接；本地许可原文与 NOTICE 可在应用内展开阅读。
14. **观看 → 统计去啰嗦**：`WatchTab.kt` 不得再出现「开始记录于」，直接进入观影回顾卡。
15. **年度观影报告月份横坐标**：月度分布 `1–12` 标签用 `labelSecondary` + `FontWeight.Medium`（`annual_report_month_N`）。

---

## 四、首页视觉（第 5 波收尾 · 字色不随轮播变色）

- **只有背景淡彩渐变**随 Hero `settledPage` 主海报变化（`PosterColorMath.homeWash` → `washTop/washBottom`）；
- **文字全部恒定中性高对比色**（`HomeInk`）：浅色模式恒定近黑 `#14181F` / 次级灰 `#5F646C` / 三级 `#7A808A`；
  深色模式恒定亮白 `#F7F9FC` / 次级 `#BCC3CE` / 三级 `#8E96A3`；
- `CinemaHome.kt` / `RecommendScreens.kt`（除自适应详情页外）/ `CinemaComponents.kt` 的文字、评分、标签、平台标题、按钮字色
  全部走 `HomeInk.primary()/secondary()/tertiary()`，**绝不 `color = colors.labelPrimary` 跟着海报主色染**；
- 自审规则 `check_home_neutral_ink` 永久拦截回潮。

---

## 五、动漫选集读取（第 5 波）

- 读取动漫章节页（选集）加 **10 秒硬超时** `AnimeChapterTimeoutMs = 10_000L`（`withTimeout` + `Dispatchers.IO`）；
- 超时 / 失败必须结束 loading 态并显示 `加载失败 · 点按重试`（卡片可点重试），杜绝无限 `读取选集…`；
- 三个入口（搜索打开 / 详情按规则加载 / 卡片重试）全部接超时与失败态。

---

## 六、桌面小部件（第 4 波，沿用）

1. 数据源必须读**真实最近观看记录**：插件影视（`vod_history.json`）+ 插件动漫（`anime_history.json`）+ 短剧（`hongguo_library` 快照）
   三者按 `updatedAt` 取最新一条；
2. 显示 `真实片名 + 第 X 集 · mm:ss + 进度条 + 海报封面`（本地缓存同步解码 / 网络异步拉取成小 Bitmap 塞进 `RemoteViews`）；
   没有历史时显示简洁克制的 `暂无观看记录` + `打开叠幕`，布局紧致饱满（横向海报 + 信息列）；
3. 每次保存观看记录（退出播放器 / 每 5s / 换集 / 短剧写历史）顺手调 `DiemuWidgetProvider.refresh(context)` / `updateAll(context)` 刷新小部件。

---

## 七、必须存在的关键单测

`BuiltinSourcesTest` · `Wave2BuiltinInstallTest` · `PlaybackPhase2Test` · `Wave3Test` · `NavLabelTest` · `Wave4SelfAuditAndCapyTest` · `Wave41FixTest` · `SettingsPolishTest` · `BundledLicensesTest`

---

## 八、自我递进审查（每包必跑）

```bash
python3 scripts/self_audit.py             # 全绿退出 0；自动追加快照到 docs/audit-history.md
python3 scripts/self_audit.py --dry-run   # 只检查不写历史（提交后终验）
```

审查项覆盖：`runInterruptible` IO、`assets.open` 前缀、git 无密钥/keystore、无 ML Kit、清单与囧次元 rank、残余「片单」、
零废话 footer、跳过片头片尾 UI 已彻底移除（底层偏好兼容）、关键测试类、观看记录红线、Capy 第 5 波接线、
设置页 4 组极简 / 零松散开关 / 13 个 COUI 主题图标不撞图标 / 检查更新唯一入口 / 主题色单选 / 二级子页 / 缓存比例条 / 下载与备份分段胶囊 / 吸顶栏、
零原生 Toast（`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE` 的 `PopupWindow` 胶囊）、
详情页 Logo 成功不叠文字标题（`cinema_title_logo` / `cinema_title` 互斥）、
详情页自适应明暗（`LocalDetailTone` 成对配色 / 根弹窗层 BottomSheet 显式主题 / 吸顶栏融底色 / 浅底深字）、
首页字色恒定中性高对比（`HomeInk`，仅背景淡彩随轮播变）、动漫选集读取 10s 超时 `AnimeChapterTimeoutMs` + 失败重试态、
隐私说明 / 开源许可统一 `PolicyLinePadding`、逐项目致谢与许可原文、统计去掉「开始记录于」、年度报告月份标签清晰、小部件真实历史与刷新、质量闸门文档存在。红灯必须修完再出包。
