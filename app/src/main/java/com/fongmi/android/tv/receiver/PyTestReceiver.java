package com.fongmi.android.tv.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.fongmi.chaquo.Loader;
import com.github.catvod.crawler.Spider;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;

/** 临时调试用：广播触发 python 源，结果打到 logcat。 */
public class PyTestReceiver extends BroadcastReceiver {

    private static final String TAG = "pytest";

    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                File file = new File(context.getFilesDir(), "test.py");
                byte[] data = new byte[(int) file.length()];
                try (FileInputStream is = new FileInputStream(file)) {
                    int read = 0;
                    while (read < data.length) read += is.read(data, read, data.length - read);
                }
                String code = new String(data, StandardCharsets.UTF_8);
                long start = System.currentTimeMillis();
                Spider spider = new Loader().spider(code);
                spider.siteKey = "test";
                spider.init(context, "");
                Log.i(TAG, "elapsed " + (System.currentTimeMillis() - start) + "ms");
                Log.i(TAG, "RESULT " + spider.homeContent(true));
            } catch (Throwable e) {
                Log.e(TAG, "fail", e);
            } finally {
                result.finish();
            }
        }, "pytest").start();
    }
}
