package com.fongmi.android.tv.api.loader;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.utils.UrlUtil;
import com.fongmi.chaquo.Loader;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.crawler.SpiderNull;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class PyLoader {

    private final ConcurrentHashMap<String, Spider> spiders;
    private final Loader loader;
    private volatile String recent;

    public PyLoader() {
        spiders = new ConcurrentHashMap<>();
        loader = new Loader();
    }

    public void clear() {
        spiders.values().forEach(Spider::destroy);
        spiders.clear();
        recent = null;
    }

    public void setRecent(String recent) {
        this.recent = recent;
    }

    public Spider getSpider(String key, String api, String ext) {
        Spider cached = spiders.get(key);
        if (cached != null) return cached;
        Spider spider = createSpider(key, api, ext);
        //与 JarLoader / JsLoader 同一规则：SpiderNull 多半是暂时状态（运行时刚释放、授权还没定），
        //记忆下来这个 py 源就会在整个进程内一直是死的，所以失败不缓存，下次请求重新尝试。
        if (spider instanceof SpiderNull) return spider;
        Spider existing = spiders.putIfAbsent(key, spider);
        return existing != null ? existing : spider;
    }

    private Spider createSpider(String key, String api, String ext) {
        try {
            Spider spider = loader.spider(resolve(api));
            spider.siteKey = key;
            spider.init(App.get(), ext);
            return spider;
        } catch (Throwable e) {
            SpiderDebug.log(e);
            return new SpiderNull();
        }
    }

    /** 配置里的 python 源常写成 ./py/xxx.py，运行时只能按地址取源码，这里按配置地址补全。 */
    private static String resolve(String api) {
        if (TextUtils.isEmpty(api) || api.startsWith("http") || api.startsWith("assets") || api.startsWith("file")) return api;
        String base = VodConfig.getUrl();
        return TextUtils.isEmpty(base) ? api : UrlUtil.resolve(base, api);
    }

    public Object[] proxy(Map<String, String> params) throws Exception {
        if (recent == null) return null;
        Spider spider = spiders.get(recent);
        return spider != null ? spider.proxy(params) : null;
    }
}
