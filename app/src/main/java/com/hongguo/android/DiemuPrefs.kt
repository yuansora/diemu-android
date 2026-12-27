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
    ENTRIES("entries", "影视 / 动漫 / 电视入口"),
    CONTINUE("continue", "继续观看"),
    CHANNELS("channels", "频道"),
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

internal enum class StartPage(val key: String, val label: String) {
    DRAMA("drama", "短剧"), VOD("vod", "影视"), ANIME("anime", "动漫"), TV("tv", "电视")
}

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
    var tintStrength by mutableStateOf(TintStrength.STANDARD); private set
    var homeLayout by mutableStateOf(HomeLayout.Default); private set
    var carouselAuto by mutableStateOf(true); private set
    var carouselSeconds by mutableStateOf(5); private set
    var posterSize by mutableStateOf(PosterSize.MEDIUM); private set
    var navHideOnScroll by mutableStateOf(true); private set
    var startPage by mutableStateOf(StartPage.DRAMA); private set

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
        startPage = StartPage.entries.firstOrNull { it.key == p.getString("diemu_start_page", null) } ?: StartPage.DRAMA
    }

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
    fun updateStartPage(v: StartPage) { startPage = v; edit { putString("diemu_start_page", v.key) } }
}

/** 首页全局取色的种子：首页当前频道首图（不跟轮播每 5 秒翻页走，免得整个 App 每 5 秒重组一次）。 */
internal object AppTintSeed {
    var url by mutableStateOf<String?>(null)
}

/** 「默认启动页」只在冷启动生效一次。 */
internal object StartPageGate {
    var pending = true
    var createdAt = 0L
}

/** d10：页面滚回顶部时请求底栏胶囊显示（首屏胶囊不出现的问题）。 */
internal object NavReveal {
    var tick by androidx.compose.runtime.mutableIntStateOf(0)
}
