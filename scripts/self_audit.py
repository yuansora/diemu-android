#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
叠幕（Diemu）自我递进审查系统 · self_audit.py
退出码 0 = 全绿；非 0 = 红灯（每次出包必跑）。

用法：
  python3 scripts/self_audit.py             # 检查 + 追加本次快照到 docs/audit-history.md
  python3 scripts/self_audit.py --dry-run   # 只检查，不写历史（提交后终验）

覆盖：docs/QUALITY_GATE.md 中列出的全部历史真坑 + 第 4 波 Capy 精修 / 设置页 / 小部件硬闸门。
"""
import datetime
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "app" / "src" / "main"
JAVA = MAIN / "java" / "com" / "hongguo" / "android"
PLUGIN = JAVA / "plugin"
ASSETS = MAIN / "assets" / "builtin_sources"


def read(path):
    return Path(path).read_text(encoding="utf-8", errors="replace")


def kt_files(base=None):
    return sorted((base or MAIN).rglob("*.kt"))


# ---------- 轻量源码解析（去注释 / 取字符串 / 取调用参数） ----------

def strip_comments(src: str) -> str:
    """去掉 // 与 /* */（支持嵌套块注释），保留字符串 / 字符字面量内容与换行。"""
    out, i, n = [], 0, len(src)
    state, depth = "code", 0
    while i < n:
        c = src[i]
        nxt2 = src[i:i + 2]
        nxt3 = src[i:i + 3]
        if state == "code":
            if nxt2 == "//":
                state = "line"; out.append("  "); i += 2
            elif nxt2 == "/*":
                state = "block"; depth = 1; out.append("  "); i += 2
            elif nxt3 == '"""':
                state = "triple"; out.append(nxt3); i += 3
            elif c == '"':
                state = "str"; out.append(c); i += 1
            elif c == "'":
                state = "char"; out.append(c); i += 1
            else:
                out.append(c); i += 1
        elif state == "line":
            if c == "\n":
                state = "code"; out.append("\n")
            else:
                out.append(" ")
            i += 1
        elif state == "block":
            if nxt2 == "/*":
                depth += 1; out.append("  "); i += 2
            elif nxt2 == "*/":
                depth -= 1; out.append("  "); i += 2
                if depth == 0:
                    state = "code"
            else:
                out.append("\n" if c == "\n" else " "); i += 1
        elif state == "triple":
            if nxt3 == '"""':
                state = "code"; out.append(nxt3); i += 3
            else:
                out.append(c); i += 1
        elif state == "str":
            out.append(c); i += 1
            if c == "\\" and i < n:
                out.append(src[i]); i += 1
            elif c == '"':
                state = "code"
        elif state == "char":
            out.append(c); i += 1
            if c == "\\" and i < n:
                out.append(src[i]); i += 1
            elif c == "'":
                state = "code"
    return "".join(out)


def string_literals(code: str):
    """返回 [(offset, literal_text)]；code 需先 strip_comments。"""
    lits, i, n = [], 0, len(code)
    while i < n:
        if code[i:i + 3] == '"""':
            j = code.find('"""', i + 3)
            if j < 0:
                break
            lits.append((i, code[i + 3:j]))
            i = j + 3
        elif code[i] == '"':
            j, buf = i + 1, []
            while j < n:
                if code[j] == "\\":
                    buf.append(code[j:j + 2]); j += 2
                elif code[j] == '"':
                    break
                else:
                    buf.append(code[j]); j += 1
            lits.append((i, "".join(buf)))
            i = j + 1
        else:
            i += 1
    return lits


def call_args(code: str, name: str):
    """提取 code 中所有 name(...) 调用的参数文本（跳过 fun name 定义）。"""
    out, idx = [], 0
    while True:
        idx = code.find(name, idx)
        if idx < 0:
            break
        after = idx + len(name)
        if after < len(code) and (code[after].isalnum() or code[after] == "_"):
            idx = after
            continue
        if code[max(0, idx - 5):idx].endswith("fun "):
            idx = after
            continue
        j = after
        while j < len(code) and code[j] in " \t\r\n":
            j += 1
        if j >= len(code) or code[j] != "(":
            idx = after
            continue
        depth, k, in_str, in_char, esc = 0, j, False, False, False
        while k < len(code):
            c = code[k]
            if in_str:
                if esc:
                    esc = False
                elif c == "\\":
                    esc = True
                elif c == '"':
                    in_str = False
            elif in_char:
                if esc:
                    esc = False
                elif c == "\\":
                    esc = True
                elif c == "'":
                    in_char = False
            else:
                if c == '"':
                    in_str = True
                elif c == "'":
                    in_char = True
                elif c == "(":
                    depth += 1
                elif c == ")":
                    depth -= 1
                    if depth == 0:
                        break
            k += 1
        out.append(code[j + 1:k])
        idx = k + 1
    return out


def brace_block(code: str, start: int) -> str:
    """从 start 起找第一个 { 并返回配对 {...} 内的文本。"""
    j = code.find("{", start)
    if j < 0:
        return ""
    depth, k, in_str, esc = 0, j, False, False
    while k < len(code):
        c = code[k]
        if in_str:
            if esc:
                esc = False
            elif c == "\\":
                esc = True
            elif c == '"':
                in_str = False
        else:
            if c == '"':
                in_str = True
            elif c == "{":
                depth += 1
            elif c == "}":
                depth -= 1
                if depth == 0:
                    return code[j:k + 1]
        k += 1
    return code[j:]


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True, stderr=subprocess.DEVNULL).strip()


# ---------- 各检查项 ----------

def check_run_interruptible():
    bad = []
    for f in kt_files():
        code = strip_comments(read(f))
        has_io_alias = bool(re.search(r"\b(?:val|var)\s+io\b[^\n]*Dispatchers\.IO", code))
        for m in re.finditer(r"\brunInterruptible\b", code):
            line_start = code.rfind("\n", 0, m.start()) + 1
            line_end = code.find("\n", m.start())
            line = code[line_start:line_end if line_end >= 0 else len(code)]
            if line.strip().startswith("import "):
                continue
            if code[max(0, m.start() - 1):m.start()] == "@":
                continue  # return@runInterruptible 标签
            snippet = code[m.start():m.start() + 200]
            ok = "Dispatchers.IO" in snippet
            if not ok and has_io_alias and re.match(r"runInterruptible\s*\(\s*io\s*\)", snippet):
                ok = True
            if not ok:
                bad.append(f"{f.relative_to(ROOT)}:{code.count(chr(10), 0, m.start()) + 1}")
    return (not bad, "所有 runInterruptible 都带 Dispatchers.IO" if not bad else "缺少 Dispatchers.IO: " + ", ".join(bad))


def check_assets_open():
    bad = []
    for f in kt_files():
        code = strip_comments(read(f))
        for m in re.finditer(r"\bassets\??\.open\s*\(", code):
            args = call_args(code[m.start():m.start() + 400], "open")
            arg = args[0].strip() if args else ""
            ok = (
                "bundledAssetPath(" in arg or arg.startswith('"builtin_sources/')
                or arg == '"upstream.json"'
                or (f == JAVA / "PolicyPages.kt" and arg == '"licenses/$file"'
                    and "selected?.takeIf { it in licenseFiles }" in code[:m.start()])
            )
            if not ok:
                bad.append(f"{f.relative_to(ROOT)}: assets.open({arg[:60]})")
    return (not bad, "内置源路径带前缀，根清单和许可原文使用独立路径" if not bad else "; ".join(bad))


def check_git_secrets():
    tracked = git("ls-files").splitlines()
    bad_paths = [p for p in tracked if re.search(r"(^|/)local\.properties$|\.(keystore|jks)$", p)]
    secret_re = re.compile(
        r"(eyJ[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{10,}|ghp_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{20,}|"
        r"sk-[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_\-]{30,}|xox[baprs]-[0-9A-Za-z\-]{20,})"
    )
    leaked = []
    for p in tracked:
        fp = ROOT / p
        if not fp.is_file() or fp.stat().st_size > 2 * 1024 * 1024:
            continue
        if fp.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp", ".apk", ".aar", ".jar", ".so", ".bundle", ".mp4"}:
            continue
        try:
            text = read(fp)
        except Exception:
            continue
        m = secret_re.search(text)
        if m:
            leaked.append(f"{p}:{m.group(1)[:12]}…")
    ok = not bad_paths and not leaked
    detail = "git 跟踪文件无 local.properties / keystore / 硬编码 Token"
    if bad_paths:
        detail = "禁止入库: " + ", ".join(bad_paths)
    if leaked:
        detail += "；疑似硬编码 Token: " + ", ".join(leaked)
    return (ok, detail)


def check_ml_kit():
    bad = []
    for rel in ["build.gradle.kts", "app/build.gradle.kts", "settings.gradle.kts"]:
        p = ROOT / rel
        if not p.exists():
            continue
        low = read(p).lower()
        for kw in ["mlkit", "ml-kit", "com.google.mlkit", "barcode-scanning", "text-recognition"]:
            if kw in low:
                bad.append(f"{rel}:{kw}")
    return (not bad, "build.gradle.kts 无 ML Kit 依赖" if not bad else "发现 ML Kit: " + ", ".join(bad))


def check_manifest():
    mf = ASSETS / "manifest.json"
    if not mf.exists():
        return (False, "缺少 assets/builtin_sources/manifest.json")
    try:
        data = json.loads(mf.read_text(encoding="utf-8"))
    except Exception as e:
        return (False, f"manifest.json 非法 JSON: {e}")
    problems = []
    if not isinstance(data.get("version"), int) or data["version"] <= 0:
        problems.append("version 非法")
    sites = data.get("sites") or []
    if not sites:
        problems.append("sites 为空")
    for s in sites:
        if not str(s.get("api", "")).startswith(("http://", "https://")):
            problems.append(f"站点 {s.get('name')} api 非法")
    all_rules = []
    for repo in data.get("ruleRepos") or []:
        d = ASSETS / str(repo.get("assetDir", ""))
        if not (d / "index.json").is_file():
            problems.append(f"缺少索引 {repo.get('assetDir')}/index.json")
        for r in repo.get("rules") or []:
            f = d / str(r.get("file", ""))
            if not f.is_file():
                problems.append(f"缺少规则文件 {repo.get('assetDir')}/{r.get('file')}")
            all_rules.append((r.get("name"), r.get("rank"), repo.get("assetDir")))
    jiong = [x for x in all_rules if x[0] == "囧次元"]
    if not jiong:
        problems.append("清单缺少 囧次元")
    elif not any(x[1] == 0 for x in jiong):
        problems.append(f"囧次元 rank 不是 0（实际 {jiong[0][1]}）")
    return (not problems, f"manifest v{data.get('version')} 合法，规则/索引齐全，囧次元 rank==0" if not problems else "; ".join(problems))


def check_legacy_piandan():
    bad = []
    for f in kt_files():
        code = strip_comments(read(f))
        for _, lit in string_literals(code):
            if "片单" in lit:
                bad.append(f"{f.relative_to(ROOT)}: {lit.strip()[:50]}")
    for xml in (MAIN / "res").rglob("*.xml"):
        text = re.sub(r"<!--.*?-->", "", read(xml), flags=re.S)
        if "片单" in text:
            bad.append(f"{xml.relative_to(ROOT)}")
    return (not bad, "用户可见残余「片单」为 0" if not bad else "残余旧字样: " + "; ".join(bad[:8]))


def check_filler_footer():
    files = [
        "plugin/VodScreens.kt", "plugin/AnimeCinema.kt", "plugin/RecommendScreens.kt",
        "plugin/DetailCapyUi.kt", "plugin/PluginLandscapePlayer.kt",
        "plugin/PluginPlayerScreens.kt", "plugin/SourceManagerScreen.kt",
    ]
    patterns = ["封面与评分", "来自 Bangumi", "来自 AniList", "数据来自", "资料来自", "内容来自",
                "数据由", "仅供学习", "版权归", "免责声明", "以上内容"]
    bad = []
    for rel in files:
        p = JAVA / rel
        if not p.exists():
            bad.append(f"缺少 {rel}")
            continue
        code = strip_comments(read(p))
        for _, lit in string_literals(code):
            for pat in patterns:
                if pat in lit:
                    bad.append(f"{rel}: {lit.strip()[:50]}")
                    break
    rec = read(JAVA / "plugin" / "RecommendScreens.kt")
    if "provider.credit" in rec:
        bad.append("RecommendScreens.kt: provider.credit 署名")
    return (not bad, "详情页 / 播放器 / 源管理零啰嗦 footer 署名" if not bad else "; ".join(bad[:6]))


def check_skip_ui_removed():
    """第 5 波（settings-polish）：用户明确不需要跳过片头片尾——UI 全砍（详情圆钮 / 弹窗、播放器底栏与浮窗、设置页选项），
    仅保留底层 PluginPlayerPrefs / PlaybackSkipPolicy 兼容读空，不崩不报错。"""
    player = strip_comments(read(PLUGIN / "PluginLandscapePlayer.kt"))
    policy = strip_comments(read(PLUGIN / "PluginPlayerPolicy.kt"))
    detail_ui = strip_comments(read(PLUGIN / "DetailCapyUi.kt"))
    my = strip_comments(read(JAVA / "MyScreen.kt"))
    problems = []
    for token in ['"plugin_player_skip"', '"plugin_player_skip_window"', '"plugin_player_skip_intro"',
                  '"plugin_player_skip_outro"', '"plugin_player_skip_intro_setting"', '"plugin_player_skip_outro_setting"',
                  "PlaybackSkipMode", "introSkipSeconds", "outroSkipSeconds"]:
        if token in player:
            problems.append(f"播放器仍有跳过 UI/接线: {token}")
    for token in ["DetailSkipDialog", "SkipOptionRow", "detail_skip"]:
        if token in detail_ui:
            problems.append(f"详情页仍有跳过弹窗: {token}")
    for token in ["DetailSkipDialog", "detail_skip", "跳过设置", "跳过片头", "跳过片尾", "settings_intro_skip", "settings_outro_skip"]:
        if token in my:
            problems.append(f"MyScreen/设置页仍有跳过入口: {token}")
    for rel in ["plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt"]:
        code = strip_comments(read(JAVA / rel))
        for token in ["PlaybackSkipPolicy", "readIntroSkip", "readOutroSkip", "readSkipMode", "writeSkipMode"]:
            if token in code:
                problems.append(f"{rel} 仍接跳过逻辑: {token}")
    # 底层偏好 / 纯策略保留兼容（旧数据读空不崩）
    for token in ["enum class PlaybackSkipMode", "internal object PlaybackSkipPolicy", "fun readIntroSkip", "fun readOutroSkip"]:
        if token not in policy:
            problems.append(f"兼容层缺少 {token}")
    return (not problems, "跳过片头片尾 UI 已彻底移除（详情/播放器/设置页零入口，底层偏好兼容保留）" if not problems else "; ".join(problems[:8]))


def check_required_tests():
    names = ["BuiltinSourcesTest", "Wave2BuiltinInstallTest", "PlaybackPhase2Test", "Wave3Test", "NavLabelTest",
             "Wave4SelfAuditAndCapyTest", "SettingsPolishTest", "BundledLicensesTest"]
    tests = ROOT / "app" / "src" / "test"
    found = {n: any(tests.rglob(n + ".kt")) for n in names}
    missing = [n for n, ok in found.items() if not ok]
    return (not missing, "关键测试类齐全（含 Wave4SelfAuditAndCapyTest）" if not missing else "缺少测试类: " + ", ".join(missing))


def check_watch_redlines():
    problems = []
    for rel, record_fn in [("plugin/PluginPlayerScreens.kt", "repo.recordAnimeProgress"),
                           ("plugin/VodScreens.kt", "repo.recordProgress")]:
        code = strip_comments(read(JAVA / rel))
        for token, label in [("delay(5_000)", "每 5s 记进度"), ("DisposableEffect(episodeKey)", "退出 / 换集必存"),
                             ("onDispose", "退出保存"), ("WatchTimeEffect(model, player)", "WatchTimeEffect 时长统计"),
                             (record_fn, "记录调用")]:
            if token not in code:
                problems.append(f"{rel} 缺少 {label}")
    if "fun WatchTimeEffect" not in strip_comments(read(PLUGIN / "PluginPlayerScreens.kt")):
        problems.append("缺少 WatchTimeEffect")
    ep = strip_comments(read(PLUGIN / "EpisodeProgress.kt"))
    for token in ["fun workKey", "fun key(work", "BACK_MS = 3_000L", "fun resumeAt", "EpisodeProgress"]:
        if token not in ep:
            problems.append(f"EpisodeProgress 缺少 {token}")
    return (not problems, "观看记录红线：每 5s + 退出必存 / WatchTimeEffect / 按作品+集 / 回退 3 秒" if not problems else "; ".join(problems))


def check_capy_wave4():
    problems = []
    detail = strip_comments(read(PLUGIN / "DetailCapy.kt"))
    for token in ["标记为未观看", "fun calendarCells", "fun externalLinks", "fun fromStartVisible",
                  "markedAllUnwatched", "nextAllWatched", "data class ExternalLink", "data class CalendarCell"]:
        if token not in detail:
            problems.append(f"DetailCapy 缺少 {token}")
    vod = strip_comments(read(PLUGIN / "VodScreens.kt"))
    for token in ["detail_calendar_card", "calendar_add_chase", "detail_external_links",
                  "detail_view_all", "detail_play_from_start", "fromStartVisible", "detail_mark_all_watched",
                  "BatchWatched.nextAllWatched", 'testTag("detail_more")', "detail_more_menu", "calendar_close",
                  "if (schedule != null) DetailCalendarSheet(calendarOpen, schedule", "onDismiss = { calendarOpen = false }",
                  "onClick = onAddChase", "DetailMonthGrid(month, today, monthEntries", "entry.status(today)"]:
        if token not in vod:
            problems.append(f"VodScreens 缺少 {token}")
    menu = brace_block(vod, vod.index("fun DetailTitleBar("))
    if (vod.count('"detail_calendar_button"') != 1 or vod.count("calendarOpen = true") != 1
            or "if (schedule != null) CinemaRoundAction(COUIIcons.Months" not in vod
            or '"detail_more_calendar"' in vod or '"detail_calendar"' in vod or "追更日历" in menu):
        problems.append("日历仅在有日程时由唯一圆钮打开，不得重复放在更多菜单")
    for token in ["OverlayListPopup(", "ListPopupColumn {", "onClick = onChooseRoad", "onClick = onRefresh",
                  "clipboard.setPrimaryClip", "entry.onClick?.invoke()"]:
        if token not in menu:
            problems.append(f"详情菜单缺少操作: {token}")
    for component, tag, effect in [("IconButton", "detail_more", "material"),
                                   ("OverlayListPopup", "detail_more_menu", "materialEffect")]:
        calls = [args for args in call_args(menu, component) if f'"{tag}"' in args]
        if len(calls) != 1 or not re.search(rf"\b{effect}\s*=\s*false\s*(?:,|$)", calls[0]):
            problems.append(f"详情页 {tag} 不应绘制材质高光描边")
    rows = menu.partition("ListPopupColumn {")[2]
    if "DropdownImpl(" not in rows or "Box(" in rows.partition("DropdownImpl(")[0]:
        problems.append("DropdownImpl 必须直接放在 ListPopupColumn 中，否则触摸失效")
    player = strip_comments(read(PLUGIN / "PluginLandscapePlayer.kt"))
    for token in ["plugin_player_episode_strip", "plugin_player_roads_picker", "pluginPanelExclusive",
                  "plugin_player_panel_scrim", "slideInVertically", "plugin_player_aspect", "plugin_player_subtitle",
                  "plugin_player_subtitle_pick", "plugin_player_subtitle_clear",
                  "PlayerGestureHud(kind, level, compact = true"]:
        if token not in player:
            problems.append(f"PluginLandscapePlayer 缺少 {token}")
    recopen = strip_comments(read(PLUGIN / "RecommendOpen.kt"))
    if "external_ids" not in recopen or "imdbId" not in recopen:
        problems.append("RecommendOpen 未解析 external_ids / imdbId")
    cin = strip_comments(read(JAVA / "CinemaComponents.kt"))
    if "fun pullScale" not in cin or "pullScale(heroTopPx()" not in cin:
        problems.append("CinemaComponents 缺少下拉海报等比微放大")
    # 详情页 收藏 / 已观看 / 有排期时的追更日历（+ 有进度补从头播放）；三个详情页都不再有隐藏/换线路/跳过圆钮
    for rel in ["plugin/VodScreens.kt", "plugin/AnimeCinema.kt", "plugin/RecommendScreens.kt"]:
        code = strip_comments(read(JAVA / rel))
        if "detail_favorite" not in code or "detail_watched" not in code:
            problems.append(f"{rel} 缺少 收藏 / 已观看 圆钮")
        if "detail_skip" in code or "detail_hide" in code:
            problems.append(f"{rel} 仍有多余圆钮（跳过/隐藏）")
    return (not problems, "Capy 第 5 波接线齐全（自适应明暗 / 按需圆钮 / ··· 菜单 / 月历小海报 / 互斥浮窗 / 底栏剧照带 / 追更日历 / 双向批量 / 外链 / 下拉放大）" if not problems else "; ".join(problems[:8]))


def check_settings_page():
    """COUI 设置：四组唯一入口，原生偏好行和图标，子页导航，下载和备份切换。"""
    problems = []
    my = strip_comments(read(JAVA / "MyScreen.kt"))
    page = strip_comments(read(JAVA / "ui" / "coui" / "CouiPage.kt"))
    if not all(token in page for token in ("topBarScrim && backdrop == null", "backdrop = backdrop",
                                           "topBarGlow(scrollBehavior, backdrop)", "layerBackdrop(backdrop)")):
        problems.append("COUI 顶栏需要录制页面、传递凝光背景，仅在背景不可用时使用遮罩")
    start, end = my.find("internal fun MyScreen("), my.find("private fun GeneralSettingsPage(")
    seg = my[start:end] if 0 <= start < end else ""
    if not seg:
        return False, "未找到设置首页"
    for token in ("CouiPageScaffold(", "CouiTopBarStyle.SettingsHome", "couiVerticalScroll(",
                  "NavDisplay(", "rememberSaveableStateHolderNavEntryDecorator()"):
        if token not in seg:
            problems.append(f"设置首页缺少 {token}")
    if any(token in seg for token in ("SettingSwitch(", "SwitchPreference(", "PRIVACY_POLICY", "OPEN_SOURCE_LICENSES")):
        problems.append("首页不应有散落开关或重复的政策入口")
    expect = {
        "常规": ["外观", "通用", "隐私与安全"],
        "播放": ["字幕", "音频", "播放"],
        "数据": ["缓存", "下载", "源与订阅", "备份与还原", "年度报告"],
        "其它": ["检查更新", "关于"],
    }
    if call_args(seg, "SettingsGroup") != [f'title = "{name}"' for name in expect]:
        problems.append("设置页应有且仅有四组：常规 → 播放 → 数据 → 其它")
    for group, titles in expect.items():
        idx = seg.find(f'SettingsGroup(title = "{group}")')
        block = brace_block(seg, idx) if idx >= 0 else ""
        rows = call_args(block, "SettingsEntry")
        if [m.group(1) for row in rows if (m := re.search(r'title\s*=\s*"([^"]+)"', row))] != titles:
            problems.append(f"{group}组入口重复、缺失或顺序不对")
    icons = []
    actions = []
    rows = call_args(seg, "SettingsEntry")
    for row in rows:
        icon = re.search(r"icon\s*=\s*COUIIcons\.(\w+)", row)
        if not icon or re.search(r"\bcolor\s*=", row):
            problems.append("设置入口缺 COUI 主题图标或指定了自绘色块")
        else:
            icons.append(icon.group(1))
        action = re.search(r"onClick\s*=\s*([^,]+)", row)
        if not action or not re.search(r"model::openDownloadManager|model\.selectTab\(AppTab\.|section = SettingsSection\.|updateModel\.showUpdateDialog", action.group(1)):
            problems.append("设置入口没有真实跳转")
        else:
            actions.append(action.group(1))
    dup = sorted({i for i in icons if icons.count(i) > 1})
    if dup:
        problems.append("设置页图标撞车: " + ", ".join(dup))
    if len(rows) != sum(map(len, expect.values())) or len(set(actions)) != len(rows):
        problems.append("设置首页应有 13 个不同的入口和操作")
    entry = brace_block(my, my.index("private fun SettingsEntry(")) if "private fun SettingsEntry(" in my else ""
    if not all(t in entry for t in ("ArrowPreference(", "Icon(icon,", "COUITheme.colorScheme.primary", "size(24.dp)", "onClick = onClick")) or any(t in entry for t in (".background(", "Color(0x", "Box(")):
        problems.append("设置首页应使用原生箭头偏好行和 24dp COUI 主题图标")
    if not all(t in my for t in ("CardListGroup(", "SwitchPreference(", "PreferenceCategory(", "OverlayDropdownPreference(")):
        problems.append("设置分组或开关没有使用 COUI 组件")
    about = brace_block(my, my.index("private fun AboutSettingsPage(")) if "private fun AboutSettingsPage(" in my else ""
    updates = [row for row in rows if 'tag = "my_update"' in row]
    if (len(updates) != 1 or 'title = "检查更新"' not in updates[0]
            or "updateModel.showUpdateDialog(about = false)" not in updates[0]
            or len(call_args(my, "showUpdateDialog")) != 1 or '"about_check_update"' in my):
        problems.append("检查更新必须由设置首页唯一入口打开，关于页不得重复")
    for target in ("PRIVACY_POLICY", "OPEN_SOURCE_LICENSES"):
        action = f"model.selectTab(AppTab.{target})"
        if about.count(action) != 1 or my.count(action) != 1:
            problems.append(f"{target} 应仅在关于页出现一次")
    if '"my_display"' in my or my.count('"settings_background_playback"') != 1 or my.count("themeDialog = true") != 1:
        problems.append("首页编辑、后台播放或主题弹窗入口重复")
    # 二级子页齐全
    for token in ["GeneralSettingsPage", "PrivacySettingsPage", "SubtitleSettingsPage", "AudioSettingsPage",
                  "AboutSettingsPage", "ThemePickerDialog", "settings_general_page", "settings_privacy_page",
                  "settings_subtitle_page", "settings_audio_page", "settings_about_page"]:
        if token not in my:
            problems.append(f"缺少二级子页/弹窗 {token}")
    for token in ["theme_preview_cards", "theme_color_balls", "oled_black", "incognito_mode", "app_lock",
                  "my_hidden_works", "my_chase_reminder", "about_app_info", "my_privacy_about", "my_licenses_about"]:
        if token not in my:
            problems.append(f"子页缺少 {token}")
    picker = brace_block(my, my.index("private fun ThemePickerDialog(")) if "private fun ThemePickerDialog(" in my else ""
    if not all(t in picker for t in ("state.themeAccent == accent", "model.setThemeAccent(accent)",
                                     "contentDescription = accent.label", "this.selected = selected", "COUIIcons.Ok")):
        problems.append("主题色必须可点选并标明颜色名称和选中状态")
    # 缓存管理 / 下载 / 备份
    cache = brace_block(my, my.index("fun CacheUsageGroups(")) if "fun CacheUsageGroups(" in my else ""
    if not all(t in cache for t in ('"storage_ratio_bar"', 'stringResource(section.title)',
                                    'tag = section.tag', 'clearCache(section.category)')):
        problems.append("缓存管理缺少比例条、分类明细或分类清理操作")
    sections = call_args(cache, "CacheSection")
    labels = {"image": "图片缓存", "api": "接口缓存", "download": "下载缓存", "other": "其他缓存"}
    for key, label in labels.items():
        tokens = (f"CacheCategory.{key.upper()}", f"R.string.storage_{key}_title", f'"storage_clear_{key}"')
        if sum(all(t in row for t in tokens) for row in sections) != 1:
            problems.append(f"缓存分类未正确关联标题和清理操作：{label}")
    for locale in ("values", "values-en"):
        path = MAIN / "res" / locale / "strings_storage.xml"
        try:
            strings = ET.parse(path).getroot()
        except (OSError, ET.ParseError):
            problems.append(f"无法读取缓存文案：{path.relative_to(ROOT)}")
            continue
        for key, label in labels.items():
            name = f"storage_{key}_title"
            value = strings.findtext(f"string[@name='{name}']", "").strip()
            if not value or (locale == "values" and value != label):
                problems.append(f"缓存分类文案缺失或错误：{locale}/{name}")
    dl = strip_comments(read(JAVA / "DownloadScreens.kt"))
    # 下载画质也使用 SegmentButton，必须确认选中的是任务列表对应的分段控件。
    tabs = [args for args in call_args(dl, "SegmentButton") if '"downloads_segmented"' in args]
    if len(tabs) != 1 or not all(t in tabs[0] for t in ('"正在下载"', '"已下载"', "selectedIndex = centerTab", "onSelectedIndexChange", "centerTab =")):
        problems.append("下载列表必须使用可切换的 COUI SegmentButton")
    bk = strip_comments(read(JAVA / "BackupSyncScreen.kt"))
    tabs = [args for args in call_args(bk, "SegmentButton") if '"backup_segmented"' in args]
    if len(tabs) != 1 or not all(t in tabs[0] for t in ("selectedIndex", "onSelectedIndexChange")):
        problems.append("备份与还原需使用可切换的 COUI SegmentButton")
    if not call_args(bk, "AnimatedContent") or not all(t in bk for t in ('"本地备份"', '"WebDAV"', '"backup_export"', '"webdav_url"')):
        problems.append("本地备份与 WebDAV 表单需有内容转场")
    # 第 4.1 刀：禁止原生 Toast，轻提示走自定义非触摸胶囊
    main = strip_comments(read(JAVA / "MainActivity.kt"))
    if "noticeCapsule.show(this@MainActivity, msg" not in main or "AppNoticeCapsule(this)" not in main:
        problems.append("MainActivity.appNotice 未走自定义非触摸胶囊 AppNoticeCapsule")
    if "app_snackbar" in main:
        problems.append("MainActivity 仍渲染会吞点击的 app_snackbar SnackbarHost")
    if re.search(r"snackbar\.showSnackbar\(\s*msg", main):
        problems.append("MainActivity 仍用 Snackbar 发 appNotice")
    return (not problems, "设置页：四组唯一入口 / COUI 主题图标与偏好行 / 子页转场 / 缓存比例条 / 下载与备份分段 / 顶栏凝光 / 非触摸提示" if not problems else "; ".join(problems[:8]))


def check_sheet_edges():
    # COUI 2.3.0 上拉时仅用 backgroundColor 补齐底边；模糊面板的该色为透明。
    problems = []
    for path in kt_files():
        raw = read(path)
        if "BottomSheet" not in raw:
            continue
        code = strip_comments(raw)
        for name in ("OverlayBottomSheet", "WindowBottomSheet"):
            for index, args in enumerate(call_args(code, name), 1):
                if not re.search(r"\b(?:enablePullUp|draggable)\s*=\s*false\s*(?:,|$)", args):
                    problems.append(f"{path.name} {name} #{index}")
    return (not problems, "底部弹层保持贴底" if not problems else "上拉可能露底：" + ", ".join(problems))


def check_custom_capsule_notice():
    """第 4.1 刀：全仓禁止原生 Toast.makeText；轻提示必须是自定义非触摸胶囊（PopupWindow + NOT_TOUCHABLE + NOT_FOCUSABLE）。"""
    problems = []
    for f in kt_files():
        code = strip_comments(read(f))
        if "Toast.makeText" in code or "android.widget.Toast" in code:
            problems.append(f"仍用原生 Toast: {f.relative_to(ROOT)}")
    cap_p = JAVA / "AppNotice.kt"
    if not cap_p.exists():
        problems.append("缺少自定义胶囊源码 AppNotice.kt")
    else:
        cap = strip_comments(read(cap_p))
        for token in ["PopupWindow", "isTouchable = false", "isFocusable = false",
                      "FLAG_NOT_TOUCHABLE", "FLAG_NOT_FOCUSABLE", "GradientDrawable",
                      "ViewGroup.LayoutParams.WRAP_CONTENT", "alpha(0f)", "alpha(1f)",
                      "AndroidColor.WHITE", "STAY_SHORT_MS", "CapsuleBackgroundArgb"]:
            if token not in cap:
                problems.append(f"AppNotice 缺少 {token}")
    main = strip_comments(read(JAVA / "MainActivity.kt"))
    for token in ["AppNoticeCapsule(this)", "noticeCapsule.show(this@MainActivity, msg", "noticeCapsule.dismiss()"]:
        if token not in main:
            problems.append(f"MainActivity 缺少 {token}")
    if "app_snackbar" in main:
        problems.append("MainActivity 仍渲染全宽 app_snackbar SnackbarHost")
    if re.search(r"snackbar\.showSnackbar\(\s*msg", main):
        problems.append("MainActivity 仍用 Snackbar 发 appNotice")
    for rel in ["plugin/PluginPlayerScreens.kt", "plugin/VodScreens.kt"]:
        code = strip_comments(read(JAVA / rel))
        if "LocalAppNotice.current" not in code:
            problems.append(f"{rel} 未走 LocalAppNotice 自定义胶囊")
    return (not problems, "轻提示：全仓零原生 Toast，自定义非触摸胶囊（PopupWindow + FLAG_NOT_TOUCHABLE|FLAG_NOT_FOCUSABLE）" if not problems else "; ".join(problems[:8]))


def check_logo_no_ghost():
    """第 4.1 刀：详情页有透明剧名 Logo 并加载成功时绝不叠渲染白色大字标题；Logo 为空 / 失败才回退文字标题。"""
    problems = []
    rec = strip_comments(read(PLUGIN / "Recommend.kt"))
    if "val logo: String = \"\"" not in rec:
        problems.append("RecDetail 缺少 logo 字段")
    ro = strip_comments(read(PLUGIN / "RecommendOpen.kt"))
    for token in ['"images"', '"logos"', "fun parseLogo", "logo = parseLogo(o)", "include_image_language=zh,ja,en,null", "fun logoUrl"]:
        if token not in ro:
            problems.append(f"RecommendOpen 缺少 {token}")
    comp = strip_comments(read(JAVA / "CinemaComponents.kt"))
    for token in ["logoUrl: String? = null", "cinema_title_logo", "logoFailed", "CinemaTitleText(title, colors)", "if (logoFailed)"]:
        if token not in comp:
            problems.append(f"CinemaTitleBlock 缺少 {token}")
    if "if (logoFailed) CinemaTitleText(title, colors)\n        } else {\n            CinemaTitleText(title, colors)" not in comp:
        problems.append("CinemaTitleBlock 标题未按「Logo 成功/失败」互斥渲染")
    recui = strip_comments(read(PLUGIN / "RecommendScreens.kt"))
    if "logoUrl = detail?.logo.orEmpty()" not in recui:
        problems.append("RecommendDetailScreen 未传 logoUrl")
    vod = strip_comments(read(PLUGIN / "VodScreens.kt"))
    if "CinemaTitleBlock(title, meta, secondary, statusTag, logoUrl = logoUrl)" not in vod:
        problems.append("PluginCinemaDetail 未把 logoUrl 传给标题块")
    return (not problems, "详情页标题：Logo 加载成功只显示透明 Logo，为空/失败才显示文字标题（零重影）" if not problems else "; ".join(problems[:8]))


def check_readable_contrast():
    """第 5 波：详情页自适应明暗整棵子树成对配色（浅海报米底深字 / 深海报炭底亮字），
    全季 BottomSheet 显式包详情页成对 COUITheme + 显式底色；不可播胶囊 / 资源空提示高对比。"""
    problems = []
    comp = strip_comments(read(JAVA / "CinemaComponents.kt"))
    for token in ["WhitePillDisabledBg = Color(0x40FFFFFF)", "WhitePillDisabledText = Color(0xFFF2F5F9)",
                  "disabledColor = WhitePillDisabledBg", "disabledContentColor = WhitePillDisabledText"]:
        if token not in comp:
            problems.append(f"CinemaPlayPill 缺少 {token}")
    dui = strip_comments(read(PLUGIN / "DetailCapyUi.kt"))
    for token in ["LocalDetailTone", "DetailEmptyResourceNotice", "detail_empty_resource", "暂无可播放资源"]:
        if token not in dui:
            problems.append(f"DetailCapyUi 缺少 {token}")
    recui = strip_comments(read(PLUGIN / "RecommendScreens.kt"))
    if "DetailEmptyResourceNotice(keyword)" not in recui:
        problems.append("资源区空状态未用 DetailEmptyResourceNotice")
    poster = strip_comments(read(JAVA / "PosterColor.kt"))
    for token in ["detailIsDark", "detailBackdrop", "LocalDetailTone", "data class DetailTone",
                  "lightColorScheme()", "detailIsDark(posterPalette?.average)", "surface = page.value"]:
        if token not in poster:
            problems.append(f"PosterColor 缺少 {token}")
    vod = strip_comments(read(PLUGIN / "VodScreens.kt"))
    # COUI 2.3 从调用处的 surface 取不透明回退色；有材质时由面板自动使用透明填充。
    if "LocalDetailTone.current" not in vod or "LocalDetailTone provides detailTone" not in poster:
        problems.append("详情主题未提供或读取海报配色")
    for label, start, end, title in [
        ("线路", "OverlayBottomSheet(show = roadOpen", "fun DetailTitleBar(", "Text(stringResource(R.string.detail_switch_road), color = tone.ink"),
        ("月历", "fun DetailCalendarSheet(", "fun DetailMonthGrid(", "Text(title, color = tone.ink"),
        ("全季", "fun PluginEpisodeListSheet(", "fun VodDetailScreen(", "Text(title, color = tone.ink"),
    ]:
        section = vod[vod.index(start):vod.index(end)] if start in vod and end in vod else ""
        # onDismissRequest 可以是 lambda，使用真正的面板内容而不是第一个花括号。
        theme = re.search(r"OverlayBottomSheet\s*\([^)]*\)\s*\{\s*COUITheme\(colors = tone\.colors\)", section)
        if not theme or "title =" in theme.group() or "dragHandleColor = tone.inkTertiary" not in theme.group() or "materialBlur = false" in theme.group():
            problems.append(f"{label}面板未在内容层使用详情主题")
        elif title not in brace_block(section, theme.end()):
            problems.append(f"{label}标题未使用详情主题字色")
    bar = brace_block(vod, vod.index("fun DetailTitleBar("))
    if "topBarGlowFor(" not in bar or "tone.background.copy(alpha" not in bar:
        problems.append("详情页吸顶栏需提供海报主题凝光与同色渐变回退")
    my = strip_comments(read(JAVA / "MyScreen.kt"))
    hw = my[my.find("private fun HiddenWorksDialog"):my.find("private fun HiddenWorksDialog") + 1800] if "private fun HiddenWorksDialog" in my else ""
    if "COUITheme(colors = scheme" not in hw:
        problems.append("HiddenWorksDialog 未沿用当前配色")
    return (not problems, "详情页自适应明暗：整棵子树 + 根弹窗层 BottomSheet 成对明暗色 / 吸顶栏融底色 / 资源空提示与不可播胶囊高对比" if not problems else "; ".join(problems[:8]))


def check_policy_and_stats_cleanup():
    """第 4.1 刀：隐私说明 / 开源许可统一 20dp 边距；观看→统计去掉「开始记录于 … 刷新」；年度报告月份标签清晰可读。"""
    problems = []
    pol = strip_comments(read(JAVA / "PolicyPages.kt"))
    if "internal val PolicyLinePadding = 20.dp" not in pol:
        problems.append("PolicyPages 缺少统一 PolicyLinePadding = 20.dp")
    priv_s = pol.find("fun PrivacyPolicyScreen")
    lic_s = pol.find("fun OpenSourceLicensesScreen")
    priv = pol[priv_s:lic_s] if priv_s >= 0 and lic_s > priv_s else ""
    lic = pol[lic_s:] if lic_s >= 0 else ""
    if "PolicyLinePadding" not in priv:
        problems.append("PrivacyPolicyScreen 未用统一行边距")
    if "PolicyLinePadding" not in lic:
        problems.append("OpenSourceLicensesScreen 未用统一行边距")
    if not all(t in lic for t in ("LicenseGroups()", "creditGroups.forEach", "credits.forEach", "stringResource(project.role)",
                                  "ProjectLink(project.name,", "project.url", "licenseFiles.forEach", 'assets.open("licenses/$file")')):
        problems.append("开源许可与致谢需逐项展示项目、用途和链接，并可打开本地许可原文")
    if "horizontal = 16.dp" in pol:
        problems.append("PolicyPages 仍有 16dp 旧行边距")
    watch_raw = read(JAVA / "WatchTab.kt")
    if "开始记录于" in watch_raw:
        problems.append("WatchTab 仍保留「开始记录于 … 刷新」冗余小字")
    ann = strip_comments(read(JAVA / "AnnualReportScreen.kt"))
    idx = ann.find("annual_report_month_")
    seg = ann[max(0, idx - 260):idx + 120] if idx >= 0 else ""
    if idx < 0:
        problems.append("AnnualReport 月份标签缺少 testTag")
    elif "labelSecondary" not in seg or "labelTertiary" in seg:
        problems.append("AnnualReport 1–12 月横坐标仍太淡（应为 labelSecondary）")
    return (not problems, "隐私说明/开源许可 20dp 统一边距 + 统计去冗余小字 + 年度报告月份标签清晰" if not problems else "; ".join(problems[:8]))


def check_widget():
    problems = []
    prov = strip_comments(read(JAVA / "DiemuWidgetProvider.kt"))
    for token in ["RecentContinueStore.read", "setImageViewBitmap", "setProgressBar", "fun refresh(", "cachedCoverBitmap", "fetchCoverAsync", "暂无观看记录"]:
        if token not in prov:
            problems.append(f"DiemuWidgetProvider 缺少 {token}")
    store = strip_comments(read(JAVA / "RecentContinueStore.kt"))
    for token in ["vod_history.json", "anime_history.json", "LibraryStore.PREFERENCES", "LibraryCodec.decode",
                  "pickLatest", "DiemuWidgetProvider.updateAll", "positionMs", "durationMs", "cover"]:
        if token not in store:
            problems.append(f"RecentContinueStore 缺少 {token}")
    lib = strip_comments(read(JAVA / "LibraryStore.kt"))
    if "DiemuWidgetProvider.refresh" not in lib:
        problems.append("LibraryStore 写短剧历史时未刷新小部件")
    for rel in ["plugin/VodRepository.kt", "plugin/PluginRepository.kt"]:
        code = strip_comments(read(JAVA / rel))
        if not re.search(r"RecentContinueStore\.record\(app, request\.item\.name, episode\.name, positionMs, durationMs,", code):
            problems.append(f"{rel} 记进度未带 positionMs/durationMs/封面刷新小部件")
    layout = ROOT / "app" / "src" / "main" / "res" / "layout" / "widget_diemu.xml"
    if not layout.exists():
        problems.append("缺少 widget_diemu.xml")
    else:
        xml = read(layout)
        for token in ["widget_poster", "widget_progress", "widget_title", "widget_subtitle", 'android:orientation="horizontal"']:
            if token not in xml:
                problems.append(f"widget_diemu.xml 缺少 {token}")
    return (not problems, "小部件：真实三源最新记录 + 片名/集数/时钟/进度条/海报 + 记录刷新" if not problems else "; ".join(problems[:8]))


def check_home_neutral_ink():
    """第 5 波（收尾）：首页只有背景淡彩渐变随 Hero 轮播变化；标题 / 正文 / 评分 / 标签 / 平台标题 / 按钮字色
    全部恒定中性高对比（浅 #14181F / 深 #F7F9FC），绝不随海报主色染色。"""
    problems = []
    home = strip_comments(read(JAVA / "CinemaHome.kt"))
    for token in ["internal object HomeInk", "LightPrimary = Color(0xFF14181F)", "DarkPrimary = Color(0xFFF7F9FC)",
                  "HomeInk.primary()", "HomeInk.secondary()"]:
        if token not in home:
            problems.append(f"CinemaHome 缺少 {token}")
    if re.search(r"Text\([^)]*color\s*=\s*colors\.label", home):
        problems.append("CinemaHome 仍有跟主题染色的文字")
    rec_raw = read(JAVA / "plugin" / "RecommendScreens.kt")
    rec = strip_comments(rec_raw)
    d0 = rec.find("internal fun RecommendDetailScreen(")
    d1 = rec.find("private fun RecItem.wideImage()")
    for name, seg in [("RecommendScreens<detail", rec[:d0] if d0 > 0 else rec),
                      ("RecommendScreens>detail", rec[d1:] if d1 > 0 else "")]:
        for token in ["HomeInk.primary()", "HomeInk.secondary()"]:
            if token not in seg:
                problems.append(f"{name} 未锁中性字色 {token}")
        if re.search(r"Text\([^)]*color\s*=\s*(?:COUITheme\.colorScheme|colors)\.label", seg):
            problems.append(f"{name} 仍有跟主色染色的文字")
    # 背景淡彩仍随 settledPage 渐变
    if "slides.getOrNull(pager.settledPage)?.image" not in rec:
        problems.append("首页淡彩渐变未跟随 settledPage")
    return (not problems, "首页字色恒定中性高对比（浅 #14181F / 深 #F7F9FC），仅背景淡彩随 Hero 轮播渐变" if not problems else "; ".join(problems[:8]))


def check_anime_chapter_timeout():
    """第 5 波：动漫选集读取 10s 硬超时 + 失败态「加载失败 · 点按重试」，杜绝无限「读取选集…」。"""
    problems = []
    repo = strip_comments(read(PLUGIN / "PluginRepository.kt"))
    for token in ["internal const val AnimeChapterTimeoutMs = 10_000L", "withTimeout(AnimeChapterTimeoutMs)",
                  "TimeoutCancellationException", "加载失败 · 点按重试"]:
        if token not in repo:
            problems.append(f"PluginRepository 缺少 {token}")
    anime = strip_comments(read(PLUGIN / "AnimeCinema.kt"))
    if "加载失败 · 点按重试" not in anime:
        problems.append("AnimeCinema 卡片缺少「加载失败 · 点按重试」")
    return (not problems, "动漫选集读取 10s 超时 + 失败态「加载失败 · 点按重试」" if not problems else "; ".join(problems[:8]))


def check_docs():
    qg = ROOT / "docs" / "QUALITY_GATE.md"
    problems = []
    if not qg.exists():
        problems.append("缺少 docs/QUALITY_GATE.md")
    else:
        text = read(qg)
        for token in ["9ca50db4f3d111f3423328134c064d00e621c43d9627fc4aec454e7027f6fa92", "Dispatchers.IO",
                      "builtin_sources", "囧次元", "SnackbarHost", "同组图标", "撞图标", "local.properties",
                      "FLAG_NOT_TOUCHABLE", "FLAG_NOT_FOCUSABLE", "PopupWindow", "cinema_title_logo",
                      "PolicyLinePadding", "开始记录于", "LocalDetailTone", "HomeInk", "AnimeChapterTimeoutMs",
                      "外观主题弹窗", "跳过片头片尾 UI", "浅底深字"]:
            if token not in text:
                problems.append(f"QUALITY_GATE 缺少 {token}")
    gi = ROOT / ".gitignore"
    if not gi.exists() or "local.properties" not in read(gi):
        problems.append(".gitignore 未忽略 local.properties")
    return (not problems, "QUALITY_GATE.md 齐全 + .gitignore 忽略 local.properties" if not problems else "; ".join(problems))


CHECKS = [
    ("runInterruptible 必须带 Dispatchers.IO", check_run_interruptible),
    ("assets.open 内置源前缀与离线许可清单", check_assets_open),
    ("git 无 local.properties / keystore / 硬编码 Token", check_git_secrets),
    ("build.gradle.kts 无 ML Kit 依赖", check_ml_kit),
    ("内置清单合法 + 文件齐全 + 囧次元 rank==0", check_manifest),
    ("用户可见残余「片单」为 0", check_legacy_piandan),
    ("零废话文案 / 无来源署名 footer", check_filler_footer),
    ("跳过片头片尾 UI 已彻底移除（底层偏好兼容）", check_skip_ui_removed),
    ("关键测试类齐全", check_required_tests),
    ("观看记录红线（5s + 退出必存 / WatchTime / 作品+集 / 回退3s）", check_watch_redlines),
    ("Capy 第 4 波详情页 / 播放器接线", check_capy_wave4),
    ("设置页：分组 / 同组图标一致 / 不撞图标 / 吸顶栏 / 自定义非触摸胶囊", check_settings_page),
    ("轻提示：零原生 Toast + 自定义非触摸胶囊（NOT_TOUCHABLE/NOT_FOCUSABLE）", check_custom_capsule_notice),
    ("详情页标题：Logo 成功不叠文字标题（零重影）", check_logo_no_ghost),
    ("详情页自适应明暗：成对配色 / 弹窗 / 吸顶栏 / 资源空提示", check_readable_contrast),
    ("底部弹层：上拉不露底", check_sheet_edges),
    ("首页字色恒定中性高对比（仅背景淡彩随轮播变）", check_home_neutral_ink),
    ("动漫选集读取 10s 超时 + 失败重试态", check_anime_chapter_timeout),
    ("隐私说明统一边距 + 统计去冗余小字 + 年度报告月份标签", check_policy_and_stats_cleanup),
    ("桌面小部件：真实三源最新记录 + 封面 + 进度 + 刷新", check_widget),
    ("QUALITY_GATE.md / .gitignore 闸门", check_docs),
]


def main():
    dry_run = "--dry-run" in sys.argv
    results = []
    for name, fn in CHECKS:
        try:
            ok, detail = fn()
        except Exception as e:  # noqa: BLE001
            ok, detail = False, f"检查异常: {e}"
        results.append((name, ok, detail))

    passed = sum(1 for _, ok, _ in results if ok)
    total = len(results)
    all_ok = passed == total
    try:
        head = git("rev-parse", "--short", "HEAD")
        branch = git("rev-parse", "--abbrev-ref", "HEAD")
    except Exception:
        head, branch = "?", "?"
    now = datetime.datetime.now().astimezone().strftime("%Y-%m-%d %H:%M:%S %z")

    print("════════════════════════════════════════════════════════════")
    print(f"叠幕自我审查 self_audit  ·  {now}  ·  {branch}@{head}")
    print("════════════════════════════════════════════════════════════")
    for i, (name, ok, detail) in enumerate(results, 1):
        mark = "PASS" if ok else "FAIL"
        print(f"[{mark}] {i:02d}. {name}")
        if not ok or "--verbose" in sys.argv:
            print(f"       └─ {detail}")
    print("────────────────────────────────────────────────────────────")
    print(f"结果：{'全绿 PASS' if all_ok else '红灯 FAIL'}  ({passed}/{total})")
    print("════════════════════════════════════════════════════════════")

    if not dry_run:
        hist = ROOT / "docs" / "audit-history.md"
        if not hist.exists():
            hist.write_text("# 叠幕自我审查历史（self_audit 快照）\n\n> 每次运行 `python3 scripts/self_audit.py` 自动追加。\n", encoding="utf-8")
        lines = [
            "",
            f"## {now} · {branch}@{head} · {'PASS' if all_ok else 'FAIL'} ({passed}/{total})",
            "",
        ]
        for name, ok, detail in results:
            lines.append(f"- {'✅' if ok else '❌'} {name}" + ("" if ok else f" — {detail}"))
        with hist.open("a", encoding="utf-8") as fh:
            fh.write("\n".join(lines) + "\n")
    sys.exit(0 if all_ok else 1)


if __name__ == "__main__":
    main()
