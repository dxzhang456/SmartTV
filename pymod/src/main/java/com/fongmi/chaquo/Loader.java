package com.fongmi.chaquo;

import android.content.Context;
import android.text.TextUtils;

import com.github.catvod.Init;
import com.github.catvod.Proxy;
import com.github.catvod.utils.Path;

public class Loader {

    public Loader() {
    }

    public Spider spider(String api) {
        Context context = Init.context();
        if (context == null || !PyBridge.start(context)) return new Spider(0, api);
        // base/spider.py 的 getCache/setCache 走宿主本地 HTTP 服务，端口由 Proxy 决定，不能写死。
        String proxy = Proxy.getUrl(true);
        if (!TextUtils.isEmpty(proxy)) PyBridge.nativeSetEnv("PY_PROXY", proxy);
        long handle = PyBridge.nativeCreate(Path.py().getAbsolutePath(), api);
        if (handle == 0) PyBridge.nativeDestroy(handle);
        return new Spider(handle, api);
    }
}
