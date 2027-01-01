# 🚄 交大自由行 KMP (BJTU Self Service KMP Refreshed)

> 北京交通大学校园服务客户端 —— 让校园生活触手可及<br>
> 本仓库为 **Kotlin Multiplatform 重构版**（Android / iOS / macOS / Windows）。

[![KMP Release](https://img.shields.io/github/v/release/JasonZhang1225/BJTUselfService-KMP-Refreshed?include_prereleases&style=flat-square&label=KMP%20版本)](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases)
[![Android](https://img.shields.io/badge/Android-9.0%2B-brightgreen?style=flat-square&logo=android)](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases)
[![iOS](https://img.shields.io/badge/iOS-18.0%2B%20侧载-000000?style=flat-square&logo=apple)](docs/iOS-sign-guide.md)
[![macOS](https://img.shields.io/badge/macOS-12%2B%20Apple%20Silicon-000000?style=flat-square&logo=apple)](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases)
[![Windows](https://img.shields.io/badge/Windows-10%2F11%20x64-0078D4?style=flat-square)](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-Multiplatform%20%2B%20Compose-7F52FF?style=flat-square&logo=kotlin)](https://kotlinlang.org/docs/multiplatform.html)
[![License](https://img.shields.io/github/license/JasonZhang1225/BJTUselfService-KMP-Refreshed?style=flat-square)](LICENSE)

<p align="center">
  <a href="https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/"><b>🌐 官网与在线预览</b></a> ·
  <a href="https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases"><b>📦 GitHub 下载</b></a> ·
  <a href="https://gitee.com/zjg1225/BJTUselfService-KMP-Refreshed/releases"><b>🇨🇳 Gitee 国内镜像</b></a> ·
  <a href="docs/iOS-sign-guide.md"><b>📱 iOS 自签指南</b></a> ·
  <a href="docs/agent/remote-setup.md"><b>🤖 远程 AI 配置</b></a> ·
  <a href="docs/releases"><b>📋 版本说明</b></a>
</p>

<p align="center"><a href="https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/"><img src="docs/images/promo.jpg" alt="交大自由行 KMP：北京交通大学校园服务，一个 App 多端同步；Material 3 Expressive 界面、自习室 2D 选座、15 套莫奈情绪画布、智能课程表、作业聚合、成绩分析、校内邮箱，更多功能不止于此" width="100%"></a></p>

## 📖 项目简介

**交大自由行KMP** 是一款专为北京交通大学师生打造的校园服务应用。通过自动登录统一身份认证（MIS）及常用教学站点，将课程表、作业管理、成绩查询、考试安排、课程回放、校内邮箱与图书借阅等功能整合到简洁直观的界面中。

登录页解析、SM2 密码加密与校园数据解析均在**本地设备完成，校园账号密码不会上传至第三方服务器**。

本项目以原版 [HFDLYS/BJTUselfService](https://github.com/HFDLYS/BJTUselfService) `v1.7.1` 安卓版为迁移基线，基于 **Kotlin Multiplatform + Compose Multiplatform** 重构并独立迭代（不再与上游同步）。相对迁移基线，KMP 版主要演进包括：

- **四端体验与焕新外观**：Android / iOS / macOS / Windows 共享核心业务与界面，引入 Material 3 Expressive、15 套莫奈配色及 iOS 原生液态玻璃导航
- **四源作业聚合**：课程平台、物理在线、CITEL（书面作业 + 编程练习）与手动作业统一汇总为「作业」入口，支持截止提醒与忽略管理
- **实验、回放与借阅**：接入物理实验与演示实验课表、双画面同步课程回放（电脑端支持下载与并排合成）以及图书馆借阅与续借
- **桌面小组件与实时提醒**：提供三种桌面课表小组件，支持 iOS 灵动岛 / 锁屏实时活动（含 Apple Watch）与 Android 16+ 实时动态
- **AI 助手与跨设备同步**：支持本地 CLI + Skill 接入 AI 编码工具，或配对私人 ChatGPT Site 远程查询并同步手动作业、作业忽略状态与回放进度
- **首页小花与灵活导航**：提供课前、上课与空闲场景的首页小花台词陪伴（支持自定义 AI），配备「应用」中心与可自定义底栏

## 📥 下载与支持平台

安装包可通过 **[官方网站（自动识别当前设备）](https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/#download)**、**[GitHub Releases](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases)** 或校园网访问更顺畅的 **[Gitee 国内镜像](https://gitee.com/zjg1225/BJTUselfService-KMP-Refreshed/releases)** 获取。

| 平台 | 安装包 | 系统要求 | 安装与更新说明 |
| --- | --- | --- | --- |
| **Android** | `arm64-v8a` `.apk` | Android 9.0+ | 包名 `team.bjtuss.bjtuselfservice.kmp`，可与原版共存；支持覆盖升级与应用内双源更新。 |
| **iOS** | 未签名 `.ipa` | iOS 18.0+ | 需使用 SideStore 等工具自签侧载，**签名时须保留小组件扩展**（否则小组件无法读取课表），详见 [iOS 自签与安装指南](docs/iOS-sign-guide.md)。 |
| **macOS** | `arm64` `.dmg` | macOS 12+（仅 Apple Silicon） | ad-hoc 签名、未经公证；支持应用内下载更新。 |
| **Windows** | `x64` `*-Setup.exe` | Windows 10 / 11（64 位） | 下载 x64 `*-Setup.exe`；旧版首次升级请点「前往发布页」，或直接到 GitHub / Gitee 发行版页面下载。请勿先卸载旧版，以免丢失本地数据。 |

- **macOS 首次打开提示**：若因未公证被系统拦截，将应用拖入「应用程序」后可在终端执行以下命令解除隔离属性：
  ```bash
  sudo xattr -r -d com.apple.quarantine "/Applications/交大自由行 KMP.app"
  ```
- **其他平台或架构**：可参考下方「[从源码快速开始](#-从源码快速开始)」自行编译打包。

## ✨ 现有功能

### 🏠 首页与日程

- **今日安排** — 查看当前课程、下一节课、实验与考试。未完成的日程排在前面，首页还会列出最近同步时发现的变化。
- **48 小时提醒** — 按截止时间列出即将到期的作业，单独提醒即将结束折扣的 CITEL 作业。图书到期和逾期也会在首页提示。
- **首页小花** — 在课前、上课与空闲时展示应景台词，轻点即可切换并触发花瓣动效。在「设置 → 课程体验」中可以关闭台词，或接入自己的 AI 服务并自定义提示词；离线时使用缓存或内置台词。

### 📚 课表、考试与成绩

- **课程表** — 支持本科生和研究生课表，可按周查看、跳到指定日期或切换本学期课表与选课课表。教学周随校历调整，逸夫教学楼和思源西楼第二节课可按错峰时间（10:30–12:20）显示。
- **实验安排** — 同步物理实验选课和演示实验预约，在首页和课表里一起查看。
- **考试与日历** — 查看考试时间、地点和变动。可将单场考试或整学期课表导出为 `.ics` 文件，课表可包含两类实验。iOS 和 macOS 还可直接导入系统日历。
- **跨时区显示** — 作业截止时间、考试和上课时间随设备时区换算，课表仍按北京时间的星期和节次排列。
- **成绩分析** — 按学年、课程性质筛选和排序，查看成绩、学分与绩点，勾选课程实时计算加权均分。支持下载中英文成绩单。

### 📝 作业管理

「作业」默认汇总以下四类任务。可跨课程搜索，按截止日期和提交状态筛选，或在「设置 → 课程体验」关闭作业聚合，分别查看各来源。

| 来源 | 可以做什么 |
| --- | --- |
| **课程平台** | 查看作业要求、下载老师的附件、上传并提交作业。 |
| **物理在线** | 查看作业安排、批改结果和评语，先保存文件，再确认提交。 |
| **CITEL** | 提交书面报告或编程代码，查看折扣时间、倍率与评测结果。可批量缓存编程题面和公开样例，导出为 Markdown 或文件夹。 |
| **手动作业** | 记下老师在课堂或群里布置的任务，设置课程和截止时间，随时编辑或标记完成。关闭聚合后从「应用 → 手动作业」进入。 |

对不需要提醒的学校作业，可通过长按、右键、手机左滑或在详情中选择**忽略**移出首页提醒，之后可从列表末尾的「已忽略」分组恢复。忽略仅保存在你自己的设备与同步状态中，不会改变学校记录的提交状态。

### 🎬 课件与课程回放

- **课件下载** — 单独保存文件，或按文件夹、整门课批量导出，下载时可查看进度。
- **课程回放** — 在「应用 → 课程回放」选择课程和课节。从教师、屏幕和课件画面中最多选两路同步播放，可切换声音来源、调整倍速，下次打开时从上次的进度继续观看。
- **手机端** — Android 和 iOS 仅支持在线播放，可横滑定位、长按加速，全屏时可调节亮度和音量。
- **电脑端** — Windows 和 macOS 支持键盘方向键长按快进等键鼠控制，还可下载录像，分开保存或合成为左右并排的 MP4，下载支持暂停和继续。

### 🏫 校园服务

- **教室查询** — 按节次找空闲教室，查看教务系统的占用安排和第三方提供的人数估计。
- **图书馆** — 查看当前借阅和借阅历史，支持单本或批量续借。
- **校内邮箱** — 首页查看未读数量，收发和回复邮件，查看或保存附件，也可在浏览器中打开邮件。
- **校园卡与校园网** — 扫码进入完美校园小程序或校园网缴费页面。Android 还可直接打开完美校园 App。
- **校历** — 从「应用」打开学校公众号发布的校历。

### 🔐 登录与离线查看

- **统一身份认证（MIS）** — 支持记住密码和自动登录。iOS 和 macOS 可从系统「密码」自动填充。学校要求验证码时可刷新图片并手动输入，自动登录失败后不会重复提交密码。
- **独立平台账号** — 登录后可按引导分别配置物理实验、演示实验、物理在线和 CITEL。**物理实验、演示实验和物理在线需要校园网。**
- **离线查看** — 启动时先显示本机已保存的课表、作业、考试和成绩，联网后再更新。MIS 登录失效时，已单独配置的平台仍可在网络可用时同步。

### 🤖 AI 助手与跨设备同步

- **本地 AI 助手** — 在电脑上通过命令行工具和 Skill 接入 Codex、Claude Code 或 WorkBuddy，查询本机缓存的课表、作业、考试、成绩和邮件，下载老师的附件。只有你明确要求时，助手才会提交课程平台作业。
- **ChatGPT 插件** — [搭建私人 Site 并配对设备](docs/agent/remote-setup.md) 后，选择允许上传的数据。手机在应用刷新后同步，电脑还可在后台定时同步。在 ChatGPT 中可查询已同步的课表、考试、成绩、邮件、作业详情和附件。
- **跨设备同步** — 将设备配对到同一个私人 Site 并开启相应权限，即可同步手动作业及其完成状态、学校作业的忽略标记和课程回放进度。旧版 Site 需[升级到 2.0.4 模板](multiplatform/remote-site-template/UPGRADE.md)。数据总览页可查看各设备的同步时间和失败原因。

### 📱 小组件与实时提醒

- **Android 和 iOS** — 桌面可添加「临近课程」「今日课程」「本周课表」三种小组件，支持浅色和深色模式。可在首页课程卡片上调整实时提醒的提前时间。
- **iOS** — 通过锁屏实时活动、灵动岛和 Apple Watch 智能叠放查看课程进度。
- **Android 16 及以上** — 支持课程实时动态（Live Updates），展示样式随系统而异。

### ⚙️ 个性化与应用管理

- **外观与导航** — 采用 Material 3 Expressive 设计，浅色与深色模式跟随系统切换。在「设置 → 外观」中可选 15 组莫奈预设配色，支持动态取色的 Android 设备还可使用壁纸配色。常用功能可固定到底栏，「应用」页保留全部入口。
- **空间管理** — 在「设置 → 本地数据与会话 → 空间占用」查看应用、数据和缓存占用，按需清理缓存。
- **电脑端操作** — 支持开机启动、静默启动和后台运行。可将文件拖入上传窗口交作业，Windows 还可在关闭窗口时收进系统托盘。
- **版本更新** — 非登陆状态也能检查更新，可选 GitHub、Gitee 或自动切换。Android、Windows 和 macOS 安装版试行应用内下载安装，iOS 需下载新版 IPA 并[自行签名安装](docs/iOS-sign-guide.md)。在「应用 → 更新日志」可离线查看各版本变化。

## 🔒 隐私与安全

- ✅ **本地直连与加密**：SSO 登录页面解析与 SM2 密码加密均在客户端本地完成；验证码在本地展示并手动输入，直接与学校服务器通信
- ✅ **系统级凭据保护**：校园账号密码仅保存在本地设备，分别由 Android Keystore、Apple Keychain 与 Windows DPAPI 加密托管
- ✅ **桌面离线缓存加密**：macOS 与 Windows 的离线缓存敏感字段采用系统密钥保护的 AES-256-GCM 加密
- ✅ **外部服务边界清晰**：版本更新检查、首页小花共享台词拉取与教室人数估计不携带任何校园账号凭据；跨设备同步与 ChatGPT 远程查询仅在你主动配对私人 Site 并勾选授权数据后上传至你自己的实例；自定义小花 AI 仅在你自行配置模型密钥后请求所选服务商

### 🗑️ 卸载与本地数据清理

- **Android / iOS**：卸载即清除应用私有数据；缓存数据库已设置不随 iCloud/iTunes 备份上云。

- **Windows**：新版卸载后保留本地缓存和加密凭据。如需删除个人数据，请先在应用内清除全部本地数据，再卸载。旧版整机安装请直接运行新版 Setup.exe 迁移。

- **macOS**：拖拽删除 `.app` **不会清除用户数据**。卸载前请在应用内「设置 → 本地数据与会话 → 清除全部本地数据」执行全量清理；如已删除应用，可手动删除：

  - `~/Library/Application Support/BJTUselfServiceKMP/`（AES-256-GCM 加密离线缓存）
  - 「钥匙串访问」中服务名为 `team.bjtuss.bjtuselfservice.kmp.secrets` 的条目（登录凭据、缓存密钥、物理实验账号等合并为一条）
  - 旧版分条名称 `team.bjtuss.bjtuselfservice.kmp.credentials`、`…cache-key`、`…physicslab` 会在新版首次成功读取后迁入上一条并删除
  - `~/Library/Preferences/` 下 `team/bjtuss/bjtuselfservice` 相关的偏好文件（记住密码标记）

本项目经过了多轮专门的安全审计与修复，使用不低于 GLM5.3 和 GPT Sol 5.6 的前沿模型。安全审查和修复文档记录见 [安全文档](docs/security)。

## 🏗️ 技术架构

[原安卓工程](https://github.com/HFDLYS/BJTUselfService)已于 1.8.6 从本仓库移除，完整快照存档在标签 [`archive/legacy-android-and-captcha-model`](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/tree/archive/legacy-android-and-captcha-model)；技术栈为 Jetpack Compose + Material 3、Dagger Hilt、Room、OkHttp3 + Jsoup、Bouncy Castle (SM2)。原版后续的架构与依赖见[原版 README](https://github.com/HFDLYS/BJTUselfService#readme)。

**目前项目**的核心代码位于 [`multiplatform/`](multiplatform/)，为 Android、iOS、macOS 和 Windows 共享业务逻辑与大部分界面；配套的私人远程查询与跨设备同步模板位于 [`multiplatform/remote-site-template/`](multiplatform/remote-site-template/)，首页小花共享台词服务位于 [`cloudflare/flower-quotes-worker/`](cloudflare/flower-quotes-worker/)，文档索引见 [`docs/README.md`](docs/README.md)。

| 组成部分 | 主要职责 |
| --- | --- |
| **用户界面** | 使用 Compose Multiplatform 共享页面和应用框架，各端适配原生导航与交互。 |
| **业务逻辑** | 在 `shared` 模块中统一定义领域模型、业务规则、数据仓库和登录协议。 |
| **网络与解析** | Ktor 通过各平台的网络引擎发送请求，Ksoup 解析 HTML 页面。 |
| **本地存储** | SQLDelight 缓存业务数据，登录凭据由各平台的 Keystore、Keychain 或 DPAPI 保护。 |

### 主要依赖（KMP）

| 类别   | 技术                                            |
| ---- | --------------------------------------------- |
| UI   | Compose Multiplatform + Material 3            |
| 网络   | Ktor                                          |
| 本地缓存 | SQLDelight                                    |
| HTML 解析 | Ksoup                                       |
| 序列化  | kotlinx.serialization                         |
| 凭据   | Android Keystore / Apple Keychain / Windows DPAPI |
| 宿主   | androidApp · iosApp · desktopApp · windowsApp |

## 🚀 从源码快速开始

### 环境要求

- **JDK**：Gradle 与桌面打包共用一份 [JetBrains Runtime SDK 25.0.5.1-b635.117](https://github.com/JetBrains/JetBrainsRuntime/releases/tag/jbr-release-25.0.5.1b635.117)。下载对应架构的 `jbrsdk`（含 `javac` 和 `jpackage`），将 `JAVA_HOME` 与 IDE 的 Gradle JDK 指向同一目录。Windows 自定义标题栏需要 JBR，macOS 启动器要求 JDK 25。Android Studio 自带运行时仅供 IDE 使用。
- **构建工具**：只用项目 Wrapper（Gradle 9.9.4）。[版本目录](multiplatform/gradle/libs.versions.toml) 固定 AGP 9.5.3、Kotlin 2.5.0、Compose Multiplatform 与 Material 3 1.13.0。站点测试使用 [Node.js 版本文件](.node-version)。
- **Android SDK**：通过 `ANDROID_HOME` 或 `multiplatform/local.properties` 的 `sdk.dir` 定位。安装 `platforms;android-37.2` 与 `build-tools;37.0.0`。应用 `targetSdk 35`、`minSdk 28`（Android 9.0）。
- **macOS / iOS 工具链**：Apple Silicon Mac + Xcode 27.2，iOS 最低部署版本 18.0。详见 [macOS 启动器](docs/build/macos-sdk-launcher.md)。
- **Windows 打包工具**：Windows 10/11 x64 + WiX Toolset 3.x（用于生成 `.msi`）；可选安装 Visual Studio C++ 生成工具以编译回放并排合成器（未安装时自动跳过，分开保存两路视频）

### 构建与运行（KMP）

所有 Gradle 命令均在 `multiplatform/` 目录下执行（Windows PowerShell / CMD 请将 `./gradlew` 替换为 `.\gradlew.bat`）：

```bash
# 1. 克隆仓库并进入 KMP 工程目录
git clone https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed.git
cd BJTUselfService-KMP-Refreshed/multiplatform
chmod +x gradlew

# 2. 运行共享模块单元测试
./gradlew :shared:desktopTest

# 3. 桌面端直接从源码启动调试（macOS / Windows）
./gradlew :desktopApp:run
./gradlew :windowsApp:run

# 4. Android Debug APK（本地签名说明见下方提示）
./gradlew :androidApp:assembleDebug

# 5. macOS DMG（需在 Apple Silicon Mac 上执行）
./gradlew :desktopApp:packageDmg

# 6. Windows Setup.exe（需在 Windows x64 上执行）
./gradlew :windowsApp:packageWindowsSetup

# 7. iOS 未签名构建（打包自签侧载 IPA 的完整步骤见 .github/workflows/kmp-package.yml）
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Release \
  -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
```

> **本地构建提示**：
> - **Android 签名**：工程默认校验统一签名配置以支持覆盖安装。本机无正式上传密钥时，可将环境变量 `BJTU_ANDROID_KEYSTORE` 指向 `~/.android/debug.keystore`，并将 `BJTU_ANDROID_STORE_PASSWORD`、`BJTU_ANDROID_KEY_PASSWORD` 设为 `android`、`BJTU_ANDROID_KEY_ALIAS` 设为 `androiddebugkey`（x86_64 模拟器可另设 `BJTU_ANDROID_ABIS=x86_64`）。
> - **打包 JDK**：默认使用 `JAVA_HOME`，未设置时使用 Gradle JVM。需要覆盖时，Windows 按环境变量、用户 Gradle 属性的顺序读取 `WINDOWS_PACKAGE_JAVA_HOME`，macOS 读取环境变量 `DESKTOP_PACKAGE_JAVA_HOME`。用 `./gradlew --version` 和 `jpackage --version` 核对。

### 仓库与发布

- 官方网站与在线预览：[jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed](https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/)
- 本仓库与四端下载：[JasonZhang1225/BJTUselfService-KMP-Refreshed](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed)（安装包见 [Releases](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases)，各版本变更记录见 [docs/releases](docs/releases)）
- Gitee 国内镜像下载：[Gitee Releases](https://gitee.com/zjg1225/BJTUselfService-KMP-Refreshed/releases)
- 原版安卓仓库：[HFDLYS/BJTUselfService](https://github.com/HFDLYS/BJTUselfService)

## 🤝 贡献者

### KMP 版贡献者

| 贡献者 | 主要贡献 |
| --- | --- |
| [JasonZhang1225](https://github.com/JasonZhang1225) | 主导四端重构与发布、Material 3 Expressive 外观升级，适配新版统一身份认证，接入物理在线、物理实验和 CITEL。开发手动作业与跨设备同步、课程回放、课表小组件、课程实时提醒、首页小花、本地 AI 助手与 ChatGPT 插件。 |
| [B-Silva20](https://github.com/B-Silva20) | 开发图书馆借阅与续借、作业完成标记、CITEL 折扣提醒和作业列表回顶功能。新增 Android 应用内更新和校园账号配置引导，减少重复刷新。 |
| [LinYonghang](https://github.com/LinYonghang) | 新增作业日期筛选，让零点截止的作业按前一天 24:00 显示和筛选。 |

### 原版仓库贡献者

感谢 [HFDLYS](https://github.com/HFDLYS) 创建 [交大自由行 Android 原版](https://github.com/HFDLYS/BJTUselfService)，也感谢 [optsimauth](https://github.com/optsimauth) 开发 [AIO 社区版](https://github.com/optsimauth/BJTUselfServiceAIO)（KMP 版的首页课表、教室查询和可自定义底栏参考了 AIO 的设计）。以下名单与[原版仓库贡献者列表](https://github.com/HFDLYS/BJTUselfService#-贡献者)保持同步：

| 贡献者 | 主要贡献 |
| --- | --- |
| [optsimauth](https://github.com/optsimauth) | 重构了整个项目的架构，优化了代码结构，以及后续若干跟进。 |
| [guh0613](https://github.com/guh0613) | 提供自动构建与发布。 |
| [carolyn-sun](https://github.com/carolyn-sun) | 优化了工作流配置。 |
| [NAPH130](https://github.com/NAPH130) | 修复若干 bug。 |
| [B-Silva20](https://github.com/B-Silva20) | 提供了成绩自选课程计算；适配新版 SSO 统一身份认证登录。 |
| [wangxiaobo1747](https://github.com/wangxiaobo1747) | 提供了自定义壁纸和桌面课程表小组件。 |
| [Peterloses](https://github.com/Peterloses) | 优化底部导航、壁纸和玻璃态界面，改进课程表小组件。 |
| [Dontplay0112](https://github.com/Dontplay0112) | 修复研究生获取课表时崩溃的问题。 |
| [lsr0LSR](https://github.com/lsr0LSR) | 修复作业上传接口。 |
| [Vannnesa](https://github.com/Vannnesa) | 重构应用界面，实现原生邮箱与教室规划，新增课程高亮及过期考试样式。 |

也感谢每一位参与测试、反馈问题和提出建议的同学。更多贡献见 [提交记录](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/commits/main/) 和 [已合并的 PR](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/pulls?q=is%3Apr+is%3Amerged)。

## ⭐ Star 趋势

<a href="https://www.star-history.com/#JasonZhang1225/BJTUselfService-KMP-Refreshed&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=JasonZhang1225/BJTUselfService-KMP-Refreshed&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=JasonZhang1225/BJTUselfService-KMP-Refreshed&type=Date" />
    <img alt="GitHub Star 趋势：交大自由行 KMP 刷新版的 Star 历史曲线" src="https://api.star-history.com/svg?repos=JasonZhang1225/BJTUselfService-KMP-Refreshed&type=Date" width="100%" />
  </picture>
</a>
