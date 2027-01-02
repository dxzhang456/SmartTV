package com.fongmi.android.tv.player.exo;

import android.os.Looper;

import androidx.media3.common.MediaItem;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.source.preload.PreCacheHelper;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.engine.PlaySpec;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.github.catvod.net.OkHttp;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** Pre-caches the next direct-play episode into the shared EXO disk cache. */
public final class ExoNextEpisodePreloader {

    private PreCacheHelper helper;
    private ExecutorService executor;

    public boolean preload(PlaySpec spec, int kernel) {
        release();
        if (spec == null || spec.getUrl() == null || !PreloadSetting.isPreload(kernel)) return false;
        MediaItem item = ExoUtil.getMediaItem(spec.checkUa(), 1);
        OkHttpDataSource.Factory http = new OkHttpDataSource.Factory(OkHttp.player());
        http.setDefaultRequestProperties(spec.getHeaders());
        DefaultDataSource.Factory upstream = new DefaultDataSource.Factory(App.get(), http);
        ExecutorService pool = Executors.newFixedThreadPool(PreloadSetting.getPreloadThreads(kernel));
        executor = pool;
        helper = new PreCacheHelper.Factory(App.get(), MediaSourceFactory.getExoCache(), upstream, Looper.getMainLooper())
                .setDownloadExecutor(task -> submit(pool, task))
                .create(item);
        helper.preCache(0, PreloadSetting.getPreloadDurationMs(kernel));
        return true;
    }

    public void release() {
        if (helper != null) helper.release(false);
        helper = null;
        if (executor != null) executor.shutdownNow();
        executor = null;
    }

    /**
     * PreCacheHelper 的分段下载任务是「主线程序列 + 下载线程池」两级的：release() 之后仍会有
     * 一次迟到的 execute()（典型场景是刚进首页、上一次播放的预载任务才排到），而这时下载池
     * 已经被 shutdownNow。直接 execute 走 AbortPolicy 会抛 RejectedExecutionException，
     * 落在主线程上就是一次崩溃；预载既然结束，这类迟到的分段任务丢掉即可。
     */
    private static void submit(ExecutorService pool, Runnable task) {
        try {
            pool.execute(task);
        } catch (RejectedExecutionException ignored) {
        }
    }
}
