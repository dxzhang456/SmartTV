package com.github.catvod.net;

import com.github.catvod.Init;
import com.github.catvod.crawler.SpiderDebug;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.OkHttpClient;

/**
 * Android 6（API 23）的系统根证书停在 2015 年，里面既没有 ISRG Root X1，也没有 GTS Root R4。
 * Let's Encrypt 从 2024 年起不再向 DST Root CA X3 交叉签名，于是 GitHub Pages / Let's Encrypt
 * 这类站点在旧电视上直接 SSLHandshakeException（Trust anchor for certification path not found），
 * 表现就是「本地 http 直播源能播，网上的 https 源一条都拉不下来」。
 *
 * 这里把随包内置的 Mozilla 根证书（assets/cacert.pem，MPV 侧也在用同一份）接到 OkHttp 上：
 * 仍然先交给系统校验，系统不认的才由内置库裁决——只补旧系统缺的根，不放行自签名证书。
 */
final class OkSsl {

    private static volatile boolean loaded;
    private static volatile SSLSocketFactory factory;
    private static volatile X509TrustManager manager;

    private OkSsl() {
    }

    static void apply(OkHttpClient.Builder builder) {
        if (!loaded) load();
        SSLSocketFactory ssl = factory;
        X509TrustManager tm = manager;
        if (ssl != null && tm != null) builder.sslSocketFactory(ssl, tm);
    }

    private static synchronized void load() {
        loaded = true;
        try {
            X509TrustManager system = systemManager();
            X509TrustManager extra = extraManager();
            if (extra == null) return;
            X509TrustManager combined = new Combined(system, extra);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[]{combined}, null);
            manager = combined;
            factory = context.getSocketFactory();
            SpiderDebug.log("ssl", "bundled roots ready system=%s", system != null);
        } catch (Throwable e) {
            SpiderDebug.log("ssl", "bundled roots failed error=%s", e.getMessage());
        }
    }

    private static X509TrustManager systemManager() throws Exception {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        return first(factory.getTrustManagers());
    }

    private static X509TrustManager extraManager() throws Exception {
        if (Init.context() == null) return null;
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        int index = 0;
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        try (InputStream is = Init.context().getAssets().open("cacert.pem")) {
            for (java.security.cert.Certificate cert : cf.generateCertificates(is)) store.setCertificateEntry("bundled" + (index++), cert);
        }
        if (index == 0) return null;
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        return first(factory.getTrustManagers());
    }

    private static X509TrustManager first(TrustManager[] managers) {
        if (managers != null) for (TrustManager manager : managers) if (manager instanceof X509TrustManager tm) return tm;
        return null;
    }

    private static final class Combined implements X509TrustManager {

        private final X509TrustManager system;
        private final X509TrustManager extra;

        private Combined(X509TrustManager system, X509TrustManager extra) {
            this.system = system;
            this.extra = extra;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            try {
                if (system != null) system.checkClientTrusted(chain, authType);
            } catch (CertificateException e) {
                extra.checkClientTrusted(chain, authType);
            }
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            try {
                if (system != null) system.checkServerTrusted(chain, authType);
            } catch (CertificateException e) {
                extra.checkServerTrusted(chain, authType);
            }
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            List<X509Certificate> items = new ArrayList<>();
            if (system != null) {
                for (X509Certificate item : system.getAcceptedIssuers()) items.add(item);
            }
            for (X509Certificate item : extra.getAcceptedIssuers()) items.add(item);
            return items.toArray(new X509Certificate[0]);
        }
    }
}
