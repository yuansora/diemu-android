package com.hongguo.android

import java.net.URLDecoder
import java.net.URLEncoder

/*
 * d21（用户 beta 7 真机「首页模块不要改成这种 要的是capy那种」，参照卡皮巴拉 17:22 录屏「编辑页面」）：
 * 每个主页（推荐、短剧、各个影视接口 / 动漫规则）一份页面配置：轮播开关（轮播固定最上，不参与排序）+ 有序组件列表，
 * 每个组件 = 页面提供的一个数据块（slot）+ 一种视图。没保存过的页面按页面当前的数据块动态生成默认配置（= 原来的布局）。
 * 纯数据 + 纯函数，单测见 D21PageEngineTest。
 */

internal enum class PageView(val key: String, val label: String, val desc: String) {
    DEFAULT("default", "原样式", "这一块原来的样子"),
    LANDSCAPE("landscape", "横向卡片", "16:9 横版封面卡"),
    CONTINUE("continue", "继续观看聚合", "16:9 卡左下 ▶ 与进度条，按最近观看排序"),
    PORTRAIT("portrait", "竖向卡片", "2:3 竖版海报卡"),
    SIDE_INFO("side_info", "侧边信息卡", "左侧 16:9 图，右侧标题、年份评分与三行简介"),
    TOP_INFO("top_info", "顶部信息卡", "上方图片，下方标题、年份评分与两行简介，一屏两张"),
    STACK("stack", "标准堆叠", "16:9 堆叠轮播，中间大、两侧露边，下方标题与评分"),
    POSTER_STACK("poster_stack", "竖向海报堆叠", "2:3 堆叠轮播，中间大、两侧露边"),
    PLAYLIST("playlist", "列表视图", "顶部标题 + 横向内容列表"),
    LIBRARY("library", "媒体库卡片", "16:9 大卡，标题在下"),
    ;

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key }
        /** 普通内容块可选的视图（继续观看聚合只给带进度的块）。 */
        fun choicesFor(hasDefault: Boolean, hasProgress: Boolean): List<PageView> =
            entries.filter { (it != DEFAULT || hasDefault) && (it != CONTINUE || hasProgress) }
    }
}

internal data class PageComponent(val uid: String, val slot: String, val view: PageView)

/** 页面目录里的一个数据块（编辑页「+」里能加的东西）。 */
internal data class PageSlotInfo(val id: String, val title: String, val source: String, val inDefault: Boolean = true)

internal data class PageConfig(val carousel: Boolean, val components: List<PageComponent>) {
    fun move(from: Int, to: Int): PageConfig {
        if (from !in components.indices) return this
        val t = to.coerceIn(0, components.lastIndex)
        if (t == from) return this
        val list = components.toMutableList(); val c = list.removeAt(from); list.add(t, c)
        return copy(components = list)
    }
    fun remove(uid: String) = copy(components = components.filterNot { it.uid == uid })
    fun setView(uid: String, view: PageView) = copy(components = components.map { if (it.uid == uid) it.copy(view = view) else it })
    fun add(slot: String, view: PageView): PageConfig {
        var n = 1
        while (components.any { it.uid == "$slot#$n" } || (n == 1 && components.any { it.uid == slot })) n++
        val uid = if (components.none { it.uid == slot }) slot else "$slot#$n"
        return copy(components = components + PageComponent(uid, slot, view))
    }
    /** 只留页面目录里还存在的块（源里分类没了等），顺序不变。 */
    fun existing(slotIds: Set<String>) = copy(components = components.filter { it.slot in slotIds })

    fun encode(): String = (listOf(if (carousel) "c1" else "c0") + components.map {
        listOf(it.uid, it.slot, it.view.key).joinToString("|") { s -> URLEncoder.encode(s, "UTF-8") }
    }).joinToString(";")

    companion object {
        fun defaultFor(slots: List<PageSlotInfo>, carousel: Boolean = true) =
            PageConfig(carousel, slots.filter { it.inDefault }.map { PageComponent(it.id, it.id, PageView.DEFAULT) })

        fun decode(text: String?): PageConfig? {
            if (text.isNullOrBlank()) return null
            val parts = text.split(';')
            val carousel = parts.first() != "c0"
            val comps = parts.drop(1).mapNotNull { p ->
                val f = p.split('|').map { URLDecoder.decode(it, "UTF-8") }
                if (f.size < 3) null else PageView.of(f[2])?.let { PageComponent(f[0], f[1], it) }
            }.distinctBy { it.uid }
            return PageConfig(carousel, comps)
        }

        /** 短剧首页：老版本「首页模块」（顺序 + 开关）迁移成页面配置。 */
        fun fromHomeLayout(layout: HomeLayout): PageConfig = PageConfig(
            carousel = layout.isShown(HomeModule.CAROUSEL),
            components = layout.visible.filter { it != HomeModule.CAROUSEL }.map { PageComponent(it.key, it.key, PageView.DEFAULT) },
        )
    }
}
