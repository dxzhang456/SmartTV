package com.fongmi.android.tv.model;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.LiveApi;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Live;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.exception.ExtractException;
import com.fongmi.android.tv.utils.Task;
import com.google.common.util.concurrent.FluentFuture;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public class LiveViewModel extends ViewModel {

    private final MutableLiveData<Boolean> xml;
    private final MutableLiveData<Result> url;
    private final MutableLiveData<Live> live;
    private final MutableLiveData<Epg> epg;

    private final Map<TaskType, ListenableFuture<?>> futures;
    private final Map<TaskType, AtomicInteger> taskIds;
    private volatile ZoneId zoneId;

    public LiveViewModel() {
        this.epg = new MutableLiveData<>();
        this.xml = new MutableLiveData<>();
        this.url = new MutableLiveData<>();
        this.live = new MutableLiveData<>();
        this.zoneId = ZoneId.systemDefault();
        this.futures = new EnumMap<>(TaskType.class);
        this.taskIds = new EnumMap<>(TaskType.class);
        for (TaskType type : TaskType.values()) taskIds.put(type, new AtomicInteger(0));
    }

    public LiveData<Result> url() {
        return url;
    }

    public LiveData<Boolean> xml() {
        return xml;
    }

    public LiveData<Epg> epg() {
        return epg;
    }

    public LiveData<Live> live() {
        return live;
    }

    public ZoneId getZoneId() {
        return zoneId;
    }

    public void parse(Live item) {
        execute(TaskType.LIVE, () -> {
            LiveApi.parse(item);
            setTimeZone(item);
            return item;
        }, live::postValue, error -> {
            if (error instanceof ExtractException) {
                url.postValue(Result.error(error.getMessage()));
            } else {
                String msg = error == null ? "" : error.getMessage();
                if (TextUtils.isEmpty(msg)) msg = error == null ? "" : error.getClass().getSimpleName();
                url.postValue(Result.error(TextUtils.isEmpty(msg) ? App.get().getString(R.string.live_load_failed) : msg));
                live.postValue(new Live());
            }
        });
    }

    public void parseXml(Live item) {
        execute(TaskType.XML, () -> LiveApi.parseXml(item), xml::postValue, error -> xml.postValue(false));
    }

    public void getEpg(Channel item) {
        execute(TaskType.EPG, () -> LiveApi.getEpg(item, zoneId), epg::postValue, error -> epg.postValue(new Epg()));
    }

    public void getUrl(Channel item) {
        executeUrl(() -> LiveApi.getUrl(item));
    }

    public void getUrl(Channel item, EpgData data) {
        executeUrl(() -> LiveApi.getUrl(item, data));
    }

    /**
     * 换台取地址单独走串行池，并且「过期即跳过」：LiveApi.getUrl 第一步是 Source.get().stop()，
     * 而 Source 是进程内唯一的解析器单例。原来几十个换台请求并发跑在通用池上时，后一个 stop()
     * 会把前一个刚建好的链路拆掉（地址指向已关闭的本地端口），排队的请求又要等前面超时才轮到，
     * 表现出来就是换台卡顿、有时一直播不出下一个台。串行 + 跳过过期请求后，只有最后一次真正动 Source。
     */
    private void executeUrl(Callable<Result> callable) {
        AtomicInteger taskId = taskIds.get(TaskType.URL);
        int currentId = taskId.incrementAndGet();
        ListenableFuture<?> old = futures.get(TaskType.URL);
        if (old != null) old.cancel(true);
        FluentFuture<Result> future = FluentFuture.from(Task.liveExecutor().submit(() -> {
            if (taskId.get() != currentId) return null;
            return callable.call();
        })).withTimeout(TaskType.URL.timeout, TimeUnit.MILLISECONDS, Task.scheduler());
        futures.put(TaskType.URL, future);
        future.addCallback(Task.callback(
                result -> {
                    if (result != null && taskId.get() == currentId) url.postValue(result);
                },
                error -> {
                    if (error instanceof CancellationException) return;
                    if (taskId.get() != currentId) return;
                    handleUrlError(error);
                }
        ), MoreExecutors.directExecutor());
    }

    private void handleUrlError(Throwable t) {
        if (t instanceof ExtractException) url.postValue(Result.error(t.getMessage()));
        else url.postValue(new Result());
    }

    private void setTimeZone(Live live) {
        try {
            this.zoneId = live.getTimeZone().isEmpty() ? ZoneId.systemDefault() : ZoneId.of(live.getTimeZone());
        } catch (Exception ignored) {
        }
    }

    private <T> void execute(TaskType type, Callable<T> callable, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        AtomicInteger taskId = taskIds.get(type);
        int currentId = taskId.incrementAndGet();
        ListenableFuture<?> old = futures.get(type);
        if (old != null) old.cancel(true);
        FluentFuture<T> future = FluentFuture.from(Task.executor().submit(callable)).withTimeout(type.timeout, TimeUnit.MILLISECONDS, Task.scheduler());
        futures.put(type, future);
        future.addCallback(Task.callback(
                result -> {
                    if (taskId.get() == currentId) onSuccess.accept(result);
                },
                error -> {
                    if (error instanceof CancellationException) return;
                    if (taskId.get() != currentId) return;
                    onError.accept(error);
                }
        ), MoreExecutors.directExecutor());
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        futures.values().forEach(future -> future.cancel(true));
    }

    private enum TaskType {

        LIVE(Constant.TIMEOUT_LIVE),
        EPG(Constant.TIMEOUT_EPG),
        XML(Constant.TIMEOUT_XML),
        URL(Constant.TIMEOUT_PARSE_LIVE);

        final long timeout;

        TaskType(long timeout) {
            this.timeout = timeout;
        }
    }
}