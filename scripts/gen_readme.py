#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""自动生成 README.md。

数据全部取自仓库本身（app/build.gradle、libs.versions.toml、strings.xml、
colors.xml、settings.gradle、Release/ 下的安装包），改完代码/发新包后重新执行即可：

    python scripts/gen_readme.py

注意：本脚本会覆盖仓库根目录的 README.md。
"""

from __future__ import annotations

import hashlib
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
README = ROOT / "README.md"
RELEASE_DIR = ROOT / "Release"

# 能力清单：随功能变化在此维护（正文不手工改 README）
FEATURES = {
    "播放内核": [
        "EXO（默认）、IJK、MPV 三套内核，可在播放器内切换；完整版带 MPV，精简版去掉 MPV 与 Python 运行时",
        "点播 / 直播双模式，支持硬解、软解与码流信息展示",
        "倍速播放、逐帧、画面比例、音轨与字幕轨切换",
        "外挂字幕（含在线搜索与本地字体）、弹幕、歌词与 LUT 色彩预设",
    ],
    "首页与站点": [
        "WebHome 自定义首页：用本地或远端网页做首页，支持 Web 扩展注入",
        "站点健康检查、分类筛选、搜索聚合",
        "配置源导入（JSON / JAR），支持多配置与快速切换",
    ],
    "数据与同步": [
        "Git 云盘：对接 GitHub / CNB 仓库，浏览、上传、下载配置与备份",
        "局域网设备发现与一键同步、观看记录同步",
        "播放回放同步与 Webhook 上报",
    ],
    "网络与安全": [
        "Shell 代理与自定义 CSP 规则",
        "关键端点强制 HTTPS，本地服务与局域网访问分离校验",
        "播放性能诊断、网络诊断面板，便于排查卡顿与丢包",
    ],
    "界面": [
        "深藏青（Smart）主题，低饱和分层配色，长看不刺眼",
        "中 / 繁 / 英三语，首次启动跟随系统语言",
        "UI 缩放跟随系统或手动档位，适配不同电视与盒子",
    ],
}

PALETTE_LABELS = {
    "smart_bg": "窗口底色",
    "smart_surface": "卡片 / 对话框",
    "smart_surface_raised": "次级面板",
    "smart_surface_high": "高亮 / 聚焦",
    "smart_field_bg": "输入框底",
    "smart_stroke": "描边",
    "smart_stroke_soft": "浅描边",
    "smart_accent": "强调色",
    "smart_accent_text": "强调文字 / 链接",
    "smart_text_primary": "正文",
    "smart_text_secondary": "次要文字",
    "smart_text_hint": "提示文字",
    "smart_danger": "警示",
    "smart_success_text": "成功",
    "smart_warning_text": "警告",
}


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def gradle_value(name: str, default: str = "") -> str:
    text = read(ROOT / "app/build.gradle")
    m = re.search(rf'{name}\s+"?([^"\n]+)"?', text)
    return m.group(1).strip() if m else default


def version_prop(key: str) -> str:
    text = read(ROOT / "gradle/libs.versions.toml")
    m = re.search(rf'^{key}\s*=\s*"([^"]+)"', text, re.M)
    return m.group(1) if m else ""


def app_name() -> str:
    text = read(ROOT / "app/src/main/res/values/strings.xml")
    m = re.search(r'<string name="app_name">([^<]+)</string>', text)
    return m.group(1) if m else "App"


def palette() -> list[tuple[str, str, str]]:
    text = read(ROOT / "app/src/main/res/values/colors.xml")
    rows = []
    for key, label in PALETTE_LABELS.items():
        m = re.search(rf'<color name="{key}">(#[0-9A-Fa-f]{{6,8}})</color>', text)
        if m:
            rows.append((label, m.group(1), key))
    return rows


def modules() -> list[str]:
    text = read(ROOT / "settings.gradle")
    return [m for m in re.findall(r"include\s+':([^']+)'", text)]


def apks() -> list[dict]:
    items = []
    if not RELEASE_DIR.exists():
        return items
    for path in sorted(RELEASE_DIR.rglob("*.apk")):
        data = path.read_bytes()
        items.append({
            "name": path.name,
            "dir": path.parent.name,
            "size": len(data) / 1024 / 1024,
            "sha": hashlib.sha256(data).hexdigest()[:16],
        })
    return items


def main() -> None:
    name = app_name()
    pkg = gradle_value("applicationId", "com.smarttv.tv")
    version = gradle_value("versionName", "1.0.0")
    code = gradle_value("versionCode", "1")
    min_sdk, target_sdk, compile_sdk = version_prop("minSdk"), version_prop("targetSdk"), version_prop("compileSdk")

    lines: list[str] = []
    add = lines.append

    add(f"# {name}")
    add("")
    add("> 本文件由 `scripts/gen_readme.py` 自动生成，请勿手工编辑；")
    add("> 修改功能说明请改脚本里的 `FEATURES`，版本与安装包信息会自动读取项目。")
    add("")
    add(f"- 版本：**{version}**（versionCode {code}）")
    add(f"- 包名：`{pkg}`")
    add(f"- SDK：minSdk {min_sdk} · targetSdk {target_sdk} · compileSdk {compile_sdk}")
    add("- 端：电视端（leanback）与手机端（mobile）")
    add("")
    add("## 简介")
    add("")
    add(f"**{name}** 是基于 FongMi / CatVod 生态维护的 Android 影音播放器壳子，"
        "同一套代码产出电视端与手机端安装包。本仓库只提供播放器与配套工具能力，"
        "不内置、不维护、不分发任何内容源，节目源与配置由使用者自行准备。")
    add("")
    add("## 功能")
    add("")
    for group, items in FEATURES.items():
        add(f"### {group}")
        add("")
        for item in items:
            add(f"- {item}")
        add("")

    apk_list = apks()
    if apk_list:
        add("## 安装包")
        add("")
        add("| 文件 | 目录 | 大小 | SHA-256（前 16 位） |")
        add("| --- | --- | --- | --- |")
        for item in apk_list:
            add(f"| `{item['name']}` | `{item['dir']}` | {item['size']:.1f} MB | `{item['sha']}` |")
        add("")
        add("完整版带 MPV 内核；精简版体积更小，仅保留 EXO / IJK。"
            "不确定设备架构时优先选 full-armv7（兼容面最广）。")
        add("")

    add("## 构建")
    add("")
    add("```bash")
    add("# 电视端完整版（arm64）")
    add("./gradlew :app:assembleLeanbackFullArm64_v8aDebug")
    add("")
    add("# 电视端精简版（arm64）")
    add("./gradlew :app:assembleLeanbackLiteArm64_v8aDebug")
    add("")
    add("# 手机端通用包")
    add("./gradlew :app:assembleMobileFullUniversalDebug")
    add("```")
    add("")
    add("产物位于 `app/build/outputs/apk/<变体>/debug/`。")
    add("若 `./gradlew` 下载不完整，可用本机 Gradle 直接执行同名任务。")
    add("")

    add("## 模块")
    add("")
    for mod in modules():
        add(f"- `:{mod}`")
    add("")

    rows = palette()
    if rows:
        add("## 主题配色")
        add("")
        add("取自应用图标，低饱和深藏青分层配色，定义在 `app/src/main/res/values/colors.xml`。")
        add("")
        add("| 用途 | 色值 | 令牌 |")
        add("| --- | --- | --- |")
        for label, value, key in rows:
            add(f"| {label} | `{value}` | `{key}` |")
        add("")

    add("## 语言")
    add("")
    add("支持简体中文、繁体中文、英文。首次启动跟随系统语言，"
        "用户手动选择后以选择为准（设置 → 显示 → 语言）。")
    add("")
    add("## 重新生成本文件")
    add("")
    add("```bash")
    add("python scripts/gen_readme.py")
    add("```")
    add("")
    add("## 免责声明")
    add("")
    add("本项目仅供技术学习与自用，不提供、不推荐、不代发布任何内容源与接口；"
        "请自行确认所用内容源的合法性，并遵守当地法律法规。")
    add("")

    README.write_text("\n".join(lines), encoding="utf-8")
    print(f"已生成 {README}（{len(lines)} 行）")


if __name__ == "__main__":
    main()
