"""解释器启动后的第一件事：接上 logcat、注册原生扩展模块查找器。"""

import importlib.machinery as _machinery
import importlib.util as _util
import os
import sys

try:
    import pymod
except ImportError:
    pymod = None

_NATIVE = os.environ.get('PY_NATIVE_DIR', '')

# Android 没有 /tmp，tempfile 找不到可写目录会直接抛 FileNotFoundError（certifi 导入时就会踩到）。
_TMP = os.path.join(os.path.dirname(sys.path[0]), 'tmp') if sys.path else ''
if _TMP:
    try:
        os.makedirs(_TMP)
    except OSError:
        pass
    if os.path.isdir(_TMP):
        os.environ['TMPDIR'] = _TMP
        os.environ['TMP'] = _TMP
        os.environ['HOME'] = _TMP


class _NativeFinder(object):
    """把 nativeLibraryDir 里的 lib_py_<name>.so 映射回真实模块名。

    Android 只接受 lib*.so 形式的原生库，CPython 的扩展模块（_ssl.so 之类）因此被打包成
    lib_py__ssl.so，这里按模块名反查真实文件。导入流程仍是标准 ExtensionFileLoader，
    单阶段与多阶段初始化的模块都能正确处理。
    """

    @staticmethod
    def find_spec(fullname, path=None, target=None):
        if not _NATIVE:
            return None
        filename = os.path.join(_NATIVE, 'lib_py_' + fullname.replace('.', '_') + '.so')
        if not os.path.isfile(filename):
            return None
        loader = _machinery.ExtensionFileLoader(fullname, filename)
        return _util.spec_from_file_location(fullname, filename, loader=loader)


if _NATIVE:
    sys.meta_path.append(_NativeFinder)


def _patch_pythonapi():
    """让 ctypes.pythonapi 找得到 CPython 的符号。

    libpython3.8.so 只是 libpymod.so 的 DT_NEEDED，符号不在全局作用域里，ctypes.pythonapi
    走 dlopen(NULL) 再 dlsym 时什么都查不到。pycryptodome 的 _raw_api 一导入就访问
    pythonapi.PyObject_GetBuffer，不修的话 `from Crypto.Cipher import AES` 直接 AttributeError。
    换成显式打开 libpython 的 PyDLL：查询范围就是这个库自己，符号自然都在。
    """
    try:
        import ctypes
    except ImportError:
        return
    try:
        ctypes.pythonapi.PyObject_GetBuffer
        return
    except AttributeError:
        pass
    for name in ('libpython3.8.so', 'libpython3.8m.so'):
        try:
            api = ctypes.PyDLL(name)
            api.PyObject_GetBuffer
        except (OSError, AttributeError):
            continue
        ctypes.pythonapi = api
        return


_patch_pythonapi()


def _patch_cdll():
    """让 ctypes.CDLL(<标准扩展模块路径>) 能找到 lib_py_<模块>.so。

    lxml、pycryptodome 这类包会自己按 EXTENSION_SUFFIXES 拼出
    `Crypto/Cipher/_raw_aes.cpython-38.so` 这样的路径再 dlopen，可 Android 上这些文件只能以
    `lib_py_Crypto_Cipher__raw_aes.so` 的名字躺在 nativeLibraryDir 里，拼出来的路径必然不存在。
    这里把不存在的路径按模块名还原后换成本地文件；解析不出来就原样交回去。
    """
    if not _NATIVE:
        return
    try:
        import ctypes
    except ImportError:
        return
    original = ctypes.CDLL

    def localize(path):
        if not isinstance(path, str) or not path:
            return path
        # pycryptodome 拼出来的是 Crypto/Util/../Cipher/xxx.so，不折叠掉多余的 .. 就走不到模块名。
        path = os.path.normpath(path)
        if os.path.exists(path):
            return path
        head, tail = os.path.split(path)
        parts = [tail.split('.')[0]]
        while head:
            head, component = os.path.split(head)
            if not component.isidentifier():
                break
            parts.insert(0, component)
            candidate = os.path.join(_NATIVE, 'lib_py_' + '_'.join(parts) + '.so')
            if os.path.isfile(candidate):
                return candidate
        return path

    def CDLL(name, *args, **kwargs):
        return original(localize(name), *args, **kwargs)

    ctypes.CDLL = CDLL


_patch_cdll()


class _LogStream(object):
    """print() / traceback 的输出去 logcat，否则全部落进 /dev/null。"""

    def __init__(self, level):
        self.level = level
        self.buf = ''

    def write(self, text):
        if not text:
            return 0
        if pymod is None:
            return len(text)
        self.buf += text
        while '\n' in self.buf:
            line, self.buf = self.buf.split('\n', 1)
            if line:
                pymod.log(self.level, line)
        return len(text)

    def flush(self):
        if self.buf and pymod is not None:
            pymod.log(self.level, self.buf)
        self.buf = ''

    def isatty(self):
        return False


if pymod is not None:
    sys.stdout = _LogStream(0)
    sys.stderr = _LogStream(1)
