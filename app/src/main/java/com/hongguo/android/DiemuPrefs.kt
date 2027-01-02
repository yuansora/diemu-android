package com.hongguo.android

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * d10「把应用自定义程度提高点」：叠幕的个性化选项，全部持久化、改完立即生效（Compose 状态，读到的地方直接重组）。
 * 存在同一个 SharedPreferences（ThemePreferences.FILE），键都以 diemu_ 开头。
 */
internal enum class HomeModule(val key: String, val label: String) {
    CAROUSEL("carousel", "顶部轮播"),
    CONTINUE("continue", "继续观看"),
    // d20：「频道」模块按用户要求删除（老版本存的 "channels" 解码时忽略）。
    RANKED("ranked", "榜单"),
    GUESS("guess", "猜你想看"),
    ALL("all", "全部剧集"),
}

internal enum class TintStrength(val key: String, val label: String) {
    SOFT("soft", "柔和"), STANDARD("standard", "标准"), RICH("rich", "浓郁")
}

internal enum class PosterSize(val key: String, val label: String, val rowWidth: Dp, val gridColumns: Int) {
    SMALL("small", "小", 96.dp, 4), MEDIUM("medium", "中", 112.dp, 3), LARGE("large", "大", 136.dp, 2)
}

// d11：「默认启动页」并入主页源（plugin/HomeSource.kt），老值 diemu_start_page 只在迁移时读一次。

/** 首页模块的顺序与开关（纯数据，便于单测）。 */
internal data class HomeLayout(val order: List<HomeModule>, val hidden: Set<HomeModule>) {
    val visible: List<HomeModule> get() = order.filter { it !in hidden }
    fun isShown(m: HomeModule) = m !in hidden
    fun toggled(m: HomeModule, shown: Boolean) = copy(hidden = if (shown) hidden - m else hidden + m)
    fun moved(m: HomeModule, delta: Int): HomeLayout {
        val i = order.indexOf(m); val j = (i + delta).coerceIn(0, order.lastIndex)
        if (i < 0 || i == j) return this
        val list = order.toMutableList(); list.removeAt(i); list.add(j, m)
        return copy(order = list)
    }
    fun encodeOrder() = order.joinToString(",") { it.key }
    fun encodeHidden() = hidden.joinToString(",") { it.key }

    companion object {
        val Default = HomeLayout(HomeModule.entries.toList(), emptySet())
        fun decode(order: String?, hidden: String?): HomeLayout {
            val parsed = order.orEmpty().split(',').mapNotNull { k -> HomeModule.entries.firstOrNull { it.key == k } }.distinct()
            // 新增的模块（老版本没存）补在末尾，不丢。
            val full = parsed + HomeModule.entries.filter { it !in parsed }
            val h = hidden.orEmpty().split(',').mapNotNull { k -> HomeModule.entries.firstOrNull { it.key == k } }.toSet()
            return HomeLayout(full, h)
        }
    }
}

internal object DiemuPrefs {
    private var prefs: SharedPreferences? = null

    var appTint by mutableStateOf(true); private set
    /** 第 3 波（隐私）：无痕模式开启时不再写入本机观看历史 / 搜索历史。 */
    var incognito by mutableStateOf(false); private set
    /** 第 3 波（外观）：深色模式下背景用 OLED 纯黑 #000000。 */
    var oledBlack by mutableStateOf(false); private set
    /** 第 3 波（流量）：省流量模式：跳过下一集预加载并降低海报解码尺寸。 */
    var dataSaver by mutableStateOf(false); private set
    /** 第 3 波（隐私）：应用锁（生物识别 / 设备锁屏凭据）。 */
    var appLock by mutableStateOf(false); private set
    /** 第 3 波（片库）：隐藏的作品 id 集合（继续观看列表不显示，可在隐藏列表恢复）。 */
    var hiddenWorks by mutableStateOf<Set<String>>(emptySet()); private set
    var tintStrength by mutableStateOf(TintStrength.STANDARD); private set
    var homeLayout by mutableStateOf(HomeLayout.Default); private set
    var carouselAuto by mutableStateOf(true); private set
    var carouselSeconds by mutableStateOf(5); private set
    var posterSize by mutableStateOf(PosterSize.MEDIUM); private set
    var navHideOnScroll by mutableStateOf(true); private set
    /** d21（用户 18:16，录发布视频素材）：全 App 隐藏状态栏。默认关。 */
    var hideStatusBar by mutableStateOf(false); private set
    /** d21 页面编辑：各页面的配置（键 = 页面 key），没保存过的不在表里。 */
    val pageConfigs = androidx.compose.runtime.mutableStateMapOf<String, PageConfig>()

    val CarouselChoices = listOf(3, 5, 8, 12)

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(ThemePreferences.FILE, Context.MODE_PRIVATE)
        prefs = p
        appTint = p.getBoolean("diemu_app_tint", true)
        tintStrength = TintStrength.entries.firstOrNull { it.key == p.getString("diemu_tint_strength", null) } ?: TintStrength.STANDARD
        homeLayout = HomeLayout.decode(p.getString("diemu_home_order", null), p.getString("diemu_home_hidden", null))
        carouselAuto = p.getBoolean("diemu_carousel_auto", true)
        carouselSeconds = p.getInt("diemu_carousel_seconds", 5).takeIf { it in CarouselChoices } ?: 5
        posterSize = PosterSize.entries.firstOrNull { it.key == p.getString("diemu_poster_size", null) } ?: PosterSize.MEDIUM
        navHideOnScroll = p.getBoolean("diemu_nav_hide", true)
        hideStatusBar = p.getBoolean("diemu_hide_status_bar", false)
        incognito = p.getBoolean("diemu_incognito", false)
        oledBlack = p.getBoolean("diemu_oled_black", false)
        dataSaver = p.getBoolean("diemu_data_saver", false)
        appLock = p.getBoolean("diemu_app_lock", false)
        hiddenWorks = HiddenWorksCodec.decode(p.getString("diemu_hidden_works", null))
        p.all.keys.filter { it.startsWith("diemu_page_") }.forEach { k ->
            PageConfig.decode(p.getString(k, null))?.let { pageConfigs[k.removePrefix("diemu_page_")] = it }
        }
        // 短剧首页：老「首页模块」改过的，迁移成页面配置一次。
        if (!pageConfigs.containsKey(DramaPageKey) && p.contains("diemu_home_order")) {
            val c = PageConfig.fromHomeLayout(homeLayout)
            pageConfigs[DramaPageKey] = c
            edit { putString("diemu_page_$DramaPageKey", c.encode()) }
        }
    }

    const val DramaPageKey = "drama"

    fun pageConfig(key: String): PageConfig? = pageConfigs[key]
    fun savePageConfig(key: String, c: PageConfig) { pageConfigs[key] = c; edit { putString("diemu_page_$key", c.encode()) } }
    fun resetPageConfig(key: String) { pageConfigs.remove(key); edit { remove("diemu_page_$key") } }
    fun updateHideStatusBar(v: Boolean) { hideStatusBar = v; edit { putBoolean("diemu_hide_status_bar", v) } }

    private fun edit(block: SharedPreferences.Editor.() -> Unit) { prefs?.edit()?.apply { block(); apply() } }

    fun updateAppTint(v: Boolean) { appTint = v; edit { putBoolean("diemu_app_tint", v) } }
    fun updateTintStrength(v: TintStrength) { tintStrength = v; edit { putString("diemu_tint_strength", v.key) } }
    fun updateHomeLayout(v: HomeLayout) {
        homeLayout = v
        edit { putString("diemu_home_order", v.encodeOrder()); putString("diemu_home_hidden", v.encodeHidden()) }
    }
    fun updateCarouselAuto(v: Boolean) { carouselAuto = v; edit { putBoolean("diemu_carousel_auto", v) } }
    fun updateCarouselSeconds(v: Int) { carouselSeconds = v; edit { putInt("diemu_carousel_seconds", v) } }
    fun updatePosterSize(v: PosterSize) { posterSize = v; edit { putString("diemu_poster_size", v.key) } }
    fun updateNavHideOnScroll(v: Boolean) { navHideOnScroll = v; edit { putBoolean("diemu_nav_hide", v) } }
    fun updateIncognito(v: Boolean) { incognito = v; edit { putBoolean("diemu_incognito", v) } }
    fun updateOledBlack(v: Boolean) { oledBlack = v; edit { putBoolean("diemu_oled_black", v) } }
    fun updateDataSaver(v: Boolean) { dataSaver = v; edit { putBoolean("diemu_data_saver", v) } }
    fun updateAppLock(v: Boolean) { appLock = v; edit { putBoolean("diemu_app_lock", v) } }

    fun isHidden(key: String): Boolean = key.isNotBlank() && key in hiddenWorks
    fun hideWork(key: String) {
        if (key.isBlank() || key in hiddenWorks) return
        hiddenWorks = hiddenWorks + key
        edit { putString("diemu_hidden_works", HiddenWorksCodec.encode(hiddenWorks)) }
    }
    fun unhideWork(key: String) {
        if (key !in hiddenWorks) return
        hiddenWorks = hiddenWorks - key
        edit { putString("diemu_hidden_works", HiddenWorksCodec.encode(hiddenWorks)) }
    }
    fun clearHiddenWorks() {
        hiddenWorks = emptySet()
        edit { remove("diemu_hidden_works") }
    }
}

/** 隐藏作品的存盘编码：JSON 字符串数组（坏数据安全回落为空）。纯函数。 */
internal object HiddenWorksCodec {
    fun encode(keys: Set<String>): String {
        val arr = org.json.JSONArray()
        keys.filter { it.isNotBlank() }.sorted().forEach { arr.put(it) }
        return arr.toString()
    }

    fun decode(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf(String::isNotBlank) }.toSet()
        }.getOrDefault(emptySet())
    }
}

/** 首页全局取色的种子。d11：= 首页轮播当前停住的那一页（用户要求「别的页面随轮播图变化」）；离开首页保留最后一张。 */
internal object AppTintSeed {
    var url by mutableStateOf<String?>(null)
}


/** d10：页面滚回顶部时请求底栏胶囊显示（首屏胶囊不出现的问题）。 */
/**
 * d12（录屏 7e883a 00:12–00:20）：首页「页面管理」面板开着时，底栏胶囊和搜索圆钮叠在面板上（穿模）、
 * 面板后面的轮播还在自动翻页。面板开关记在这里，底栏和轮播都读它。
 */
internal object HomeSheetState {
    var open by androidx.compose.runtime.mutableStateOf(false)
}

internal object NavReveal {
    var tick by androidx.compose.runtime.mutableIntStateOf(0)
}
