package com.fongmi.chaquo;

import android.content.Context;
import android.util.Base64;

import com.github.catvod.utils.Path;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** 把 python 源（base.spider.Spider 的子类）适配成宿主的 Spider 协议。 */
public class Spider extends com.github.catvod.crawler.Spider {

    private final long handle;
    private final String api;

    Spider(long handle, String api) {
        this.handle = handle;
        this.api = api;
    }

    @Override
    public void init(Context context, String extend) {
        if (handle == 0) return;
        PyBridge.nativeInit(handle, siteKey, extend == null ? "" : extend, api, Path.py().getAbsolutePath());
    }

    @Override
    public String homeContent(boolean filter) {
        return safe(PyBridge.nativeHomeContent(handle, filter));
    }

    @Override
    public String homeVideoContent() {
        return safe(PyBridge.nativeHomeVideoContent(handle));
    }

    @Override
    public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) {
        String json = extend == null ? "{}" : new JSONObject(extend).toString();
        return safe(PyBridge.nativeCategoryContent(handle, tid, pg, filter, json));
    }

    @Override
    public String detailContent(List<String> ids) {
        return safe(PyBridge.nativeDetailContent(handle, new JSONArray(ids).toString()));
    }

    @Override
    public String searchContent(String key, boolean quick) {
        return searchContent(key, quick, "1");
    }

    @Override
    public String searchContent(String key, boolean quick, String pg) {
        return safe(PyBridge.nativeSearchContent(handle, key, quick, pg));
    }

    @Override
    public String playerContent(String flag, String id, List<String> vipFlags) {
        String json = vipFlags == null ? "[]" : new JSONArray(vipFlags).toString();
        return safe(PyBridge.nativePlayerContent(handle, flag, id, json));
    }

    @Override
    public String liveContent(String url) {
        return safe(PyBridge.nativeLiveContent(handle, url));
    }

    @Override
    public String action(String action) {
        return safe(PyBridge.nativeAction(handle, action));
    }

    @Override
    public boolean isVideoFormat(String url) {
        return PyBridge.nativeIsVideoFormat(handle, url);
    }

    @Override
    public boolean manualVideoCheck() {
        return PyBridge.nativeManualVideoCheck(handle);
    }

    @Override
    public Object[] proxy(Map<String, String> params) throws Exception {
        String json = PyBridge.nativeProxy(handle, new JSONObject(params).toString());
        if (json == null || json.isEmpty()) return null;
        JSONObject result = new JSONObject(json);
        String body = result.optString("body", "");
        boolean base64 = result.optInt("base64", 0) == 1;
        byte[] bytes = base64 ? Base64.decode(body, Base64.DEFAULT) : body.getBytes("UTF-8");
        return new Object[]{
                result.optInt("code", 200),
                result.optString("type", "application/octet-stream"),
                new ByteArrayInputStream(bytes),
                headers(result.optJSONObject("header"))};
    }

    @Override
    public void destroy() {
        if (handle == 0) return;
        PyBridge.nativeDestroy(handle);
    }

    private static Map<String, String> headers(JSONObject object) {
        if (object == null || object.length() == 0) return null;
        Map<String, String> headers = new HashMap<>();
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            headers.put(key, object.optString(key));
        }
        return headers;
    }

    private static String safe(String text) {
        return text == null ? "" : text;
    }
}
