# 双更新源

## 检查版本

设置 → 版本与项目 → 更新源可以选择自动、GitHub 或 Gitee。自动模式先尝试 GitHub（5 秒），失败后尝试 Gitee（8 秒）。手动选择来源只影响检查版本时的请求。检查使用独立公开客户端，不发送学校会话。

GitHub 取首个非草稿版本。Gitee 只识别带 `<!-- bjtu-mirror-ready:v1 -->` 标记的完整发行版，须同时有 APK、IPA、DMG 和 `-Setup.exe` 的稳定地址。检查时会保留已知最高版本，避免切换到尚未同步的镜像时误判。Windows 还支持同版本下更高构建号的热更新。

## 下载安装包

Windows、macOS、Android 应用内下载使用同一标签、同名的 GitHub Release 资产作为完整包校验依据。首选站点下载失败时仍能换站，镜像提供的文件必须通过 GitHub 记录的 SHA-256 校验。有发布大小时还需核对长度。如果从 Gitee 发现版本，下载前需要额外访问 GitHub 的公开元数据接口。无法取得有效摘要时会停止应用内下载，可以稍后重试或打开发布页。

Windows 启动 Setup 前会重新核对文件内容，安装监控脚本也会在持有只读句柄时核对摘要。增量更新 ZIP 仍使用原有签名清单。Android 在交给系统安装前会复核文件、包名和版本。应用重启后需要联网向 GitHub 重新获取摘要，暂时无法联网时保留下载文件。macOS 暂存和安装前使用系统 codesign 验证包完整性，保留隔离属性。完整包目前依赖 GitHub 发布记录，独立签名清单和操作系统发布者验证仍待完善。iOS 仍通过发布页下载并自行签名。

## 历史镜像验收记录

以下记录只适用于旧版本测试环境。当前版本断开 GitHub 后仍可查到镜像信息，完整包的应用内下载需要取得上述校验依据。

按所有者授权创建 `v2.0.0-gitee-test`，仅用于阻断 GitHub 后验证回退与下载，Gitee 标为预发行版，测试后由所有者删除。标签标识测试目标，不代表安装包内部版本升级为 2.0。该固定 `-gitee-test` 后缀或带 `<!-- bjtu-mirror-test:v1 -->` 的 Gitee 预发行版（支持改名为 `v2.0.0`）不写入已知最高发行版，以免删除后影响后续 1.x 正常更新；普通发行版的防回退记录照常持久化。

先安装功能分支产物（旧 App 没有双源选择），在设置选“自动选择”，阻断 `api.github.com` 后手动检查，约 5 秒后应显示 Gitee 2.0 测试条目，“下载安装包”打开 Gitee 对应平台直链。再选“Gitee”验证不等待 GitHub；选“GitHub”应检查失败。下载内容须与 Actions 原始产物哈希一致。测试不能证明 SideStore 重签/真机安装、Windows 实机运行、所有运营商或未来 Gitee 匿名策略。

回退：撤回本 PR；旧设置键会被旧代码忽略。Gitee 镜像配置及上传限制见 PR1 的 `docs/build/gitee-mirror.md`。

## 本地验证

在 `multiplatform/` 使用 Android Studio JBR 21，桌面打包 runtime 为 Temurin 25：

```sh
./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64
./gradlew :desktopApp:createDistributable
```

`--update-source-smoke [--narrow]` 为无网络、无账号、无持久化的桌面界面验证入口，覆盖源选择、加载、失败、正常更新和落后镜像提示。真实源回退和下载另行验收，不以 fixture 通过代替。
