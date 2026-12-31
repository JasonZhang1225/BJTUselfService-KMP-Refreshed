# 私人 Site 密码同步与手动作业加密实验

## 当前分支的两个独立入口

- **App 内的子账号密码同步**使用 [私人 Site 模板 0008](../../multiplatform/remote-site-template/README.md)，默认关闭。物理在线、物理实验、演示实验和 CITEL 只纳入已记住的账号及密码。统一认证、验证码、Cookie、会话、站点令牌、AI 密钥、小花语料均排除。原有普通手动作业同步与 MCP 查询不变。
- **手动作业密文实验**沿用独立的本机服务，仍只由测试触发。下文中“未接入 App”“未实现配对”专指此实验。不能把普通 Sites 手动作业当作受密码开关保护的数据。

### 密码同步的实现与限制

- `PasswordSync` 用 cryptography-kotlin 的安全随机源产生 32 字节密钥，恢复码是该密钥的 Base64URL 无填充表示，空格仅分组。只在创建时显示。密钥、最近版本和本机同步摘要在设备安全存储的独立条目中。AES-GCM 关联数据绑定用途、站点与学校账号摘要、版本。恢复先验证密文，再写入对应系统保险库。四项依次保存，系统存储失败时可能部分成功，可重试。
- 二维码包含一次性随机包装密钥，不包含长期密钥、账号、密码或访问令牌。旧设备向私人 Site 提交包装密钥的 SHA-256 摘要和用该密钥加密的长期密钥。新设备提交摘要，原子领取一次，校验关联数据及密码密文。两分钟内有效，关闭弹层尽力撤销，逾期不能领取。授权依赖现场保密，看到二维码且能访问该站密文的人可能取得密钥。不要截图转发。这一版未采用原设计提案中的三次扫码协商。
- 服务器只对单站记录做版本检查。当前设备已见版本持久化，重装、清除本机密钥或首次导入后没有独立历史锚点。密钥不托管，不提供客服找回。配对时同名同类设备沿用原有顶替规则。未进行独立安全审计，未在生产站点或真实学校账号上试验。

### 快速验收

在 `multiplatform` 运行以下命令。使用虚构设备、临时密钥和本地 Node 进程，既不配对真实 Site，也不向学校提交密码。

```powershell
.\gradlew.bat :shared:desktopTest --tests '*PasswordSyncTest' --tests '*EncryptedPersonalSyncTest' :windowsApp:windowsTest --tests '*WindowsPersonalSyncPrototypeTest' --tests '*WindowsRemoteSecretStoreTest'
npm --prefix remote-site-template test
npm --prefix remote-site-template run build
```

## 手动作业原型（本地隔离服务 + Windows DPAPI 版）

**本地实验分支 `feat/encrypted-personal-sync`，2026-12-19 收尾。** 以远端 2.0.5 开发版 `77020b24` 为基线，移入原型 `61cdb931`（含 `de261ebc`、`42a2d7b6`）。只验证手动作业，沿用现有密码库和 Windows DPAPI。原型没有接入 App 的同步、配对或页面，正常启动不会开启实验或连接回环服务。Windows 测试包用于启动验收，实验入口是下方自动化测试。未合入或部署。

### Windows 最短复现

在 `multiplatform` 下用 JBR SDK 25、Node.js 26.15.1、已配置 Android SDK 的 PowerShell 运行。测试会自动启动随机回环端口的独立 Node 子进程，使用临时目录、独立 DPAPI 节点、随机密钥和虚构作业，结束时清理。无需先启动服务或提供任何账号。

```powershell
.\gradlew.bat :shared:desktopTest --tests '*EncryptedPersonalSyncTest' :windowsApp:windowsTest --tests '*WindowsPersonalSyncPrototypeTest' --rerun-tasks
```

手动作业与配对回归、模板测试及 Windows 打包可分别运行。打包使用本地 JBR SDK，跳过热更新签名与发布流程。

```powershell
.\gradlew.bat :shared:desktopTest --tests '*RemoteManualAssignmentSyncTest' --tests '*RemotePairingInfoTest' --tests '*RemoteProtocolContractTest'
npm --prefix remote-site-template test
.\gradlew.bat --no-configuration-cache :windowsApp:packageMsi
```

回执丢失有两个可观察结果。服务端提交第二版后断开连接，新 JVM 从 DPAPI 恢复。读到第二版且密文一致时直接确认，累计两次 PUT。测试额外打开 `staleReadAfterCommit` 时，同一路由首次 GET 返回第一版，新 JVM 必须原样重发第二次 PUT 的请求体。测试比对两次请求和持久化请求，第三次 PUT 返回 200，最终仍只有一条记录、两次有效写入。旧快照只在测试服务内存中保留至该次读取。
原 Sites 配对、协议、手动作业明文行为、模板和版本号均未改动。原型只覆盖**手动作业**，不扩展到成绩、邮件、课表、考试、附件、用户态或播放进度。正式设备配对设计见 [设备配对与密钥分发设计](encrypted-personal-sync-device-pairing-design.md)（**仅设计，未实现**）；正式产品决定见 [产品决定待拍板清单](encrypted-personal-sync-product-decisions.md)。

## 1. 本轮范围与数据出境边界

### 纳入本轮加密原型的数据

| 数据项 | 处理方式 / 理由 |
| --- | --- |
| 手动作业（`id`、课程 ID/名称、标题、正文 `project`、截止/创建/更新时间、修订、完成状态、删除墓碑） | 现有 `ManualAssignment` 与 `RemoteManualAssignmentPut/Delete` 数据结构原样放入 `EncryptedPersonalSyncPayload.manualAssignments`，整体 AES-256-GCM 加密。服务端只存密文与最少同步元数据。 |

`EncryptedPersonalSyncPayload` 的白名单只有 `protocolVersion`、`schemaVersion`、`manualAssignments: RemoteManualAssignmentList`；`PersonalSyncPayloadPolicy.build` 只接受 `List<ManualAssignment>`，不做通用 JSON 透传。原型的加密载荷已移除可选的 `userState`，执行“只做手动作业”。

### 明确不纳入本轮加密原型（保持现有 Sites 行为不动）

- 课表/日程（`schedule`）、考试（`exams`）、学校作业/实验/附件/按需详情：不进入加密载荷，不切换现有 Sites 明文同步路径。
- 成绩（`grades`）、邮件（`mail`）、用户态（`user-state` / 回放进度）：不进入加密原型；现有 Sites 是否允许对应范围仍按现有实现和用户授权，不因本原型改变。
- 学校密码/自动登录凭据、短信/图形验证码、Cookie/会话/票据、真实学号/账号明文、借阅记录、真实凭据、学校会话、平台安全存储主密钥/设备令牌、原始同步密钥、本地缓存/SQLite/日志/诊断导出：任何情况下都不进入加密信封、请求、服务端存储或日志。
- 原型测试数据全部是虚构手动作业；隔离服务的临时数据目录与 DPAPI 测试节点/临时目录在测试结束后清理；不读写用户真实 DPAPI 凭据或生产节点。

## 2. 隔离的本地测试服务（取代内存替身）

原型不再使用 `InMemoryEncryptedPersonalRemoteStore`。测试通过 `LocalPersonalSyncTestService` 为每个测试启动独立的 Node 子进程：

- 脚本：`multiplatform/tools/personal-sync-test-service/server.mjs`（仅 Node 内置模块，要求 Node ≥22.5，无第三方依赖）。
- 监听：只允许 `127.0.0.1`，默认 `--port 0` 由系统分配空闲端口，启动后 stdout 打印一行 `READY {"url":...}`。
- 隔离：必须传 `--data-dir <独立目录>`；目录必须是空目录或仅含上一轮本服务写入的 `records.json`，拒绝把仓库/用户/已有 Site 目录当数据目录。
- 不联网、不读取 App 缓存/DPAPI/学校账号；测试中唯一的 DPAPI 使用是独立测试节点与临时目录，不触碰真实凭据；不接触 `remote-site-template` 或任何生产地址。

### 2.1 服务端接口与存储

| 接口 | 行为 |
| --- | --- |
| `GET /v1/encrypted-records/{accountBindingId}/{resource}` | 返回 200 `EncryptedStoredRecord`；不存在返回 404 `not_found`。 |
| `PUT /v1/encrypted-records/{accountBindingId}/{resource}` | 请求体严格白名单 `{expectedVersion, envelope, writeId}`；CAS 写入，返回 200 服务端记录。版本不符返回 409 `revision_conflict`；已有记录的 `keyId` 被改写返回 409 `personal_sync_key_mismatch`；同一 `writeId` + 同一信封重试返回原回执，不新增版本。 |
| 测试专用 `GET /__test__/observed`、`GET /__test__/summary`、`POST /__test__/fault` | 只存在于本地测试服务、只在内存中：查看本进程见过的请求/响应 JSON、计数摘要、一次性注入“提交后断开连接/提交前断开连接/返回指定失败状态”。`fault` 接口不属于任何正式协议。 |
| 测试陷阱 `/api/v1/device/manual-assignments` 等 `/api/v1/device/*` | 只计数不保存，用于验证客户端失败时不会回退到 Sites 明文上传接口。 |

`records.json` 仅持久化：

```text
{ "format": 1, "records": {
    "<accountBindingId>/<resource>": {
      "version": <CAS 版本>,
      "lastWriteId": "<不透明幂等写入 ID>",
      "envelope": {
        "formatVersion": 1,
        "cipherSuite": "AES-256-GCM",
        "keyId": "<不透明随机 keyId>",
        "baseVersion": <写入时基准版本>,
        "ciphertext": "<Base64URL(IV||密文||GCM 标签)>"
      }
    } } }
```

- `version`、`lastWriteId`、`envelope` 五字段之外的任何字段都被服务端拒绝（400 `bad_request`）；`ciphertext` 只校验 Base64URL、长度与最短 28 字节（12 字节 IV + 16 字节标签），服务端没有密钥、不解密。
- 服务端不保存账号、标题、正文、课程名、修订、完成/删除标记、密钥、请求日志或明文错误信息；`lastWriteId` 是追加到 `EncryptedRecordWriteRequest` 的随机幂等标识（客户端每次逻辑写入生成一个，断网重试复用同一个），也是最少同步元数据的一部分。
- 响应中的 `EncryptedStoredRecord` 只含 `version` 与 `envelope`，不返回 `lastWriteId`。

### 2.2 客户端本地适配器与写前预检

- `KtorEncryptedPersonalRemoteStore`（`LocalEncryptedPersonalRemoteStore.kt`，commonMain 可编译各端，本轮只在 desktopTest/windowsTest 运行）：只接受 `EncryptedPersonalSyncEndpoint` 校验通过的回环 `http://127.0.0.1|localhost|[::1]:<port>`；显式拒绝 `https://`、局域网、带路径/用户信息/查询的地址，防止原型误连生产。
- 传输只编解码 `EncryptedRecordWriteRequest` / `EncryptedStoredRecord`；网络异常时用**同一请求对象**（同一 `writeId`、同一信封）重试，默认最多 3 次、间隔 50ms；只重试网络异常，不自动降级到其他接口或明文上传。
- `EncryptedPersonalSyncClient.upload` 在封包与 CAS 前先 `read` 当前记录并用本机密钥解密：
  - 记录不存在且 `expectedVersion=0`：允许用本机密钥新建；
  - 记录版本与 `expectedVersion` 不符：直接返回 `CONFLICT/revision_conflict`，不发送 PUT；
  - 已有记录无法用本机密钥解开（`KEY_MISMATCH` / `AUTHENTICATION_FAILED` / `MISSING_KEY` / `KEY_STORE_UNAVAILABLE`）：直接拒绝，不发送 PUT。**错钥不会写入**，包括冒用同一 `keyId` 但原始密钥不同的伪造密钥。
- 服务端纵深防御：已有记录的 `envelope.keyId` 若与请求不同则 409 `personal_sync_key_mismatch`，不改写；同 `keyId` 但原始密钥伪造的情况服务端无法识别，由上面的客户端解密预检拦截。
- 并发冲突：CAS 在服务端单线程串行判定，两个同时以同一旧版本写入只有一个成功，另一个明确 409；`EncryptedManualAssignmentSync` 返回 `Conflict(RECORD_VERSION_CHANGED / ITEM_REVISION_CHANGED, expected, actual, items)`，不静默合并、不复制副本。
- 断网重试：服务端已提交但连接断开时，客户端未收到回执而得到 `NETWORK`，适配器在重试次数内用同一 `writeId` 重发，服务端发现 `writeId` 与信封匹配即返回原记录，不新增版本、不重复创建。若重试机会也用尽，待提交记录（见第 3.2 节）保留请求；调用方再按“新建”提交会得到显式冲突，不会出现第二条重复记录。
- 不自动降级：加密服务返回 503/426/405 等失败时，加密同步只返回 `Failed`；本地测试服务中的明文手动作业陷阱请求计数保持 0，所有观察到的请求路径仅为 `/v1/encrypted-records/...`，请求/持久化/待提交文件内容中不出现业务明文字段或原始密钥。

## 3. Windows 安全存储与跨进程待提交恢复（本轮新增）

### 3.1 Windows DPAPI 密钥保险库

- 实现位置：`multiplatform/windowsApp/src/windowsMain/kotlin/team/bjtuss/bjtuselfservice/windows/WindowsPersonalSyncStores.kt` 中的 `WindowsDpapiPersonalSyncKeyStore`，实现共享层 `PersonalSyncKeyStore`（**原型独立类，未接入 App**）。
- 复用项目现有 DPAPI 封装 `Dpapi`（`WindowsAccountSecurityStore.kt` 中 JNA 绑定 `Crypt32.CryptProtectData/CryptUnprotectData`，绑定当前 Windows 用户）与 `java.util.prefs` 凭据存储模式；独立偏好节点默认 `/team/bjtuss/bjtuselfservice/kmp/personal-sync/key`（注册表 `HKCU\Software\JavaSoft\Prefs\...`），与登录凭据、缓存密钥、远程令牌节点隔离，并配独立 DPAPI 附加熵。
- 密钥编码由共享层 `PersonalSyncKeyCodec` 负责（魔数 `PSK1` + keyId 长度 + keyId + 32 字节原始密钥）；整体经 DPAPI 加密后只把 base64 密文写入偏好，偏好值中不出现 keyId 或原始密钥（Base64/Hex）。
- `load()` 读取失败、密文被篡改或 DPAPI 不可用时抛 `PersonalSyncKeyStoreException`；`PersonalSyncCipher` 捕获后返回 `KEY_STORE_UNAVAILABLE` 失败，不静默当作“无密钥”。`save()` 写入失败同样抛该异常并返回本地失败；`clear()` 移除独立节点并 flush。
- 测试使用唯一临时节点路径（`test-personal-sync-<nanotime>`）并在结束时清理，不读写真实用户节点；手动清除/退出登录/切换账号时如何清理该节点尚未接入 App（见第 7 节）。

### 3.2 手动作业待提交记录（跨进程重启恢复）

- 新增 `multiplatform/shared/src/commonMain/.../remote/encrypted/EncryptedPersonalPendingStore.kt`：
  - `PendingEncryptedRecord(recordKey, request)`，`request` 即 `EncryptedRecordWriteRequest(expectedVersion, envelope, writeId)`；`EncryptedRecordKey` 标记为 `@Serializable`。
  - `encodePendingEncryptedRecord/decodePendingEncryptedRecord` 校验 `writeId` 格式、版本非负、`envelope.baseVersion == expectedVersion`、信封格式/算法白名单；只含信封密文与最少同步元数据，不含解密后的手动作业明文或密钥。
  - `EncryptedPersonalPendingStore` 接口（每个记录路由键最多一条未确认写入）与 `InMemoryEncryptedPersonalPendingStore` 测试替身。
- Windows 实现 `WindowsDpapiPersonalSyncPendingStore`（同一文件）：每条记录一个 DPAPI 密文文件，默认目录 `%LOCALAPPDATA%\BJTUselfServiceKMP\personal-sync\pending`（测试传临时目录），文件名是不透明 SHA-256 摘要（不出现绑定 ID），写入用临时文件 + 原子替换，读取时校验记录键一致；使用独立 DPAPI 附加熵；文件被篡改/损坏抛 `PersonalSyncKeyStoreException`。文件内不出现绑定 ID、标题、正文、writeId 或密文原文的明文。
- `EncryptedPersonalSyncClient` 新增可选 `pendingStore` 参数（不传时保持旧行为）：
  - `upload`：存在待提交记录时直接拒绝新写入（`PENDING_WRITE_EXISTS`），保证重试只能走 `resumePending` 并复用同一请求；写前预检通过并封包后、发送 CAS **之前**持久化请求（存储失败返回 `PENDING_STORE_UNAVAILABLE`，不发送）；收到并校验成功回执后清除；`NETWORK/SERVER_ERROR/RATE_LIMITED/UNAUTHORIZED/FORBIDDEN` 保留待提交，明确的 `CONFLICT/CLIENT_ERROR/PROTOCOL_MISMATCH` 拒绝清除已失效记录。
  - `resumePending`：先校验待提交格式，再用 `PersonalSyncCipher.openEnvelope`（不依赖服务端记录版本）确认当前本机密钥能解开待提交信封；无钥/错钥/同 `keyId` 伪造密钥返回 `MISSING_KEY/KEY_MISMATCH/AUTHENTICATION_FAILED`，**不发送任何 PUT、不清除待提交记录**。随后读取远端：
    - 远端版本 = `expectedVersion + 1` 且信封与待提交相同（**服务器已写入但回执丢失**）：不再发送 PUT，解密确认后清除待提交记录并返回成功，不重复创建、不新增版本；
    - 远端不存在且 `expectedVersion=0`，或远端仍是基准版本且现有密文能用本机密钥解开：原样重发持久化的同一 `writeId` 与同一密文信封；
    - 远端版本已变化：返回显式 `CONFLICT/revision_conflict`，不覆盖服务端，并清除已失效的待提交记录。
  - `pendingRequest()` 与 `discardPending()` 供测试/用户检查或放弃待提交；`EncryptedManualAssignmentSync` 提供 `resumePending()/discardPending()` 门面入口。
- 真实独立 JVM 重启实测：`windowsTest` 中的 `PersonalSyncRestartProbe` 由测试父进程启动为第二个 JVM 进程，只传节点路径、待提交目录、绑定 ID 与字段 SHA-256 摘要（不传密钥、密文或明文）；子进程只通过 DPAPI 读取密钥/待提交记录，输出只有布尔值、版本与计数。已覆盖重启后解密、回执丢失恢复不重复创建、错钥/无钥/伪造不覆盖、503 不退回明文。
- 设备配对本轮**只完成设计文档**（[设备配对与密钥分发设计](encrypted-personal-sync-device-pairing-design.md)），未编写配对代码/UI/二维码生成；设计硬性要求真实密钥不进入日志、崩溃报告、诊断导出或测试二维码。

## 4. 密码学界、密钥与威胁边界

- 密码学库：`dev.whyoleg.cryptography:cryptography-core:0.6.0` + `cryptography-provider-optimal:0.6.0`，只用 AES-256-GCM（128 位标签、库生成随机 96 位 IV）与 CSPRNG；不手写分组密码、标签、KDF 或随机数。
- 信封 AAD 绑定格式版本、算法名、`keyId`、绑定 ID、资源名、`baseVersion`；解密校验 `record.version == envelope.baseVersion + 1`。密文/IV/标签/头部/元数据/跨绑定篡改、错误或缺失密钥、旧有效密文回滚（本机传入已知最低版本时）均拒绝。
- 原型密钥：`PersonalSyncKey` 256 位，`toString()` 脱敏，不进入信封/请求/日志/服务端；Windows 原型已用 DPAPI 保险库保存密钥；`InMemoryPersonalSyncKeyStore` 仅用于其他平台/测试替身。正式设备配对与平台存储仍待拍板（见产品决定文档）。
- 保护范围：诚实但好奇或数据集中的存储方/传输层看不到明文；防密文与信封头篡改、错钥写入/读取、并发静默覆盖、已见版本回滚；Windows 上密钥与待提交记录按当前 Windows 用户 DPAPI 保护，损坏/篡改 fail closed。
- 不保护/未覆盖：已持有密钥的被攻陷设备、未锁屏或系统凭据库被侵入；同一 Windows 用户下可运行任意代码的本地进程可调用 DPAPI（DPAPI 边界是用户而非二进制）；服务端拒绝服务/删除记录/对首次访问的新客户端回滚；密文存在性、长度、更新频率、绑定/keyId 关联等元数据侧信道；现有明文 Sites 路径保持原状；正式 TLS、认证、限流、备份和审计未实现；客户端本机已知最低版本尚未持久化，防回滚提示仍只在单次调用参数中；待提交文件在磁盘满/掉电/杀进程瞬间的完整性未做故障注入；未接入 App 的清除全部数据/退出登录/多账号/系统备份恢复行为未定义。

## 5. 落点文件与可复现命令

新增/修改文件：

- `multiplatform/tools/personal-sync-test-service/server.mjs`：隔离本地测试服务（含测试观察/故障注入/明文陷阱，不持久化这些内容）。
- `multiplatform/shared/src/commonMain/.../remote/encrypted/PersonalSyncCrypto.kt`：载荷收窄为只手动作业、`EncryptedRecordWriteRequest.writeId` 与密钥/信封/白名单策略；本轮新增 `EncryptedRecordKey` 可序列化、`PersonalSyncKeyCodec`、`PersonalSyncKeyStoreException`、错误码与 `PersonalSyncCipher.openEnvelope`，密钥读取失败不再静默视为无密钥。
- `multiplatform/shared/src/commonMain/.../remote/encrypted/EncryptedPersonalPendingStore.kt`（新增）：待提交记录模型、编解码白名单、存储接口与内存替身。
- `multiplatform/shared/src/commonMain/.../remote/encrypted/EncryptedPersonalStore.kt`：待提交保存/清除、`resumePending`、`pendingRequest`、`discardPending` 与冲突/错钥语义。
- `multiplatform/shared/src/commonMain/.../remote/encrypted/EncryptedManualAssignmentSync.kt`：`push` 去掉 `userState` 参数，新增 `resumePending/discardPending` 门面入口。
- `multiplatform/shared/src/commonMain/.../remote/encrypted/LocalEncryptedPersonalRemoteStore.kt`：回环端点校验、Ktor HTTP 适配器、同 `writeId` 网络重试。
- `multiplatform/shared/src/desktopTest/.../remote/encrypted/LocalPersonalSyncTestService.kt`：共享测试启动/清理 Node 子进程与只读观察辅助。
- `multiplatform/shared/src/desktopTest/.../remote/encrypted/EncryptedPersonalSyncTest.kt`：12 项共享端到端与边界测试（含待提交复用与密钥编码）。
- `multiplatform/shared/build.gradle.kts`：仅给测试进程传入本地服务脚本路径，不改变生产代码。
- `multiplatform/windowsApp/src/windowsMain/.../windows/WindowsPersonalSyncStores.kt`（新增）：`WindowsDpapiPersonalSyncKeyStore` 与 `WindowsDpapiPersonalSyncPendingStore`。
- `multiplatform/windowsApp/build.gradle.kts`：仅给 windowsTest 传本地测试服务脚本路径，不改变生产代码。
- `multiplatform/windowsApp/src/windowsTest/.../windows/LocalPersonalSyncTestService.kt`（新增）：windowsTest 的 Node 测试服务辅助。
- `multiplatform/windowsApp/src/windowsTest/.../windows/PersonalSyncRestartProbe.kt`（新增）：独立 JVM 重启探针（只输出布尔与摘要匹配）。
- `multiplatform/windowsApp/src/windowsTest/.../windows/WindowsPersonalSyncPrototypeTest.kt`（新增）：6 项 Windows DPAPI/跨进程恢复/错钥不覆盖/不降级测试。
- `docs/agent/encrypted-personal-sync-device-pairing-design.md`（新增）：设备配对与密钥分发设计（仅设计，未实现）。

手动检查测试服务（可选，不联网；测试会自动启动）：

```bash
node multiplatform/tools/personal-sync-test-service/server.mjs --data-dir "$(mktemp -d)" --port 0
# 输出类似：READY {"url":"http://127.0.0.1:<port>",...}
# 临时目录必须是空目录或只含上一轮本服务的 records.json；Ctrl-C 结束。
```

运行共享加密原型测试（Windows）：

```powershell
cd multiplatform
.\gradlew.bat :shared:desktopTest --tests "team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedPersonalSyncTest" --console=plain
```

运行共享加密原型测试（macOS/Linux 有 Node ≥22.5 时）：

```bash
cd multiplatform
./gradlew :shared:desktopTest --tests "team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedPersonalSyncTest" --console=plain
```

运行 Windows DPAPI 安全存储与跨进程重启恢复测试（仅 Windows）：

```powershell
cd multiplatform
.\gradlew.bat :windowsApp:windowsTest --tests "team.bjtuss.bjtuselfservice.windows.WindowsPersonalSyncPrototypeTest" --console=plain
```

测试使用 Node 命令（可用 `NODE` 环境变量指定 `node` 路径）；要求与现有 `remote-site-template` 相同的 Node ≥22.5；Windows 测试还要求 `%LOCALAPPDATA%` 可写（测试只在临时目录与临时偏好节点操作）。

## 6. 原始分支 61cdb931 的历史验证记录

- Windows DPAPI/重启测试：`multiplatform` 下 `gradlew.bat :windowsApp:windowsTest --tests "team.bjtuss.bjtuselfservice.windows.WindowsPersonalSyncPrototypeTest" --console=plain`：`BUILD SUCCESSFUL`，`WindowsPersonalSyncPrototypeTest` **6/6 通过**（0 skipped / 0 failures / 0 errors，XML time 15.619s）。
  - `dpapiKeyStoreRoundTripRejectsTamperAndClearsIsolatedNode`：隔离节点保存/读回/清除，偏好值无 keyId/原始密钥明文；篡改密文抛 `PersonalSyncKeyStoreException`。
  - `dpapiPendingStoreRoundTripsAcrossInstancesAndPersistsOnlyCiphertext`：新实例读回同一待提交请求；文件名为不透明摘要，文件字节无绑定 ID/标题/正文/writeId/密文原文；篡改 fail closed。
  - `restartedProcessReadsDpapiKeyAndDecryptsRecord`：父进程用 DPAPI 保存密钥并上传；独立子 JVM 只凭节点路径读回密钥并解密出正确标题/正文（输出仅布尔/版本/计数）。
  - `restartedProcessResumesLostAckWithoutDuplicateCreateOrOverwrite`：编辑时“服务端已提交但回执丢失”（`dropNextWriteAfterCommit`，单次尝试）→ 待提交记录保留；独立子 JVM 恢复识别远端已是同一信封的结果，版本仍 2、`acceptedWrites` 仍 2、`writeRequests` 仍 2（不再发 PUT），待提交清除，服务端仍只有一条作业。
  - `wrongKeyOrMissingKeyNeverOverwritesExistingRecordOrCreatesPendingWrite`：另一把正常密钥（`KEY_MISMATCH`）、同 `keyId` 伪造密钥（`AUTHENTICATION_FAILED`）、无密钥（`MISSING_KEY`）三种情况下，恢复已有记录的待提交编辑、恢复空记录上的待提交新建、直接 `upload`/`applyPut` 全部拒绝；服务端密文/`acceptedWrites`/`writeRequests` 不变、无 PUT、空绑定仍 404、待提交保留；恢复正确密钥后重放的 PUT 请求体与原待提交请求（同一 `writeId`+信封）完全一致。
  - `pendingRetryReusesSameWriteIdAndEnvelopeAndFailureNeverFallsBackToPlaintext`：提交前断网重试复用同一 `writeId`/信封（两次 PUT 请求体逐字相等）；提交后回执丢失恢复不发 PUT、不重复创建；503 失败保留待提交且再次 `upload` 返回 `PENDING_WRITE_EXISTS`、不生成新写入；普通上传 503 不降级明文（`plaintextTrapHits=0`、全部请求只在 `/v1/encrypted-records/...`、传输/持久化无明文与原始密钥）；待提交文件最终清空。
- 共享加密原型测试：`multiplatform` 下 `gradlew.bat :shared:desktopTest --tests "team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedPersonalSyncTest" --console=plain`：`BUILD SUCCESSFUL in 3m 3s`，`EncryptedPersonalSyncTest` **12/12 通过**（原 10 项 + `pendingUploadReusesSameWriteIdAndEnvelopeAcrossClientInstances` + `personalSyncKeyCodecRoundTripsAndRejectsInvalidPayloads`）。
- 现有 Sites 模板回归：`cd multiplatform/remote-site-template && npm test`：`tests 141 / pass 141 / fail 0`。
- 现有远程协议与手动作业回归：`multiplatform` 下 `gradlew.bat :shared:desktopTest --tests "team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteProtocolContractTest" --tests "team.bjtuss.bjtuselfservice.shared.agent.remote.RemotePairingInfoTest" --tests "team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentSyncTest" --console=plain`：`BUILD SUCCESSFUL`，`RemoteProtocolContractTest` 9/9、`RemotePairingInfoTest` 3/3、`RemoteManualAssignmentSyncTest` 9/9（共 21 项，0 失败）。
- 既有 Windows DPAPI 定向回归：`gradlew.bat :windowsApp:windowsTest --tests "team.bjtuss.bjtuselfservice.windows.WindowsRemoteSecretStoreTest" --tests "team.bjtuss.bjtuselfservice.windows.WindowsDpapiCredentialVaultTest" --tests "team.bjtuss.bjtuselfservice.windows.WindowsCacheKeyTest" --console=plain`：`BUILD SUCCESSFUL in 1m 59s`，共 **7/7 通过**（`WindowsRemoteSecretStoreTest` 1/1、`WindowsDpapiCredentialVaultTest` 5/5、`WindowsCacheKeyTest` 1/1；既有凭据/令牌/缓存密钥节点未受影响）。
- 共享代码 Android 目标编译：`gradlew.bat :shared:compileAndroidMain --console=plain`：`BUILD SUCCESSFUL in 1m 52s`（仅编译验证，未运行 Android 真机/模拟器）。
- 未在本机验证：Windows 完整系统重启/切换 Windows 用户/用户配置文件切换下的 DPAPI 读取（本轮只验证独立 JVM 进程）；Windows 卸载/升级清理默认待提交目录与真实个人同步节点；Windows App 接线、清除全部数据/退出登录/多账号；Android/iOS/macOS 真机构建与运行（Windows 主机不能编译 iOS；本轮未打包 App）、Android/iOS/macOS 安全存储实现、原生密码学提供方运行时；真实 Sites/Worker/R2/网络连通（本原型明确不连）；设备配对（仅设计，无代码/UI/二维码）；正式 TLS/认证/服务端回滚防护；完整 `:shared:desktopTest` 全量套件（本轮只跑加密原型与远程相关子集、Windows 定向测试）。

## 7. 从“两实例”到“两台真机”还差什么

1. **正式服务端**：当前 Node 测试服务仅回环、无 TLS、无认证、无多租户、无限流、无备份/审计；需要按产品决定实现正式加密同步资源（升级 Site 模板新增路由或独立 Worker/自托管服务），使用现有 Sites 设备认证或独立授权，保持现有配对/协议/明文行为兼容，补齐请求上限、错误码、运维备份与回滚/删除语义。测试服务的 `/__test__` 接口与明文陷阱绝不能带入正式服务。
2. **服务端持久化与回滚防护**：本地服务只保存当前记录和最后 `writeId`；正式服务需要可靠 CAS/幂等存储、多副本一致性、旧 `writeId`/版本历史与清理策略；客户端仍需把本机已知最低版本持久化到本地状态，否则只能防已见版本回滚（本轮新增的待提交记录不保存最低版本）。服务器丢失/恢复旧备份时，客户端的最低版本提示也需跨重启保留。
3. **客户端接入与状态机**：原型类没有接入 App 的 UI、`RemoteAgentController`/同步调度、本地数据库或手动作业页面；本轮 Windows DPAPI 密钥保险库与待提交记录是独立原型类（未接线）。还需要实现显式开关（加密模式与现有明文模式互斥，失败不降级）、把待提交恢复与冲突展示接入实际提交路径、离线队列、拉取后冲突/失败提示与用户决策、清除全部数据/退出登录/多账号生命周期、最低版本持久化；其他平台仍需各自的 `PersonalSyncKeyStore`/待提交实现。
4. **平台安全存储**：Windows 原型已实现独立 DPAPI 偏好节点保存密钥与 DPAPI 文件保存待提交记录（当前 Windows 用户范围，隔离节点/临时目录测试通过），但正式条目方案仍待[产品决定待拍板清单](encrypted-personal-sync-product-decisions.md)第 2 节拍板（是否复用现有凭据保险库/独立条目、用户或机器范围、禁止漫游/备份、多账号、清除策略）；macOS/iOS Keychain 与 Android Keystore 尚未实现；真实用户节点、系统备份/恢复、卸载清理与系统重启后的行为未实测。
5. **正式设备配对与密钥分发入口**：已给出[设备配对与密钥分发设计](encrypted-personal-sync-device-pairing-design.md)（离线三段二维码 + 短校验码、临时 X25519 候选、日志/测试二维码脱敏规则），但**未拍板、未实现**；当前第二台设备仍只用 `PersonalSyncKey.fromRawKey` 在测试中模拟带外导入。须先拍板并保留现有 Sites 配对流程不变。
6. **真机密码学与跨平台验证**：本轮只在 Windows JVM 上运行 desktopTest/windowsTest，并验证独立 JVM 进程重启；仍需 Android/iOS/macOS 真机或模拟器编译与运行时验证 `cryptography-kotlin` 提供方、Ktor 引擎、网络中断/后台挂起/锁屏行为；真实设备上需验证 Windows DPAPI 跨系统重启/用户切换、Android/iOS/macOS 保险库、应用重启、系统备份恢复及多账号切换。
7. **丢失密钥与恢复产品**：决定是否提供用户自持恢复码、全部设备丢失后的远端清理、轮换与泄露响应文案和客服流程；原型不提供服务器托管或后门，待提交记录与 DPAPI 条目也随密钥丢失而无法解密。
8. **安全评审与测试扩展**：真实网络代理下的断网/超时/重放/并发压力、恶意服务端返回畸形/回滚/超大密文、待提交文件掉电/磁盘满/并发写入故障注入、Windows 同用户恶意进程调用 DPAPI 的边界、日志/诊断/崩溃报告脱敏扫描、配对日志/测试二维码不泄漏真实密钥的验证、附件/成绩/邮件等范围若未来需加密必须另行设计（本轮不扩展），以及真机/安装包签名与发布流程（本轮不部署）。