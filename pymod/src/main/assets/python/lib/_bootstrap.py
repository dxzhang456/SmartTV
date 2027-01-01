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
