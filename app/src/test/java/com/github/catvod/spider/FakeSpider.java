package com.github.catvod.spider;

import android.content.Context;

import com.github.catvod.crawler.Spider;

import java.util.HashMap;
import java.util.List;

/** d17 单测用的假爬虫（本地构造，不连任何网络）：记录 init 收到的 ext，按约定格式返回 JSON。 */
public class FakeSpider extends Spider {
    public static volatile int instances;
    public String ext;

    public FakeSpider() { instances++; }

    @Override public void init(Context context, String extend) { this.ext = extend; }

    @Override public String homeContent(boolean filter) {
        return "{\"class\":[{\"type_id\":\"1\",\"type_name\":\"电影\"},{\"type_id\":\"2\",\"type_name\":\"剧集\"}],\"list\":[]}";
    }

    @Override public String homeVideoContent() {
        return "{\"list\":[{\"vod_id\":\"h1\",\"vod_name\":\"首页推荐\",\"vod_pic\":\"\"}]}";
    }

    @Override public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) {
        return "{\"page\":" + pg + ",\"pagecount\":3,\"list\":[{\"vod_id\":\"c" + tid + "\",\"vod_name\":\"分类" + tid + "\"}]}";
    }

    @Override public String detailContent(List<String> ids) {
        return "{\"list\":[{\"vod_id\":\"" + ids.get(0) + "\",\"vod_name\":\"详情\",\"vod_play_from\":\"线路A$$$线路B\",\"vod_play_url\":\"第1集$ep1#第2集$ep2$$$第1集$b1\"}]}";
    }

    @Override public String searchContent(String key, boolean quick) {
        return "{\"list\":[{\"vod_id\":\"s1\",\"vod_name\":\"" + key + "\"}]}";
    }

    @Override public String playerContent(String flag, String id, List<String> vipFlags) {
        if ("sleep".equals(id)) {
            try { Thread.sleep(60_000); } catch (InterruptedException ignored) { }
        }
        return "{\"parse\":0,\"url\":\"http://127.0.0.1/" + flag + "/" + id + ".m3u8\",\"header\":{\"User-Agent\":\"fake\"}}";
    }
}
