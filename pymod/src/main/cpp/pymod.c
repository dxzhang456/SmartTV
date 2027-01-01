#include <jni.h>
#include <android/log.h>
#include <Python.h>
#include <stdlib.h>
#include <string.h>

#define TAG "pymod"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

#define MAX_ARGS 8

// g_state: 0 未初始化, 1 就绪, -1 初始化失败
static PyObject *g_app = NULL;
static int g_state = 0;

/* ------------------------------------------------------------------ */
/* 暴露给 Python 的 pymod 模块：pymod.log(level, msg) -> logcat        */
/* ------------------------------------------------------------------ */

static PyObject *bridge_log(PyObject *self, PyObject *args) {
    int level = 0;
    const char *msg = NULL;
    if (!PyArg_ParseTuple(args, "is", &level, &msg)) return NULL;
    int prio = level >= 2 ? ANDROID_LOG_DEBUG : (level == 1 ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO);
    __android_log_write(prio, "python", msg);
    Py_RETURN_NONE;
}

static PyMethodDef bridge_methods[] = {
        {"log", bridge_log, METH_VARARGS, "write text to logcat"},
        {NULL, NULL, 0, NULL}};

static struct PyModuleDef bridge_module = {
        PyModuleDef_HEAD_INIT, "pymod", "android bridge", -1, bridge_methods};

PyMODINIT_FUNC PyInit_pymod(void) {
    return PyModule_Create(&bridge_module);
}

/* ------------------------------------------------------------------ */
/* 类型转换                                                            */
/* ------------------------------------------------------------------ */

static PyObject *to_py(JNIEnv *env, jstring s) {
    if (s == NULL) {
        Py_INCREF(Py_None);
        return Py_None;
    }
    jsize len = (*env)->GetStringLength(env, s);
    const jchar *chars = (*env)->GetStringChars(env, s, NULL);
    // 用 UTF-16 而不是 GetStringUTFChars：后者是 modified UTF-8，遇到 emoji 之类的
    // 增补平面字符会被编码成 CESU-8，Python 侧会直接报解码错误。
    PyObject *r = PyUnicode_DecodeUTF16((const char *) chars, (Py_ssize_t) len * 2, "strict", NULL);
    (*env)->ReleaseStringChars(env, s, chars);
    if (r == NULL) {
        PyErr_Clear();
        Py_INCREF(Py_None);
        return Py_None;
    }
    return r;
}

static jstring to_java(JNIEnv *env, PyObject *o) {
    if (o == NULL || o == Py_None) return NULL;
    PyObject *s = o;
    if (PyBytes_Check(o)) s = PyUnicode_FromEncodedObject(o, "utf-8", "replace");
    else if (!PyUnicode_Check(o)) s = PyObject_Str(o);
    jstring r = NULL;
    if (s != NULL) {
        PyObject *b = PyUnicode_AsEncodedString(s, "utf-16-le", "strict");
        if (b != NULL) {
            r = (*env)->NewString(env, (const jchar *) PyBytes_AS_STRING(b), (jsize) (PyBytes_GET_SIZE(b) / 2));
            Py_DECREF(b);
        }
        if (s != o) Py_DECREF(s);
    }
    if (r == NULL) PyErr_Clear();
    return r;
}

/* ------------------------------------------------------------------ */
/* 异常上报：先打一行摘要，再让 PyErr_Print 走 sys.stderr（已重定向到 logcat） */
/* ------------------------------------------------------------------ */

static void report_error(const char *where) {
    PyObject *type = NULL, *value = NULL, *tb = NULL;
    PyErr_Fetch(&type, &value, &tb);
    if (type == NULL) return;
    PyErr_NormalizeException(&type, &value, &tb);
    LOGE("%s() failed", where);
    if (value != NULL) {
        PyObject *s = PyObject_Str(value);
        if (s != NULL) {
            const char *c = PyUnicode_AsUTF8(s);
            if (c != NULL) LOGE("%s", c);
            Py_DECREF(s);
        }
    }
    PyErr_Restore(type, value, tb);
    PyErr_Print();
}

/* ------------------------------------------------------------------ */
/* 统一的调用封装：app.<name>(spider, args...)                          */
/* ------------------------------------------------------------------ */

typedef struct {
    PyObject *items[MAX_ARGS];
    int n;
} Args;

static void args_add(Args *a, PyObject *o) {
    if (a->n < MAX_ARGS) a->items[a->n++] = o;
    else Py_XDECREF(o);
}

static PyObject *call_obj(jlong handle, const char *name, Args *a) {
    PyObject *fn = PyObject_GetAttrString(g_app, name);
    if (fn == NULL) {
        LOGE("app.%s not found", name);
        PyErr_Clear();
        for (int i = 0; i < a->n; i++) Py_XDECREF(a->items[i]);
        return NULL;
    }
    PyObject *args = PyTuple_New(a->n + 1);
    Py_INCREF((PyObject *) handle);
    PyTuple_SET_ITEM(args, 0, (PyObject *) handle);
    for (int i = 0; i < a->n; i++) {
        PyObject *v = a->items[i] != NULL ? a->items[i] : Py_None;
        Py_INCREF(v);
        PyTuple_SET_ITEM(args, i + 1, v);
        Py_XDECREF(a->items[i]);
        a->items[i] = NULL;
    }
    PyObject *rv = PyObject_Call(fn, args, NULL);
    Py_DECREF(args);
    Py_DECREF(fn);
    if (rv == NULL) report_error(name);
    return rv;
}

static jstring call_str(JNIEnv *env, jlong handle, const char *name, Args *a) {
    PyObject *rv = call_obj(handle, name, a);
    jstring out = rv != NULL ? to_java(env, rv) : NULL;
    Py_XDECREF(rv);
    return out;
}

static jboolean call_bool(jlong handle, const char *name, Args *a) {
    PyObject *rv = call_obj(handle, name, a);
    if (rv == NULL) return JNI_FALSE;
    jboolean out = PyObject_IsTrue(rv) ? JNI_TRUE : JNI_FALSE;
    Py_DECREF(rv);
    return out;
}

/* ------------------------------------------------------------------ */

JNIEXPORT jboolean JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeStart(JNIEnv *env, jclass clazz, jstring jlib, jstring jdeps,
                                            jstring jstdlib, jstring jnative) {
    if (g_state != 0) return g_state == 1 ? JNI_TRUE : JNI_FALSE;

    const char *lib = (*env)->GetStringUTFChars(env, jlib, NULL);
    const char *deps = (*env)->GetStringUTFChars(env, jdeps, NULL);
    const char *stdlib = (*env)->GetStringUTFChars(env, jstdlib, NULL);
    const char *native = (*env)->GetStringUTFChars(env, jnative, NULL);

    size_t len = strlen(lib) + strlen(deps) + strlen(stdlib) + strlen(native) + 8;
    char *path = (char *) malloc(len);
    snprintf(path, len, "%s:%s:%s", lib, deps, stdlib);
    LOGI("sys.path = %s", path);

    // 扩展模块被改名为 lib_py_xxx.so 放在 nativeLibraryDir（Android 只接受 lib*.so 形式的原生库），
    // 由 lib/_bootstrap.py 里的 finder 负责映射回真实模块名。
    setenv("PY_NATIVE_DIR", native, 1);

    wchar_t *wpath = Py_DecodeLocale(path, NULL);
    free(path);
    (*env)->ReleaseStringUTFChars(env, jlib, lib);
    (*env)->ReleaseStringUTFChars(env, jdeps, deps);
    (*env)->ReleaseStringUTFChars(env, jstdlib, stdlib);
    (*env)->ReleaseStringUTFChars(env, jnative, native);
    if (wpath == NULL) {
        LOGE("decode path failed");
        g_state = -1;
        return JNI_FALSE;
    }

    // 解释器启动期的致命错误只会写 stderr（Android 上等于 /dev/null），落到文件里方便排查。
    char log_path[1024];
    snprintf(log_path, sizeof(log_path), "%s", lib);
    char *slash = strrchr(log_path, '/');
    if (slash != NULL) {
        snprintf(slash, sizeof(log_path) - (size_t) (slash - log_path), "/stderr.log");
        freopen(log_path, "w", stderr);
    }

    LOGI("set path");
    Py_SetPath(wpath);
    PyMem_RawFree(wpath);
    PyImport_AppendInittab("pymod", PyInit_pymod);
    Py_NoSiteFlag = 1;
    LOGI("initializing");
    Py_InitializeEx(0);
    LOGI("initialized");

    PyObject *boot = PyImport_ImportModule("_bootstrap");
    LOGI("bootstrap imported");
    if (boot == NULL) {
        report_error("_bootstrap");
        PyEval_SaveThread();
        g_state = -1;
        return JNI_FALSE;
    }
    Py_DECREF(boot);

    g_app = PyImport_ImportModule("app");
    if (g_app == NULL) {
        report_error("app");
        PyEval_SaveThread();
        g_state = -1;
        return JNI_FALSE;
    }

    g_state = 1;
    PyEval_SaveThread();
    LOGI("python runtime ready");
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeSetEnv(JNIEnv *env, jclass clazz, jstring jkey, jstring jvalue) {
    if (g_state != 1) return;
    PyGILState_STATE gs = PyGILState_Ensure();
    PyObject *os = PyImport_ImportModule("os");
    if (os != NULL) {
        PyObject *environ = PyObject_GetAttrString(os, "environ");
        PyObject *key = to_py(env, jkey);
        PyObject *value = to_py(env, jvalue);
        if (environ != NULL) PyObject_SetItem(environ, key, value);
        Py_XDECREF(environ);
        Py_DECREF(key);
        Py_DECREF(value);
        Py_DECREF(os);
    }
    if (PyErr_Occurred()) report_error("setenv");
    PyGILState_Release(gs);
}

JNIEXPORT jlong JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeCreate(JNIEnv *env, jclass clazz, jstring jcache, jstring japi) {
    if (g_state != 1) return 0;
    PyGILState_STATE gs = PyGILState_Ensure();
    PyObject *fn = PyObject_GetAttrString(g_app, "spider");
    PyObject *cache = to_py(env, jcache);
    PyObject *api = to_py(env, japi);
    PyObject *obj = NULL;
    if (fn != NULL) obj = PyObject_CallFunctionObjArgs(fn, cache, api, NULL);
    Py_XDECREF(fn);
    Py_DECREF(cache);
    Py_DECREF(api);
    if (obj == NULL) report_error("spider");
    PyGILState_Release(gs);
    return (jlong) obj;
}

JNIEXPORT void JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeInit(JNIEnv *env, jclass clazz, jlong h, jstring jkey,
                                           jstring jext, jstring japi, jstring jcache) {
    if (g_state != 1 || h == 0) return;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jkey));
    args_add(&a, to_py(env, jext));
    args_add(&a, to_py(env, japi));
    args_add(&a, to_py(env, jcache));
    call_str(env, h, "init_spider", &a);
    PyGILState_Release(gs);
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeHomeContent(JNIEnv *env, jclass clazz, jlong h, jboolean filter) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, PyBool_FromLong(filter));
    jstring out = call_str(env, h, "homeContent", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeHomeVideoContent(JNIEnv *env, jclass clazz, jlong h) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    jstring out = call_str(env, h, "homeVideoContent", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeCategoryContent(JNIEnv *env, jclass clazz, jlong h, jstring jtid,
                                                      jstring jpg, jboolean filter, jstring jextend) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jtid));
    args_add(&a, to_py(env, jpg));
    args_add(&a, PyBool_FromLong(filter));
    args_add(&a, to_py(env, jextend));
    jstring out = call_str(env, h, "categoryContent", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeDetailContent(JNIEnv *env, jclass clazz, jlong h, jstring jids) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jids));
    jstring out = call_str(env, h, "detailContent", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeSearchContent(JNIEnv *env, jclass clazz, jlong h, jstring jkey,
                                                    jboolean quick, jstring jpg) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jkey));
    args_add(&a, PyBool_FromLong(quick));
    args_add(&a, to_py(env, jpg));
    jstring out = call_str(env, h, "searchContent", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativePlayerContent(JNIEnv *env, jclass clazz, jlong h, jstring jflag,
                                                    jstring jid, jstring jvip) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jflag));
    args_add(&a, to_py(env, jid));
    args_add(&a, to_py(env, jvip));
    jstring out = call_str(env, h, "playerContent", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeLiveContent(JNIEnv *env, jclass clazz, jlong h, jstring jurl) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jurl));
    jstring out = call_str(env, h, "liveContent", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeAction(JNIEnv *env, jclass clazz, jlong h, jstring jaction) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jaction));
    jstring out = call_str(env, h, "action", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeProxy(JNIEnv *env, jclass clazz, jlong h, jstring jparams) {
    if (g_state != 1 || h == 0) return NULL;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jparams));
    jstring out = call_str(env, h, "localProxy", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeIsVideoFormat(JNIEnv *env, jclass clazz, jlong h, jstring jurl) {
    if (g_state != 1 || h == 0) return JNI_FALSE;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    args_add(&a, to_py(env, jurl));
    jboolean out = call_bool(h, "isVideoFormat", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeManualVideoCheck(JNIEnv *env, jclass clazz, jlong h) {
    if (g_state != 1 || h == 0) return JNI_FALSE;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    jboolean out = call_bool(h, "manualVideoCheck", &a);
    PyGILState_Release(gs);
    return out;
}

JNIEXPORT void JNICALL
Java_com_fongmi_chaquo_PyBridge_nativeDestroy(JNIEnv *env, jclass clazz, jlong h) {
    if (g_state != 1 || h == 0) return;
    PyGILState_STATE gs = PyGILState_Ensure();
    Args a = {0};
    call_str(env, h, "destroy", &a);
    Py_DECREF((PyObject *) h);
    PyGILState_Release(gs);
}
