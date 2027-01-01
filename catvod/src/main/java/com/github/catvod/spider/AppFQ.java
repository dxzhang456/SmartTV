package com.github.catvod.spider;

import java.util.HashMap;

/**
 * 发行版 spider.jar 里 AnimeHuazi（站点 csp_AnimeHuazi）会调用 AppFQ.b() 取请求头，
 * 但那个 jar 自身没有 AppFQ 这个类（是 jar 打包时漏掉的悬空引用），日志里表现为
 * {@code Failed resolution of: Lcom/github/catvod/spider/AppFQ;}。
 * <p>
 * jar 的 DexClassLoader 会先找宿主，所以在这里补一个最小实现即可让该源恢复可用：
 * 只返回一份常规浏览器请求头，站点自己的 UA/Referer 逻辑不受影响。
 */
public final class AppFQ {

    private AppFQ() {
    }

    public static HashMap<String, String> b() {
        HashMap<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36");
        headers.put("Referer", "https://www.huazidm.com/");
        headers.put("Accept", "application/json, text/plain, */*");
        return headers;
    }
}
