package com.github.catvod.spider;

import android.content.Context;

import com.github.catvod.crawler.Spider;

/** d17 单测：模拟插件用到叠幕没有提供的宿主类（初始化时抛 NoClassDefFoundError）。 */
public class NeedsMissingHost extends Spider {
    @Override public void init(Context context, String extend) {
        throw new NoClassDefFoundError("com/github/catvod/crawler/Dialog");
    }
}
