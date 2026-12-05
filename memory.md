# BJTUselfService 实时工作记忆

> - **当前状态（2026-12-05）**
> - **开发分支**：当前工作树 `.artifacts/tree/codex/2.0.4-wave7`，分支 `feat/2.0.4-wave7`，已提交并推送 `c9784f68`；集成分支为 `feat/2.0.4-alpha`，2.0.4 尚未合入 `main` 或发布。
> - **本轮范围**：Wave 7 手动作业与时间选择器已实现，和 Wave 5 外观与配色（`3c18f8c3`）一起待实机验收。Wave 6 课程回放和空间扫描暂缓。
> - **Wave 7 本地验证**：`./gradlew :shared:desktopTest` **1724 项、0 失败、1 跳过**（独立重跑确认），含 Compose 无窗口的作业表单、选择器与详情回归。Android `:androidApp:assembleDebug`、macOS `:desktopApp:compileKotlin`、Windows `:windowsApp:compileKotlinWindows`、iOS `:shared:compileKotlinIosArm64` 与 `:shared:compileKotlinIosSimulatorArm64` 均通过。arm64 签名 iOS 模拟器目标 `xcodebuild` 与 `codesign --verify` 通过。Site `npm test` **107/107**，`npm run build` 通过。未启动模拟器、真机或桌面实例，真实 Site 与多设备同步待验收。
> - **Wave 7 打包**：已触发 `KMP package`，run [47383252976](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/47383252976)，构建提交 `c9784f68`；只出测试包，不建 Release。
> - **测试包**：`KMP package`（`workflow_dispatch`，不建 Release）run `47359850300`：macOS DMG、Android arm64 APK、Windows MSI 已成功，iOS sideload IPA 打包中；用户自行下载验收，**macOS 已实测**。
> - **待办与待验收**：唯一看板 [`docs/plans/2.0.4-pending.md`](docs/plans/2.0.4-pending.md)（按功能分组）；外观改造规格 [`docs/plans/2.0.4-appearance-plan.md`](docs/plans/2.0.4-appearance-plan.md)；历史规划已归档 [`docs/archive/2.0.4-alpha/`](docs/archive/2.0.4-alpha/)。

## 进行中 / 待处理（详见看板）

- **环境与配置清理（未提交）**：用户级 `JAVA_HOME` / `ANDROID_HOME` / `ANDROID_SDK_ROOT` 与 PATH 已配置；删除 `.artifacts` 下 49 个历史目录（保留 `release-v2.0.3-KMP`）、`.djl.ai`、旧 AVD 副本等；移除根 `.idea` 过期配置并在 `.gitignore` 忽略 `multiplatform/.idea`；`windowsApp` 改为自动选择带 `jpackage` 的 JDK；`AGENTS.md`、`memory.md`、`gradle.properties` 的过期描述已中性化。验证（Windows 本机）：JDK 21 与 Android Studio JBR 25 下 `:windowsApp:compileKotlinWindows` 均通过，JBR 25 下 `:androidApp:assembleDebug`（`BJTU_ANDROID_ABIS=x86_64`）通过。已提交到 `feat/2.0.4-wave5&7` 分支，待合入 `main`。
- **外观与配色（Wave 5，已提交为 `3c18f8c3`）**：
  - 配色引擎从手写 `ColorScheme` 改为 **HCT 运行时生成**（`MonetColorScience.kt`，零依赖移植 material-color-utilities，黄金测试逐值对齐官方库）；色卡扩到 **15 组**（保留原 8 个 id，新增埃特勒塔 / 威尼斯礁湖 / 吉维尼草甸 / 向阳金 / 圣乔治马焦雷 / 山茶粉紫 / 鸢尾花）。
  - **交大蓝重取色**：`0xFF385885` → 种子 `#0068B7`，并把各端平台默认配色改成同一份，「不选色卡」与「选中交大蓝」仍等价。
  - 新增**纯黑模式**（FlClash 式：底色纯黑、容器层整体下移保留层级）与**主题模式**（跟随系统 / 浅色 / 深色，偏好 `theme` 之前存着但从未接线，这次接上）；两个新偏好：`pureBlack`、`theme` 生效。
  - **语义色系统**（`MonetSemantics.kt`）：截止 / 已提交 / 即将开始 / 课程 / 实验 / 考试 / CITEL 的色相固定、明度按当前表面现场求解，标记 ≥ 3:1、胶囊文字 ≥ 4.5:1、容器彩度封顶 16；首页 / 作业 / 物理在线 / 教室占用的写死色值全部换掉。日程格不再整格铺 `errorContainer`，改成中性容器 + 底部语义色条。
  - **独立「外观」页**（`AppearanceScreen.kt`，路由 `APPEARANCE`）：小手机框预览（首页 / 作业 / 成绩，竖排切换栏在侧面）+ 主题模式分段 + 纯黑开关 + 横向滑动色卡行；设置页最上方改成入口卡。
  - 未验证：iOS 模拟器 / 真机 / macOS 实例目视（顶栏玻璃、横向滑动手感、读屏）；色卡生成耗时未在真机测。
  - 与调研结论的差异：调研推荐引入 `material-kolor:5.0.1`，实际采用**零依赖自研引擎**（已逐值对齐官方，避免依赖与版本陷阱）。
- **课程回放：播放器与播放页（Wave 6）**：关闭按钮挡内容、长按选中文字、旋转后内容丢失、±15 秒可去掉；重新评估原生 `AVPlayer`（双路画面不能静默丢）；手势本身未实机验证。
- **作业（Wave 7，已实现，待实机验收）**：Android 和桌面使用日历、钟面选择，iOS 保留 UIKit 选择器，各端按北京时间选取。次日 `00:00` 和前一日 `24:00` 写成相同 epoch，按学校口径回显。课程选择保留标题与正文，列表卡片显示来源、完成标签，详情展示完整正文和操作。完成状态按 revision 同步，旧数据库增量迁移，墓碑继续保留。已完成从首页 48 小时提醒移除，仍可在作业列表、搜索及日程中查看。忽略在本机保存。
- **空间扫描（本轮范围外）**：App 内合计 2.8 MB 与系统「文稿与数据」11.5 MB 对不上。
- **打包与发版**：测试包验收（macOS 已实测，其余端待用户验收）；发版形态（`v2.0.4-KMP` 还是继续 Alpha）待定。

## 已知限制与日常维护备忘

- 校园网限定：物理实验、演示实验、物理在线需校园网；物理实验主域名失败或 6 秒超时回退 `http://59.64.5.228/`；智慧教学直连 module 28 会被跳旧 CAS，走本科服务平台 `jwcZhjx` 回退；教务 `aa.bjtu.edu.cn` 偶发拒绝 443 时保留离线缓存。
- 会话过期且学校恰好要求验证码时，后台静默恢复会停下交给用户。
- 测试环境差异：Windows 本机跑全量 `desktopTest` 时 `DesktopAgentIntegrationTest`（3 项）与 `MacUninstallCleanerTest`（2 项）失败，macOS 与 CI 全绿。
- JDK 版本按机器而异：Windows、macOS 与 CI 使用各自的 `JAVA_HOME`，共享文档不固定版本；构建前用 `java -version` 和 `gradlew --version` 确认当前机器，不套用另一台机器的结论。

## 接下来

1. 等待 `KMP package` run `47383252976` 完成并下载四端测试包。
2. 实机验收 Wave 5 与 Wave 7，重点检查 iOS 顶栏玻璃、桌面编辑菜单焦点、日期与时间选择、详情和无障碍。
2. 在真实 Site 增量执行 `0006` 后验证两台设备的完成、取消完成、并发编辑与墓碑。
3. 验收本次 KMP package 测试包（macOS 已实测；Android / Windows / iOS 待用户验收）。
4. Wave 6 课程回放暂不做；空间扫描不在本轮。
5. 全部收口后再决定发版形态并合入 `main`。
