package com.hongguo.android.plugin

/**
 * beta 10：搜索纠错用的文本工具（d22，Hark 从 Muse 备份恢复时补写——原文件在 Muse 工作目录未跟踪、没进备份）。
 *
 * - [toSimplified]：原设计先走懒加载的 OpenCC 单字表；那份字表随原文件一起丢了，这里先原样返回，
 *   由 [TitleDedup.toSimplified] 里的内置常用字表兜底（与原注释「字表缺失时仍可用」一致）。
 * - [initials]：汉字取拼音首字母（「黑色五叶草」→「hswyc」），用系统自带的 ICU Han-Latin 转写，不引入新库；
 *   JVM 单元测试里没有 ICU 实现时返回空串（不匹配）。
 */
internal object TextMatch {
    fun toSimplified(text: String): String = text

    private val translit by lazy { runCatching { android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower") }.getOrNull() }

    fun initials(text: String): String {
        val t = translit ?: return ""
        return runCatching {
            buildString {
                for (c in text) {
                    when {
                        c.code in 0x4E00..0x9FA5 -> t.transliterate(c.toString()).firstOrNull { it in 'a'..'z' }?.let { append(it) }
                        c in 'a'..'z' || c in '0'..'9' -> append(c)
                        c in 'A'..'Z' -> append(c.lowercaseChar())
                    }
                }
            }
        }.getOrDefault("")
    }
}
