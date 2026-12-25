# Android 小补丁

首个可接收补丁的版本必须先通过完整 APK 安装。只在 arm64、API 36 或 37 的非 Debug 版本上显示入口。原有的更新检查必须先找到更高版本、同一来源同一标签下的完整 APK，以及与当前基包标识匹配的唯一补丁和签名清单。用户可选择快速修复或完整安装。快速修复只改规则，保持应用版本号，下一次进程启动时加载。

## 适用范围

- 输入为 KMP package 保留的原始签名 APK，单个 classes.dex，默认 R8 和资源压缩。每个基包的标识含 versionCode、打包运行编号和尝试编号。不能用同一提交重编译的 APK 代替已分发文件。
- 只替换两个文件编出的两个类。`androidApp/src/main/java/team/bjtuss/bjtuselfservice/kmp/hotfix/HotfixRules.java` 负责 Android 版本文字和课表小组件文字行数估算。`shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/hotfix/AcademicRules.kt` 提供作业列表备用字段、已交附件选择器和成绩行是否计入加权的规则。老基包没有后一个类，必须先整包升级。常规构建共用业务逻辑，只有 Android 加载补丁。
- 保持签名稳定，函数不可内联，不要引用应用对象或混淆后的 Kotlin 运行库。生成器校验两个类、成员及引用白名单，仍需代码审核。独立工具使用项目 Kotlin 插件，单独为补丁编译单元选择 2.2 语言级别，兼容 SDK 36 D8 的元数据读取。每次修改 Kotlin 规则后先重跑 `cli`。
- 每次都将完整规则类编成 a.dex，基于原始 APK 生成累计补丁。Tinker 生成 classes.dex 的加载器移除差分，工具复核剩余类的结构。其他页面、资源、数据库、原生库、依赖或启动代码变化走完整 APK。
- 登录态、学校网络和共享更新版本判定沿用现有实现。补丁只读所选发布源的 HTTPS 附件。失败时可选完整下载。测试变体 `-PandroidHotfixTest=true` 另用 .hftest 包名和测试标识，只读本机文件，严禁分发。

## GitHub Actions

1. 先将此能力随基包发布并保留成功的 KMP package 运行 ID、签名 APK 和源码提交。过期的 artifact 无法下载。后续合入的累计差异仅允许上述规则文件和两个工作记录文件。
2. 在 main 手动运行 Android hotfix，填写 `base_run`（运行 URL 末尾数字）和 `release_tag`（目标版本，例如 v2.0.6）。需要自动生成时，将仓库变量 `ANDROID_HOTFIX_BASE_RUN`、`ANDROID_HOTFIX_TAG` 设置为相同内容，之后 main 上规则文件有变化就触发。移除变量即可停止自动生成。不同基包要分别生成。
3. 工作流检查同仓成功运行、祖先提交、改动范围、打包编号和 APK 签名。使用现有四个 BJTU_ANDROID 签名 Secrets，要求基包签名证书与 JAR 和清单签名证书一致且支持 RSA。重签名分发的 APK 不适用。只生成 Actions artifact，不创建标签、不发布。
4. 审核后由发布人员将 `android-<基包标识>-<序号>.patch` 和同名 `.manifest` 一起放到目标 Release，保留完整 APK。每个基包在一个 Release 只留一组。镜像需要一并上传两份文件。序号取 Android hotfix 工作流 run_number，重新运行同一 run 不会增加序号。替换已经下发的补丁须新开运行。

## 隔离在线演练

- 推送到 `feat/android-hotfix` 的相关源码改动触发 `android-hotfix-ci.yml`。只读仓库，在同一个临时 runner 中生成一次性 RSA 测试证书。用 `-PandroidHotfixCi=true` 构建独立包 `.hfci`，标识含 run_id、run_attempt 和 `_ci`，随后应用 `ci-example.diff` 并检查范围，用同一把密钥签名补丁和清单。私钥不归档。构建产物 `isolated-android-hotfix` 保留 7 天。
- 下载产物，核对来源提交、APK 签名与 signer.der、产物摘要和清单。仅把 `feed/` 内的 offer.txt、补丁、清单放到本仓库独立分支 `test-android-hotfix-assets` 下与清单首字段同名的目录。此分支不放 APK、私钥或用户数据。工作流本身无权推送。不同运行的测试包签名不同，不能覆盖已有同包名测试包。
- 安装一次隔离基包，手机从 GitHub Raw 或同仓 Contents API 获取索引。演练不创建 Release，不提供整包安装按钮。正式包只允许由真实 Release 完整安装包地址推导的附件，无法使用此测试源。两者共用 HTTPS 传输、验签、合成和启动加载。
- 示例为合成协议变化，未宣称学校采用新字段。按“快速修复”后冷启动，过滤隔离包的 `AcademicPatchCI` 日志。原字段始终通过，备用列表 `assignmentList` 与附件 `div.submittedFile` 从不识别变为可识别，三行模拟成绩 80、100、120 的平均分从 100 变为 90。重复索引不应再提示。发布渠道不得使用测试附件。

## 本地复核

在 multiplatform 下使用 JDK 21、Android SDK 36、build-tools 36.0.0、Python 3 和与基包一致的 BJTU_ANDROID_KEYSTORE、BJTU_ANDROID_KEY_ALIAS、BJTU_ANDROID_STORE_PASSWORD、BJTU_ANDROID_KEY_PASSWORD 环境变量。输出目录必须不存在。

```sh
./gradlew -p tools/android-hotfix cli
python3 -B -m unittest discover -s tools/android-hotfix -v
python3 -B tools/android-hotfix/generate.py --base /path/base.apk --build-id 508.1 \
  --tag v2.0.6 --sequence 1 --out /path/patch-output
```

本地可用 `--source` 指向临时规则样本，测试包另加 `--test`。CI 始终使用当前 main 的规则源码和正式包名，不接受外部源码路径。

## 验签和恢复

清单首行为 UTF-8 的 `id|package|versionCode|tag|filename|baseSha256|sequence|length|patchSha256`，以 LF 分隔，第二行为首行 SHA256withRSA 签名的 Base64 表示，无末尾换行。清单至多 4096 字节，补丁至多 2 MiB。客户端使用当前 APK 的唯一签名证书，验签、核对各字段与安装文件摘要，通过后写入私有目录并提交给 Tinker。Tinker 再校验补丁签名。

提交前持久记录序号。服务超时、进程中断或提交失败时同序号不再接受，使用更高序号或完整安装。加载后若同一补丁连续两次在应用初始化或首屏就绪前发生未捕获异常，下一次主进程启动隔离该补丁并回退基包。此保护不覆盖所有 ANR、原生崩溃、首屏之后的业务错误或强制停止。撤下发布附件不会删除已安装补丁，需下发恢复规则或新基包。
