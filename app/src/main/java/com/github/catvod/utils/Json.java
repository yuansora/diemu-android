package com.github.catvod.utils;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import org.json.JSONArray;
import org.json.JSONObject;

/** d17：插件常用的 JSON 小工具（Gson 由叠幕提供）。 */
public class Json {

    public static JsonElement parse(String json) {
        return JsonParser.parseString(json);
    }

    public static boolean isObj(String text) {
        try {
            if (text == null || text.isEmpty()) return false;
            new JSONObject(text);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isArray(String text) {
        try {
            if (text == null || text.isEmpty()) return false;
            new JSONArray(text);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
