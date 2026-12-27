# macOS 稳定代码签名与跨版本钥匙串授权说明

## 本机验证与推荐配置

在 macOS 27.3.1 上，使用 jpackage 启动器、项目的 MacOsKeychainItem 与独立测试条目，关闭钥匙串交互后分别验证两个构建。Apple Development 同身份升级可以读写和清除测试条目。自签名证书组尽管 DR 一致，升级读取仍返回 -25293。自签名仅作实验，不保证钥匙串授权延续。旧版迁移和其他机器需要另行验证。

本机开发构建优先在用户级 `~/.gradle/gradle.properties` 配置以下属性，勿提交个人证书或私钥。证书到期或换发后重新核对指纹和升级行为。此配置仅用于本地开发，不作为公开发行身份。它与下文「方案 D 长期自签」命令互斥——改用自签名验收前请先从 `~/.gradle/gradle.properties` 移除 `bjtuMacosSignTeamId`（仅把环境变量 `BJTU_MACOS_SIGN_TEAM_ID` 设为空无效，Gradle 仍会回退读取该属性）。

```properties
bjtuMacosSignMode=apple-development
bjtuMacosSignIdentity=<本机开发证书的40位SHA-1>
bjtuMacosSignExpectedSha1=<相同的40位SHA-1>
bjtuMacosSignTeamId=<团队标识>
bjtuMacosSignRequireStable=true
```

## 问题根因

此前 `multiplatform/desktopApp/build.gradle.kts` 中 `FinalizeMacDistributable` 与 `FinalizeMacDmg` 两处收尾任务都硬编码了：

```sh
codesign --force --deep --sign - <app>
```

此外 `FinalizeMacDmg` 在 `FinalizeMacDistributable` 之后还再次改写了 `Contents/Info.plist` 和 `InfoPlist.strings`，并再次执行 ad-hoc 重签。这导致：

1. 每次构建的 Designated Requirement（DR）只绑定当前二进制的 `CDHash`（`designated => cdhash H"..."`）；
2. macOS 文件型钥匙串（`login.keychain-db`，即 `MacOsSecretBag` 使用的 `team.bjtuss.bjtuselfservice.kmp.secrets`）按调用方 DR 校验 ACL，升级新版后 `CDHash` 变化，系统可能反复弹出钥匙串授权框；
3. `--deep` 签名不按嵌套代码边界管理权限声明（entitlements），不符合 Apple 推荐的由内到外签名方式。

## 现行签名架构

统一入口为 [`multiplatform/scripts/macos_signing.py`](../../multiplatform/scripts/macos_signing.py)（仅依赖 Python 3 标准库），由以下链路共用同一套签名配置：

1. **`FinalizeMacDistributable`**：先完成所有包内改动（替换 SDK 27 启动器、复制 `PrivacyInfo.xcprivacy`、`libBJTUInputSourceHelper.dylib`、`BJTUCalendarHelper`、`BJTUVideoFrameHelper`、写入 `Info.plist` 与中文本地化 `InfoPlist.strings`），最后调用 `macos_signing.py sign` 由内到外签名并立即校验；
2. **`FinalizeMacDmg`**：不再改写 `Contents/Info.plist` 或 `InfoPlist.strings`，也不再执行 `codesign --force --deep --sign -`；将 jpackage 在 DMG 内另行生成的临时签名包替换为上一步已签名的完整应用镜像，以中文名存放，设置卷图标与布局，然后调用 `macos_signing.py verify` 使用同一配置复核签名、DR、身份与 entitlements；
3. **`multiplatform/scripts/verify-apple-release-metadata.sh`** 与 **`kmp-package.yml`**：调用同一脚本校验最终 `.app` / `.dmg`（含 `verify-dmg` 只读挂载校验）。

### 由内到外签名与 entitlements

- 仅主 `.app`（`Contents/MacOS/BJTUselfServiceKMP`）附加 [`multiplatform/desktopApp/packaging/macos/entitlements.app.plist`](../../multiplatform/desktopApp/packaging/macos/entitlements.app.plist)：
  - `com.apple.security.cs.allow-jit = true`
  - `com.apple.security.cs.allow-unsigned-executable-memory = true`
  - `com.apple.security.cs.disable-library-validation = true`（JVM 在运行时从随包 JAR 加载 `sqlite-jdbc`、`jna`、`skiko` 等原生库所必需）
- 不启用 `app-sandbox`、`get-task-allow`、`keychain-access-groups` 或 `allow-dyld-environment-variables`（文件型 `login.keychain-db` 不使用 `keychain-access-groups`；在自签证书下附加受限 entitlement 会导致启动失败）。
- 所有嵌套 Mach-O 二进制（`libBJTUInputSourceHelper.dylib`、`BJTUCalendarHelper`、`BJTUVideoFrameHelper`、`Contents/runtime` 内 `.dylib`/`jspawnhelper`、任何嵌套 `.framework`/`.appex` 等）按路径深度由内到外签名，**不附加**宿主 JVM entitlements，也不使用 `--deep` 签名。
- Universal Mach-O 魔数检测会校验 `nfat_arch` 与 slice 边界，避免把 `0xCAFEBABE` 开头的 Java `.class` 文件误判为二进制；遍历时绝不跟随符号链接。
- 解析证书身份时通过 `security find-identity -p codesigning` 做**精确** CN 或 40 位 SHA-1 匹配，拒绝重名歧义，并向 `codesign --sign` 传入精确 SHA-1，避免 `codesign` 子串匹配误选证书。

### 不变项

本改动不改变以下契约：

- Bundle ID：`team.bjtuss.bjtuselfservice.kmp.macos`
- Keychain 服务名：`team.bjtuss.bjtuselfservice.kmp.secrets`（账号 `primary`）及全部 `LEGACY_*` 迁移服务
- Keychain ACL 模型（仍使用现有 `MacOsSecretBag` / `SecItem*`）
- 用户数据目录：`~/Library/Application Support/BJTUselfServiceKMP`

## 支持的签名模式

| 模式 (`BJTU_MACOS_SIGN_MODE`) | 适用场景 | 默认 Hardened Runtime | 默认时间戳 | DR 与钥匙串行为 |
| --- | --- | --- | --- | --- |
| `self-signed`（项目长期自签，待实测） | 无 Developer ID 时的项目长期自签证书 | `true` | `none` | `identifier "team.bjtuss.bjtuselfservice.kmp.macos" and certificate leaf = H"<SHA1>"`，需实测跨版本兼容性 |
| `apple-development` | Apple Development 开发证书 | `true` | `none` | `anchor apple generic` + `identifier` + Team ID，需实测跨版本兼容性 |
| `developer-id` | 正式 Developer ID Application（后续可接公证） | `true`（不可关闭） | `apple` | `anchor apple generic` + `identifier` + Team ID，需实测跨版本兼容性 |
| `identity` | 未显式设模式但已提供 `BJTU_MACOS_SIGN_IDENTITY` 时的自动推断（兼容方案 D 与 Apple Development / Developer ID） | `true` | 按证书推断 | 必须非 ad-hoc，严格校验不回退 |
| `adhoc` | 无密钥普通 CI / 本地冒烟构建 | `false` | `none` | 仅绑定 `CDHash`，每次升级钥匙串会重新弹窗，且未公证 |

### 环境变量与 Gradle 属性

环境变量优先级高于 Gradle 属性（与 `androidApp/build.gradle.kts` 一致，请勿将私钥口令写入仓库）：

| 环境变量 | Gradle 属性 | 说明 |
| --- | --- | --- |
| `BJTU_MACOS_SIGN_MODE` | `bjtuMacosSignMode` | `self-signed` / `apple-development` / `developer-id` / `identity` / `adhoc` |
| `BJTU_MACOS_SIGN_IDENTITY` | `bjtuMacosSignIdentity` | 证书精确 CN 或 40 位 SHA-1 指纹（推荐 SHA-1） |
| `BJTU_MACOS_SIGN_KEYCHAIN` | `bjtuMacosSignKeychain` | 可选，指定独立钥匙串文件路径 |
| `BJTU_MACOS_SIGN_EXPECTED_SHA1` | `bjtuMacosSignExpectedSha1` | 可选，强校验叶子证书 SHA-1 指纹 |
| `BJTU_MACOS_SIGN_TEAM_ID` | `bjtuMacosSignTeamId` | 可选，Apple Development / Developer ID 强校验 10 位 Team ID（与 `self-signed` 冲突） |
| `BJTU_MACOS_SIGN_EXPECTED_DR` | `bjtuMacosSignExpectedDr` | 可选，强校验签名产物 Designated Requirement |
| `BJTU_MACOS_SIGN_HARDENED_RUNTIME` | `bjtuMacosSignHardenedRuntime` | 可选，`true` / `false`（`developer-id` 禁止 `false`） |
| `BJTU_MACOS_SIGN_TIMESTAMP` | `bjtuMacosSignTimestamp` | 可选，`none` / `apple`（`adhoc` 与 `self-signed` 禁止 `apple`） |
| `BJTU_MACOS_SIGN_REQUIRE_STABLE` | `bjtuMacosSignRequireStable` | 可选，`true` 时禁止任何 ad-hoc 签名 |

**失败保护（禁止悄悄回退）**：

- 指定了 `self-signed` / `apple-development` / `developer-id` / `identity` 但缺失身份、身份为 `-`、钥匙串中找不到、存在重名歧义、证书过期/吊销或模式与证书类型不匹配时，构建立即失败；
- `mode=adhoc` 与 `identity` / `expected-sha1` / `team-id` / `expected-dr` / `keychain` 混用时立即失败；
- 未设置 `mode` 但设置 `identity="-"` 时立即失败（必须显式使用 `BJTU_MACOS_SIGN_MODE=adhoc`）；
- 无任何密钥配置时（例如普通 CI 或未配置本地证书的开发者机器），默认走 `adhoc` 并输出显式告警说明局限。

## CI 行为

- **`kmp-security-check.yml`**：`apple` 任务离线运行 `scripts/tests/test_macos_signing.py` 与 `scripts/tests/test_macos_signing_workflow.py`（使用临时 `PATH` 替身，不访问钥匙串）；`createDistributable -PmacosAppImageSmokeTest` 显式使用 `BJTU_MACOS_SIGN_MODE=adhoc` 检查包内容。
- **`kmp-package.yml`**：
  - 若未配置 `BJTU_MACOS_SIGN_P12_BASE64` / `BJTU_MACOS_SIGN_IDENTITY`，显式以 `BJTU_MACOS_SIGN_MODE=adhoc` 构建，并输出 `::warning::` 与 Job Summary 说明局限；
  - 若配置了 `BJTU_MACOS_SIGN_P12_BASE64`（可选 GitHub Secret，仅在独立准备步骤的 step-level env 引用），必须同时提供 `BJTU_MACOS_SIGN_P12_PASSWORD` 与 `BJTU_MACOS_SIGN_IDENTITY`：在 `$RUNNER_TEMP` 创建随机口令临时钥匙串导入 `.p12`（不修改系统信任、不触碰 `login.keychain-db`），并在 `always()` 步骤中清理临时钥匙串与 `.p12`；
  - 打包完成后运行 `macos_signing.py verify-dmg` 只读挂载最终 DMG 校验签名、DR、身份、entitlements 与 SDK 27 启动器版本。

## 签名准备与真机验收

在独立测试账户中操作，使用专用测试条目和虚构数据。不要重置系统信任、放宽 ACL 或读取现有账号凭据。首次授权前核对应用来源、签名身份和条目名称。

### 1. 准备方案 D 长期自签证书（一次性）

- 在「钥匙串访问」→「证书助理」→「创建证书…」中创建长期代码签名证书（例如名称 `BJTUselfService KMP Local Signing`，身份类型选「自签名根证书」，证书类型选「代码签名」，有效期按需设长一些）；
- 将证书与私钥导出为 `.p12`，妥善备份在仓库之外（切勿提交 Git）；
- 如需固定指纹，可用 `security find-identity -p codesigning` 查看该证书的 40 位 SHA-1（若未设为受信任根，去掉 `-v` 即可看到 `CSSMERR_TP_NOT_TRUSTED`；方案 D 签名脚本允许该状态并输出提示，不自动修改系统信任）。
- **签名校验细节**：`verify` / `verify-dmg` 区分安全时间戳 `Timestamp=` 与本地签署时间 `Signed Time=`（`developer-id` 默认及显式 `--timestamp apple` 均要求主程序与所有嵌套目标具备 `Timestamp=`，且 `identity` 自动推断模式下对 Developer ID 同样强制开启 Hardened Runtime）；宿主 entitlements 做精确字典匹配、嵌套代码 entitlements 必须为空；`verify-dmg --verify-sdk-major` 遍历全部架构切片；`--match-report <json>` 可把签名阶段锁定的叶证书 SHA-1 与 DR 传递给 DMG 复核端。
- 可选：若要让 `kmp-package.yml` 自动使用同一证书签名，在仓库 Secrets 配置 `BJTU_MACOS_SIGN_P12_BASE64`、`BJTU_MACOS_SIGN_P12_PASSWORD`，并在 Variables 配置 `BJTU_MACOS_SIGN_MODE=self-signed`、`BJTU_MACOS_SIGN_IDENTITY=<SHA-1>`、`BJTU_MACOS_SIGN_EXPECTED_SHA1=<SHA-1>`。**安全提示**：当前 `kmp-package.yml` 的 `macos` 作业会在 `debug-*` 标签和手动打包时读取这些仓库级配置；若将来接入正式 `Developer ID` 证书，应先将其收敛到带审批保护的独立 GitHub Environment 或发布专用工作流，不要直接放在仓库级 Secrets 中。

### 2. 本地打包与最终产物身份/DR 检查

> 注意：以下为 `self-signed`（方案 D）替代方案示例。若 `~/.gradle/gradle.properties` 中已配置前文推荐的 Apple Development 属性，请先移除其中的 `bjtuMacosSignTeamId`（环境变量留空仍会回退读取 Gradle 属性，触发 `self-signed` 与 `team-id` 冲突），或改为使用 Apple Development 参数打包与验证。

在 `multiplatform/` 下用同一配置构建两个版本（例如改动前后两个构建）：

```sh
BJTU_MACOS_SIGN_MODE=self-signed \
BJTU_MACOS_SIGN_IDENTITY="<40位SHA-1>" \
BJTU_MACOS_SIGN_EXPECTED_SHA1="<40位SHA-1>" \
./gradlew :desktopApp:packageDmg
```

检查最终 DMG（只读挂载、不安装、不启动 App）：

```sh
python3 scripts/macos_signing.py verify-dmg \
  --dmg "desktopApp/build/compose/binaries/main/dmg/BJTUselfServiceKMP-2.0.5.dmg" \
  --mode self-signed \
  --identity "<40位SHA-1>" \
  --expected-sha1 "<40位SHA-1>" \
  --verify-sdk-major 27 \
  --report-json /tmp/bjtu-v1-signing.json
```

如需人工复查原始 `codesign` 输出（只读挂载 DMG 后）：

```sh
codesign --verify --deep --strict --verbose=2 "/Volumes/交大自由行 KMP/交大自由行 KMP.app"
codesign --display --verbose=4 "/Volumes/交大自由行 KMP/交大自由行 KMP.app"
codesign --display -r- "/Volumes/交大自由行 KMP/交大自由行 KMP.app"
codesign --display --entitlements - --xml "/Volumes/交大自由行 KMP/交大自由行 KMP.app"
```

### 3. 跨版本 DR 对比与真机钥匙串升级测试

1. 用同一证书再打一版 `v2`（有微小代码或版本差异，使 `CDHash` 不同），导出 `/tmp/bjtu-v2-signing.json` 并运行：

   ```sh
   python3 scripts/macos_signing.py compare-dr /tmp/bjtu-v1-signing.json /tmp/bjtu-v2-signing.json
   ```

   预期结果：`"compatible": true`、`bundle_id` 与 `designated_requirement` 完全一致、`leaf_sha1` 一致、`"cdhash_changed": true`。
2. 先在测试账户验证从旧临时签名迁移，记录首次授权弹窗。用 v1 写入独立测试条目，确认可读后退出。
3. 将 v2 覆盖到相同路径，读取、更新并清除测试条目。记录是否重复授权，分别验证手动覆盖和应用内更新。DR 一致仅说明签名要求一致，无法代替钥匙串实测。
4. 抽查嵌套助手与 CLI：确认系统日历写入（`BJTUCalendarHelper`）、课程回放截帧/合成（`BJTUVideoFrameHelper`）、原生输入框与材质（`libBJTUInputSourceHelper.dylib`）以及 `Contents/MacOS/BJTUselfServiceKMP agent status --json` 均正常工作且无额外授权弹窗。

## 已知局限

- 项目长期自签证书旨在减少跨版本重复授权，实际效果须在未预置信任的机器上验证，不等同于 Apple Developer ID 签名或公证；从浏览器下载的 DMG 仍可能受 Gatekeeper 隔离提示影响（正式外部分发需申请 Developer ID 并接入公证流程）。
- 无密钥 CI 与未配置本地证书的构建仍为 `adhoc` 签名，其 DR 随每次构建变化，跨版本升级钥匙串仍可能重复弹窗。
- 切换签名身份（例如从 ad-hoc 切到方案 D，或将来从方案 D 切到 Developer ID）时，首次升级可能触发钥匙串重新授权。
