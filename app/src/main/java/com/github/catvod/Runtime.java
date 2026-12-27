package com.github.catvod;

import android.app.Activity;
import android.content.Context;

/**
 * d17：插件可见的宿主上下文。这里给的是沙箱 Context（files / cache / SharedPreferences / 数据库都指到 spider_sandbox），
 * 不是叠幕自己的；插件进程里没有 Activity。
 */
public class Runtime {

    private static volatile Context context;

    public static void set(Context ctx) {
        context = ctx;
    }

    public static Context context() {
        return context;
    }

    public static Activity activity() {
        return null;
    }

    public static void toast(String text) {
    }
}
