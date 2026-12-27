package com.github.catvod.crawler;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;

import com.github.catvod.Proxy;
import com.github.catvod.Runtime;

import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Dns;

/**
 * d17：TVBox 爬虫插件（type 3，csp_ jar）的宿主基类。插件 jar 按类名链接到这个类，所以包名 / 类名 / 方法签名
 * 必须和社区约定一致（接口约定参考 FongMi/TV 的 catvod 模块，GPL-3.0；此处为叠幕自己的最小实现）。
 *
 * 只在独立的 :spider 进程里被实例化（见 com.hongguo.android.plugin.spider.SpiderService），主进程从不加载插件代码。
 * 不提供：弹窗（dialog）、JS 运行时（js）、Net / Local 字段、弹幕（danmaku）——用到这些的插件会加载失败并显示原因。
 */
public abstract class Spider {

    public String siteKey;

    public static Dns safeDns() {
        return Dns.SYSTEM;
    }

    public Activity getActivity() {
        return Runtime.activity();
    }

    public String proxyUrl() {
        return proxyUrl(Collections.emptyMap());
    }

    public String proxyUrl(Map<String, String> params) {
        return proxyUrl(params, true);
    }

    public String proxyUrl(Map<String, String> params, boolean local) {
        Uri.Builder url = Uri.parse(Proxy.getUrl(true)).buildUpon();
        url.appendQueryParameter("do", "jar");
        if (siteKey != null) url.appendQueryParameter("siteKey", siteKey);
        if (params != null) for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getKey() == null || "do".equals(e.getKey()) || "siteKey".equals(e.getKey())) continue;
            url.appendQueryParameter(e.getKey(), e.getValue() == null ? "" : e.getValue());
        }
        return url.build().toString();
    }

    public void init(Context context) throws Exception {
    }

    public void init(Context context, String extend) throws Exception {
        init(context);
    }

    public String homeContent(boolean filter) throws Exception {
        return "{\"class\":[]}";
    }

    public String homeVideoContent() throws Exception {
        return "{\"list\":[]}";
    }

    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) throws Exception {
        return "{\"list\":[]}";
    }

    public String detailContent(List<String> ids) throws Exception {
        return "{\"list\":[]}";
    }

    public String searchContent(String key, boolean quick) throws Exception {
        return "{\"list\":[]}";
    }

    public String searchContent(String key, boolean quick, String pg) throws Exception {
        return searchContent(key, quick);
    }

    public String playerContent(String flag, String id, List<String> vipFlags) throws Exception {
        return "{}";
    }

    public String liveContent(String url) throws Exception {
        return "";
    }

    public boolean manualVideoCheck() throws Exception {
        return false;
    }

    public boolean isVideoFormat(String url) throws Exception {
        return false;
    }

    public Object[] proxyLocal(Map<String, String> params) throws Exception {
        return proxy(params);
    }

    public Object[] proxy(Map<String, String> params) throws Exception {
        return new Object[]{404, "text/plain", new ByteArrayInputStream(new byte[0])};
    }

    public String action(String action) throws Exception {
        return "{}";
    }

    public void destroy() {
    }
}
