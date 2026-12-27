package com.hongguo.android

/**
 * d12：账号相关文案的品牌词。叠幕 flavor 不再说「红果账号 / 红果用户 / 红果号」，改中性说法
 * （功能仍是原短剧平台的账号接口）；红果 flavor 保持原文案。
 */
internal object BrandText {
    val account: String = if (BuildConfig.DIEMU_BRAND) "短剧账号" else "红果账号"
    val user: String = if (BuildConfig.DIEMU_BRAND) "短剧用户" else "红果用户"
    val idLabel: String = if (BuildConfig.DIEMU_BRAND) "账号" else "红果号"
}
