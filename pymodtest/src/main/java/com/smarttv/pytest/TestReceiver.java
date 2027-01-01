package com.smarttv.pytest;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.fongmi.chaquo.Loader;
import com.github.catvod.Init;
import com.github.catvod.crawler.Spider;

import java.util.Collections;

public class TestReceiver extends BroadcastReceiver {

    private static final String TAG = "pymodtest";

    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        Init.set(app);
        String api = intent.getStringExtra("api");
        new Thread(() -> {
            try {
                Log.i(TAG, "start api=" + api);
                Loader loader = new Loader();
                Spider spider = loader.spider(api);
                spider.siteKey = "test";
                spider.init(app, "");
                Log.i(TAG, "HOME " + spider.homeContent(true));
                Log.i(TAG, "SEARCH " + spider.searchContent("测试", true, "1"));
                Log.i(TAG, "DETAIL " + spider.detailContent(Collections.singletonList("1")));
                Log.i(TAG, "DONE");
            } catch (Throwable e) {
                Log.e(TAG, "test failed", e);
            }
        }).start();
    }
}
