package com.fongmi.android.tv.server.process;

import static fi.iki.elonen.NanoHTTPD.newFixedLengthResponse;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.impl.ParseCallback;
import com.fongmi.android.tv.server.Nano;
import com.fongmi.android.tv.server.impl.Process;
import com.fongmi.android.tv.ui.custom.CustomWebView;
import com.fongmi.android.tv.utils.WebViewUtil;
import com.github.catvod.crawler.SpiderDebug;
import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Response;
import fi.iki.elonen.NanoHTTPD.Response.Status;

/**
 * 网页嗅探解析：{@code /webparse?url=...} 用无界面 WebView 打开目标页，嗅探出真正的视频地址。
 *
 * <p>jar 源里的 {@code SpiderApi.webParse(url, params)} 就是这条路：上游宿主把它拼在本机地址上
 * 交给 WebView 做嗅探，本壳子此前没有这条路由，只能返回空串。嗅探逻辑复用播放器的
 * {@link CustomWebView}，所以跟播放时的手动解析走的是同一套规则（RuleConfig 的正则与广告过滤）。
 *
 * <p>返回 {@code {"code":0,"url":"...","headers":{...}}}，失败返回 500 空正文。
 */
public class WebParse implements Process {

    private static final String PATH = "/webparse";
    private static final String MIME_JSON = "application/json; charset=utf-8";

    @Override
    public boolean isRequest(IHTTPSession session, String url) {
        return url.startsWith(PATH);
    }

    @Override
    public Response doResponse(IHTTPSession session, String url, Map<String, String> files) {
        Map<String, String> params = session.getParms();
        String target = params.get("url");
        SpiderDebug.log("webparse", "request url=%s params=%s", target, params.get("params"));
        String json = parse(target);
        if (json.isEmpty()) return Nano.error("webparse failed");
        return newFixedLengthResponse(Status.OK, MIME_JSON, json);
    }

    /**
     * 阻塞直到嗅探出结果或超时。调用方可以是 HTTP 服务线程，也可以是 jar 源的线程。
     */
    public static String parse(String url) {
        if (TextUtils.isEmpty(url) || !url.startsWith("http") || !WebViewUtil.support()) return "";
        return new Sniff(url).run();
    }

    private static class Sniff implements ParseCallback {

        private final CountDownLatch latch;
        private final AtomicReference<CustomWebView> view;
        private final Map<String, String> headers;
        private final String target;
        private volatile String url;

        Sniff(String target) {
            this.latch = new CountDownLatch(1);
            this.view = new AtomicReference<>();
            this.headers = new LinkedHashMap<>();
            this.target = target;
        }

        String run() {
            App.post(() -> {
                CustomWebView webView = CustomWebView.create(App.get());
                view.set(webView);
                // detect=false：目标是播放页而不是播放地址，别把页面本身当成结果。
                webView.start("", "webparse", new HashMap<>(), target, "", this, false);
            });
            // CustomWebView 自己带 TIMEOUT_PARSE_WEB 的定时器，超时会回调 onParseError 放行。
            try {
                latch.await(Constant.TIMEOUT_PARSE_WEB + 2000, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return toJson();
        }

        @Override
        public void onParseSuccess(Map<String, String> headers, String url, String from) {
            if (headers != null) this.headers.putAll(headers);
            this.url = url;
            latch.countDown();
            App.post(this::cleanup);
        }

        @Override
        public void onParseError() {
            latch.countDown();
            App.post(this::cleanup);
        }

        private void cleanup() {
            CustomWebView webView = view.getAndSet(null);
            if (webView == null) return;
            webView.stop(false);
            webView.destroy();
        }

        private String toJson() {
            if (TextUtils.isEmpty(url)) return "";
            JsonObject object = new JsonObject();
            object.addProperty("code", 0);
            object.addProperty("url", url);
            JsonObject header = new JsonObject();
            for (Map.Entry<String, String> entry : headers.entrySet()) header.addProperty(entry.getKey(), entry.getValue());
            object.add("headers", header);
            return object.toString();
        }
    }
}
