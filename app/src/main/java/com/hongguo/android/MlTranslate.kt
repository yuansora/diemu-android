package com.hongguo.android

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.hongguo.android.plugin.RecItem
import com.hongguo.android.plugin.RecommendRepository
import com.hongguo.android.plugin.isChineseTitle
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/*
 * d21（用户 17:14「有些内容没有翻译展示的是别的语言」；17:16 设备端翻译做成可选，默认关）：
 * 推荐里没有中文名的作品，用 ML Kit 本机翻译（英→中、日→中）出中文标题和简介。模型从 Google 下载（仅 Wi‑Fi），
 * 下载不了 / 失败时原样返回（这些外文条目照旧被中文过滤挡在轮播和分区外）。开关在 DiemuPrefs.translate。
 */
internal object MlTranslate {
    private val translators = HashMap<String, Translator>()

    private fun translator(source: String): Translator = synchronized(translators) {
        translators.getOrPut(source) {
            Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(TranslateLanguage.CHINESE).build())
        }
    }

    private suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): T? = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resume(null) }
    }

    /** 片名里有假名算日文，否则拉丁字母为主算英文。纯函数。 */
    fun sourceOf(text: String): String? = when {
        text.any { Character.UnicodeBlock.of(it) == Character.UnicodeBlock.HIRAGANA || Character.UnicodeBlock.of(it) == Character.UnicodeBlock.KATAKANA } -> TranslateLanguage.JAPANESE
        text.count { it in 'a'..'z' || it in 'A'..'Z' } >= 2 -> TranslateLanguage.ENGLISH
        else -> null
    }

    private suspend fun com.google.android.gms.tasks.Task<Void>.awaitOk(): Boolean = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(true) }
        addOnFailureListener { c.resume(false) }
    }

    private suspend fun translate(text: String, source: String): String? {
        if (text.isBlank()) return null
        val t = translator(source)
        val ready = withTimeoutOrNull(120_000) { t.downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build()).awaitOk() }
        if (ready != true) return null
        return withTimeoutOrNull(8_000) { t.translate(text).await() }
    }

    suspend fun translateItems(items: List<RecItem>): List<RecItem> = items.map { item ->
        if (isChineseTitle(item.title)) return@map item
        val src = sourceOf(item.title) ?: return@map item
        val title = translate(item.title, src) ?: return@map item
        val summary = item.summary.take(400).let { s -> if (s.isBlank()) s else translate(s, sourceOf(s) ?: src) ?: s }
        item.copy(title = title.trim(), summary = summary)
    }

    /** 装到推荐仓库：开关打开时，各家首页行里的外文条目先翻译再显示。 */
    fun install() {
        RecommendRepository.titleTranslator = { rows ->
            if (!DiemuPrefs.translate) rows else rows.map { r -> r.copy(items = translateItems(r.items)) }
        }
    }
}
