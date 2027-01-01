package com.fongmi.quickjs.utils;

import android.text.TextUtils;
import android.util.LruCache;

import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Asset;

public class Module {

    /** 空模块的伪协议前缀：裸模块名没有对应实现时用它顶上，避免把 404 页面当 JS 编译。 */
    public static final String EMPTY = "empty://";

    private static final int MAX_SIZE = 50;
    private final LruCache<String, String> cache;

    public Module() {
        cache = new LruCache<>(MAX_SIZE);
    }

    public static Module get() {
        return Loader.INSTANCE;
    }

    /**
     * 裸模块名（既没有协议，也不是相对/绝对路径），例如 drpy 源里的 {@code import "catvod"}。
     * 这类名字按 URI 规则相对解析会变成一个源站上并不存在的地址。
     */
    public static boolean isBare(String name) {
        if (TextUtils.isEmpty(name)) return false;
        return !name.startsWith("http") && !name.startsWith("assets") && !name.startsWith("lib/")
                && !name.startsWith(".") && !name.startsWith("/") && !name.contains("://");
    }

    public String fetch(String name) {
        String content = cache.get(name);
        if (!TextUtils.isEmpty(content)) return content;
        if (name.startsWith("http")) cache.put(name, content = OkHttp.string(name));
        else if (name.startsWith("assets")) cache.put(name, content = Asset.read(name));
        else if (name.startsWith("lib/")) cache.put(name, content = Asset.read("js/" + name));
        return content;
    }

    public void clear() {
        cache.evictAll();
    }

    private static class Loader {
        static volatile Module INSTANCE = new Module();
    }
}
