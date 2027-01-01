"""python 源的加载与调用入口。

Java 侧（libpymod.so -> PyBridge）只通过本模块的函数和 python 交互，参数与返回值统一是
JSON 字符串，避免在 JNI 里做复杂的对象映射。
"""

import base64
import hashlib
import json
import os
import re
from importlib.machinery import SourceFileLoader
from urllib.parse import urljoin

import requests


def parse_hash(api):
    m = re.search(r';(sha256|md5);([0-9a-fA-F]+)$', api)
    if m:
        return api[:m.start()], m.group(1), m.group(2).lower()
    return api, None, None


def spider(cache, api):
    os.environ['PY_CACHE'] = cache
    url, hash_type, hash_val = parse_hash(api)
    name = os.path.basename(url.split('?')[0]) or 'spider.py'
    if not name.endswith('.py'):
        name += '.py'
    path = os.path.join(cache, name)
    write_file(path, url, api, hash_type, hash_val)
    return SourceFileLoader(name[:-3], path).load_module().Spider()


def init_spider(ru, site_key, extend, api, cache):
    os.environ['PY_CACHE'] = cache
    try:
        ru.siteKey = site_key
    except Exception:
        pass
    base, _, _ = parse_hash(api)
    try:
        deps = ru.getDependence() or []
    except Exception:
        deps = []
    for item in deps:
        try:
            download_dependence(base, cache, str(item))
        except Exception as e:
            print('dependence %s failed: %s' % (item, e))
    ru.init(extend)


def write_file(path, url, api, hash_type, hash_val):
    if hash_type:
        download_verified(path, url, hash_type, hash_val)
    elif url.startswith('http'):
        download(path, url)
    elif url.startswith('file://'):
        with open(url[len('file://'):], 'rb') as f:
            write(path, f.read())
    else:
        write(path, api.encode('utf-8'))


def download_dependence(base, cache, item):
    url, hash_type, hash_val = parse_hash(item)
    if not url.startswith('http'):
        url = urljoin(base, url)
    name = os.path.basename(url.split('?')[0])
    if not name.endswith('.py'):
        name += '.py'
    path = os.path.join(cache, name)
    if hash_type:
        download_verified(path, url, hash_type, hash_val)
    else:
        download(path, url)


def download(path, url):
    write(path, requests.get(url, timeout=30).content)


def download_verified(path, url, hash_type, hash_val):
    content = requests.get(url, timeout=30).content
    if not verify_hash(content, hash_type, hash_val):
        raise RuntimeError('hash mismatch for ' + url + ' expected ' + hash_type + ':' + hash_val)
    write(path, content)


def verify_hash(content, typ, expected):
    if typ == 'sha256':
        return hashlib.sha256(content).hexdigest() == expected
    if typ == 'md5':
        return hashlib.md5(content).hexdigest() == expected
    return False


def write(path, content):
    tmp = path + '.tmp'
    with open(tmp, 'wb') as f:
        f.write(content)
    os.replace(tmp, path)


def str2json(content):
    return json.loads(content) if content else None


def dump(result):
    return json.dumps(result, ensure_ascii=False)


def homeContent(ru, filter):
    return dump(ru.homeContent(filter))


def homeVideoContent(ru):
    return dump(ru.homeVideoContent())


def categoryContent(ru, tid, pg, filter, extend):
    return dump(ru.categoryContent(tid, pg, filter, str2json(extend)))


def detailContent(ru, ids):
    return dump(ru.detailContent(str2json(ids)))


def searchContent(ru, key, quick, pg="1"):
    return dump(ru.searchContent(key, quick, pg))


def playerContent(ru, flag, vid, vip_flags):
    return dump(ru.playerContent(flag, vid, str2json(vip_flags)))


def liveContent(ru, url):
    result = ru.liveContent(url)
    return result if isinstance(result, str) else dump(result)


def action(ru, action):
    return dump(ru.action(action))


def isVideoFormat(ru, url):
    return bool(ru.isVideoFormat(url))


def manualVideoCheck(ru):
    return bool(ru.manualVideoCheck())


def localProxy(ru, param):
    result = ru.localProxy(str2json(param))
    if not result:
        return ''
    code = result[0] if len(result) > 0 else 200
    content_type = result[1] if len(result) > 1 else 'application/octet-stream'
    body = result[2] if len(result) > 2 else ''
    header = result[3] if len(result) > 3 else None
    encoded = len(result) > 4 and result[4] == 1
    if isinstance(body, bytes):
        body = base64.b64encode(body).decode('ascii')
        encoded = True
    elif encoded and isinstance(body, str) and 'base64,' in body:
        body = body.split('base64,')[1]
    return dump({'code': code, 'type': content_type, 'body': body or '', 'header': header or {}, 'base64': 1 if encoded else 0})


def destroy(ru):
    ru.destroy()
