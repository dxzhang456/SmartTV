package com.fongmi.android.tv.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.github.catvod.crawler.SpiderDebug;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class Task {

    private static final int CORES = Runtime.getRuntime().availableProcessors();
    private static final int QUEUE_CAPACITY = 128;
    private static final RejectedExecutionHandler REJECT_HANDLER = (r, e) -> SpiderDebug.log("task", "rejected task from pool=%s", e.toString());
    private static final ListeningExecutorService executor = MoreExecutors.listeningDecorator(new ThreadPoolExecutor(Math.max(2, CORES), Math.max(2, CORES), 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(QUEUE_CAPACITY), REJECT_HANDLER));
    private static final ListeningExecutorService largeExecutor = MoreExecutors.listeningDecorator(new ThreadPoolExecutor(Math.max(4, CORES * 2), Math.max(4, CORES * 2), 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(QUEUE_CAPACITY), REJECT_HANDLER));
    //站点搜索是「一次性提交几十上百个短任务」的形态，和通用池的用法完全不同：
    //1. 线程数必须明显多于通用池，否则一轮搜索要排队好几批，总耗时随站点数线性增长；
    //2. 队列必须远大于站点数，否则超出的站点会被拒绝策略静默丢弃，界面只能干等 30 秒超时；
    //3. 单独开池还避免搜索风暴占满 largeExecutor——Room 的事务线程就挂在那个池上，写库会被卡住。
    //与 largeExecutor 同一并发度：搜索线程数更多并不会更快——真正决定总耗时的是最慢的那批站点，
    //而 js/py 源每个都自带单线程 executor 且会整段占住 CPU，并发拉高只会在 4 核盒子上互相抢核，
    //反而把每轮搜索推到 30 秒超时线上。
    private static final int SEARCH_THREADS = Math.max(4, CORES * 2);
    //队列不设上限：任务量最多就是站点数（几百个很小的对象），但一旦有界，
    //超出部分会被拒绝策略静默丢弃，界面只能干等 30 秒超时；也不能用 CallerRunsPolicy——
    //提交线程是主线程，会把网络请求搬到主线程上。
    private static final ListeningExecutorService searchExecutor = MoreExecutors.listeningDecorator(new ThreadPoolExecutor(SEARCH_THREADS, SEARCH_THREADS, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), REJECT_HANDLER));
    //直播换台取地址必须串行：Source 是进程内唯一的解析器单例，别处（点播播放入口）也在用，
    //两次请求并发进出 stop()/fetch() 会互相拆掉刚建好的链路，表现就是换台卡住、播不出下一个台。
    private static final ListeningExecutorService liveExecutor = MoreExecutors.listeningDecorator(new ThreadPoolExecutor(1, 1, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), REJECT_HANDLER));
    private static final ListeningExecutorService serialExecutor = MoreExecutors.listeningDecorator(new ThreadPoolExecutor(1, 1, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(QUEUE_CAPACITY), REJECT_HANDLER));
    private static final ScheduledExecutorService scheduler = new ScheduledThreadPoolExecutor(1, REJECT_HANDLER);

    public static ListeningExecutorService executor() {
        return executor;
    }

    public static ListeningExecutorService largeExecutor() {
        return largeExecutor;
    }

    public static ListeningExecutorService searchExecutor() {
        return searchExecutor;
    }

    public static ListeningExecutorService liveExecutor() {
        return liveExecutor;
    }

    public static ScheduledExecutorService scheduler() {
        return scheduler;
    }

    public static Future<?> submit(Runnable task) {
        return executor.submit(task);
    }

    public static Future<?> submitLarge(Runnable task) {
        return largeExecutor.submit(task);
    }

    public static void execute(Runnable task) {
        executor.execute(task);
    }

    public static void executeSerial(Runnable task) {
        serialExecutor.execute(task);
    }

    public static void schedule(Runnable task, long delay, TimeUnit unit) {
        scheduler.schedule(task, delay, unit);
    }

    public static <T> FutureCallback<T> callback(Consumer<T> onSuccess) {
        return callback(onSuccess, null);
    }

    public static <T> FutureCallback<T> callback(Consumer<T> onSuccess, @Nullable Consumer<Throwable> onFailure) {
        return new FutureCallback<>() {
            @Override
            public void onSuccess(T result) {
                onSuccess.accept(result);
            }

            @Override
            public void onFailure(@NonNull Throwable error) {
                if (onFailure != null) onFailure.accept(error);
            }
        };
    }
}
