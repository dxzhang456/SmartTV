package com.fongmi.chaquo;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * CPython 3.8 运行时的 Java 侧门面。
 *
 * <p>APK 里带的是 Chaquopy 预编译的 CPython 二进制（见 jniLibs），这里负责把 assets 里的
 * 标准库/依赖/宿主 python 代码释放到 filesDir，然后通过 libpymod.so 启动解释器。
 * 所有跨语言调用都是字符串进出，JSON 由 python 侧生成，避免在 JNI 里做复杂对象映射。
 */
final class PyBridge {

    private static final String TAG = "pymod";
    /** 运行时版本戳：改了 assets 里的东西就改它，下次启动会重新释放。 */
    private static final String REV = "3.8.13-1/3";

    private static final int UNKNOWN = 0;
    private static final int READY = 1;
    private static final int FAILED = -1;

    private static int state = UNKNOWN;

    static {
        System.loadLibrary("pymod");
    }

    private PyBridge() {
    }

    static native boolean nativeStart(String libDir, String depsZip, String stdlibZip, String nativeDir);

    static native void nativeSetEnv(String key, String value);

    static native long nativeCreate(String cacheDir, String api);

    static native void nativeInit(long handle, String siteKey, String extend, String api, String cacheDir);

    static native String nativeHomeContent(long handle, boolean filter);

    static native String nativeHomeVideoContent(long handle);

    static native String nativeCategoryContent(long handle, String tid, String pg, boolean filter, String extend);

    static native String nativeDetailContent(long handle, String ids);

    static native String nativeSearchContent(long handle, String key, boolean quick, String pg);

    static native String nativePlayerContent(long handle, String flag, String id, String vipFlags);

    static native String nativeLiveContent(long handle, String url);

    static native String nativeAction(long handle, String action);

    static native String nativeProxy(long handle, String params);

    static native boolean nativeIsVideoFormat(long handle, String url);

    static native boolean nativeManualVideoCheck(long handle);

    static native void nativeDestroy(long handle);

    static synchronized boolean start(Context context) {
        if (state != UNKNOWN) return state == READY;
        try {
            context = context.getApplicationContext();
            File home = new File(context.getFilesDir(), "python");
            File marker = new File(home, ".rev");
            if (!REV.equals(read(marker))) {
                delete(home);
                if (!home.isDirectory() && !home.mkdirs()) throw new IOException("mkdir " + home);
                AssetManager assets = context.getAssets();
                //标准库必须是真实目录：zipimport 解压需要 zlib，而 zlib 本身是扩展模块，
                //要在解释器起来之后才能加载，直接用 zip 会死在 Py_Initialize 里。
                File zip = new File(home, "stdlib.zip");
                copy(assets, "python/stdlib.zip", zip);
                unzip(zip, new File(home, "stdlib"));
                zip.delete();
                copy(assets, "python/deps.zip", new File(home, "deps.zip"));
                copyTree(assets, "python/lib", new File(home, "lib"));
                write(marker, REV);
            }
            String nativeDir = context.getApplicationInfo().nativeLibraryDir;
            state = nativeStart(new File(home, "lib").getAbsolutePath(),
                    new File(home, "deps.zip").getAbsolutePath(),
                    new File(home, "stdlib").getAbsolutePath(),
                    nativeDir) ? READY : FAILED;
            if (state == FAILED) Log.e(TAG, "python runtime start failed");
        } catch (Throwable e) {
            Log.e(TAG, "python runtime init failed", e);
            state = FAILED;
        }
        return state == READY;
    }

    private static void copyTree(AssetManager assets, String path, File dest) throws IOException {
        String[] children = assets.list(path);
        if (children != null && children.length > 0) {
            if (!dest.isDirectory() && !dest.mkdirs()) throw new IOException("mkdir " + dest);
            for (String child : children) copyTree(assets, path + "/" + child, new File(dest, child));
        } else {
            copy(assets, path, dest);
        }
    }

    private static void copy(AssetManager assets, String path, File dest) throws IOException {
        InputStream is = assets.open(path);
        try {
            File parent = dest.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("mkdir " + parent);
            OutputStream os = new FileOutputStream(dest);
            try {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = is.read(buffer)) > 0) os.write(buffer, 0, read);
            } finally {
                os.close();
            }
        } finally {
            is.close();
        }
    }

    private static void unzip(File zip, File dir) throws IOException {
        try (ZipInputStream is = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            byte[] buffer = new byte[64 * 1024];
            ZipEntry entry;
            while ((entry = is.getNextEntry()) != null) {
                File dest = new File(dir, entry.getName());
                if (entry.isDirectory()) {
                    dest.mkdirs();
                    continue;
                }
                File parent = dest.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("mkdir " + parent);
                OutputStream os = new FileOutputStream(dest);
                try {
                    int read;
                    while ((read = is.read(buffer)) > 0) os.write(buffer, 0, read);
                } finally {
                    os.close();
                }
            }
        }
    }

    private static String read(File file) {
        if (!file.isFile()) return null;
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            byte[] data = new byte[(int) f.length()];
            f.readFully(data);
            return new String(data, Charset.forName("UTF-8"));
        } catch (Throwable e) {
            return null;
        }
    }

    private static void write(File file, String text) throws IOException {
        try (OutputStream os = new FileOutputStream(file)) {
            os.write(text.getBytes("UTF-8"));
        }
    }

    private static void delete(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }
}
