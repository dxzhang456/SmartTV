# Smart影视

> 本文件由 `scripts/gen_readme.py` 自动生成，请勿手工编辑；
> 修改功能说明请改脚本里的 `FEATURES`，版本与安装包信息会自动读取项目。

- 版本：**1.0.3**（versionCode 735）
- 包名：`com.smarttv.tv`
- SDK：minSdk 23 · targetSdk 37 · compileSdk 37
- 端：电视端（leanback）与手机端（mobile）

## 简介

**Smart影视** 是基于 FongMi / CatVod 生态维护的 Android 影音播放器壳子，同一套代码产出电视端与手机端安装包。本仓库只提供播放器与配套工具能力，不内置、不维护、不分发任何内容源，节目源与配置由使用者自行准备。

## 功能

### 播放内核

- EXO（默认）、IJK、MPV 三套内核，可在播放器内切换；完整版带 MPV，精简版去掉 MPV 与 Python 运行时
- 点播 / 直播双模式，支持硬解、软解与码流信息展示
- 倍速播放、逐帧、画面比例、音轨与字幕轨切换
- 外挂字幕（含在线搜索与本地字体）、弹幕、歌词与 LUT 色彩预设

### 首页与站点

- WebHome 自定义首页：用本地或远端网页做首页，支持 Web 扩展注入
- 站点健康检查、分类筛选、搜索聚合
- 配置源导入（JSON / JAR），支持多配置与快速切换

### 数据与同步

- Git 云盘：对接 GitHub / CNB 仓库，浏览、上传、下载配置与备份
- 局域网设备发现与一键同步、观看记录同步
- 播放回放同步与 Webhook 上报

### 网络与安全

- Shell 代理与自定义 CSP 规则
- 关键端点强制 HTTPS，本地服务与局域网访问分离校验
- 播放性能诊断、网络诊断面板，便于排查卡顿与丢包

### 界面

- 深藏青（Smart）主题，低饱和分层配色，长看不刺眼
- 中 / 繁 / 英三语，首次启动跟随系统语言
- UI 缩放跟随系统或手动档位，适配不同电视与盒子

## 安装包

| 文件 | 目录 | 大小 | SHA-256（前 16 位） |
| --- | --- | --- | --- |
| `Smart影视-1.0.3-full-arm64-api23.apk` | `smarttv-api23` | 74.0 MB | `74513d5aa2d61af7` |
| `Smart影视-1.0.3-full-armv7-api23.apk` | `smarttv-api23` | 73.1 MB | `c330ac623cfe6cdf` |
| `Smart影视-1.0.3-lite-arm64-api23.apk` | `smarttv-api23` | 50.1 MB | `d45d551e06519abd` |

完整版带 MPV 内核；精简版体积更小，仅保留 EXO / IJK。不确定设备架构时优先选 full-armv7（兼容面最广）。

## 构建

```bash
# 电视端完整版（arm64）
./gradlew :app:assembleLeanbackFullArm64_v8aDebug

# 电视端精简版（arm64）
./gradlew :app:assembleLeanbackLiteArm64_v8aDebug

# 手机端通用包
./gradlew :app:assembleMobileFullUniversalDebug
```

产物位于 `app/build/outputs/apk/<变体>/debug/`。
若 `./gradlew` 下载不完整，可用本机 Gradle 直接执行同名任务。

## 模块

- `:app`
- `:catvod`
- `:quickjs`
- `:pymod`
- `:pymodtest`

## 主题配色

取自应用图标，低饱和深藏青分层配色，定义在 `app/src/main/res/values/colors.xml`。

| 用途 | 色值 | 令牌 |
| --- | --- | --- |
| 窗口底色 | `#0B1622` | `smart_bg` |
| 卡片 / 对话框 | `#131F2E` | `smart_surface` |
| 次级面板 | `#182636` | `smart_surface_raised` |
| 高亮 / 聚焦 | `#1F3144` | `smart_surface_high` |
| 输入框底 | `#15222F` | `smart_field_bg` |
| 描边 | `#28394C` | `smart_stroke` |
| 浅描边 | `#1D2B3A` | `smart_stroke_soft` |
| 强调色 | `#3C7FBF` | `smart_accent` |
| 强调文字 / 链接 | `#8CB7E6` | `smart_accent_text` |
| 正文 | `#E8EEF6` | `smart_text_primary` |
| 次要文字 | `#A3B3C6` | `smart_text_secondary` |
| 提示文字 | `#74879C` | `smart_text_hint` |
| 警示 | `#C04850` | `smart_danger` |
| 成功 | `#7FC29B` | `smart_success_text` |
| 警告 | `#D8B072` | `smart_warning_text` |

## 语言

支持简体中文、繁体中文、英文。首次启动跟随系统语言，用户手动选择后以选择为准（设置 → 显示 → 语言）。

## 重新生成本文件

```bash
python scripts/gen_readme.py
```

## 免责声明

本项目仅供技术学习与自用，不提供、不推荐、不代发布任何内容源与接口；请自行确认所用内容源的合法性，并遵守当地法律法规。
