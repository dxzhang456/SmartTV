package com.fongmi.quickjs.utils;

import com.whl.quickjs.wrapper.JSCallFunction;
import com.whl.quickjs.wrapper.JSFunction;
import com.whl.quickjs.wrapper.JSObject;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * JS 侧一次调用的结果载体。
 * <p>
 * 这里刻意不用 {@code java.util.concurrent.CompletableFuture}：它是 API 24 才进入平台的方法，
 * 而 core library desugaring（desugar_jdk_libs）并不回填它。实测 Android 6（API 23）上
 * 构造 Async 会直接抛 {@code NoClassDefFoundError: Ljava/util/concurrent/CompletableFuture;}，
 * 于是所有 js 源（豆瓣等站点）在 init 阶段就失败，首页与搜索结果全空。
 * CountDownLatch 自 API 1 就有，与原来「一次性完成」的语义完全等价。
 */
public class Async implements Future<Object> {

    private final CountDownLatch latch;
    private final JSCallFunction success;
    private final JSCallFunction error;

    private Object value;
    private Throwable failure;
    private volatile boolean cancelled;

    private Async() {
        this.latch = new CountDownLatch(1);
        this.success = args -> {
            complete(args != null && args.length > 0 ? args[0] : null, null);
            return null;
        };
        this.error = args -> {
            String msg = args != null && args.length > 0 && args[0] != null ? args[0].toString() : "";
            complete(null, new Exception(msg));
            return null;
        };
    }

    public static Async run(JSObject object, String name, Object... args) {
        return new Async().call(object, name, args);
    }

    private Async call(JSObject object, String name, Object... args) {
        JSFunction func = object.getJSFunction(name);
        if (func == null) return complete(null, null);
        call(func, args);
        return this;
    }

    private void call(JSFunction func, Object... args) {
        try {
            Object result = func.call(args);
            if (result instanceof JSObject) then((JSObject) result);
            else complete(result, null);
        } catch (Throwable e) {
            complete(null, e);
        } finally {
            func.release();
        }
    }

    private void then(JSObject promise) {
        JSFunction then = promise.getJSFunction("then");
        if (then == null) {
            complete(promise, null);
        } else {
            consume(then, success);
            consume(promise.getJSFunction("catch"), error);
        }
    }

    private void consume(JSFunction func, JSCallFunction callback) {
        if (func == null) return;
        try {
            func.call(callback);
        } finally {
            func.release();
        }
    }

    private Async complete(Object value, Throwable failure) {
        if (latch.getCount() == 0) return this;
        this.value = value;
        this.failure = failure;
        latch.countDown();
        return this;
    }

    @Override
    public Object get() throws InterruptedException, ExecutionException {
        latch.await();
        return result();
    }

    @Override
    public Object get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException {
        if (!latch.await(timeout, unit)) throw new TimeoutException();
        return result();
    }

    private Object result() throws ExecutionException {
        if (cancelled) throw new CancellationException();
        if (failure != null) throw new ExecutionException(failure);
        return value;
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        if (latch.getCount() == 0) return false;
        cancelled = true;
        latch.countDown();
        return true;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public boolean isDone() {
        return latch.getCount() == 0;
    }
}
