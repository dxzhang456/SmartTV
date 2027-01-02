package com.github.catvod.crawler;

import android.app.Activity;
import android.text.TextUtils;

import com.github.catvod.net.OkHttp;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.FormBody;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * spider.jar 期望宿主提供的辅助接口：由宿主在创建 spider 后通过
 * {@link Spider#initApi(SpiderApi)} 注入，jar 里的源（如 XBPQ）把它存在字段里，
 * 用它打日志、批量请求、取本机服务地址做网页解析。
 * <p>
 * 注意这里必须是「类」而不是接口：jar 里对它的调用是 invoke-virtual，
 * 写成接口会抛 IncompatibleClassChangeError（本项目 5.17.12 在 JSObject 上踩过一次）。
 */
public class SpiderApi {

    /** 宿主（App）注入的地址/端口/Activity 来源，catvod 模块不依赖 app 模块。 */
    public interface Host {

        String address(boolean local);

        String port();

        Activity activity();

        /** 网页嗅探解析，返回 {"code":0,"url":"...","headers":{...}}，失败返回空串。 */
        String webParse(String url, String params);
    }

    private static final ExecutorService POOL = Executors.newCachedThreadPool();
    private static final MediaType JSON = MediaType.parse("application/json;charset=utf-8");
    private static volatile Host host;

    public static void install(Host value) {
        host = value;
    }

    public static Activity activity() {
        Host value = host;
        return value == null ? null : value.activity();
    }

    /** jar 里很多源在关键路径上打日志，这里接到调试日志里，别丢。 */
    public void log(String msg) {
        SpiderDebug.log("spider-api", msg);
    }

    public String getPort() {
        Host value = host;
        return value == null ? "" : value.port();
    }

    public String getAddress(boolean local) {
        Host value = host;
        return value == null ? "" : value.address(local);
    }

    /**
     * 网页嗅探解析：宿主用无界面 WebView 打开网页并嗅探视频地址，同时对外提供 /webparse 路由。
     * 宿主没装实现时返回空串并记日志，让源走自己的失败分支，而不是抛异常。
     */
    public String webParse(String url, String params) {
        Host value = host;
        if (value == null) {
            log("webParse no host url=" + url + " params=" + params);
            return "";
        }
        try {
            return value.webParse(url, params);
        } catch (Throwable e) {
            log("webParse failed url=" + url + " " + e.getMessage());
            return "";
        }
    }

    /**
     * 批量请求。参数是每项形如 {"method":"GET|POST","url":"...","headers":{...},"data":{...},"postType":"form"} 的数组，
     * 返回值与上游一致：JSON 数组字符串，按顺序每项带 content 字段（请求失败给空串，保持下标对齐）。
     */
    public String multiReq(JsonArray array) {
        if (array == null || array.size() == 0) return "[]";
        int size = array.size();
        String[] bodies = new String[size];
        CountDownLatch latch = new CountDownLatch(size);
        for (int i = 0; i < size; i++) {
            int index = i;
            JsonElement element = array.get(i);
            POOL.execute(() -> {
                try {
                    if (element != null && element.isJsonObject()) bodies[index] = request(element.getAsJsonObject());
                } catch (Throwable e) {
                    SpiderDebug.log(e);
                } finally {
                    bodies[index] = bodies[index] == null ? "" : bodies[index];
                    latch.countDown();
                }
            });
        }
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) log("multiReq timeout size=" + size);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        JsonArray result = new JsonArray();
        for (String body : bodies) {
            JsonObject item = new JsonObject();
            item.addProperty("content", body == null ? "" : body);
            result.add(item);
        }
        return result.toString();
    }

    private String request(JsonObject item) throws Exception {
        String url = string(item, "url");
        if (TextUtils.isEmpty(url) || !url.startsWith("http")) return "";
        Map<String, String> headers = headers(item.get("headers"));
        RequestBody body = "POST".equalsIgnoreCase(string(item, "method")) ? body(item.get("data"), string(item, "postType")) : null;
        try (Response response = (body == null ? OkHttp.newCall(url, headers) : OkHttp.newCall(url, headers, body)).execute()) {
            return response.body() == null ? "" : response.body().string();
        }
    }

    private RequestBody body(JsonElement data, String postType) {
        if (data == null || !data.isJsonObject()) return new FormBody.Builder().build();
        JsonObject object = data.getAsJsonObject();
        if ("form".equalsIgnoreCase(postType)) {
            FormBody.Builder builder = new FormBody.Builder();
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) builder.add(entry.getKey(), entry.getValue().isJsonPrimitive() ? entry.getValue().getAsString() : entry.getValue().toString());
            return builder.build();
        }
        return RequestBody.create(object.toString(), JSON);
    }

    private Map<String, String> headers(JsonElement element) {
        Map<String, String> headers = new HashMap<>();
        if (element == null || !element.isJsonObject()) return headers;
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (entry.getValue() != null && entry.getValue().isJsonPrimitive()) headers.put(entry.getKey(), entry.getValue().getAsString());
        }
        return headers;
    }

    private String string(JsonObject item, String key) {
        JsonElement element = item == null ? null : item.get(key);
        return element == null || !element.isJsonPrimitive() ? "" : element.getAsString();
    }
}
