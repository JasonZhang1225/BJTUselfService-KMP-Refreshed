# BJTUselfService 实时工作记忆

> **当前状态（2026-12-04）**
> - **开发分支**：`feat/2.0.4-alpha`（已推送 `origin`，工作树 `.artifacts/tree/pi/2.0.4-alpha`），版本 **2.0.4-Alpha / Build 49**。`main` 仍是 `2.0.3-KMP` / Build 48（本地领先 `origin/main` 2 个提交），**2.0.4 未合入 `main`、未发版**。
> - **本轮范围**：最初规划的 G1–G6 已全部实现并合入该分支。
> - **验证基线**：`desktopTest` **1700 项 0 失败 1 跳过**；iOS 双目标 / desktop / Windows 编译与 `androidApp:assembleDebug` 通过；模板 `npm test` **106/106**、`npm run build` 通过。**全部未做模拟器 / 真机 / 桌面实例目视**。
> - **测试包**：`KMP package`（`workflow_dispatch`，只出产物、不建 Release）已在该分支启动。
> - **待办与待验收**：唯一看板 [`docs/plans/2.0.4-pending.md`](docs/plans/2.0.4-pending.md)；外观改造规格 [`docs/plans/2.0.4-appearance-plan.md`](docs/plans/2.0.4-appearance-plan.md)；历史规划已归档 [`docs/archive/2.0.4-alpha/`](docs/archive/2.0.4-alpha/)。

## 进行中 / 待处理

- **外观改造（Wave 5，下一波主项）**：独立「外观」页 + 全屏预览 + 8 组色卡逐组审查（其中「交大蓝」就是默认配色本身、偏紫不够蓝，需重新取色；若继续用 8 套，先看两个参考项目怎么做很多主题；另需新增 Chrome 粉色主题）。等 `codex gpt-6.2-sol` 额度恢复后实现（需检索 Google Material 3 / Kotlin 文档与 SukiSU-Nova、FlClash 源码）。
- **iOS 播放页重做（Wave 6）**：关闭按钮挡内容、长按选中文字、旋转后内容丢失、±15 秒可去掉；重新评估原生 `AVPlayer`（双路画面不能静默丢）。
- **空间扫描 iOS 口径（Wave 7）**：App 内合计 2.8 MB 与系统「文稿与数据」11.5 MB 对不上。
- **手动作业 UI（macOS 测试包实测，Wave 7）**：① 切换课程后标题 / 内容被清空；② 时间不接受 `24:00`（学校口径）；③ 卡片布局与其它来源不一致（缺「未完成」状态标签、容器不同）、内容直接外露；④ **必须有二级详情页**（完整内容 + 「标记完成」放在「忽略这项作业」旁 + 「编辑」；「标记完成」需新字段 + 迁移，需重新拍板）；⑤ 首页提醒里手动作业时间多了「（北京时间）」后缀；⑥ Android / 桌面日期时间仍为文本输入。
- **手动作业墓碑回收**：已决定**暂不回收**；原因与将来方案见看板 1.5。
- **本次测试包验收**：四端产物可安装、可启动；iOS 侧载包可自签安装。
- **发版形态**：`v2.0.4-KMP` 还是继续 Alpha，等上述收口后由用户决定。

## 已知限制与日常维护备忘

- 校园网限定：物理实验、演示实验、物理在线需校园网；物理实验主域名失败或 6 秒超时回退 `http://59.64.5.228/`；智慧教学直连 module 28 会被跳旧 CAS，走本科服务平台 `jwcZhjx` 回退；教务 `aa.bjtu.edu.cn` 偶发拒绝 443 时保留离线缓存。
- 会话过期且学校恰好要求验证码时，后台静默恢复会停下交给用户。
- 测试环境差异：Windows 本机跑全量 `desktopTest` 时 `DesktopAgentIntegrationTest`（3 项）与 `MacUninstallCleanerTest`（2 项）失败，macOS 与 CI 全绿。
- 本机只有 JDK 25（无 21），Gradle 与 Android 构建可用。

## 接下来

1. 验收本次 KMP package 测试包（四端产物）。
2. Wave 5 外观 → Wave 6 播放页 → Wave 7 空间扫描与日期选择器（顺序待用户确认）。
3. 全部收口后再决定发版形态并合入 `main`。
