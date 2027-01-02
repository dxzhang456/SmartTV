package com.fongmi.chaquo;

import android.content.Context;
import android.text.TextUtils;

import com.github.catvod.Init;
import com.github.catvod.Proxy;
import com.github.catvod.utils.Asset;
import com.github.catvod.utils.Path;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class Loader {

    private static final String ASSETS = "assets://";

    public Loader() {
    }

    public Spider spider(String api) {
        Context context = Init.context();
        if (context == null || !PyBridge.start(context)) return new Spider(0, api);
        // base/spider.py 的 getCache/setCache 走宿主本地 HTTP 服务，端口由 Proxy 决定，不能写死。
        String proxy = Proxy.getUrl(true);
        if (!TextUtils.isEmpty(proxy)) PyBridge.nativeSetEnv("PY_PROXY", proxy);
        String source = localize(api);
        long handle = PyBridge.nativeCreate(Path.py().getAbsolutePath(), source);
        if (handle == 0) PyBridge.nativeDestroy(handle);
        return new Spider(handle, source);
    }

    /**
     * APK 里的源码（assets://）python 侧读不到，先落到缓存目录再按 file:// 交出去；
     * 文件名保持原样，app.py 拿它当模块名，getDependence 的相对路径也还指得对。
     */
    private static String localize(String api) {
        if (!api.startsWith(ASSETS)) return api;
        String name = api.substring(ASSETS.length());
        try (InputStream is = Asset.open(api)) {
            if (is == null) return api;
            File file = new File(Path.py(), "assets/" + name);
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            try (OutputStream os = new FileOutputStream(file)) {
                byte[] buffer = new byte[16 * 1024];
                int read;
                while ((read = is.read(buffer)) > 0) os.write(buffer, 0, read);
            }
            return "file://" + file.getAbsolutePath();
        } catch (Throwable e) {
            return api;
        }
    }
}
