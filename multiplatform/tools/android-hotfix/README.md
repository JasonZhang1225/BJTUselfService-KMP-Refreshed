# Android 小补丁

首次使用前，必须安装包含 Tinker 和业务规则入口的完整 APK。仅 arm64、API 36 或 37 的非 Debug 版本提供快速修复入口。发布标签必须高于已安装 APK 的版本，同一来源、同一标签下必须有完整 APK 和匹配当前基包标识的附件。客户端只考虑该基包的最高序号，拒绝缺件、重名、跨源拼接、同序号混用补丁和撤回，以及已经处理的序号。

## 版本显示和更新判断

登录页、设置、检查更新和更新日志共用当前进程实际加载的版本。Android 系统应用信息始终显示已安装 APK 的版本。以基包 2.0.5 为例，以下操作按顺序执行。

| 操作 | 应用内版本 | 系统版本 |
| --- | --- | --- |
| 下载并合成 v2.0.5Hotfix1，尚未重启 | 2.0.5 | 2.0.5 |
| 冷启动加载成功 | 2.0.5Hotfix1 | 2.0.5 |
| 收到损坏的 v2.0.6 补丁，验签或摘要校验失败 | 2.0.5Hotfix1 | 2.0.5 |
| 收到有效的 v2.0.6 累计补丁，冷启动加载成功 | 2.0.6 | 2.0.5 |
| 确认签名撤回，冷启动恢复基包 | 2.0.5 | 2.0.5 |
| 安装同签名的 2.0.6 完整 APK | 2.0.6 | 2.0.6 |

已生效的标签不会重复触发自动提示。手动检查仍可下载同版本完整 APK。同标签下更高序号的修复或撤回仍会提示。Hotfix 序号按数字比较，例如 Hotfix10 晚于 Hotfix2。发布标签中的数字与用于防重放的工作流序号分别处理。

撤回已生效的补丁时，请在该补丁的原发布标签下追加更高序号的签名撤回文件。即使已发布新版整包，Android 自动和手动检查也会在所选源的发布列表中查找原标签，列表未包含时再按标签查询。发现撤回后，用户可以选择撤回原补丁或下载新版完整 APK。撤回仍需用户确认、验签和冷启动。若原标签暂不可用，新版整包仍可下载，后续检查会重新查询撤回。

## 适用范围

- 输入为 KMP package 保留的原始签名 APK，单个 classes.dex，默认 R8 和资源压缩。每个基包的标识含 versionCode、打包运行编号和尝试编号。不能用同一提交重编译的 APK 代替已分发文件。
- 固定入口来自两个文件。`androidApp/src/main/java/team/bjtuss/bjtuselfservice/kmp/hotfix/HotfixRules.java` 负责课表小组件文字行数估算，保留旧版 versionLabel 方法以兼容既有补丁接口。`shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/hotfix/AcademicRules.kt` 提供作业列表备用字段、已交附件选择器、成绩加权有效性、课表地点分隔符和周次模式判定。老基包没有后一个类，必须先整包升级。常规构建共用业务逻辑，只有 Android 加载补丁。
- 保持签名稳定，函数不可内联，不要引用应用对象或混淆后的 Kotlin 运行库。可在同一个 AcademicRules.kt 内添加最多 16 个 shared.hotfix 包下的 PatchFeature 开头的独立辅助类，从已有函数调用。辅助类只能直接继承 Object、不能实现接口或覆盖已安装类。生成器校验入口 ABI、类名及类型引用白名单，仍需代码审核。新增规则可组合已有页面和解析能力。独立工具使用项目 Kotlin 插件，单独为补丁编译单元选择 2.2 语言级别，兼容 SDK 36 D8 的元数据读取。每次修改 Kotlin 规则后先重跑 `cli`。
- 每次都将完整规则类编成 a.dex，基于原始 APK 生成累计补丁。Tinker 生成 classes.dex 的加载器移除差分，工具复核剩余类的结构。其他页面、资源、数据库、原生库、依赖或启动代码变化走完整 APK。
- 登录态和学校网络沿用现有实现。优先使用所选发布源的 HTTPS 附件。传输失败时重新从另一源查找同一标签、基包、序号和操作的整组附件，重新验签。失败时可选完整下载。测试变体 `-PandroidHotfixTest=true` 另用 .hftest 包名和测试标识，只读本机文件，严禁分发。

早期实验曾在隔离包中添加 Compose 页面、导航和数据库表。默认 R8 优化可能改变类名与调用关系，因此当前分发流程保留 R8 优化，并把补丁限制在上述固定入口。修改加载器、版本显示逻辑或新增入口时，先发完整 APK，再用该次归档生成后续补丁。

## GitHub Actions

1. KMP package 将实际签名 APK、R8 mapping.txt 和记录提交、构建编号、证书及文件摘要的 base.json 单独存入 android-hotfix-base-<run_attempt>，申请保留 90 天。它不进入安装包 Release，但公开仓库的 Actions 归档可被有读取权限的用户下载。保存打包运行 ID。归档过期或尝试编号变化导致找不到原包时，需发新基包。
2. 在 main 手动运行 Android hotfix，填写 base_run（运行 URL 末尾数字）及 release_tag（有完整安装包的更高版本标签）。自动生成可配置仓库变量 ANDROID_HOTFIX_BASE_RUN、ANDROID_HOTFIX_TAG，清除变量即可停止。生成按基包分别运行，序号取该工作流 run_number。重跑同一 run 不增加序号。
3. 工作流检查同仓 KMP package 成功运行、祖先提交和归档，再使用既有四项 BJTU_ANDROID 签名 Secrets。补丁、签名清单与基包必须使用相同 RSA 证书。累计代码差异只允许两个规则文件及 memory.md、history_full.md。勾选 revoke 可独立签发撤回指令，无须回滚代码或满足规则差异限制。
4. 默认只产出 Actions artifact。仓库所有者手动选择 publish 才会向已有正式 GitHub Release 追加新序号的 .patch 和 .patch.manifest，或单独的 .revoke。不创建标签、不覆盖旧文件。随后调用 Gitee Release mirror，使用既有 GITEE_TOKEN，匿名下载并核对全部附件后标记就绪。镜像失败可用同一标签重试镜像。GitHub 上传中断时先核对并补齐该次产物，避免半组文件阻塞镜像。
5. 已安装补丁不能靠删除附件撤回。签发更高序号的 .revoke，经用户确认并验签后保留序号，下次冷启动停用旧补丁并清理，恢复基包。清理后可发更高序号的累计修复。也可随时使用更高版本的同签名完整 APK。

## 隔离在线演练

- 推送相关改动到 feat/android-hotfix 触发 android-hotfix-ci.yml。只读工作流用同一次运行的一次性 RSA 测试密钥签名 .r<运行编号>_<尝试编号>.hfseries 基包、完整覆盖包和四次操作。基包使用 -PandroidHotfixCi=true，覆盖包额外用 -PandroidHotfixUpgrade=true。isolated-android-archive 和 isolated-android-hotfix 保留 7 天，私钥不归档。每次运行独立包名，以便保留以往使用其他证书签名的演练包。
- 下载并校验运行提交、归档、签名和摘要。仅将 feed 内 4 个 offer-N.txt、3 对补丁和清单、1 个撤回文件放到 test-android-hotfix-assets 分支的基包标识目录。演练包优先使用同仓 Contents API，传输失败再尝试 GitHub Raw，正式包不含该入口。
- 安装 base.apk 后逐次确认并冷启动，检查 AcademicPatchCI 的合成数据。1 号增加备用作业字段、已交附件和成绩上限，模拟平均分从 100 变为 90。2 号保留这些规则并通过新类支持单双周及地点分隔。3 号撤回恢复基包。4 号重新启用第二版，重复索引不应再提示。这四步共用演练标签 v2.0.6-ci，加载成功时应用内均显示 2.0.6-ci。用业务探针和序号区分补丁，撤回生效后应显示基包版本。最后覆盖安装 full.apk，确认应用私有标记保留、旧规则失效和新基包序号归零。演练字段不代表学校协议已改变。

## 本地复核

在 `multiplatform/` 下使用项目的 JBR SDK 25（独立补丁工具也支持 JDK 21）、Android SDK 36、Build Tools 36.0.0 和 Python 3。独立工具的 Java 和 Kotlin 编译目标均固定为 JVM 17，避免 D8 36 读取 JBR 25 默认生成的高版本字节码。切换 JDK 后先重新构建 `cli`，再运行测试。

签发补丁需要与基包一致的 BJTU_ANDROID_KEYSTORE、BJTU_ANDROID_KEY_ALIAS、BJTU_ANDROID_STORE_PASSWORD、BJTU_ANDROID_KEY_PASSWORD 环境变量。输出目录必须不存在。

```sh
./gradlew -p tools/android-hotfix cli
python3 -B -m unittest discover -s tools/android-hotfix -v
python3 -B tools/android-hotfix/generate.py --base /path/base.apk --build-id 508.1 \
  --tag v2.0.6 --sequence 1 --out /path/patch-output
```

本地可用 `--source` 指向临时规则样本，测试包另加 `--test`。CI 始终使用当前 main 的规则源码和正式包名，不接受外部源码路径。

## 验签和恢复

清单首行为 UTF-8 的 `id|package|versionCode|tag|filename|baseSha256|sequence|length|patchSha256`，以 LF 分隔，第二行为首行 SHA256withRSA 签名的 Base64 表示，无末尾换行。撤回使用相同结构，以 .revoke 文件名、0 和 revoke 分别替代补丁文件名、长度和摘要。清单至多 4096 字节，补丁至多 2 MiB。客户端使用当前 APK 的唯一签名证书，验签、核对各字段与安装文件摘要，通过后写入私有目录并提交给 Tinker。Tinker 再校验补丁签名。

提交前持久记录序号。服务超时、进程中断或提交失败时同序号不再接受，使用更高序号或完整安装。加载后若同一补丁连续两次在应用初始化或首屏就绪前发生未捕获异常，下一次主进程启动隔离该补丁并回退基包。此保护不覆盖所有 ANR、原生崩溃、首屏之后的业务错误或强制停止。撤回或重发均须使用更高序号。
