package com.github.catvod.crawler;

import android.util.Log;

/** d17：插件日志（只进 logcat，截断到 4096 字）。 */
public class SpiderDebug {

    private static final String TAG = "SpiderDebug";

    public static void log(Throwable th) {
        if (th != null) Log.w(TAG, trim(String.valueOf(th)), th);
    }

    public static void log(String msg) {
        if (msg != null && !msg.isEmpty()) Log.d(TAG, trim(msg));
    }

    public static void log(String tag, String msg, Object... args) {
        if (msg == null || msg.isEmpty()) return;
        String text;
        try {
            text = args != null && args.length > 0 ? String.format(msg, args) : msg;
        } catch (Exception e) {
            text = msg;
        }
        Log.d(tag == null ? TAG : tag, trim(text));
    }

    private static String trim(String message) {
        return message.length() <= 4096 ? message : message.substring(0, 4096) + " [" + message.length() + " chars]";
    }
}
