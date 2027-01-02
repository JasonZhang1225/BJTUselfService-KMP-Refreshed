# 交大自由行 × 思源论坛｜四端架构与逐文件重构计划

**供 Android、iOS、macOS、Windows、测试和站方对接人员共同评审。** 基线为 `main` 的 `c9c39f1af3340a2265f0a86967b8049b5e9fc3bd`，包含 Android Tinker PR #148。本文是待执行设计，不表示站方已经授权、功能已经交付或测试已经通过。独立转发时可按相对路径回仓库查阅，无需访问聊天记录。

**架构速查**　[完整 UI 树](#ui-tree)　[文件命名](#naming)　[组件归属](#ownership)　[重构前后对照](#migration-map)　[全仓目标树](#part-11)

**阅读导航**　[1 目标架构](#part-1)　[2 分支与 PR 顺序](#part-2)　[3 基线和 Tinker](#part-3)　[4 路由对照](#part-4)　[5 页面拆分](#part-5)

[6 公共组件](#part-6)　[7 论坛新文件](#part-7)　[8 接线与故障处理](#part-8)　[9 验收与回退](#part-9)　[10 原文件清单](#part-10)

<a id="part-1"></a>

## 1. 先看目标

第一轮验证两个使用场景。用户可以从「应用」主动打开思源论坛，也可以在课表、选课或考试详情确认关键词后查找学习资料和选课经验。用户不登录论坛也能使用约定范围内的访客功能。现有 MIS 登录门槛保持原样。论坛网络不可用时，课表、作业、考试、登录和离线功能全部照常工作。

**将交付分成两条线。** R 系列只整理现有实现，页面、入口、公开协议、系统权限、默认值、网络请求与存储行为保持原样。F 系列单独增加论坛，初始构建关闭。功能关闭时旧用户与新用户都看不到占位、没有额外请求，也不产生论坛存储。打开后仅允许设计稿和验收清单中明确列出的新增界面。导航改为「首页、课表、社区、应用、我的」只作为长期候选，第一轮保留用户自定义的底栏、侧栏及「应用」排序。

```text
仓库根目录
├── docs/plans/                            本计划
├── .github/workflows/                     四端检查、打包和补丁流程保留
├── cloudflare/、scripts/                  公开数据服务与仓库脚本保留
└── multiplatform/
    ├── shared/src/
    │   ├── commonMain/
    │   │   ├── composeResources/          沿用公共资源
    │   │   ├── sqldelight/                R 与初版访客搜索无迁移
    │   │   └── kotlin/team/bjtuss/bjtuselfservice/shared/
    │   │       ├── App.kt、AuthenticatedSession.kt  现有外部入口
    │   │       ├── hotfix/AcademicRules.kt          固定补丁 ABI，原地保留
    │   │       ├── auth/、cache/、network/、security/、sync/、update/ 等
    │   │       ├── runtime/                         装配与释放
    │   │       ├── domain/forum/                    主题、板块、搜索与分页规则
    │   │       ├── data/forum/                      独立访客客户端与 Flarum 适配
    │   │       └── feature/
    │   │           ├── shell/                       页面框架、宿主桥与公共状态
    │   │           ├── navigation/                  注册与导航策略
    │   │           ├── components/、theme/          跨业务 UI 与主题
    │   │           ├── more/                        应用列表、排序、隐藏
    │   │           ├── course/、exam/               详情正文与主动搜索回调
    │   │           ├── forum/                       社区目的地、列表、搜索与阅读
    │   │           └── 其余业务包                    分批整理，文件台账见后文
    │   ├── mediaJvmMain/                  Android + JVM 桌面共用
    │   ├── androidMain/                   Android 平台实现
    │   ├── desktopMain/                   macOS + Windows JVM 平台实现
    │   ├── appleMain/                     当前仅供 iOS 原生目标共用
    │   ├── iosMain/                       UIKit、iOS 引擎及互操作
    │   └── commonTest/、desktopTest/、iosTest/
    ├── androidApp/                        Android 应用、启动保护及热更新
    ├── desktopApp/、windowsApp/            两个桌面宿主
    ├── iosApp/                            Swift 宿主与小组件，Xcode 消费 BJTUShared
    ├── tools/android-hotfix/              独立补丁工具
    └── remote-site-template/              原有私人服务，不转发论坛数据
```

保留现有 Gradle 模块和九个磁盘源码集。每个功能有一个明确入口，按需要拆出正文、状态或组件。平台仅在需要系统实现时增加同包文件。现有 `data`、`domain`、`feature` 的分层适合直接接入论坛，按功能对齐其子包。现有 `network`、`auth` 等已可独立工作。把所有基础目录搬进 `core` 会牵动引擎、原生导出、脚本及补丁约束，收益不足以列为前置任务。保留 `mediaJvmMain` 名称。论坛无需独立 Gradle 模块、后台同步、公共 Worker 或自建账号系统。

### 路径与协作约定

- 下文 `C/` 代表 `multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/`，`F/` 代表 `C/feature/`。`A/`、`J/`、`P/`、`I/` 分别把 commonMain 换为 androidMain、desktopMain、appleMain、iosMain。`CT/`、`DT/`、`IT/` 分别替换为 commonTest、desktopTest、iosTest。`M/` 代表 multiplatform/。`K/` 代表 `M/androidApp/src/main/kotlin/team/bjtuss/bjtuselfservice/kmp/`。路径以仓库根为准。表内省略的 Kotlin 后缀均为 `.kt`。
- 本地重构统一在 `chore/refactor-file-structure` 开发。D0 后各批以最新 `main` 为基线，按第 2.1 节推到独立的远端 PR 分支，例如 `chore/route-registry`、`chore/exam-detail-content`、`feat/forum-list`。一个提交只做机械移动或局部提取，重命名包与实现变化分开审。每张工单以文件、声明和路由名称定位，行号仅为这个基线的导航提示。更新基线后先重查同名声明。不得用全仓自动格式化掩盖行为差异。
- 每个迁移条目都包含调用方、测试、同包隐式引用、全限定名、字符串查找和 KMP 对应实现。跨文件访问优先使用 `internal`，限于必要的声明。先在原包提取可编译单元，再用 IDE 移动和重查引用。公开入口、序列化名、JVM 文件门面与 Swift 导出需保留原名或原文件转发。旧入口只委托一次，不并行注册或双写。禁止导入整个 `ShellUi`、`AccountSession` 或学校凭据对象到论坛业务包。
- 本方案沿用 `AGENTS.md`、`DESIGN.md` 的验收意图。下列位置和参数以实际代码为准。普通页面分发实际在 `F/shell/ShellDestinations.kt` 的 `ShellDestination`，顶栏图标映射在 `M/iosApp/iosApp/NativeChromeBar.swift` 的 `symbolName(for:kind:)`。按基线保留宽屏转场 280 ms、减少动态 120 ms，设计文档第 7 节的 180 ms 差异另议。不要在移动中变更动效或修改人工维护的规范。

<a id="ui-tree"></a>

### 1.1 重构后的完整 UI 目录树

**先看去哪改。** 找业务正文，请在下方查功能名。要核对平台实现和测试，请展开[第 11 节的全仓目标树](#part-11)。要从旧路径反查去向，请看[第 1.4 节](#migration-map)。需要确认保留哪些函数，请查第 4–6 节。

根路径为 `multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/feature/`。本节包含这个目录下所有拟保留、迁入和新增的 Kotlin 文件，含嵌套目录。平台适配文件仍在各自的源码集。`LoginScreen.kt` 与 `AuthenticatedSession.kt` 等原本在共享根包的入口继续留在根包。

| 阅读目标 | 方案口径 |
|---|---|
| 树中的状态 | 以 R0–R6 和 F0–F3 走到原生只读阶段为观察点，包含已单列的桥接方案及两项可选整理。工单号表示引入当前路径的阶段，未标记的文件保留路径，内部仍可能抽出函数或更新引用。 |
| 规模 | `commonMain` 的 `feature` 从 28 个一级目录、226 个 Kotlin 文件变为 30 个一级目录、341 个 Kotlin 文件。数量是本方案的路径统计，不作为拆分指标。 |
| 条件项 | 若暂缓 R5 可选项，维持 `CitelParser.kt` 中的规则实现。若暂缓 R6 可选项，协调器和测试仍在各自的 `feature/shell/`。未批准桥接时保留外跳，暂缓标注“桥接”的文件及依赖跨宿主参数的操作。 |
| 暂缓范围 | 第 7 节的可选收藏、身份、发帖和举报属于后续评审，不出现在本轮树里。空包无需创建。旧名兼容优先用原入口转发，若实际必须并存两个文件，先在对应 PR 补充路径和移除条件。 |

<details open>
<summary>展开或收起完整 feature 树 · 30 个一级目录，341 个文件</summary>

```text
feature/
├── shell/                                             # 统一页面框架与原生桥
│   ├── AppCommand.kt
│   ├── AppErrorBanner.kt
│   ├── AppleAlert.kt                                  # 原位保留
│   ├── AppleSheet.kt                                  # 原位保留
│   ├── AppRoute.kt                                    # 原位保留
│   ├── AppSidebar.kt
│   ├── AuthenticatedAppShell.kt
│   ├── BottomBarClearance.kt
│   ├── CompactAppTopBar.kt
│   ├── CompactBottomNavigation.kt
│   ├── CompactDockBackdrop.kt
│   ├── CompactTabItems.kt                             # R5 新增
│   ├── DesktopWindowChrome.kt
│   ├── DockPhysics.kt
│   ├── FlClashGlyphs.kt
│   ├── FloatingActionPill.kt
│   ├── FloatingDock.kt                                # R5 新增
│   ├── FrostedChromeSurface.kt
│   ├── HomeSyncItems.kt
│   ├── LiquidGlassPane.kt
│   ├── LiquidGlassPlatform.kt
│   ├── LiquidGlassStyle.kt
│   ├── MobileRemoteAgent.kt
│   ├── NativeHostState.kt                             # 原位保留
│   ├── NativeSheetPresenter.kt
│   ├── NativeShell.kt                                 # 原位保留
│   ├── NewMigrationUiProbe.kt
│   ├── PageSearch.kt
│   ├── PointerScreenPosition.kt
│   ├── ShellActions.kt
│   ├── ShellData.kt
│   ├── ShellDestinations.kt
│   ├── ShellGating.kt
│   ├── ShellLayout.kt
│   ├── ShellNavigator.kt                              # 原位保留
│   ├── ShellOverlays.kt
│   ├── ShellPageScaffold.kt                           # 原位保留
│   ├── ShellRefresher.kt
│   ├── ShellUi.kt
│   ├── SyncStatusDialogs.kt                           # R5 新增
│   ├── SystemBarInsets.kt
│   ├── TopBarActions.kt                               # R5 新增
│   ├── TopBarClearance.kt
│   └── TopScrollContainers.kt
├── navigation/                                        # 新增 · 注册与导航策略
│   ├── NavigationSections.kt                          # R6 新增
│   ├── RouteLayoutPolicy.kt                           # R1 新增
│   └── RouteRegistry.kt                               # R1 新增
├── components/                                        # 新增 · 跨业务复用
│   ├── card/
│   │   └── GroupedCardRow.kt                          # R6 迁入
│   ├── input/
│   │   ├── AppleMenuPicker.kt                         # R6 迁入
│   │   └── ConnectedChoiceRow.kt                      # R6 迁入
│   ├── interaction/
│   │   ├── ExpressivePress.kt                         # R6 迁入
│   │   └── FocusVisible.kt                            # R6 迁入
│   ├── layout/
│   │   └── ExpressiveDetailPane.kt                    # R6 迁入
│   ├── scroll/
│   │   ├── AssignmentListWithScrollToTop.kt           # R6 迁入
│   │   ├── DesktopPagerWheel.kt                       # R6 迁入
│   │   └── DesktopTouchScroll.kt                      # R6 迁入
│   ├── shape/
│   │   └── ExpressiveShapeMark.kt                     # R6 迁入
│   └── state/
│       ├── ExpressiveStatusIndicator.kt               # R6 迁入
│       └── WorkspaceStates.kt                         # R6 迁入
├── theme/                                             # 主题与视觉规范
│   ├── ExpressiveSurfaces.kt
│   ├── ExpressiveTokens.kt
│   ├── MonetColorScience.kt
│   ├── MonetPalettes.kt
│   ├── MonetSemantics.kt
│   ├── PublicDataActivityPalette.kt
│   ├── ThemeMode.kt
│   └── ThemeResolution.kt
├── more/                                              # 新增 · 应用入口、隐藏与排序
│   ├── ApplicationGrid.kt                             # R3a 新增
│   ├── ApplicationHiddenSheet.kt                      # R3a 迁入
│   ├── ApplicationLayout.kt                           # R3a 迁入
│   ├── ApplicationTileContent.kt                      # R3a 新增
│   ├── MoreDestination.kt                             # R3 新增
│   └── MoreScreen.kt                                  # R3a 迁入
├── forum/                                             # 新增 · 分阶段开放
│   ├── ForumDestination.kt                            # F2 新增
│   ├── ForumDiscussionContent.kt                      # F3 新增
│   ├── ForumDiscussionRow.kt                          # F2 新增
│   ├── ForumDiscussionScreen.kt                       # F3 新增
│   ├── ForumDiscussionScreenModel.kt                  # F3 新增
│   ├── ForumEntryActions.kt                           # F1 新增
│   ├── ForumExternalLauncher.kt                       # F1 新增
│   ├── ForumNavigationState.kt                        # F2 桥接 新增
│   ├── ForumScreen.kt                                 # F2 新增
│   ├── ForumScreenModel.kt                            # F2 新增
│   ├── ForumSearchConfirmSheet.kt                     # F1 新增
│   ├── ForumSearchContent.kt                          # F2 新增
│   └── ForumUiState.kt                                # F2 新增
├── exam/                                              # 考试列表与多容器详情
│   ├── ExamComponents.kt                              # R2 新增
│   ├── ExamDestination.kt                             # R2 新增
│   ├── ExamDetailContent.kt                           # R2 新增
│   ├── ExamDetailScreen.kt                            # R2 新增
│   ├── ExamScheduleScreen.kt
│   └── ExamScheduleScreenModel.kt
├── course/                                            # 课表与选课
│   ├── controls/
│   │   ├── CourseControlBar.kt                        # R5 新增
│   │   └── CourseDatePicker.kt                        # R5 新增
│   ├── detail/
│   │   └── CourseDetailContent.kt                     # R3b 新增
│   ├── grid/
│   │   ├── CompactWeekGrid.kt                         # R5 新增
│   │   ├── CourseGridLayout.kt                        # R5 新增
│   │   ├── CourseWeekGrid.kt                          # R5 新增
│   │   └── CourseWeekPager.kt                         # R5 新增
│   ├── AcademicWeeksCache.kt
│   ├── CompactCourseControls.kt
│   ├── CourseDestination.kt                           # R3 新增
│   ├── CourseScheduleScreen.kt
│   ├── CourseScheduleScreenModel.kt
│   ├── CourseScheduleUiState.kt                       # R5 新增
│   ├── CourseWeekCapsuleAdaptive.kt
│   ├── CourseWeekMapping.kt                           # R5 新增
│   ├── CourseWeekNavigation.kt
│   ├── IosNativeDatePicker.kt
│   └── ScheduleEvents.kt
├── assignment/                                        # 聚合作业与手动作业
│   ├── AggregatedAssignmentDetailScreen.kt            # R4g 新增
│   ├── AggregatedAssignments.kt
│   ├── AggregatedAssignmentScreen.kt
│   ├── AssignmentCardHeader.kt
│   ├── AssignmentCompletionStore.kt
│   ├── AssignmentDestination.kt                       # R4g 新增
│   ├── AssignmentDetailComponents.kt
│   ├── AssignmentFilterControls.kt
│   ├── AssignmentFilters.kt
│   ├── AssignmentIgnoreUi.kt
│   ├── AssignmentMarkdown.kt
│   ├── AssignmentNavigation.kt
│   ├── AssignmentOpenActions.kt                       # R4g 新增
│   ├── AssignmentUi.kt
│   ├── ManualAssignmentDeadlinePicker.kt
│   ├── ManualAssignmentDestination.kt                 # R4g 新增
│   ├── ManualAssignmentDetailScreen.kt                # R5 迁入
│   ├── ManualAssignmentForm.kt
│   ├── ManualAssignmentModel.kt
│   ├── ManualAssignmentScreen.kt                      # R5 迁入
│   └── ManualAssignmentUi.kt
├── homework/                                          # 课程平台作业
│   ├── HomeworkAttachments.kt                         # R5 新增
│   ├── HomeworkDestination.kt                         # R4f 新增
│   ├── HomeworkDetailLoader.kt                        # R5 新增
│   ├── HomeworkDetailScreen.kt                        # R5 新增
│   ├── HomeworkFilters.kt                             # R5 新增
│   ├── HomeworkMarkdown.kt                            # R5 新增
│   ├── HomeworkScreen.kt
│   ├── HomeworkScreenModel.kt
│   ├── HomeworkTransferState.kt                       # R5 新增
│   └── HomeworkUploadDialog.kt                        # R5 新增
├── citel/                                             # CITEL
│   ├── CitelBatchCache.kt
│   ├── CitelBatchCacheScreen.kt
│   ├── CitelDestination.kt                            # R4f 新增
│   ├── CitelDetailScreen.kt                           # R5 新增
│   ├── CitelModel.kt                                  # 原位保留
│   ├── CitelModels.kt
│   ├── CitelParser.kt
│   ├── CitelProblem.kt
│   ├── CitelProblemMarkdown.kt
│   ├── CitelProgrammingSubmission.kt
│   ├── CitelRemote.kt
│   ├── CitelScreen.kt
│   └── CitelSettingsScreen.kt
├── phyvlab/                                           # 物理在线
│   ├── PhyVlabAccountModel.kt                         # R5 迁入
│   ├── PhyVlabActivityRow.kt                          # R5 新增
│   ├── PhyVlabActivityStatus.kt
│   ├── PhyVlabCaptchaSheet.kt
│   ├── PhyVlabDestination.kt                          # R4f 新增
│   ├── PhyVlabDetailScreen.kt                         # R5 新增
│   ├── PhyVlabEnrollment.kt
│   ├── PhyVlabFinalizationDialog.kt                   # R5 新增
│   ├── PhyVlabScreen.kt
│   ├── PhyVlabScreenModel.kt
│   └── PhyVlabSettingsScreen.kt                       # R5 新增
├── phydemo/                                           # 演示实验
│   ├── PhysicsDemo.kt
│   ├── PhysicsDemoDestination.kt                      # R4c 新增
│   ├── PhysicsDemoModel.kt
│   ├── PhysicsDemoRemote.kt
│   ├── PhysicsDemoScreen.kt
│   └── PhysicsDemoSettingsScreen.kt                   # R5 新增
├── physicslab/                                        # 物理实验
│   ├── ExperimentRefresh.kt
│   ├── PhysicsLab.kt
│   ├── PhysicsLabDestination.kt                       # R4c 新增
│   ├── PhysicsLabModel.kt
│   ├── PhysicsLabRemote.kt
│   └── PhysicsLabSettingsScreen.kt                    # R5 迁入
├── mailbox/                                           # 邮箱
│   ├── MailAttachmentPreview.kt
│   ├── MailAttachmentUi.kt
│   ├── MailboxComposeScreen.kt                        # R5 新增
│   ├── MailboxDestination.kt                          # R4d 新增
│   ├── MailboxDetailScreen.kt                         # R5 新增
│   ├── MailboxFolderPane.kt                           # R5 新增
│   ├── MailboxListPane.kt                             # R5 新增
│   ├── MailboxScreen.kt
│   └── MailboxScreenModel.kt
├── home/                                              # 首页
│   ├── CampusAccountEntryDialogs.kt
│   ├── CampusAppLauncher.kt
│   ├── CampusCardDestination.kt
│   ├── CampusPayment.kt
│   ├── FlowerLibraryContext.kt
│   ├── FlowerQuoteRepository.kt
│   ├── FlowerQuotes.kt
│   ├── HomeAgendaCalendar.kt                          # R5 新增
│   ├── HomeAgendaEntries.kt                           # R5 新增
│   ├── HomeAssignmentReminders.kt
│   ├── HomeCard.kt
│   ├── HomeChanges.kt                                 # R5 新增
│   ├── HomeDestination.kt                             # R4h 新增
│   ├── HomeDueSoon.kt                                 # R5 新增
│   ├── HomeIdleQuotes.kt
│   ├── HomeIdleStatus.kt
│   ├── HomeNowCard.kt
│   ├── HomeSchedule.kt
│   ├── HomeScreen.kt
│   ├── HomeScreenModel.kt
│   ├── HomeSyncStatus.kt
│   ├── HomeWeekProjection.kt
│   ├── LiveActivityButton.kt
│   ├── LiveActivityPlan.kt
│   ├── MorphingFlower.kt
│   └── QrCodeScan.kt
├── calendar/                                          # 日历导出
│   └── CalendarExportSheet.kt
├── changelog/                                         # 更新说明
│   ├── ChangelogDestination.kt                        # R4a 新增
│   └── ChangelogWorkspace.kt
├── classroom/                                         # 教室人数估计
│   ├── ClassroomDestination.kt                        # R4b 新增
│   ├── ClassroomDetailScreen.kt                       # R5 新增
│   ├── ClassroomFilters.kt                            # R5 新增
│   ├── ClassroomScreen.kt
│   └── ClassroomScreenModel.kt
├── classroomoccupancy/                                # 教室占用查询
│   ├── ClassroomOccupancyDestination.kt               # R4b 新增
│   ├── ClassroomOccupancyDetailScreen.kt              # R5 新增
│   ├── ClassroomOccupancyScreen.kt
│   ├── ClassroomOccupancyScreenModel.kt
│   ├── ClassroomPeople.kt
│   ├── OccupancyLegend.kt                             # R5 新增
│   └── OccupancyWeekPicker.kt                         # R5 新增
├── grade/                                             # 成绩
│   ├── GradeDestination.kt                            # R4a 新增
│   ├── GradeDetailContent.kt                          # R5 新增
│   ├── GradeFilterSheet.kt                            # R5 新增
│   ├── GradeList.kt                                   # R5 新增
│   ├── GradeScreen.kt
│   ├── GradeScreenModel.kt
│   └── GradeSummary.kt                                # R5 新增
├── courseware/                                        # 课件与回放
│   ├── player/
│   │   ├── PlaybackGestureArbitration.kt
│   │   ├── PlaybackGestureGuide.kt                    # R5 新增
│   │   ├── PlaybackGestureLayer.kt
│   │   ├── PlaybackGestureSystem.kt
│   │   ├── PlaybackMediaGate.kt
│   │   ├── PlaybackMoreDrawer.kt                      # R5 新增
│   │   ├── PlaybackPlayerChrome.kt
│   │   ├── PlaybackPlayerContract.kt
│   │   ├── PlaybackPlayerIcons.kt
│   │   ├── PlaybackPlayerScreen.kt
│   │   ├── PlaybackPlayerTokens.kt
│   │   ├── PlaybackProgressControls.kt                # R5 新增
│   │   └── PlaybackStatusOverlay.kt                   # R5 新增
│   ├── CoursewareDestination.kt                       # R4e 新增
│   ├── CoursewareDetailContent.kt                     # R5 新增
│   ├── CoursewarePresentation.kt                      # R5 新增
│   ├── CoursewareScreen.kt
│   ├── CoursewareScreenModel.kt
│   ├── CoursewareTree.kt                              # R5 新增
│   ├── DownloadSpeedMeter.kt
│   ├── PlaybackBackgroundState.kt
│   ├── PlaybackDestination.kt                         # R4e 新增
│   ├── PlaybackDetailScreen.kt                        # R5 新增
│   ├── PlaybackInteraction.kt
│   ├── PlaybackPlayerHost.kt
│   ├── PlaybackPlayerPage.kt
│   ├── PlaybackPlayerWebTemplate.kt
│   ├── PlaybackPreview.kt
│   ├── PlaybackSavedFileActions.kt
│   ├── PlaybackScreen.kt                              # R5 迁入
│   ├── PlaybackScreenModel.kt
│   ├── PlaybackTaskManager.kt
│   ├── PlaybackTaskPersistence.kt
│   ├── PlaybackTasksScreen.kt                         # R5 新增
│   ├── ProgressiveRecordingPipeline.kt
│   └── RemainingTimeEstimator.kt
├── experiment/                                        # 实验公共控件
│   └── ExperimentSections.kt
├── library/                                           # 借阅与续借
│   ├── LibraryDestination.kt                          # R4a 新增
│   ├── LibraryLoans.kt                                # R5 新增
│   ├── LibraryModel.kt
│   ├── LibraryRenewal.kt                              # R5 新增
│   ├── LibraryScreen.kt
│   └── LibraryUiState.kt
├── libraryseat/                                       # 图书馆选座
│   ├── LibrarySeatDestination.kt                      # R4a 新增
│   ├── LibrarySeatModel.kt
│   ├── LibrarySeatOverview.kt                         # R5 新增
│   ├── LibrarySeatPalette.kt
│   ├── LibrarySeatReservations.kt                     # R5 新增
│   ├── LibrarySeatRoomDetailSheet.kt                  # R5 新增
│   ├── LibrarySeatRulePanel.kt
│   ├── LibrarySeatRuleRecords.kt                      # R5 新增
│   ├── LibrarySeatRuleStats.kt                        # R5 新增
│   ├── LibrarySeatRuleText.kt                         # R5 新增
│   ├── LibrarySeatScreen.kt
│   ├── LibrarySeatUiState.kt
│   ├── SeatBookingLabels.kt                           # R5 新增
│   ├── SeatMapCanvas.kt                               # R5 新增
│   └── SeatMapGesture.kt                              # R5 新增
├── otherfunction/                                     # 校历与成绩单下载
│   ├── OtherFunctionComponents.kt                     # R5 迁入
│   ├── OtherFunctionDestination.kt                    # R4a 新增
│   ├── OtherFunctionScreenModel.kt
│   ├── ReportCardDownloadScreen.kt                    # R5 新增
│   └── SchoolCalendarScreen.kt                        # R5 新增
├── presentation/                                      # 跨功能展示状态
│   ├── AccountPageStateModel.kt
│   ├── HomeSyncPresentation.kt
│   ├── PresentationRules.kt
│   └── PresentationSources.kt
├── publicdata/                                        # 公告与公开数据
│   ├── PublicBackendEndpoints.kt
│   ├── PublicDataActivities.kt
│   ├── PublicDataActivityCard.kt
│   ├── PublicDataActivityUi.kt
│   ├── PublicDataAnnouncements.kt
│   ├── PublicDataAnnouncementUi.kt
│   ├── PublicDataContract.kt
│   ├── PublicDataFixture.kt
│   ├── PublicDataSource.kt
│   ├── PublicDataSourceCard.kt
│   ├── PublicDataSourceRepository.kt
│   └── PublicDataStatus.kt
├── settings/                                          # 应用设置
│   ├── AgentAssistantCard.kt
│   ├── AiAssistantSettingsScreen.kt
│   ├── AppearanceScreen.kt
│   ├── AppLocalDataCleaner.kt
│   ├── BottomNavigationSettings.kt
│   ├── FlowerProviderPanels.kt                        # R5 新增
│   ├── FlowerQuotePreview.kt                          # R5 新增
│   ├── FlowerQuotesSettingsScreen.kt
│   ├── IndependentAccountGuide.kt
│   ├── IndependentAccountGuideSheet.kt
│   ├── IndependentAccountSettings.kt
│   ├── NavigationGuideSheet.kt
│   ├── PasswordSyncSettings.kt
│   ├── ReleaseNotesContent.kt                         # R5 新增
│   ├── RemoteAgentCard.kt
│   ├── RepositoryBrandIcons.kt
│   ├── SettingsDestination.kt                         # R4c 新增
│   ├── SettingsDetailDestination.kt                   # R4c 新增
│   ├── SettingsFeatureSwitches.kt                     # R5 新增
│   ├── SettingsGroupRows.kt
│   ├── SettingsScreen.kt
│   ├── SettingsScreenModel.kt
│   ├── StartupSection.kt
│   ├── StorageUsageScreen.kt
│   └── VersionAndProjectCard.kt                       # R5 新增
└── widget/                                            # 小组件快照
    ├── CourseWidgetModel.kt
    ├── CourseWidgetSnapshot.kt
    └── CourseWidgetStore.kt
```

</details>

<a id="naming"></a>

### 1.2 文件命名规范

**按职责命名。** 新 Kotlin 文件使用大驼峰，目录和包段沿用小写，具体业务名放在最前。一个独立业务界面设一个主要入口文件。页面可以依赖多个子组件，简单弹窗与仅供当前页面使用的短函数留在调用处。不要只为凑齐模板新建文件。下列规则用于新文件和本次明确列出的重命名。对外 API、跨平台声明和已有调用方优先保持兼容。

| 文件模式 | 归属与职责 | 项目示例 |
|---|---|---|
| `XxxRoute` / `AppRoute.kt` | Route 表示导航目标及稳定身份。默认把 sealed 的直接子类和字符串映射留在原包；不要求每个对象独占文件。 | `ExamDetailRoute` 在 `shell/AppRoute.kt`，`ForumRoute` 在 F2 才加入 |
| `XxxDestination.kt` | 连接状态、顶栏声明、刷新、返回和页面事件。入口相近可同文件，每个分支可独立测试。 | `ExamDestination.kt` 同时接考试列表和独立详情 |
| `XxxScreen.kt` | 主页面正文与布局，接收最少状态、现有模型或回调。不得复制全局顶栏。 | `ExamScheduleScreen.kt`、`ForumScreen.kt` |
| `XxxDetailScreen.kt` / `XxxSettingsScreen.kt` / `XxxComposeScreen.kt` | 具有自己导航、返回或生命周期的详情、设置与写信界面。 | `CitelDetailScreen.kt`、`PhyVlabSettingsScreen.kt`、`MailboxComposeScreen.kt` |
| `XxxContent.kt` | 同一份正文可被独立页、右栏或弹层承载。只暴露必要参数，不持有导航栈。 | `ExamDetailContent.kt`、`ForumDiscussionContent.kt` |
| `XxxWorkspace` / `XxxPane.kt` | Workspace 描述多栏编排或保留的既有函数名；Pane 描述嵌入一个布局的独立区域。普通页面主文件统一以 Screen 结尾。 | `ManualAssignmentScreen.kt` 仍可导出 `ManualAssignmentsWorkspace`；`MailboxFolderPane.kt` |
| `XxxScreenModel.kt` / `XxxUiState.kt` | 前者处理页面事件与异步任务，后者定义不可变状态。小型状态可以与模型同文件。 | `CourseScheduleScreenModel.kt`、`CourseScheduleUiState.kt` |
| `XxxModel.kt` / `XxxAccountModel.kt` | 为多个入口提供业务操作或账号状态，生命周期可能长于某一页。 | `CitelModel.kt`、`PhyVlabAccountModel.kt` |
| `XxxRow.kt` / `XxxCard.kt` / `XxxComponents.kt` | 独立控件以实际语义命名；多个短小、同一业务且共同变化的组件才放在一个 Components 文件。 | `ForumDiscussionRow.kt`、`ExamComponents.kt` |
| `XxxSheet.kt` / `XxxDialog.kt` | 有独立职责的内容弹层或确认交互。文件名服从已有容器与语义，迁移期间不顺手换弹层实现。 | `ForumSearchConfirmSheet.kt`、`HomeworkUploadDialog.kt` |
| `XxxPresentation.kt` / `XxxLayout.kt` / `XxxPolicy.kt` | 分别承载展示转换、布局计算和决策规则。优先纯函数，避免拉入平台对象。 | `CoursewarePresentation.kt`、`CourseGridLayout.kt`、`RouteLayoutPolicy.kt` |
| `XxxRepository.kt` / `DefaultXxxRepository.kt` | 新论坛的业务端口位于 domain，数据实现位于 data。旧业务仓库沿用各自的接口约定。 | `ForumRepository.kt`、`DefaultForumRepository.kt` |
| `XxxApiClient.kt` / `XxxModels.kt` / `XxxMapper.kt` | 网络调用、传输模型和转换分开。站点协议细节止于数据层。 | `FlarumApiClient.kt`、`FlarumModels.kt`、`FlarumMapper.kt` |
| `Xxx.android.kt` / `Xxx.desktop.kt` / `Xxx.ios.kt` | 新增平台实现使用源集对应后缀，和公共声明具有相同的 Kotlin 包与匹配签名。既有无后缀实现保留原名。 | `ForumEngine.kt` 配三端 actual。两个桌面宿主使用同一份 `ForumEngine.desktop.kt` |
| `XxxTest.kt` / `XxxRenderTest.kt` / `XxxParityTest.kt` | 业务规则放 commonTest，JVM 渲染与平台集成放 desktopTest，iOS Kotlin 专项放 iosTest。测试跟随被测行为的归属。 | `ForumLinkPolicyTest.kt`、`ForumEntryRenderTest.kt`、`ExamDetailParityTest.kt` |

**重命名检查。** 文件名、函数名、包名和已保存的路由 ID 要分别审查。只改文件名时保留既有函数名与语义标签。移动包时同步 expect/actual、同包调用、测试及 CI 过滤器。对 Swift 导出、JVM 文件门面、序列化名、R8 keep 和补丁入口做全局检索。`NativeShell.kt`、`MainViewController.kt`、`AcademicRules.kt`、`HotfixRules.java` 均有外部契约，不纳入常规改名。

<a id="ownership"></a>

### 1.3 组件归属与复用规则

先回答三个问题。谁负责这段交互的状态？哪些调用方必须一起改？它是否依赖系统控件或宿主生命周期？维护者据此选择最小合适范围。

| 使用范围 | 默认放置 | 允许依赖 | 实例与边界 |
|---|---|---|---|
| 单页面私有 | 当前 Screen 或 Content 文件内的 `private` 函数 | 页面已有输入、局部展示状态 | 一行说明、只在一个弹层出现的短按钮。单独文件有助于测试时，可移到同业务目录。 |
| 同一业务多页面 | `F/<业务>/`，文件增多后按 `grid/`、`controls/`、`detail/` 等职责分组 | 本业务 UI 模型、必要回调和通用组件 | 考试卡片归 exam，作业附件归 homework，选座手势归 libraryseat。 |
| 多个来源的同一业务 | 聚合业务目录或已有来源目录 | 公共业务合同、各来源的详情渲染和操作回调 | 聚合作业负责选择来源；手动、CITEL、物理在线与课程平台各自拥有详情和提交行为。 |
| 跨独立业务复用 | `F/components/{input,card,layout,scroll,state,interaction,shape}/` | 主题、最小展示参数、通用回调、必要的界面环境 | `GroupedCardRow`、`FocusVisible`、`WorkspaceStates`。不得接收学校会话、论坛仓库或整套 ShellUi。 |
| 框架和平台桥 | `F/shell/` 和对应源集；注册策略归 `F/navigation/` | 原生栏、滚动上报、窗口、系统返回和平台桥 | `DestinationPage`、`AppleSheet`、`AppleAlert` 由 shell 维护。顶栏上显示哪些动作由各业务 Destination 声明。 |
| 主题与语义色 | `F/theme/` 或已有 `C/presentation/course/` | 主题 token、无障碍偏好、稳定业务色语义 | 课程类别色继续共用 CourseCategoryPalette。论坛复用现有主题。 |
| 平台能力 | 通用合同放共享层，平台实现放对应 Main 源集，Activity、Swift 控制器与窗口留宿主 | 平台 SDK、已约定的能力接口 | 菜单与回顶移动时三套 actual 一起走；不在四个宿主各复制一份业务页面。 |
| 跨功能数据与规则 | `C/domain/<业务>/`、`C/data/<业务>/`、`C/runtime/` | 模型与纯规则、协议适配、装配与关闭分别归各层 | 课程页只发起确认搜索的意图。论坛请求器不接收 Course、Exam、Profile、Cookie 或学校令牌。 |

**提取与验收流程**

1. 单处使用且简短，优先留在原文件。第二个调用点出现后，检查语义、状态、无障碍和交互是否一致。仅外观相似时先共享主题值。
2. 提取前列出输入、事件和状态所有者。页面选择、加载和网络任务沿用原作用域；滚动、返回、弹层测高和安全区由承载容器按原行为管理。避免抽取后重复启动请求或丢失草稿。
3. 确有跨业务复用需求时，先消除业务类型依赖，再迁到公共目录。若公共组件开始出现按考试、邮件、论坛分别判断的分支，把差异交回各业务调用者。
4. 合并前同时看原调用和新调用。核对空、错误、正常、加载、部分失败，窄屏和宽屏，返回与滚动位置。改动共用控件时再检查所有平台实现。
5. 拆完后不保留空目录或只转发一次且无兼容必要的空壳。文件长度只提示维护风险，不能单独决定拆分。

**示例。** 考试详情抽取课程名、类型、时间地点、状态与备注五项正文。独立详情页保留清除选中项的生命周期，右栏和弹层保留添加到日历的按钮。三种承载都使用同一份字段组件。新增论坛入口时使用可选回调，关闭功能后布局与原版一致。


<a id="migration-map"></a>

### 1.4 重构前后对照

文件名在本节首表省略 `.kt`。每一行用于定位维护边界，按第 4–6 节的符号清单执行迁移。一个旧文件拆成多个新文件时，旧入口通常还要保留，不能看到新文件就删除原文件。

| 范围 | 重构前 | 重构后 | 重点回归 |
|---|---|---|---|
| 导航 | shell 中宽窄各一份注册，状态、转场与注册混在一起 | navigation/RouteRegistry、RouteLayoutPolicy、NavigationSections；AppRoute、ShellNavigator 与 NativeShell 原位 | 48 个旧值、24 种注册、8 个宽屏例外、原生标题与回退 |
| 页面框架 | ShellDestinations 集中 1,749 行 | 各业务 Destination 负责配置，shell 保留转发和共用副作用 | R4 分批查 4.3 表，播放器、校园弹窗不改变容器 |
| 应用页 | shell/MoreWorkspace、ApplicationLayout、ApplicationHiddenSheet | more/MoreScreen、MoreDestination、ApplicationGrid、ApplicationTileContent 及布局和弹层 | 排序、隐藏、恢复、拖动只提交一次 |
| 公共 UI | common、scroll、shell、assignment 混放 | components 按职责分组，系统弹层桥与滚动上报留 shell | 同一调用名、菜单、回顶、玻璃、主题 |
| 考试 | ExamScheduleScreen 同时含独立页、右栏和弹层 | ExamDestination、ExamScheduleScreen、ExamDetailScreen、ExamDetailContent、ExamComponents | 日历按钮只保留在原有入口 |
| 课表 | CourseScheduleScreen 兼有网格算法、控制栏和详情 | course/grid、controls、detail；模型、页面和周次映射留 course 根包 | 周次、跨节、重叠、原生日期选择与导出 |
| 课程平台作业 | HomeworkScreen 含列表、详情与上传 | HomeworkScreen、HomeworkDetailScreen、HomeworkUploadDialog、HomeworkAttachments 等 | 原始弹层、上传状态、回执和附件 |
| 聚合与手动作业 | 聚合分发在 shell，手动列表与详情后缀不同 | AssignmentDestination、AggregatedAssignmentDetailScreen、ManualAssignmentDestination 与两份手动 Screen | 四来源、忽略、Markdown、返回路径 |
| CITEL | CitelScreen 同时呈现列表和详情 | CitelDetailScreen 独立；保留设置、批量缓存和 CitelModel | 判题、缓存、账号共用模型 |
| 物理在线 | PhyVlabAccount 内含模型与设置页 | PhyVlabAccountModel、PhyVlabSettingsScreen、PhyVlabDetailScreen 和确认弹窗 | 账号保存、验证码与最终确认 |
| 演示实验与物理实验 | PhysicsDemoScreen 内含设置；PhysicsLabSettings 兼有表单 | PhysicsDemoSettingsScreen、PhysicsLabSettingsScreen，原查询与表单保留 | 双路由入口、账号启用与同步 |
| 邮箱 | MailboxScreen 包含文件夹、列表、正文和写信 | MailboxFolderPane、MailboxListPane、MailboxDetailScreen、MailboxComposeScreen | 草稿、回复、返回优先级、三栏布局 |
| 首页与登录 | HomeScreen、共享根包 LoginScreen 各自承载多种内容 | 首页拆周历、日事件、截止提醒和变更；登录拆背景、输入与验证码 | 时钟读取、首帧、自动登录与版本标识 |
| 成绩与教室 | 筛选、列表、详情各自在同一个业务大文件中 | 各模块拆详情和筛选，成绩保留 GradeRules，人数估计与占用分开 | 成绩多选、非教学周和课程类别色 |
| 图书馆 | LibraryScreen、LibrarySeatScreen、LibrarySeatRulePanel | 借阅与续借、房间详情、地图、手势、规则记录各自独立 | 跨日、预约确认、部分失败、离页回查 |
| 课件和回放 | CoursewareScreen、PlaybackWorkspace 与播放器控制层 | 目录树、详情、任务页与播放器控件分开 | 后台下载、取消、播放进度、沉浸式布局 |
| 设置与版本 | SettingsScreen 集中更新、版本和设置项 | 设置行、版本卡、说明正文分开，保留 LocalVersionLabel 和更新契约 | 四处版本显示一致，热更新入口与启动保护原位 |
| 论坛 | 基线没有论坛模块 | 新增 domain/forum、data/forum、feature/forum 与独立引擎，按 F0–F3 接入 | Off 零入口、零请求；主动确认与学校身份隔离 |

#### 早期示意图与实施稿的取舍

以下六个早期建议名仅用于对照，**不要按这一列再建同名文件**。

| 早期文件名 | 实施稿采用 | 原因 |
|---|---|---|
| `AppNavigator.kt` | `F/shell/ShellNavigator.kt` | 保留已有返回栈与跨宿主状态的所有者，注册策略单独抽取。 |
| `NativeNavigation.kt` | `F/shell/NativeShell.kt`、`NativeHostState.kt` 和原有宿主桥 | Swift 仍依赖 NativeShellKt，避免创建第二套导航。 |
| `HomeworkUploadSheet.kt` | `F/homework/HomeworkUploadDialog.kt` | 迁出已有对话框，保留原承载与关闭方式。 |
| `HomeworkComponents.kt` | `F/homework/HomeworkAttachments.kt`、`HomeworkFilters.kt`、`HomeworkTransferState.kt` 等 | 附件、筛选和传输状态有不同调用者与测试。 |
| `CitelScreenModel.kt` | `F/citel/CitelModel.kt` | 现有模型同时管理账号、缓存和任务，保持现有作用域。 |
| `MailboxComponents.kt` | `F/mailbox/MailboxFolderPane.kt`、`MailboxListPane.kt`、`MailboxDetailScreen.kt` 等 | 保留单栏和多栏的复用边界。 |

另有三处路径差异。`AppRoute.kt` 继续在 `shell/`，已注册的路由对象不整体迁包。早期 `components/button`、`dialog`、`scaffold` 和 `assignment/components` 暂不建空目录，按钮随实际归属维护，统一页面框架和弹层桥仍归 shell，作业共用件先留在 assignment。`HomeworkScreenModel.kt` 和 `PhyVlabScreenModel.kt` 均原路径保留。

#### 旧路径逐一转到哪里

下表只列**旧路径退出目标树**的 33 项，含 2 项 R6 可选移动。改名后的文件可能还需拆出声明。仅抽出部分逻辑的原文件不在这张表中，仍按第 5 节保留。`F/` 是 `C/feature/`，其余别名见本章路径约定。

<details>
<summary>展开 33 条路径对照，含 Android、桌面、iOS 和测试</summary>

| 工单 | 旧文件 | 目标文件 | 操作 |
|---|---|---|---|
| R3a | `F/shell/MoreWorkspace.kt` | `F/more/MoreScreen.kt` | 移动并改名 |
| R3a | `F/shell/ApplicationLayout.kt` | `F/more/ApplicationLayout.kt` | 移动 |
| R3a | `F/shell/ApplicationHiddenSheet.kt` | `F/more/ApplicationHiddenSheet.kt` | 移动 |
| R3a | `CT/feature/shell/ApplicationLayoutTest.kt` | `CT/feature/more/ApplicationLayoutTest.kt` | 移动 |
| R3a | `DT/feature/shell/ApplicationLayoutPersistenceTest.kt` | `DT/feature/more/ApplicationLayoutPersistenceTest.kt` | 移动 |
| R3a | `DT/feature/shell/MoreWorkspaceEditingRenderTest.kt` | `DT/feature/more/MoreWorkspaceEditingRenderTest.kt` | 移动 |
| R3a | `DT/feature/shell/MoreWorkspaceGridRenderTest.kt` | `DT/feature/more/MoreWorkspaceGridRenderTest.kt` | 移动 |
| R5 | `F/otherfunction/OtherFunctionScreen.kt` | `F/otherfunction/OtherFunctionComponents.kt` | 改名 |
| R5 | `F/assignment/ManualAssignmentsWorkspace.kt` | `F/assignment/ManualAssignmentScreen.kt` | 改名 |
| R5 | `F/assignment/ManualAssignmentDetail.kt` | `F/assignment/ManualAssignmentDetailScreen.kt` | 改名 |
| R5 | `F/phyvlab/PhyVlabAccount.kt` | `F/phyvlab/PhyVlabAccountModel.kt` | 改名 |
| R5 | `F/physicslab/PhysicsLabSettings.kt` | `F/physicslab/PhysicsLabSettingsScreen.kt` | 改名 |
| R5 | `F/courseware/PlaybackWorkspace.kt` | `F/courseware/PlaybackScreen.kt` | 改名 |
| R6 | `F/common/ConnectedChoiceRow.kt` | `F/components/input/ConnectedChoiceRow.kt` | 移动 |
| R6 | `F/common/GroupedCardRow.kt` | `F/components/card/GroupedCardRow.kt` | 移动 |
| R6 | `F/common/ExpressiveStatusIndicator.kt` | `F/components/state/ExpressiveStatusIndicator.kt` | 移动 |
| R6 | `F/common/WorkspaceStates.kt` | `F/components/state/WorkspaceStates.kt` | 移动 |
| R6 | `F/common/ExpressiveDetailPane.kt` | `F/components/layout/ExpressiveDetailPane.kt` | 移动 |
| R6 | `F/common/ExpressiveShapeMark.kt` | `F/components/shape/ExpressiveShapeMark.kt` | 移动 |
| R6 | `F/common/ExpressivePress.kt` | `F/components/interaction/ExpressivePress.kt` | 移动 |
| R6 | `F/common/FocusVisible.kt` | `F/components/interaction/FocusVisible.kt` | 移动 |
| R6 | `F/scroll/DesktopPagerWheel.kt` | `F/components/scroll/DesktopPagerWheel.kt` | 移动 |
| R6 | `F/scroll/DesktopTouchScroll.kt` | `F/components/scroll/DesktopTouchScroll.kt` | 移动 |
| R6 | `F/shell/AppleMenuPicker.kt` | `F/components/input/AppleMenuPicker.kt` | 移动 |
| R6 | `F/assignment/AssignmentListWithScrollToTop.kt` | `F/components/scroll/AssignmentListWithScrollToTop.kt` | 移动 |
| R6 | `A/feature/shell/AppleMenuPicker.android.kt` | `A/feature/components/input/AppleMenuPicker.android.kt` | 移动 |
| R6 | `A/feature/assignment/AssignmentScrollToTopButton.kt` | `A/feature/components/scroll/AssignmentScrollToTopButton.kt` | 移动 |
| R6 | `I/feature/shell/AppleMenuPicker.ios.kt` | `I/feature/components/input/AppleMenuPicker.ios.kt` | 移动 |
| R6 | `I/feature/assignment/AssignmentScrollToTopButton.ios.kt` | `I/feature/components/scroll/AssignmentScrollToTopButton.ios.kt` | 移动 |
| R6 | `J/feature/shell/AppleMenuPicker.desktop.kt` | `J/feature/components/input/AppleMenuPicker.desktop.kt` | 移动 |
| R6 | `J/feature/assignment/AssignmentScrollToTopButton.kt` | `J/feature/components/scroll/AssignmentScrollToTopButton.kt` | 移动 |
| R6 可选 | `F/shell/SessionRefreshCoordinator.kt` | `C/sync/SessionRefreshCoordinator.kt` | 移动 |
| R6 可选 | `CT/feature/shell/SessionRefreshCoordinatorTest.kt` | `CT/sync/SessionRefreshCoordinatorTest.kt` | 移动 |

</details>

合作者应先从旧路径找到工单，核对新包、文件名与原文件中保留的公开声明，再更新调用方、实际平台实现和测试。例子是 `AppleMenuPicker.kt`，公共声明、三个实际实现及其调用必须同批迁移。反过来，若目标只是在考试详情新增一行字段，只改共用字段正文及对应测试，无需新增路由。

<a id="part-2"></a>

## 2. 交付顺序与负责人

从 [D0 文档评审](#pr-pilot) 开始，合入后依次做 R0 基线和 R1 路由注册。**只做文件重构时，按 R 系列推进即可。** 下面列出 1 项规划、68 项常规重构、3 项可选整理（R4x1、R4x2、R6-08）和 22 项论坛候选工作。实际 PR 数量取决于评审范围，不提前批量创建分支。

| 工单 | 负责人建议 | 依赖 | 可单独合并的交付 | 出口条件 |
|---|---|---|---|---|
| D0 | 规划维护者 | 基线 | 评审计划与两份索引 | 文档可达，工单依赖与验收项可核对 |
| R0 | 测试 + 各宿主 | D0 | 采集脱敏对照、补齐契约测试、确认 Tinker 固定路径 | 每个已知失败有同环境基线复跑 |
| R1 | 导航 | R0 | 只合并两套 entryProvider，不搬页面 | 24 种注册、48 个路由值、三类容器路径逐一对照 |
| R2 | 共享 UI | R1 | 考试试点，先正文后入口 | 三种详情承载、返回和日历操作一致 |
| R3 | 应用页 + 课程 | R2 | 分两个 PR 拆应用入口和课程详情 | 原有排序、隐藏、课表详情和导出无差异 |
| R4 | 各功能维护者 | R2，应用页部分依赖 R3 | 按路由表一次迁一个业务，保持外层副作用 | 每个入口有独立回归，最后瘦身分发器 |
| R5 | 业务维护者 | 对应的 R2、R3 或 R4 工单 | 按文件清单拆大页面，每组可单独回退 | 页面行为、滚动与状态生命周期相同 |
| R6 | 公共 UI + 平台 | R4 稳定后 | 分批整理组件和非桥接类，复核原生导出 | 四端编译及模拟器/桌面实测 |
| F0 | 论坛数据 + 站方接口负责人 | D0 后可与 R0 并行 | 离线协议样本、只读边界、停用开关，独立于 UI | 无真实请求，待确认项有书面结论后才能开放对应能力 |
| F1 | 论坛 UI + 导航 | R3、F0 | 「应用」入口和确认搜索，原帖外跳 | 关闭零差异，开启仅增加约定入口 |
| F2 | 论坛数据 + UI | F1、读接口约定 | 访客板块、分页、搜索、原生列表 | 无学校会话、无后台抓取，故障局部化 |
| F3 | 论坛阅读 + 平台 | F2、内容展示约定 | 原生正文、楼层与分享，图片和本地收藏分别评审 | 内容安全、删除、缓存与退出规则验收 |
| F4 | 后续专项 | 站方身份及治理协议 | 独立登录、写入、举报屏蔽、通知和一级入口候选 | 另立需求、权限、设计和发布评审 |

**论坛最短接入路径为 D0 → R0 → R1 → R2 → R3，与并行的 F0 汇合后进入 F1。** R4–R6 可以按业务维护窗口陆续做。导航维护者串行改 `ShellDestinations.kt`、`AppRoute.kt`、`ShellLayout.kt` 和 `ShellNavigator.kt`，功能维护者可先交付纯正文和测试，再由同一集成者接线。若 F1 先合并，后续机械迁移要携带论坛分支和开关测试。一次评审不同时增加功能和迁移老代码。

<a id="pr-workflow"></a>

### 2.1 从第一份 PR 开始

**本地 `chore/refactor-file-structure` 贯穿整个重构周期。** D0 从同名远端分支向 `main` 提交计划和两份索引。D0 评审期间只向该远端分支推送文档修订。后续仍在这个本地分支开发和提交，每批按表中名称单独推送远端 PR 分支，目标均为 `main`。最后一批合入后无需再提全量 PR。

**工单导航**　[规划与试点](#pr-pilot) · [业务路由](#pr-routes) · [页面正文](#pr-screens) · [公共组件](#pr-components) · [论坛](#pr-forum) · [PR 交接单](#pr-checklist)

1. **选一行。** 第 2.2–2.6 节每行对应一个候选 PR。工单号用于交接，GitHub 编号在建 PR 后填写。表内自上而下是推荐顺序，同一行按箭头从左到右分次提交。前置工单须已合入，多个编号须全部满足。无依赖、文件不重叠的工作可并行。同一导航文件按第 2 节的约定串行改动。
2. **确定基线。** D0 沿用当前跟踪关系。后续在本地 `chore/refactor-file-structure` 上用 `git status --short --branch` 核对工作区，保护无关改动。前一批合入后执行 `git fetch origin main`，再用 `git merge --ff-only origin/main` 快进本地重构分支。若因压缩合并等原因无法快进，先核查两边的独有提交，保留未交付内容，确认后再同步主线。记录 `git rev-parse origin/main` 和本批起始提交。
3. **组织提交。** 优先加能在旧实现上运行的对照测试，再提取声明，最后移动文件或接入调用方。每个提交保持可编译，移动时一并修正导入、测试路径和必要的转发。拆包与行为变更分开。中文提交示例为 `test: 固定宽窄屏路由注册预期`、`refactor: 提取共用路由注册表`。审查时可用 5–20 个文件、约 500 行以内的逻辑改动估算工作量，纯移动另计，规模小的改动无需凑数。单批若需要两个独立回退点，先在本表增列工单再拆 PR。
4. **发起评审。** 按路径暂存，用 `git diff --cached --name-status` 和 `git diff --cached --check` 核对范围。提交后检查 `git log --oneline origin/main..HEAD`、`git diff --check origin/main...HEAD` 与 `git diff --stat origin/main...HEAD`。若只包含本批提交，显式执行 `git push origin HEAD:refs/heads/<本批远端分支名>`，例如 R0 用 `git push origin HEAD:refs/heads/chore/refactor-baseline`。后续批次不使用无参数的 `git push`，也不用 `-u` 改绑长期开发分支。PR 选择目标 `main`、来源为本行远端分支，标题带工单号，正文使用第 9.3 节。
5. **验收再交接。** 工单表只列专项检查，代码 PR 还须执行第 9 节适用的测试与平台验证，附实跑结果和未覆盖项。评审期间若基线变化，核对最新差异并复验受影响部分。按仓库规则取得至少 1 个审批，由仓库所有者合并。确认变更已进 `main`、无遗漏且无人依赖后，可清理本批远端 PR 分支及临时交付工作树。始终保留本地重构分支。保留 PR 链接和合并提交供回退，本表不记录实时进度。

**提交范围混杂时**，例如压缩合并后仍能看到上批提交，或本地已开始下一批，先停止直接推送。按仓库工作树约定在最新 `origin/main` 上建立临时交付分支，按顺序用 `git cherry-pick` 选入本批提交，复查差异并重新验证后仅推送该分支。开发和评审修订继续在本地重构分支完成。

<a id="pr-pilot"></a>

### 2.2 D0、R0–R3 · 规划、基线与试点

| 工单 | 远端 PR 分支名 | 前置工单 | 提交顺序 | 本批验收标准 |
|---|---|---|---|---|
| D0 | `chore/refactor-file-structure` | 无 | 本计划 → 两份文档索引 | 仅下列三份文档，链接、工单依赖、分支名和目标树可核对 |
| R0 | `chore/refactor-baseline` | D0 | 固定路由与副作用预期 → 补考试、课表对照测试 | 第 3.1 节五组测试在旧实现上运行，已有失败可复现，核对第 3.2 节补丁路径 |
| R1 | `chore/route-registry` | R0 | 固定宽屏例外 → 提取布局策略 → 两处共用注册表 | 24 种注册、48 个旧值、8 个宽屏例外一致，三种宿主单次挂载 |
| R2a | `chore/exam-detail-content` | R1 | 抽考试字段 → 复用正文 → 拆独立详情页 | 独立页、右栏、弹层字段一致，后两者保留日历，关闭清选中 |
| R2b | `chore/exam-destination` | R2a | 迁考试列表入口 → 迁详情入口 | 同步状态、顶栏、返回目标不变，原生返回与宽屏切换均有对照 |
| R3a | `chore/application-page` | R2b | 提取网格与图标 → 同迁应用页及测试 → 接入 MORE | 拖动只保存一次，隐藏、恢复、重启后顺序与旧版一致 |
| R3b | `chore/course-detail` | R2b | 抽取课程详情正文 → 接入 SCHEDULE | 普通课、选课、跨节与合并事件都可返回，周次、导出、概览净空不变 |

**D0 的文件范围**为 `docs/plans/forum-ready-refactor.md`、`docs/plans/README.md` 和 `docs/README.md`。先检查未跟踪的计划文件已纳入暂存范围，逐份预览索引和章节跳转，再检查分支名唯一、前置工单可达、每行均有验收标准。`memory.md`、`history_full.md` 的本地记录单独保留。按基线 `.github/workflows/kmp-security-check.yml` 的路径过滤，这三份文档不会自动触发该工作流。D0 无需构建应用。

<a id="pr-routes"></a>

### 2.3 R4 · 按业务迁出分发器

每行只迁第 4.3 节对应的路由和必要回调，保留三项校园弹窗保护。按下表顺序串行修改 `ShellDestinations.kt`，前置列表示业务依赖。每次迁移后对照 R0 的导航次数和副作用顺序。R4g 的动作与正文按第 4.4 节先拆，再接聚合入口。

| 工单 | 远端 PR 分支名 | 前置工单 | 提交顺序 | 本批验收标准 |
|---|---|---|---|---|
| R4a1 | `chore/destination-grades` | R2b | 迁成绩入口 → 绑定原筛选回调 | 多选、排序、清选和切账号恢复一致 |
| R4a2 | `chore/destination-other` | R3a | 迁校历 → 迁成绩单入口 | 校历链接外跳，成绩单仍走下载网关 |
| R4a3 | `chore/destination-changelog` | R3a | 迁更新日志 → 核对版本来源 | 补丁标签与内嵌说明一致 |
| R4a4 | `chore/destination-library` | R3a | 迁借阅入口 → 核对续借回调 | 模拟续借后立即离页，账号仍完成回查 |
| R4a5 | `chore/destination-seats` | R3a | 迁选座入口 → 接原规则面板 | 模拟预约状态、规则面板、成功回顶一致 |
| R4b1 | `chore/destination-classroom` | R3a | 迁教室列表 → 迁楼宇详情 | 人数估计、楼名、返回位置一致 |
| R4b2 | `chore/destination-occupancy` | R3a | 迁占用查询 → 迁占用详情 | 周次与紧凑栏一致，不串入人数估计 |
| R4c1 | `chore/destination-settings` | R2b | 迁设置主页 → 核对账号及更新动作 | 退出确认、更新、存储扫描各触发一次 |
| R4c2 | `chore/destination-settings-detail` | R4c1 | 迁助手、外观、导航 → 迁小花与存储 | 五项标题、宽屏例外、初始化及专属刷新符合第 4.1 节 |
| R4c3 | `chore/destination-physics-demo` | R4c1 | 迁演示实验设置 → 迁查询 | 设置返回原页，刷新只作用于演示实验 |
| R4c4 | `chore/destination-physics-lab` | R4c1 | 迁物理实验共用入口 → 核对两种路由 | 两入口共用已有页面，保留各自宽度策略 |
| R4d | `chore/destination-mailbox` | R3a | 迁邮箱列表与详情 → 迁写信 | 详情使用原生容器，写信标题、草稿和取消返回一致 |
| R4e1 | `chore/destination-courseware` | R3a | 迁课件入口 → 接回导出回调 | 目录选择、批量导出、取消和失败恢复一致 |
| R4e2 | `chore/destination-playback` | R4e1 | 迁回放列表及详情 → 迁播放器 | 全屏保持沉浸，空请求退栈，后台下载不中断 |
| R4f1 | `chore/destination-homework` | R2b | 迁课程平台作业列表 → 迁详情 | 搜索、会话恢复、上传状态不丢失 |
| R4f2 | `chore/destination-phyvlab` | R3a | 迁物理在线设置 → 迁列表和详情 | 验证码来源、确认与重试次数不变 |
| R4f3 | `chore/destination-citel` | R3a | 迁设置与批量缓存 → 迁列表和详情 | 账号开关、缓存、判题和附件一致 |
| R4g1 | `chore/destination-manual` | R2b | 迁手动作业列表 → 迁详情 | 缓存初始化不联网，创建、编辑和忽略可回到原入口 |
| R4g2 | `chore/assignment-open-actions` | R4f1、R4f2、R4f3、R4g1 | 抽取来源选择 → 接回 Markdown 和跳转 | 四来源目标正确，待处理原生跳转清空后只入栈一次 |
| R4g3 | `chore/destination-assignments` | R4g2 | 抽聚合详情正文 → 迁聚合入口 | 聚合开关两态验证四来源、右栏、忽略、导出和返回 |
| R4h | `chore/destination-home` | R4g3 | 迁首页入口 → 核对分发器剩余职责 | 原生 Tab、今日请求、公告、借阅提醒和变更跳转一致，节流不变 |

**R4 收尾**需确认 R4a1 至 R4h 所有必选工单已合入，逐项对照第 4.3 节的 48 个旧值。以下两项仅在存在明确收益且能证明行为等价时单独评审，不阻塞后续阶段。

| 工单 | 远端 PR 分支名 | 前置工单 | 提交顺序 | 本批验收标准 |
|---|---|---|---|---|
| R4x1 | `chore/mailbox-back-policy` | R4d | 对照两处回退判断 → 仅提取纯函数 | 两个宿主仍分别持有状态，草稿优先级与回退次数相同 |
| R4x2 | `chore/shell-route-effects` | R4h | 固定事件轨迹 → 原层级提取副作用 | key、销毁顺序、30/45 秒节流和初始化次数逐项一致 |

<a id="pr-screens"></a>

### 2.4 R5 · 按页面拆正文

每行对应第 5 节同名业务的声明。已在 R2、R3、R4g 迁出的详情只做回归。下表可在各自的入口合入后开始，共享同一源文件的工单依次进行。纯改名和改包的提交只调整路径、引用及对应测试。

| 工单 | 远端 PR 分支名 | 前置工单 | 提交顺序 | 本批验收标准 |
|---|---|---|---|---|
| R5-01 | `chore/screen-exam` | R2b | 提取考试摘要 → 提取卡片 | 列表筛选、详情日历差异及弹层测高不变 |
| R5-02 | `chore/course-week-state` | R3b | 抽课表状态 → 抽周次映射 | 首次周、缓存周、非教学周、手选周不被迟到结果覆盖 |
| R5-03 | `chore/course-grid` | R5-02 | 抽布局计算 → 拆普通与紧凑网格 | 重叠、跨节、事件合并、懒列表键一致 |
| R5-04 | `chore/course-controls` | R5-03 | 拆控制栏与日期选择 → 拆周翻页 | 切学期、前往日期、滑动与选周同步 |
| R5-05 | `chore/course-packages` | R5-04 | 分别移入 grid、controls、detail → 核查旧包引用 | 调用和测试定位正确，普通课与选课均可导出 |
| R5-06 | `chore/home-agenda` | R4h | 抽日事件与排序 → 拆周历 | 跨日计数、周历滚动位置与 30 秒时钟归属不变 |
| R5-07 | `chore/home-due-changes` | R5-06 | 拆截止提醒 → 拆变更列表及弹层 | 还书与作业计数、变更跳转、首页锚点一致 |
| R5-08 | `chore/seat-map` | R4a5 | 抽手势计算 → 抽地图绘制 | 缩放中心、边界和手势取消一致 |
| R5-09 | `chore/seat-booking` | R5-08 | 拆日期和房间概览 → 拆详情、预约与文案 | 跨日时段、模拟确认、预约记录和回顶一致 |
| R5-10 | `chore/seat-rules` | R4a5 | 拆统计 → 拆筛选记录与说明 | 宽窄布局、部分失败和禁用时段正确 |
| R5-11 | `chore/screen-library` | R4a4 | 拆借阅卡片 → 拆续借操作与结果 | 未确认零提交，模拟成功离页后仍回查 |
| R5-12 | `chore/screen-grades` | R4a1 | 拆摘要与筛选 → 拆列表与详情 | 按账号恢复选择，异常分数排除，GradeRules 无差异 |
| R5-13 | `chore/screen-classroom` | R4b1 | 拆楼宇详情 → 拆筛选 | 人数估计、搜索、排序及返回位置一致 |
| R5-14 | `chore/screen-occupancy` | R4b2 | 拆占用详情 → 拆周选择与图例 | 跨学期、非教学周及图例颜色一致 |
| R5-15 | `chore/screen-other` | R4a2 | 分离校历与成绩单 → 改名公共框架 | 校历链接、成绩单语言和下载网关不变 |
| R5-16 | `chore/homework-detail` | R4f1 | 拆详情和筛选 → 抽加载与 Markdown | 容器不变，会话恢复次数及导出内容一致 |
| R5-17 | `chore/homework-transfer` | R5-16 | 抽传输状态 → 拆附件与上传弹窗 | 模拟取消、失败、回执，任务所有者及弹窗类型不变 |
| R5-18 | `chore/screen-manual` | R4g3 | 依次改名手动列表和详情 → 核对聚合调用 | 函数名保留，独立与聚合入口的编辑、导出、忽略一致 |
| R5-19 | `chore/screen-citel` | R4f3 | 拆详情 → 复用判题与导出反馈 | 批量缓存和设置仍共用原模型 |
| R5-20 | `chore/citel-status` | R5-19 | 锁定判题样本 → 提取领域规则并转发 → 切换首页调用 | 旧入口与首页 AC、分数判定一致，不改账号层 |
| R5-21 | `chore/phyvlab-account` | R4f2 | 拆设置页 → 改名账号模型文件 | 验证码刷新、保存与清除回调不变 |
| R5-22 | `chore/phyvlab-detail` | R5-21 | 拆活动行与详情 → 拆确认弹窗 | 未勾选不提交，模拟校园网失败可恢复 |
| R5-23 | `chore/physics-demo-settings` | R4c3 | 提取演示实验设置 → 核对查询入口 | 设置和结果分离，查询、返回行为不变 |
| R5-24 | `chore/physics-lab-settings` | R4c4 | 改名物理实验设置文件 → 核对引用 | 表单函数名、双路由和同步开关不变 |
| R5-25 | `chore/mailbox-panes` | R4d | 拆文件夹和列表 → 拆邮件详情 | 分页、正文、表格和多栏共用同一模型 |
| R5-26 | `chore/mailbox-compose` | R5-25 | 拆写信和收件人处理 → 核对返回 | 草稿、回复、取消和返回优先级一致，用假实现发信 |
| R5-27 | `chore/screen-courseware` | R4e1 | 拆目录树与进度 → 拆详情正文 | 批量选择、保存路径和失败进度一致 |
| R5-28 | `chore/playback-screens` | R4e2 | 拆详情与任务页 → 改名剩余列表 | 切流、离页、重进后任务与已存输出一致 |
| R5-29 | `chore/playback-controls` | R5-28 | 拆抽屉与引导 → 拆进度及状态层 | 手势、方向、计时、可见性与沉浸层级不变 |
| R5-30 | `chore/screen-settings` | R4c2 | 补设置布局对照 → 拆开关、版本卡与说明 | 四处版本一致，更新下载类型和确认动作不变 |
| R5-31 | `chore/flower-settings` | R4c2 | 拆提供方选择 → 拆预览控件 | 切换来源、密钥清除与原作用域一致 |
| R5-32 | `chore/top-bar-actions` | R4收尾 | 拆按钮 → 拆同步状态弹窗 | 顶栏玻璃、搜索、刷新、部分失败提示及原生桥一致 |
| R5-33 | `chore/bottom-navigation` | R5-32 | 拆浮动栏 → 拆导航项 | 位置、动画、点击区、键盘和辅助功能一致 |
| R5-34 | `chore/login-screen` | R5前序 | 拆背景 → 拆凭据输入 → 拆验证码 | 宽窄屏焦点、手动验证码、密码最多提交一次、版本标识与平台输入桥不变 |

`R4收尾` 指第 2.3 节的整批核对，`R5前序` 指 R5-01 至 R5-33 全部合入。登录单列为 R5 最后一批。若 F1 已接入，课表分包时同时验证已有论坛回调和关闭态。

<a id="pr-components"></a>

### 2.5 R6 · 公共组件和跨平台实现

R4 收尾后按第 6 节移动。涉及同一调用方时与 R5 错开。跨平台控件的公共声明和 Android、桌面、iOS 三套实现须在同一提交迁移，保留现有公开入口、原生桥和测试断言。

| 工单 | 远端 PR 分支名 | 前置工单 | 提交顺序 | 本批验收标准 |
|---|---|---|---|---|
| R6-01 | `chore/components-input-card` | R4收尾 | 迁选择行 → 迁分组卡片 | 触区、排列和选中状态一致 |
| R6-02 | `chore/components-state` | R4收尾 | 迁状态指示器 → 迁工作区状态 | 加载、空态、错误与重试语义一致 |
| R6-03 | `chore/components-layout` | R4收尾 | 迁详情布局与形状 → 迁按压和焦点 | 双栏布局、桌面焦点和减少动态效果一致 |
| R6-04 | `chore/components-scroll` | R4收尾 | 迁滚轮翻页 → 迁触控滚动 | 列表、弹层和顶栏滚动反馈一致 |
| R6-05 | `chore/components-scroll-top` | R6-04 | 同迁回顶列表及各端按钮 → 核对业务引用 | 四端编译，聚合和独立列表回顶一致，iOS 保留原生按钮 |
| R6-06 | `chore/components-menu` | R4收尾 | 同迁菜单、锚点及各端实现 → 核对调用方 | 四端编译，iOS 系统菜单和其他端回退各触发一次 |
| R6-07 | `chore/navigation-sections` | R4收尾 | 提取导航纯策略 → 保留必要转发 | 旧 ID、枚举顺序、底栏、快捷入口不变，与 F1 错开 |
| R6-08 | `chore/session-refresh` | R4收尾 | 可选，协调器与测试同迁 → 核对全部恢复入口 | 并发恢复互斥，每批最多恢复一次，密码提交不重放 |

**重构收尾**按第 1.4 节核对 33 条路径，未选 R6-08 时两条可选路径留在原位。对照第 11 节标明跳过的可选项和未启用的论坛能力。按第 9 节汇总四端回归与剩余风险，发现问题单独修复，不为匹配目录树创建空文件或补一个全量迁移 PR。

<a id="pr-forum"></a>

### 2.6 F0–F4 · 论坛功能单独评审

F0 可与 R0 并行。F1 等 R3a、R3b 和 F0 合入后开始。F1 外跳只使用已确认的主机和路径。F2、F3 按第 7.1 节逐项核实站方约定，未确认时仅用离线样本，若只允许外跳则停在 F1。每批按第 9.1 节补对应测试，默认 Off，保留学校登录、网络、同步和存储边界。

| 工单 | 远端 PR 分支名 | 前置工单 | 提交顺序 | 本批验收标准 |
|---|---|---|---|---|
| F0a | `feat/forum-policy` | D0 | 定义访问模式与搜索意图 → 校验链接与端点 | 离线测试覆盖非法链接、空词和编码，未知板块不扩大范围 |
| F0b | `feat/forum-access` | F0a | 注入默认关闭策略 → 验证惰性装配 | 无新入口、请求、持久键或客户端，公开构造与 iOS 桥不变 |
| F1a | `feat/forum-external` | F0b、R3a、R3b | 接系统外跳 → 接应用图标和隐藏列表 | 开关往返保留排序与隐藏，Android 两宿主和 Apple、桌面端均验证，失败可手动打开 |
| F1b | `feat/forum-course-search` | F1a | 拆确认弹层 → 接普通课与选课 | 取消零发送，确认只发送批准字段，不叠弹层，地址未知时仅提供主页与复制 |
| F1c | `feat/forum-exam-search` | F1b | 复用确认流程 → 接考试详情 | 不传时间地点，日历按钮和返回位置不变，External 无 API 请求 |
| F2a | `feat/forum-models` | F1c | 定义板块、主题、分页和失败 → 映射离线样本 | 缺字段、乱序、权限、删除和损坏响应能区分 |
| F2b | `feat/forum-client` | F2a | 同批实现独立引擎 → 接只读客户端 | 四端不带学校凭据，拒绝跨域跳转，模拟超时、限流和服务失败 |
| F2c | `feat/forum-repository` | F2b | 实现分页及去重 → 接运行时与释放 | 重复页终止、慢结果丢弃，切账号或构造失败释放资源 |
| F2d | `feat/forum-list` | F2c | 实现列表状态 → 接板块、搜索及加载更多 | 假数据验证空态、离线、部分失败、重试、取消和宽窄布局 |
| F2e | `feat/forum-navigation` | F2d | 绑定实例状态 → 同批接路由、应用入口和刷新 | 仅新增 FORUM，停用拒绝直达，桌面刷新不触发 MIS，课程和考试仍外跳 |
| F2f | `feat/forum-launch-bridge` | F2e | 按需增加句柄存储 → 接各端参数通道 | 双宿主不串内容，重建可绑定，过期、退栈或退出后无法重放 |
| F2g | `feat/forum-in-app-search` | F2e、跨宿主验收 | 可选，接课程 → 接考试 | 返回原页锚点，关键词不进路由或日志，未通过隔离验收保留 F1 |
| F3a | `feat/forum-posts` | F2e | 定义楼层和作者 → 扩展只读查询与解析 | 隐藏内容、脚本、跟踪资源不展示或加载，超限回原帖 |
| F3b | `feat/forum-discussion` | F3a、跨宿主验收 | 接详情状态和正文 → 接讨论路由及返回 | 新增 FORUM_DISCUSSION，切帖不串楼，删除或权限收回即清正文 |
| F3c | `feat/forum-share` | F3b | 经确认后接分享 → 验证取消 | 仅分享规范原帖链接，无查询或身份信息 |

**跨宿主验收**指第 8.2 节的实例隔离测试。现有通道足够时附测试证据，否则先合入 F2f。F2g 可跳过，F3 阅读不依赖课程搜索。F2e、F3b 若与 R4 或 R6 改同一导航文件，先等在审 PR 合入，再同步最新 `main` 并单独交付，重跑旧路由回归。

#### 可选与暂缓事项

以下只预留分支名。每项在第 7.1 节相应范围获确认并完成专项设计后再决定是否立项。F4 不属于本轮交付，所列依赖为建议顺序，届时再细分平台与业务工单，不预建分支或空类。

| 工单 | 远端 PR 分支名 | 前置工单 | 提交顺序 | 本批验收标准 |
|---|---|---|---|---|
| F3d | `feat/forum-images` | F3b | 确认来源和限制 → 按需加载 | 未获允许时零请求，失败可回原帖 |
| F3e | `feat/forum-bookmarks` | F3b | 明确数据归属 → 存储和迁移测试 → 收藏入口 | 跨版本打开、切账号、清除和退出隔离通过 |
| F4a | `feat/forum-identity` | F3b | 定义独立身份 → 安全存储与退出 | 不复用学校凭据，撤销授权后会话失效 |
| F4b | `feat/forum-moderation` | F4a | 确认治理流程 → 分别评审举报与屏蔽 | 模拟权限撤销、失败回执与重复操作 |
| F4c | `feat/forum-composer` | F4b | 明确写入权限 → 编辑与提交确认 | 模拟重复提交与不明确回执，禁止自动重发 |
| F4d | `feat/forum-notifications` | F4a | 确认通知范围 → 订阅与停用 | 未授权无通知，退出后不串账号 |
| F4e | `feat/forum-primary-entry` | F4a | 评审导航方案 → 单独接入口 | 关闭后原导航、排序和返回路径一致 |

<a id="part-3"></a>

## 3. R0 · 先冻结行为与 Android 补丁边界

### 3.1 建立可重复的参照

在独立工作树保留基线，位置遵循 `.artifacts/tree/codex/` 约定。固定 JBR、SDK、时区、模拟数据、屏幕密度和系统动画设置。先跑第 9 节命令，再对每批受影响的页面保存相同输入的前后结果。快照只放本机忽略目录。测试不读取真实账号、Token、邮件和成绩，预约、支付、上传、发信、发帖全部走假实现。禁止用线上写操作验证 UI。

| 建议新增测试 | 对照内容 |
|---|---|
| `CT/feature/shell/ExistingRouteContractTest.kt` | 独立的基线表列出旧字符串、是否原生可达、归属、标题、是否可作 Tab。禁用论坛时不改变旧结果，校园三入口只走弹窗。 |
| `DT/feature/shell/RouteRegistryParityTest.kt` | 按本计划第 4 节固定预期，实例化紧凑、宽屏、原生强制宿主。断言同一入口只挂载一次，重组不重复导航。 |
| `DT/feature/exam/ExamDetailParityTest.kt` | 短内容、缺字段、长名称及大字号，核对独立页、右栏、弹层字段与日历按钮差异。 |
| `DT/feature/course/CourseDetailParityTest.kt` | 普通课、选课、跨节、合并事件与无课周。点击详情和关闭不跳周。 |
| `DT/feature/shell/ExistingEffectsParityTest.kt` | 记录登录恢复、同步、公告、远程代理、作业加载、弹窗和关闭调用顺序与次数。相同事件序列下前后日志一致。 |

### 3.2 Tinker 保护清单

检查依据为 PR #148 的实际源码、`M/tools/android-hotfix/README.md`、`generate.py`、`M/androidApp/proguard-rules.pro` 和两个补丁工作流。现有补丁只覆盖专用规则入口。**论坛、新页面、包迁移、启动代码、数据库、资源和依赖变化全部走完整安装包。不要给论坛增加补丁入口。**

| 文件 | 逐项限制 | 验收 |
|---|---|---|
| `C/hotfix/AcademicRules.kt` | 原文件、包及 `AcademicRulesKt` 固定。保留 `coursePlaceDelimiters`、`weekPattern`、`homeworkListAlias`、`submittedAttachmentSelector`、`includeWeightedGrade` 的签名与非内联调用。 | 和基线逐字节比对，补丁工具与混淆规则仍定位到原类。 |
| `M/androidApp/src/main/java/team/bjtuss/bjtuselfservice/kmp/hotfix/HotfixRules.java` | 固定路径和方法，含小组件行数及旧版本接口。 | 小组件文字换行与 CI 样本均可复核。 |
| 同一 Java 根包中的 `BjtuApplication.java`、`HotfixDelegate.java`、`StartupGuard.java` | 分别固定加载器、补丁委托与首屏保护。`K/BjtuApplication.kt` 是 `kmp.update` 包的扩展文件，保留两种语言的同名文件，不合并。 | 清单类名、R8 keep、启动和进程行为不变。 |
| `K/MainActivity.kt`、`K/update/AndroidUpdateHost.kt` | 保留 `enteringScreen/rendered/leavingScreen` 时点、更新观察者与 `LocalVersionLabel` 提供者。论坛不开机初始化。 | 补丁冷启前后版本与首帧标记正确。 |
| `K/update/AndroidHotfix.kt`、`HotfixHttp.kt`、`HotfixVerification.kt`、`AndroidAppUpdateDownloads.kt` | 保留安装、下载、校验及整包回退。不能借用这些请求器调用论坛。 | 损坏、错误基包、重复序号、撤回和整包覆盖回归。 |
| `M/androidApp/src/{online,hotfixTest,hotfixCi}/kotlin/team/bjtuss/bjtuselfservice/kmp/update/HotfixSource.kt` | 三个文件各自原地保留。Gradle 属性选择一个加入 main，保持测试包、演练包和正式包隔离。 | `androidHotfixTest` 与 `androidHotfixCi` 互斥，`androidHotfixUpgrade` 只配合 CI。 |
| `C/data/homework/HomeworkJsonParser.kt`、`HomeworkSubmissionHtmlParser.kt`、`C/domain/course/Course.kt`、`C/domain/grade/GradeRules.kt`、`K/widget/CourseWidgetRenderer.kt` | 保留对规则的实际调用，不把结果复制进 Screen。 | 合成样本校验作业字段、附件、课表地点与单双周、成绩和小组件。 |
| `C/update/AndroidHotfixAsset.kt`、`AppUpdateChecker.kt`、`A/update/AndroidApkDownloader.kt` | 保留实际加载版本、发布源与下载路径。`C/LoginScreen.kt`、`F/settings/SettingsScreen.kt` 继续读取 `LocalVersionLabel.current`，`F/changelog/ChangelogWorkspace.kt` 继续读取 `runningAndroidPatch`。 | 登录、设置、检查更新、更新日志四处一致，系统应用信息仍按已装 APK。 |
| `M/androidApp/build.gradle.kts`、`proguard-rules.pro`、`src/main/AndroidManifest.xml`、`M/tools/android-hotfix/`、`.github/workflows/{android-hotfix-ci,android-hotfix,kmp-package}.yml` | 不改 applicationId、HOTFIX_ID、入口、工具链、签名、制品与归档约定。保留镜像脚本。 | 原始签名 APK、mapping、base.json 对应同一构建。禁止用同提交重编译替代已分发基包。 |

正式小补丁资格沿用现有 arm64、API 36/37、非 Debug 等检查。重构整包建立自己的新基线，老基包的补丁、撤回和归档仍独立维护。故障停用论坛和 Tinker 撤回是两套机制。不能靠补丁撤回恢复一次 UI 重构。

<a id="part-4"></a>

## 4. R1–R4 · 路由和业务入口逐文件迁移

### 4.1 R1 只合并注册

1. `F/shell/ShellLayout.kt` 保留两个 NavDisplay、转场、预测返回、系统栏、宽度计算、邮件优先返回和 forcedRouteId 直达。把约 207–355、546–694 行的两个注册块提到新文件 `F/navigation/RouteRegistry.kt`。保留 Navigation3 类型化 `entry<T>`，从 shell 传入绘制回调和当前宽度。注册器不保存 session，不创建第二个栈，避免记住过期回调。
2. 基线 `AppSection` 有 25 个枚举值，另有 23 个对象路由，共 48 个逻辑值。两个注册块各 24 种类型，`entry<AppSection>` 代表整个枚举。44 个值使用 `DestinationPage`，三项校园快捷入口通过弹窗处理，播放器单独处理。R1 不改这四个数。`F/shell/AppRoute.kt` 的 sealed 类型和对象留原包，避免破坏 sealed 直接子类同包约束与已保存路由。以后只向注册器登记一次。
3. 新增 `F/navigation/RouteLayoutPolicy.kt`。原生强制页和紧凑窗口沿用 `expanded=false`。宽屏下以下八个对象仍传 false：`CitelBatchCacheRoute`、`AiAssistantSettingsRoute`、`AppearanceRoute`、`FlowerQuotesSettingsRoute`、`StorageUsageRoute`、`PhysicsDemoSettingsRoute`、`PhysicsDemoRoute`、`PhyVlabSettingsRoute`。其余注册沿用窗口值，尤其 `NavigationSettingsRoute` 和 `PhysicsLabSettingsRoute` 仍为 true。用固定预期测试，不能让测试调用生产策略来生成答案。
4. `F/shell/ShellNavigator.kt` 保留 `sectionFor/pushOrOpen/pop/back`、窗口变窄归位与聚合模式切换。`NativeShell.kt` 保留 `nativeRouteTitle/nativeTabItems` 和文件名。`C/AuthenticatedSession.kt` 保留 `isNativeDetailRoute` 复用 `toAppRoute`。`NativeHostState.kt` 仍由原生容器持有。`F/shell/ShellPageScaffold.kt` 保留 `DestinationPage` 和现有参数，暂缓 TopBarConfig 改造。`ShellUi.kt`、`ShellData.kt`、`ShellActions.kt`、`ShellOverlays.kt`、`ShellRefresher.kt`、`AuthenticatedAppShell.kt` 维持状态与作用域归属。
5. 对照 `AuthenticatedSessionRouteTest`、`NativeShellBridgeTest`、`IndependentAccountNativeRouteTest`、`NativeNavigationBoundaryTest`、`NewMigrationNavigationTest`、`DestinationBottomClearanceTest`、`NativeSheetOwnershipTest`。Android 二级 Activity、iOS 原生 push/pop、iPad 双栏、桌面窗口缩放和多宿主同时存在时都要验证。失败仅回退注册器与两个调用点，保留 R0 的基线测试。

### 4.2 R2 考试试点与 R3 应用、课程入口

- **R2a** 在 `F/exam/ExamScheduleScreen.kt` 内先抽 `ExamDetailFields`，再搬到 `ExamDetailContent.kt`。仅合并课程名、类型、时间地点、状态和详情。`ExamDetailSheetBody` 和宽屏面板继续提供日历按钮，原独立详情不新增按钮。把 `ExamScheduleDetailWorkspace` 移到 `ExamDetailScreen.kt`，保留 `DisposableEffect` 的选择清除、不可用状态与净空。原文件只留列表编排、筛选与状态。`ExamScheduleScreenModel.kt` 和解析、模型、缓存保持原地。
- **R2b** 按下表迁走考试两个分支。目的地函数只接收原有状态、模型、导航、日历及必要回调。保持 refreshable、idleStatusText、同步详情入口和返回条件。主体函数仍能脱离导航单独渲染。不在正文再次包一层顶栏。
- **R3a** `F/shell/MoreWorkspace.kt` → `F/more/MoreScreen.kt`，保留入口函数名供现有测试和调用者使用。`ApplicationDragState`、`ApplicationGridTile`、`ApplicationHideButton`、`ApplicationDragGripIcon` 和紧耦合的拖动常量 → `F/more/ApplicationGrid.kt`。`ApplicationTileGlyph`、文字适配及校园三图标 → `F/more/ApplicationTileContent.kt`。`F/shell/ApplicationHiddenSheet.kt`、`ApplicationLayout.kt` 分别等名搬到 `F/more/`。保留所有 ID、默认配对、草稿、隐藏恢复和持久化时机。先用旧参数重现网格与隐藏弹窗，再共用同一份 tile 列表计算。保留 `applicationSections` 与导航设置的原选择逻辑。
- **R3b** `F/course/CourseScheduleScreen.kt` 的 `CourseDetailPanel/CourseDetailContent/CourseDetailLine` → 同包 `CourseDetailContent.kt`。沿用当前详情容器和事件对象，不新增路由。`CourseControlBar` 等无关逻辑留待 R5。课程和考试只预留可选的用户事件接口，R 系列不传入论坛动作，不留空行或透明按钮。
- `CT/feature/shell/ApplicationLayoutTest.kt`、`DT/feature/shell/ApplicationLayoutPersistenceTest.kt`、`MoreWorkspaceEditingRenderTest.kt`、`MoreWorkspaceGridRenderTest.kt` 按各自源码集迁至 `feature/more/`。核对 `AppSidebar.kt`、`CompactBottomNavigation.kt`、`F/settings/SettingsScreenModel.kt` 及所有同包调用。保留 UI 语义标签、测试选择器和 CI 过滤条件。

### 4.3 R4 分发器拆分表

来源均为 `F/shell/ShellDestinations.kt` 的 `when (route)`。每行仅迁指定分支内的状态接入、控件参数与正文调用。文件名相对 `F/`，共用一个目的地文件时按路由定义小函数。`ShellDestination` 继续穷举全部路由，调用业务函数。表中行号是合并提交中的分支起点。

| 批次与原行 | 路由值 | 目标 Kotlin 文件 | 迁移时保持 |
|---|---|---|---|
| 保留 364 | `CAMPUS_CARD`、`CAMPUS_NETWORK`、`ELECTRICITY` | `shell/ShellDestinations.kt` | 继续由 NativeHostState 与首页弹窗处理，分发器保留防误入保护 |
| R2 615/642 | `EXAMS`、`ExamDetailRoute` | `exam/ExamDestination.kt` | 同步态、日历、关闭清选中 |
| R3 1623 | `MORE` | `more/MoreDestination.kt` | 编辑、隐藏弹窗、恢复默认、排序与菜单 |
| R3 572 | `SCHEDULE` | `course/CourseDestination.kt` | 周次、导出、静态顶栏与概览净空 |
| R4a 547 | `GRADES` | `grade/GradeDestination.kt` | 多选、筛选与清选 |
| R4a 1023/1038 | `CALENDAR`、`REPORT_CARD_DOWNLOAD` | `otherfunction/OtherFunctionDestination.kt` | 校历文章外跳、成绩单下载独立 |
| R4a 1205 | `CHANGELOG` | `changelog/ChangelogDestination.kt` | 补丁标签与内嵌日志 |
| R4a 958 | `LIBRARY` | `library/LibraryDestination.kt` | 离开后续借回查仍由账号作用域接管 |
| R4a 980 | `LIBRARY_SEATS` | `libraryseat/LibrarySeatDestination.kt` | 预约状态、规则面板和回顶 |
| R4b 1053/1104 | `CLASSROOMS`、`ClassroomDetailRoute` | `classroom/ClassroomDestination.kt` | 人数估计、教学楼标题与返回 |
| R4b 1080/1123 | `CLASSROOM_OCCUPANCY`、`ClassroomOccupancyDetailRoute` | `classroomoccupancy/ClassroomOccupancyDestination.kt` | 教室查询、占用周次、紧凑栏 |
| R4c 1216 | `SETTINGS` | `settings/SettingsDestination.kt` | 更新、账号操作、退出、存储扫描 |
| R4c 1421/1435/1451 | `AiAssistantSettingsRoute`、`AppearanceRoute`、`NavigationSettingsRoute` | `settings/SettingsDetailDestination.kt` | 分支保留各自宽屏取值与标题 |
| R4c 1466/1483 | `FlowerQuotesSettingsRoute`、`StorageUsageRoute` | `settings/SettingsDetailDestination.kt` | 小花初始化、扫描专属刷新 |
| R4c 1514/1545 | `PhysicsDemoSettingsRoute`、`PhysicsDemoRoute` | `phydemo/PhysicsDemoDestination.kt` | 设置返回与专属刷新 |
| R4c 1556 | `PHYSICS_LAB`、`PhysicsLabSettingsRoute` | `physicslab/PhysicsLabDestination.kt` | 两个值共用同一页面逻辑 |
| R4d 1284/1320/1340 | `MAILBOX`、`MailboxDetailRoute`、`MailboxComposeRoute` | `mailbox/MailboxDestination.kt` | 详情使用 nativeDetail；写信保留空原生标题、ownsBackAction、取消后返回 |
| R4e 849 | `COURSEWARE` | `courseware/CoursewareDestination.kt` | 目录、批量导出与取消 |
| R4e 876/888/921 | `PlaybackDetailRoute`、`PlaybackPlayerRoute`、`PLAYBACK` | `courseware/PlaybackDestination.kt` | 播放器独立、沉浸全屏、空请求退栈与后台任务 |
| R4f 809/1187 | `HOMEWORK`、`HomeworkDetailRoute` | `homework/HomeworkDestination.kt` | 搜索、详情、会话恢复、上传状态 |
| R4f 1361/1403/1524 | `PHYVLAB`、`PhyVlabDetailRoute`、`PhyVlabSettingsRoute` | `phyvlab/PhyVlabDestination.kt` | 设置、验证码来源、提交确认与重试边界 |
| R4f 1499/1580/1605/1613 | `CitelBatchCacheRoute`、`CITEL`、`CitelDetailRoute`、`CitelSettingsRoute` | `citel/CitelDestination.kt` | 账号启用、缓存、判题状态和附件 |
| R4g 735/1142 | `MANUAL_ASSIGNMENTS`、`ManualAssignmentDetailRoute` | `assignment/ManualAssignmentDestination.kt` | 课程缓存初始化、创建编辑与忽略 |
| R4g 657/1167 | `ASSIGNMENTS`、`AssignmentDetailRoute` | `assignment/AssignmentDestination.kt` | 四来源选择、Markdown、忽略与返回原入口 |
| R4h 366 | `HOME` | `home/HomeDestination.kt` | 原生 Tab 定位、今日请求、首页变更跳转、公告与借阅提醒 |

### 4.4 原函数起始部分的归属

- `ShellDestinations.kt:75–186` 保留主调用、共用导航和状态读取。邮箱的回退计算先原样保留。`ShellLayout.kt` 与此处同时读取邮箱状态，另一个独立 PR 才可将两处相同的纯判断提到 `F/mailbox/MailboxBackPolicy.kt`，不得合并两个 UI 宿主的状态所有权。
- `187–210` 的四组 `LaunchedEffect` 和后续手动作业缓存初始化先留原组合层级。保持 key、30/45 秒节流、首页冷却、公告刷新以及 `initialize(refreshFromNetwork = false)`。`211–235` 的状态委托仍按原宿主保留。若后续提取 `F/shell/ShellRouteEffects.kt`，要求原调用位置和销毁顺序一致，先用 R0 证明每个事件的调用次数。
- `236–304` 的 Markdown、选中来源及跳转编排 → `F/assignment/AssignmentOpenActions.kt`，将具体模型操作封装成回调，作用域仍由原宿主传入。`305–313` 的待处理原生跳转保留原层，确保目标路由匹配后先清空再 push 一次。不要复用 `pendingNativeDetailRouteId` 传论坛参数。
- `315–362` 的 `aggregatedDetailHeader/aggregatedDetailBody` → `F/assignment/AggregatedAssignmentDetailScreen.kt`。保留课程平台、物理在线、CITEL、手动四种分发，各用原详情组件。`AggregatedAssignmentScreen.kt` 的右侧操作栏及滚动上报隔离留在面板层。聚合开关前后分别验证首页进入、底栏切换、返回、忽略和 Markdown 导出。

<a id="part-5"></a>

## 5. R5 · 按文件拆正文

除标明 `C/` 外，来源均相对 `F/`。箭头左侧为新文件名，右侧为搬出的现有声明。无另注时先放来源同包，未点名的声明保留在原文件；私有助手随唯一调用者走，多个调用者共用时就近放置。每次只移一组声明，先保留对外函数名。列表、弹层和独立详情共用正文，但各自持有滚动容器、确认、返回和无障碍逻辑。文件命名统一不能成为改变 UI 的理由。

| 现有文件 | 拆分或改名 | 保留与验收 |
|---|---|---|
| `exam/ExamScheduleScreen.kt` | ExamDetailScreen ← ExamScheduleDetailWorkspace；ExamDetailContent ← ExamDetailLine、ExamDetailSheetBody 与共用字段；ExamComponents ← ExamSummary、ExamCard、ExamCardLine | 按 R2 先做。保留弹层测高，独立页关闭清选中 |
| `course/CourseScheduleScreen.kt` | CourseDetailContent ← 详情三函数；CourseGridLayout ← DayColumnBlock、DayBlockPlacement、buildDayColumnBlocks、assignDayBlockPlacements 及键；CourseWeekGrid ← WeekGrid、CourseDayColumn、CourseGridBlockCard；CompactWeekGrid ← CompactWeekGrid、CompactCourseCard；CourseControlBar ← CourseControlBar、CourseWeekNavigationGroup、WeekNavSegment；CourseDatePicker ← CourseDatePickerDialog；CourseWeekPager ← ExpandedWeekPager、CompactWeekPager | 详情在 R3 先行。先同包抽取，后按 grid、controls、detail 分包。保留周次状态持有者和懒列表 key |
| `course/CourseScheduleScreenModel.kt` | CourseScheduleUiState ← 同名状态及内容来源；CourseWeekMapping ← courseScheduleWeekPages、overviewPageForWeek、weekForOverviewPage、resolveCourseScheduleCalendarMappings | 不变更异步选周保护和 SQLite 缓存 |
| `home/HomeScreen.kt` | HomeAgendaEntries ← homeDayEntries、HomeDayEntry、排序和缓存输入；HomeAgendaCalendar ← HomeAgendaWeekCard、HomeAgendaCalendarContent、AgendaDayGrid、日标记；HomeDueSoon ← HomeDueSoonSection、dueSoonSummaryItems、homeBookReturns；HomeChanges ← HomeChangeFeedSection、ChangeRecordsSheet、openHomeChangeRecord | HomeWorkspace、HomeAnchorSection 和 30 秒时钟留在原文件。周历滚动、跨日计数和跳转行为保持 |
| `home/HomeIdleQuotes.kt` | 原地保留 | 不把论坛内容接入小花或公告刷新 |
| `libraryseat/LibrarySeatScreen.kt` | SeatMapGesture ← SeatMapTransformState、centroidOf、spanOf、trackSeatMapGesture；SeatMapCanvas ← SeatMapBounds、seatMapBoundsFor、SeatMapCanvas；LibrarySeatRoomDetailSheet ← 房间、网格、预约按钮；LibrarySeatReservations ← LibrarySeatMyReservationsCard；LibrarySeatOverview ← 日切换和时段、房间卡；SeatBookingLabels ← formatReservationWindow 起的文案函数 | 原窗口状态留原处。手势取消、跨日、预约确认、回顶用假数据对照 |
| `libraryseat/LibrarySeatRulePanel.kt` | LibrarySeatRuleStats ← RulePanelStatsRow、两种统计卡；LibrarySeatRuleRecords ← RulePanelFilterAndRecords、RuleRecordCard；LibrarySeatRuleText ← 时间、摘要、降级文案 | 保留宽窄层级、部分失败与禁用时段 |
| `library/LibraryScreen.kt` | LibraryLoans ← currentLoanItems、historyItems 与两种卡片；LibraryRenewal ← LibraryRenewBarContent、RenewConfirmDialog、RenewResultDialog | 确认前不提交，离页后的回查不取消 |
| `grade/GradeScreen.kt` | GradeSummary ← GradeSummaryCard 与锚点；GradeFilterSheet ← 筛选内容；GradeDetailContent ← 三个 GradeDetail 函数与 DetailLine；GradeList ← GradeList、GradeRow 和行数据 | 保留账号隔离、异常分数、选课集与顺序，禁改 GradeRules |
| `classroom/ClassroomScreen.kt` | ClassroomDetailScreen ← ClassroomBuildingWorkspace、ClassroomDetail、ClassroomDetailList；ClassroomFilters ← 搜索、筛选和排序 | 人数估计与占用查询不可互换 |
| `classroomoccupancy/ClassroomOccupancyScreen.kt` | ClassroomOccupancyDetailScreen ← ClassroomOccupancyBuildingWorkspace、OccupancyDetail、OccupancyDetailContent；OccupancyWeekPicker ← OccupancyWeekPickerSheet、SemesterChipsRow；OccupancyLegend ← 调色与图例 | 保留跨学期和非教学周状态 |
| `otherfunction/OtherFunctionScreen.kt` | SchoolCalendarScreen ← SchoolCalendarArticleWorkspace；ReportCardDownloadScreen ← ReportCardDownloadWorkspace 和语言选择；原文件剩余框架改名 OtherFunctionComponents | 保留校历链接和成绩单下载网关 |
| `homework/HomeworkScreen.kt` | HomeworkDetailScreen ← HomeworkDetailWorkspace、HomeworkDetailPanel、HomeworkDetailContent、HomeworkDetailSheetBody；HomeworkTransferState ← 状态和 remember 工厂；HomeworkUploadDialog ← 原弹窗与 UploadHomeworkContent；HomeworkAttachments ← 两类附件行；HomeworkMarkdown ← homeworkDetailToMarkdown；HomeworkFilters ← HomeworkFilterSheet、CourseFilterRow；HomeworkDetailLoader ← loadHomeworkDetailsWithRecovery | 不要为统一命名把原弹窗改成另一种容器。维持重试策略与上传任务所有权 |
| `assignment/AggregatedAssignmentScreen.kt` | 按 R4g 复用 AggregatedAssignmentDetailScreen；保留 AssignmentDetailPane 与操作栏 | 聚合只做分发，不复制四种详情 |
| `assignment/ManualAssignmentsWorkspace.kt` | 整文件改名 ManualAssignmentScreen，函数 ManualAssignmentsWorkspace 保留 | 手动列表单独入口与聚合关闭状态 |
| `assignment/ManualAssignmentDetail.kt` | 整文件改名 ManualAssignmentDetailScreen，函数 ManualAssignmentDetailWorkspace 保留 | 保留编辑、删除、截止时间、导出与忽略 |
| `citel/CitelScreen.kt` | CitelDetailScreen ← CitelDetailWorkspace、CitelDetailLine、ProgrammingJudgeResult 及导出反馈 | CitelSettingsScreen、CitelBatchCacheScreen 仍各自独立 |
| `citel/CitelModel.kt` | 保留原文件和 CitelModel 名称 | 还服务于账号登录、批量缓存和判题，避免误称纯 ScreenModel |
| `citel/CitelParser.kt` | 独立后续 PR 将 isCitelAccepted 的原实现提到 C/domain/citel/CitelStatus，原函数保留转发 | C/domain/home/HomeChange 改直接调用新规则，保留原 AC/分数语义，勿顺带重做账号数据层 |
| `phyvlab/PhyVlabAccount.kt` | PhyVlabSettingsScreen ← PhyVlabAccountSettingsScreen；其余账号状态、失败与模型改名 PhyVlabAccountModel | 保留验证码、保存和清除回调 |
| `phyvlab/PhyVlabScreen.kt` | PhyVlabDetailScreen ← PhyVlabDetailWorkspace、PhyVlabAssignmentDetailContent、时间与提交分区；PhyVlabFinalizationDialog ← 确认和声明卡；PhyVlabActivityRow ← 行与状态色 | 保留勾选后提交、校园网失败态 |
| `phydemo/PhysicsDemoScreen.kt` | PhysicsDemoSettingsScreen ← 同名设置入口；PhysicsDemoScreen 和 PhysicsDemoResults 留原处 | 实验查询和账号设置独立 |
| `physicslab/PhysicsLabSettings.kt` | 整文件改名 PhysicsLabSettingsScreen，保留 PhysicsLabSettings 与 PhysicsLabSettingsForm 函数 | 双路由共用，保留同步开关 |
| `mailbox/MailboxScreen.kt` | MailboxComposeScreen ← 同名函数与 composeRecipients；MailboxDetailScreen ← MailboxDetailPane、MailboxMessageDetail、正文、表格和元数据；MailboxFolderPane ← 文件夹与行；MailboxListPane ← 列表、分页和邮件行 | 保留 nativeDetail 与同一 MailboxScreenModel，写信返回、草稿、回复和多栏复用 |
| `courseware/CoursewareScreen.kt` | CoursewareDetailContent ← 面板、详情、弹层正文；CoursewareTree ← 课程与目录行；CoursewarePresentation ← 下载进度和文件大小 | 保留批量下载、失败和路径选择 |
| `courseware/PlaybackWorkspace.kt` | PlaybackDetailScreen ← PlaybackDetailWorkspace、PlaybackDetailBody、流选择；PlaybackTasksScreen ← PlaybackTasksPage、任务卡和已存输出；剩余列表文件改名 PlaybackScreen | 任务仍由 PlaybackTaskManager 持有，离页不丢失 |
| `courseware/player/PlaybackPlayerChrome.kt` | PlaybackMoreDrawer ← 更多菜单组；PlaybackGestureGuide ← 引导组；PlaybackProgressControls ← 进度条组；PlaybackStatusOverlay ← 缓冲和快进反馈 | 原文件保留层级、手势、方向、计时、动画和可见性所有权 |
| `settings/SettingsScreen.kt` | SettingsFeatureSwitches ← FeatureSwitchesCard、buildFeatureSwitchRows 及行；ReleaseNotesContent ← ReleaseNotesBody、ReleaseNotesTable、InlineMarkdownText；VersionAndProjectCard ← 同名卡片与版本行 | 保留 LocalVersionLabel、更新下载类型及确认动作。SettingsGroupLayoutTest 的源码断言先核实再迁 |
| `settings/FlowerQuotesSettingsScreen.kt` | FlowerProviderPanels ← OfficialPanel、CustomPanel、FlowerProviderPicker；FlowerQuotePreview ← 预览与样式控件 | 密钥清除策略和作用域保留 |
| `shell/CompactAppTopBar.kt` | TopBarActions ← 状态、刷新、忙碌、搜索等按钮；SyncStatusDialogs ← PartialSyncFailureDialog、HomeSyncDetailsDialog、HomeSyncDetailRow | 保留玻璃层、布局槽位和原生桥 |
| `shell/CompactBottomNavigation.kt` | FloatingDock ← FloatingDockController、FloatingGlassBar、DockSlotsLayout；CompactTabItems ← DockTabItemsRow、CompactTabIcon | 位置、物理、点击区和辅助功能一致 |
| `C/LoginScreen.kt` | 先保留根包 LoginRoute、LoginScreen、LoginAboutAndUpdateActions；同包拆 LoginBackdrop ← 背景与品牌；LoginCredentials ← LoginCard、ComposeCredentialFields、LoginCompactCredentialField；LoginCaptcha ← CaptchaBlock | 登录和热更新影响面大，最后单独做。保留输入焦点、验证码流程和版本标识；不动 LoginFieldPlatform 的 expect/actual |

<a id="part-6"></a>

## 6. R6 · 公共目录与平台文件对照

这一批在论坛接入之外独立审查。表中花括号逐项展开，每个文件沿用其源集和文件名。移动 `feature` 下的文件时同步路径和 package，不把跨平台实现全塞进 commonMain。

| 旧路径 | 目标 | 同批影响 |
|---|---|---|
| `F/common/{ConnectedChoiceRow,GroupedCardRow}.kt` | `F/components/{input/ConnectedChoiceRow,card/GroupedCardRow}.kt` | 更新调用导入，原有触区与排列不变 |
| `F/common/{ExpressiveStatusIndicator,WorkspaceStates}.kt` | `F/components/state/` | 空态、错误和加载语义不变 |
| `F/common/{ExpressiveDetailPane,ExpressiveShapeMark,ExpressivePress,FocusVisible}.kt` | 前两个分别归 `components/layout/`、`components/shape/`，后两个归 `components/interaction/` | 仅迁通用控件，保留桌面焦点和动态效果 |
| `F/scroll/{DesktopPagerWheel,DesktopTouchScroll}.kt` | `F/components/scroll/` | 同查 AppleSheet、顶栏滚动及各列表 |
| `F/assignment/AssignmentListWithScrollToTop.kt` | `F/components/scroll/AssignmentListWithScrollToTop.kt` | 保留公共调用名和 expect 声明，暂不改设计文档约定 |
| `A/feature/assignment/AssignmentScrollToTopButton.kt`、`J/feature/assignment/AssignmentScrollToTopButton.kt`、`I/feature/assignment/AssignmentScrollToTopButton.ios.kt` | 各自 `feature/components/scroll/` | 与上一行同一 PR 改包，三套 actual 全部对编。保留 iOS 原生回顶按钮 |
| `F/shell/AppleMenuPicker.kt` | `F/components/input/AppleMenuPicker.kt` | `AppleMenuAnchor` 与 `appleMenuAnchorHandlesTap` 一起移动 |
| `A/feature/shell/AppleMenuPicker.android.kt`、`J/feature/shell/AppleMenuPicker.desktop.kt`、`I/feature/shell/AppleMenuPicker.ios.kt` | 各自 `feature/components/input/` | 与上一行同一 PR。iOS 系统菜单、其他端回退不变 |
| `F/shell/{AppleAlert,AppleSheet,NativeSheetPresenter}.kt` | 暂留原地作为平台桥 | 保留 `I/IosNativeAlertPresentation.kt`、`I/IosNativeSheetPresenter.kt` 及 cinterop 文件。无额外套壳，不批量更名 Swift 可见 API |
| `F/shell/{TopBarClearance,BottomBarClearance,TopScrollContainers,NativeHostState,NativeShell,DesktopWindowChrome,AppCommand}.kt` | 保留原包和公开符号 | 滚动反馈和宿主所有权仍归 shell；`NativeShellKt`、桌面命令总线不可断开 |
| `F/shell/AppRoute.kt` | 保留类型、ID、`toAppRoute`；仅把 `navigationLayout`、`fixedNavigation*`、`applicationSections`、`bottomNavSections`、`navigationShortcuts` 等纯策略抽至 `F/navigation/NavigationSections.kt` | 原包保留必要转发；禁止修改枚举顺序和序列化值。与 R1 及 F1 接线错开 |
| `F/shell/SessionRefreshCoordinator.kt` | 可单独迁至 `C/sync/SessionRefreshCoordinator.kt` | 同迁 `CT/feature/shell/SessionRefreshCoordinatorTest.kt` 到 `CT/sync/`，检查 AppRefreshCoordinator 与所有恢复调用。保留密码提交次数与恢复互斥 |
| `F/shell/MobileRemoteAgent.kt`、`C/runtime/`、`C/agent/` | 保留原地 | 现有代理、密文同步和论坛完全分开，暂不拆装配器 |
| `F/theme/`、`C/presentation/course/CourseCategoryPalette.kt` | 原地保留 | 不新增论坛专属全局配色，保持主题、课程颜色和动态字体 |

**测试文件与调用链检查。** `CT/feature/shell/VisualTopScrollOffsetTest.kt`、`DT/feature/shell/{TopScrollContainersTest,AppleAlertTest,NativeSheetOwnershipTest}.kt` 留原处。`DT/feature/assignment/{AssignmentScrollToTopTest,IndependentAssignmentScrollToTopTest}.kt` 随被测控件改 import，保留业务回归。迁移前检查 `DT/feature/home/HomeAgendaLazyItemsRenderTest.kt` 和 `DT/feature/settings/SettingsGroupLayoutTest.kt` 中的路径、函数顺序和文案断言。先补行为或重组计数测试，再精准更新源码定位；不能删断言换取通过。`DT/packaging/SecurityReleaseConfigTest.kt` 读取网络/数据文件原路径，保持这些文件不动。每次迁包后用 `git grep -n` 检查旧包名、文件名、字符串路由、Swift 的 `*Kt` 及 CI 的测试过滤器，记录保留的兼容入口。

<a id="part-7"></a>

## 7. F0–F4 · 思源论坛新增文件清单

### 7.1 范围与前置决策

「超级app」讨论中的访客调研给出几个**待复核的样本**：主站 `https://bjtu.top`，`GET /api/tags`、`GET /api/discussions`、`GET /api/discussions/{id}`，搜索参数 `filter[q]` 与 `page[offset]`。曾观察到跨页重复，帖子楼层的独立请求、权限与富文本结构仍待样本核实。`tag:study-material 复变函数` 只作脱敏测试示例。选课标签、网页搜索路径、备用域名和认证方式不靠推测硬编码。优先在 [思源论坛](https://bjtu.top/) 与站方确认，参考原讨论的[站务说明](https://bjtu.top/d/1626)和[备用链说明](https://bjtu.top/d/461)。本方案不依赖任何统计数字或未核实的当前接口状态。

| 待确认事项 | 影响范围 | 暂定行为 |
|---|---|---|
| 第三方展示、站名与署名、允许板块、内容删除同步 | F2/F3 | 仅保留本地模拟。若只允许网页，停在经确认的 F1 外跳 |
| 调用频率、分页上限、请求标识、缓存时长、备用域 | F2/F3 | 用户主动触发、单次单页、不轮询。默认仅主域，无自动备用域或磁盘缓存 |
| 图片、附件、收藏、分享、举报和屏蔽 | F3 | 文字和原帖链接优先，未确认的媒体不加载、不代理、不离线保存 |
| OAuth 或其他认证、发帖权限、审核、撤销、运营合作 | F4 | 论坛登录与写操作放在系统浏览器原站，身份能力不进入首版 |

初期入口在已登录校园应用内部，论坛访客请求自身无需学校身份。若将来要求不登录 MIS 就能访问论坛，另做启动路由和运行时拆分。不得把外部论坛接入现有校园 WebView 白名单，或为接入改动学校 HTTP 例外。论坛也不进入课表小组件、私人 Site、助手、校园全局同步、公开数据源或成绩推荐。

### 7.2 每个新增文件的职责

以下均为建议文件，按阶段创建。表中同目录后续文件继承路径前缀。F1 外跳不要求先实现 F2 客户端。

| 阶段 | 目标文件 | 输入、输出与约束 |
|---|---|---|
| F0 | `C/domain/forum/ForumAccess.kt` | 定义 Off、External、GuestRead 三种互斥能力。构建默认 Off，显式配置方可提高。无新远程配置请求 |
| F0 | `C/domain/forum/ForumSearchIntent.kt` | 仅包含目的（资料或经验）与可编辑的候选词。用户确认前只保留在内存，不接受 Course、Exam、Profile 对象 |
| F0 | `C/domain/forum/ForumLinkPolicy.kt` | 只构造已确认的 HTTPS 主机、路径、纯数字 ID 和编码参数；解析后校验 scheme、host、端口、userinfo。拒绝伪子域、脚本、任意跳转、路径穿越及凭据链接 |
| F0 | `C/data/forum/FlarumEndpoints.kt` | 网页和 API 地址模板分开，确认后启用，板块映射由站方约定。未知标签不悄悄放宽到全站 |
| F1 | `F/forum/ForumEntryActions.kt` | 处理应用、普通课、选课与考试的显式点击。确认时只传最终关键词和板块；不拼接教师、班级、课号、学号、校区、日期、周次、成绩 |
| F1 | `F/forum/ForumSearchConfirmSheet.kt` | 沿用 AppleSheet 和 sheetBodyScroll，告知目标站点、将要发送的词，允许修改、取消。空白禁止提交。取消不请求；外跳后保留原详情选中和返回位置 |
| F1 | `F/forum/ForumExternalLauncher.kt` | 调用宿主传来的 onOpenExternalUrl，校验目标后才交给系统浏览器。无法识别打开结果时不提示成功，提供可复制的原站链接和手动打开说明 |
| F2 | `C/domain/forum/ForumDiscussion.kt` | 稳定主题 ID、标题、更新时间、回复数和板块引用；缺失作者或时间可表示为未知 |
| F2 | `C/domain/forum/ForumTag.kt` | 可访问板块 ID、名称、slug；隐藏项不作为搜索候选 |
| F2 | `C/domain/forum/ForumPage.kt` | 当前 items、下一页位置、已见 ID 和结束状态，位置推进按服务端游标或原始数量 |
| F2 | `C/domain/forum/ForumFailure.kt` | 区分离线、超时、限流、禁止访问、已删除、字段错误和服务故障。禁止转换成学校会话过期 |
| F2 | `C/domain/forum/ForumRepository.kt` | 访客查询端口，板块与主题列表，F3 再扩阅读。返回业务模型，不暴露 Ktor、学校仓库或 SQLDelight |
| F2 | `C/data/forum/FlarumModels.kt` | kotlinx.serialization 传输模型，分清 data、relationships、included、links 与 errors；接受可选字段和未知扩展 |
| F2 | `C/data/forum/FlarumMapper.kt` | 按 type 与 id 建立关联索引，过滤不可见内容。区别真实空列表和协议破损；后台解析，取消可传播 |
| F2 | `C/data/forum/FlarumApiClient.kt` | 独立 Ktor Client，访客 GET、超时、响应体上限、错误映射和关闭。禁用自动跨域重定向，拒绝非预期内容类型，禁止记录正文、检索词和完整 URL |
| F2 | `C/data/forum/DefaultForumRepository.kt` | 单查询单飞、去重、限流退避、末页判断。查询代际与板块绑定，旧结果不覆盖新搜索；取消和切账号清空内存 |
| F2 | `C/data/forum/ForumEngine.kt` | 独立平台引擎工厂定义，与学校 KtorEngine 工厂分离。先验证项目已有引擎支持所需隔离，不新增依赖 |
| F2 | `A/data/forum/ForumEngine.android.kt` | 独立 OkHttp 配置，无学校凭据、拦截器或证书补链。关闭引擎自动重定向 |
| F2 | `J/data/forum/ForumEngine.desktop.kt` | macOS/Windows 共用独立 CIO，系统正常证书校验，不复用 SchoolCioEngineFactory |
| F2 | `I/data/forum/ForumEngine.ios.kt` | Darwin 会话隔离 Cookie、凭据与系统缓存，检查重定向回调，不接入 MisServerTrust。`appleMain` 无新文件 |
| F2 | `C/runtime/ForumRuntime.kt` | 按需创建并关闭访问对象和任务。每个论坛导航实例的浏览状态独立，宿主只传必要接口；不在 Composable 普通重组路径发请求 |
| F2 | `F/forum/ForumDestination.kt` | 单个论坛入口声明顶栏、刷新、搜索与返回，使用公共 DestinationPage。导航只携带约定 ID |
| F2 | `F/forum/ForumScreenModel.kt` | 处理首次打开、确认搜索、切板块、下一页、重试、取消。状态用 StateFlow；保留同值实例和列表滚动标识 |
| F2 | `F/forum/ForumUiState.kt` | 不可变列表、选中板块、查询、错误、下一页、刷新与加载更多状态。区分首屏空、离线保留、部分失败 |
| F2 | `F/forum/ForumScreen.kt` | 主题列表、板块选择和加载更多。手机单列，宽屏可共用列表和详情正文 |
| F2 | `F/forum/ForumSearchContent.kt` | 页内搜索与结果，使用既有搜索状态与控件。没有独立导航需求时不额外注册 SearchRoute |
| F2 | `F/forum/ForumDiscussionRow.kt` | 主题标题、板块、回复数与时间。保留思源论坛来源；无身份时不伪造作者或权限 |
| F3 | `C/domain/forum/ForumPost.kt`、`ForumAuthor.kt` | 分别承载可见楼层与最小公开作者信息，处理匿名、删除、锁定和屏蔽 |
| F3 | `C/data/forum/ForumPostParser.kt` | Ksoup 只读提取允许的文本、引用、代码块和可见链接。丢弃脚本、表单、跟踪资源及危险协议。超限回原帖 |
| F3 | `F/forum/ForumDiscussionScreen.kt`、`ForumDiscussionContent.kt` | 前者独立详情容器，后者宽窄共用。显示来源、原帖入口和已公开的回复，初期不提供原生发帖 |
| F3 | `F/forum/ForumDiscussionScreenModel.kt` | 按主题 ID 取消旧楼层请求，切换主题后旧回复不得串入。权限撤销、404/删除立即清掉对应正文 |
| F3 可选 | `C/domain/forum/ForumBookmark.kt`、`C/data/forum/ForumBookmarkStore.kt` | 经批准后仅存明确收藏的主题 ID 和必要信息。先定义账号切换、退出、清除范围，再独立提交存储和迁移测试。分享只用规范原帖链接 |
| F4 暂缓 | `C/domain/forum/ForumIdentity.kt`、`C/data/forum/ForumAuthRepository.kt`、`F/forum/ForumComposerScreen.kt`、`ForumReportSheet.kt` | 独立论坛身份、专用系统安全存储和退出。先确定审核、封禁、重复提交与失败回执，再评审写入功能。本期不建空类 |

<a id="part-8"></a>

## 8. 论坛接线、失效与回退

### 8.1 在已有文件上的增量操作

| 阶段 | 文件或符号 | 具体动作与禁区 |
|---|---|---|
| F0 | `C/runtime/AccountSession.kt`、`C/AuthenticatedSession.kt` | 内部装配时注入默认 Off 策略与惰性入口，`C/runtime/RuntimeHostServices.kt` 保持原有系统能力装配，保持现有公开构造签名和 iOS 桥。F1 不建客户端。F2 由 AccountSession 管理可关闭的访客运行时，在 `stopWork` 及构造失败路径释放，检查 beginLogout 和 close 重复调用。仅用账号生命周期作清理边界，严禁传凭据和账号内容。 |
| F1 | `F/more/ApplicationLayout.kt` | 增加稳定特殊 tile ID `SIYUAN_FORUM`、`ApplicationTileKind.FORUM`，只在开关允许时加入 `applicationTiles`。沿用 `resolveApplicationLayout` 的追加、排序与隐藏机制。不要加入 `AppSection.entries`，避免自动出现在导航候选。 |
| F1 | `F/more/MoreDestination.kt`、`MoreScreen.kt`、`ApplicationTileContent.kt`、`ApplicationHiddenSheet.kt` | 入口、点击、图标、隐藏列表用同一份可用项。关闭时排除可见项和点击回调。模拟先开后关再排序，保留既有 ID 及隐藏集合，不能把未知条目回写成默认顺序。核对 `F/settings/SettingsScreenModel.kt` 的保存路径。 |
| F1 | `F/course/CourseDestination.kt`、`CourseScheduleScreen.kt`、`CourseDetailContent.kt` | 向普通课与选课详情传可空搜索回调，候选词只在本地生成，用户可删改。事件、非教学周、缺标题不生成错误链接。现有详情已在 sheet 时就地切换确认内容或顺序关闭后再呈现，避免叠两层原生 sheet。 |
| F1 | `F/exam/ExamDestination.kt`、`ExamScheduleScreen.kt`、`ExamDetailScreen.kt`、`ExamDetailContent.kt` | 复用字段层下方的可选操作。仅提交确认词，保留考试类型和时间地点在本地。不得新增原本没有的日历按钮。 |
| F1 | `F/shell/ShellUi.kt` 的 `ShellChrome.onOpenExternalUrl`、`C/App.kt` | 复用回调，不新增学校 WebView 入口。安卓默认 `A/webview/SchoolWebView.android.kt` 的顶层 openExternalUrl 为空实现，实际 `K/MainActivity.kt` 和 `K/NativeDetailActivity.kt` 都注入 `K/AndroidExternalUrls.kt` 的 openHttpsUrl，必须覆盖两种宿主。`I/webview/SchoolWebView.ios.kt`、`J/webview/SchoolWebView.desktop.kt` 分别检查系统打开。 |
| F2 | `F/shell/AppRoute.kt`、`F/navigation/RouteRegistry.kt` | 新增同包对象 `ForumRoute` 与固定 `FORUM` 标识，`toAppRoute` 解析，并追加唯一类型注册。F3 同法新增 `ForumDiscussionRoute` 与 `FORUM_DISCUSSION`。不把关键词、用户或帖子标题塞进 routeId。既有名称和顺序不动。 |
| F2 | `F/shell/ShellNavigator.kt`、`F/shell/NativeShell.kt` | `sectionFor` 对应用页来源归 MORE，`nativeRouteTitle` 返回“思源论坛”和后续“讨论详情”。沿用 `pushOrOpen` 与原栈弹出。课程/考试入口从当前页面压栈，返回原来页面与滚动位置。若需来源高亮，取导航实例的原 section，不把 MORE 当新栈底强制改写。 |
| F2 | `F/shell/ShellDestinations.kt`、`F/shell/ShellData.kt` | 仅增加转发和 `shellPresentationKey` 的最小选择，不在全局收集帖子。进入前与强制宿主重建时均检查运行时能力，关闭或失效只返回，不请求、不显示空白论坛。静态 ID 能解析不代表允许开页。 |
| F2 | `F/shell/AuthenticatedAppShell.kt`、`ShellActions.kt`、`ShellPageScaffold.kt` | 页面单独提供 `refreshAction`，桌面 `AppCommand.REFRESH_CURRENT` 也应路由到当前论坛实例。不得落入默认学校刷新。PageSearch 只管理当前页面，关闭清空查询。 |
| F2 | `C/runtime/AccountSyncTasks.kt`、`AccountRefresher.kt`、`C/sync/AppRefreshSources.kt` | 检查新增分支的穷举、前后台与快捷键。只加必要的跳过条件，不把论坛注册为学校数据源。保留原有独立学校生命周期任务，验证手动刷新论坛不触发 MIS 探测或密码重放。 |
| F2/F3 | `C/AuthenticatedSession.kt`、`K/NativeDetailActivity.kt`、`I/MainViewController.kt`、`M/iosApp/iosApp/TabRootNavigationController.swift` | 保持 `isNativeDetailRoute` 与 `toAppRoute` 单一映射。新 ID 检查停用、冷启动、无有效实例和重复点击。跨 Activity/原生控制器传参见下。不要用登录凭据或复用作业选中项。 |
| F2/F3 | `M/iosApp/iosApp/NativeChromeBar.swift`、`NativeTabsController.swift` | 若有新增顶栏动作，仅前者补 SF Symbol。首期无底栏项，后者只回归。保留 `NativeShellKt`、`MainViewControllerKt`，`ContentView.swift` 不另画导航栏。 |
| F3 | `M/shared/build.gradle.kts`、`C/cache/CacheStore.kt`、`M/shared/src/commonMain/sqldelight/` | 初版全部无需修改。仅在批准持久收藏后独立设计表、非破坏性迁移、删除、退出隔离、跨版本打开与清理测试，禁在普通偏好保存 Token。 |
| 全程 | `C/network/KtorSchoolHttpTransport.kt`、`C/webview/WebPageModels.kt`、A、J、I 三端的 `network/KtorEngine.*.kt` | 学校传输、白名单、学校专属证书处理均保留。论坛单独装配，不挂载学校客户端插件、WebView Cookie、代理快照和日志。 |

### 8.2 生命周期和故障处理

1. **F1 外跳**。点「应用」打开主站。课表或考试详情点资料或经验，显示拟发送的目标和关键词，用户明确确认才打开网页搜索。用 URL 构建器编码一次；搜索地址未确认就只提供打开首页和复制关键词的显式操作。原帖登录由系统浏览器管理，不回收外部 Cookie。取消、返回、旋转和切账号均不能触发提交。
2. **F2 内嵌浏览**。先让「应用」入口承载原生列表。课程/考试的 F1 外跳可继续使用，待跨宿主传参验收后再改为进入应用内搜索。创建 `F/forum/ForumNavigationState.kt`，以每个导航实例的随机不透明句柄关联来源、确认词、选中主题及返回锚点。仅在内存持有，不在全局放单份 selectedTopic。Compose 栈与原生宿主分别保存句柄，实际数据留在运行时。原生固定字符串路由缺少参数时，先交付单独桥接 PR，不能靠拼接 ID 绕过校验。
3. **跨宿主桥接 PR**。新增 `C/runtime/ForumLaunchStore.kt`，拥有者校验、按实例领取、取消、超时、退出即清理。`C/App.kt`、`F/shell/ShellUi.kt`、`ShellNavigator.kt` 增加可选内部参数通道，旧调用保持默认。Android 在 `K/MainActivity.kt`、`NativeDetailActivity.kt` 通过显式内部 Intent 附加句柄，校验来源与路由。iOS 在 `I/MainViewController.kt`、`M/iosApp/iosApp/NativeNavigationController.swift` 和 `TabRootNavigationController.swift` 将句柄绑定对应控制器，保留既有桥接口。桌面随本窗口栈项保存。旋转/重建同一实例可重新绑定，弹栈释放，过期或进程死亡只回列表，不自动重送关键词。未证明多宿主隔离之前保留外跳，不开放跨栈搜索。
4. **网络**。只在用户打开后拉一页；按板块、规范化查询、请求代际去重。旧请求取消后返回也丢弃。按服务端 ID 去重，空页、无下一页、游标不前进或整页无新 ID 时停止自动加载。next 链接仅提取受支持分页参数，重建白名单 URL。429 按服务端等待提示，超时和 5xx 手动重试。401/403 就地说明权限；404、删除、权限收回应从当前视图移除。备用域需单独确认，只对允许的无凭据公开读取，默认不开。任何失败都不触发校园重新登录。
5. **内容**。首轮只在内存保留当前访客视图。不要记录搜索词、完整 URL、响应体、身份或隐含课程信息。原帖外跳显示来源；图片与附件默认不主动请求。仅从脱敏或合成样本生成测试数据，测试不访问站点。

<a id="part-9"></a>

## 9. 验收、移交和撤销

### 9.1 新测试文件

| 文件 | 必须覆盖 |
|---|---|
| `CT/domain/forum/ForumAccessTest.kt` | Off 无入口、无客户端、旧设置不变，External 无 API，非法或过期句柄不能越权 |
| `CT/domain/forum/ForumSearchIntentTest.kt` | 确认前零发送，可编辑和取消；中文、空格、斜杠、加号与空词；请求中只含批准字段 |
| `CT/domain/forum/ForumLinkPolicyTest.kt` | 伪后缀域、userinfo、降级 HTTP、跨域 next、危险协议、编码及空 ID |
| `CT/data/forum/FlarumMapperTest.kt` | 正常、字段缺失、乱序 included、缺作者、删除、权限失败、错误页和非法 JSON |
| `CT/data/forum/ForumPaginationTest.kt` | 重复页、空页、相同游标、部分重复、换板块慢响应乱序 |
| `DT/data/forum/FlarumApiClientTest.kt` | 现有 desktopTest Ktor MockEngine。401、403、404、429、503、超时及重定向；请求无学校 Cookie、Authorization、Referer、学校标识；模拟日志脱敏 |
| `CT/feature/forum/ForumScreenModelTest.kt` | 刷新合并、旧结果过期、取消、离线、恢复与手动重试 |
| `DT/feature/forum/ForumEntryRenderTest.kt` | 应用排序与隐藏、资料入口关闭时版面相同、确认一次、搜索、宽窄窗口、返回到原位置 |
| `DT/runtime/ForumRuntimeTest.kt`、`CT/runtime/ForumLaunchStoreTest.kt` | 登出/切账号、双宿主与同路由双实例、后台、强制页失效、重建和重复释放 |
| `IT/feature/forum/ForumNavigationTest.kt` | iOS Kotlin 侧路由与句柄状态。UIKit 的 push、回弹、搜索和键盘另做模拟器验收 |
| `CT/data/forum/ForumPostParserTest.kt` | F3 文本、引用、代码、隐藏楼层、危险链接和过长对象；未确认图片不下载 |

### 9.2 每批通用测试与平台检查

以下是**实施时**的命令，不是当前通过记录。命令在 `multiplatform/` 下执行。用与 CI 一致的完整 JBR，主 Android 工程 SDK 37.2 / Build Tools 37.0.0，独立热更新工具 SDK 36 / Build Tools 36.0.0、JVM 17 字节码。签名、系统和设备按仓库规则准备。基线与候选用相同环境；若已有环境失败，逐项列明，不能把未运行项目算通过。

```powershell
# Windows。每次改导航先跑小集，合并前跑全量
.\gradlew.bat :shared:desktopTest --tests "*RouteTest" --tests "*NativeShellBridgeTest" --tests "*NativeNavigationBoundaryTest" --tests "*ApplicationLayout*" --tests "*MoreWorkspace*" --tests "*Exam*"
.\gradlew.bat --no-configuration-cache --continue :shared:desktopTest :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :windowsApp:windowsTest :androidApp:testDebugUnitTest :androidApp:assembleDebug
# 具备签名环境的隔离构建或 CI
.\gradlew.bat :androidApp:assembleRelease
.\gradlew.bat -p tools/android-hotfix cli
python -B -m unittest discover -s tools/android-hotfix -v
```

```sh
# macOS。选择当地实际存在的模拟器，先为 SIMULATOR_UDID 赋值
./gradlew :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64 :shared:iosSimulatorArm64Test :shared:desktopTest :desktopApp:compileKotlin
./gradlew :desktopApp:createDistributable -PmacosAppImageSmokeTest
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug \
  -destination "platform=iOS Simulator,id=${SIMULATOR_UDID}" \
  DEVELOPMENT_TEAM=34S53DC6T6 CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES build
```

在仓库根目录复核 `git diff --check`、`git diff --name-status <基线>...HEAD` 与未提交差异。热更新演练的两份 diff 存在顺序依赖。Windows 的 CRLF 检出副本可能触发 corrupt patch。用 Python 读取 HEAD 的原始字节，在仓库根运行以下只读检查。此检查只证明样例能按顺序套用，不能代替真实补丁演练。

```python
import subprocess as sp
prefix = "HEAD:multiplatform/tools/android-hotfix/"
patches = [sp.check_output(["git", "show", prefix + name]) for name in ("ci-example.diff", "ci-feature.diff")]
sp.run(["git", "apply", "--check", "-"], input=b"".join(patches), check=True)
```

- **Android 热更新专项**。复跑 StartupGuardTest、HotfixInstallTest、HotfixVerificationTest、AndroidHotfixAssetTest、AppUpdateCheckerTest、AppUpdateCoordinatorTest、AppUpdateDownloadUiTest、ChangelogWorkspaceTest、CourseRulesTest、GradeRulesTest、HomeworkJsonParserTest。不能假定普通 PR 自动触发专用工作流，检查其分支和触发条件。按既有隔离 CI 验证基包 → 补丁 1 → 累计补丁 2 → 撤回 → 重新启用 → 整包覆盖，逐次冷启并核对业务探针、补丁序号、版本和本地标记。测试包不分发，不覆盖用户安装版。
- **业务专项**。课程走 ScheduleEventMergeTest、MergedScheduleEventRenderTest、CourseScheduleScreenModelTest 和普通课/选课/跨节/手选周；作业走 AssignmentRoutingTest、AssignmentDetailPaneRenderTest、AssignmentUploadUiTest，覆盖四来源与聚合开关；账号覆盖登录、验证码、会话失效、保存和退出；借阅与选座覆盖跨日和后台回查；邮件验证草稿返回和多栏；播放器验证沉浸、暂停、取消和下载恢复。保护 DesktopWindowLifecycleTest、AppRuntimeTest、SecurityReleaseConfigTest。
- **视觉基准**。Android 窄屏与平板、iPhone/iPad、Windows/macOS 窄宽窗口，固定同一设备、字号与输入。推荐 375/960 dp 作为 Compose 对照，补充临界宽度两侧。浅色、深色、纯黑、1.5 倍字体、减少动态与增强对比，逐项过加载、空、错误、部分失败、正常。对动态时钟和系统材质单独标注变区，正文位置、操作顺序、触区、可访问性、顶底净空和稳定文本零未解释差异。iOS 签名模拟器检查顶部透明、上滑玻璃、短页回弹、原生返回、Sheet 高度。检查键盘焦点、Esc、滚轮和旋转。按 DESIGN.md 第 14 节逐条填写 PR，真实设备没验收要标明。
- **论坛开关回归**。关闭时零论坛网络、零新持久键和入口，旧版布局与路由断言全部保持。开启后只允许约定的新增入口；取消搜索、断网、429、切换账号、外跳失败均不影响校园服务。关闭能力后清内存并拒绝旧句柄。编译期开关需交付关闭版整包，不能承诺远程即时下线。

<a id="pr-checklist"></a>

### 9.3 PR 交接模板

从[第 2 节](#pr-workflow)复制本行工单和验收标准到 PR 描述，填写实际结果。D0 按第 2.2 节仅交接文档核对结果。代码 PR 另附以下清单，涉及界面时逐项回答 [DESIGN.md 第 14 节](../../DESIGN.md) 的自查问题。

- [ ] 工单号、负责人、来源分支 → `main`、基线 SHA、已合入的前置 PR 链接、允许改动和明确不动的路径。
- [ ] 按顺序列出各提交的用途和对应验收证据，注明可独立撤销的范围及后续受影响工单。
- [ ] 列出原声明 → 目标声明，旧文件剩余职责，调用方、平台 actual、测试与 CI 过滤器清点完毕。
- [ ] 附相同数据的前后截图、导航与网络次数对照、实跑命令、结果、未验证平台及失败复现。
- [ ] 单独列出现有行为差异。R 系列有任何未解释差异即暂停合并；F 系列要求 Off 与旧版一致。
- [ ] 回退顺序从依赖方到被依赖方。功能中断先停止开放入口，未发版时撤销问题 PR；已发版走修正整包，保留用户设置和旧版可读存储。数据库变更如进入后续阶段要先演练兼容与前向修复，禁止清库。回退不覆盖其他人的未提交改动。
- [ ] 仅仓库所有者合并或发版。论坛展示、认证、分发、内容审查和商用安排分别记录站方确认范围。没有确认的功能保持关闭。


<a id="part-10"></a>

## 10. 附录 · 现有文件逐项核对表

**用法**：在这份文件内搜索文件名。若阅读器没有展开附录，可在纯文本模式搜索。每个目录内按处置方式分行，目录前缀加文件名即可定位。按第 1 节别名还原路径，`MJ/` 代表 mediaJvmMain 包根。新建目标见第 4–8 节。R/F 编号是对应工单，**桥**为 F2 之后有条件的宿主参数通道，**查**表示核对后才决定是否需要改调用。**148** 表示 PR #148 对第一父提交的差异路径，需要复核热更新契约；与 R/F 并列时仅可动已注明的非补丁部分。**原位**表示不拆、不移动、不重命名，按需更新 import、同包符号、测试或调用点。**保留**表示本轮不改实现。

范围为五个应用与共享目录下的 Kotlin、Java、Swift、互操作、原生源码、SQL、Gradle 构建和主要平台配置，加上 PR #148 的工具、工作流与脚本（不含工作记忆）。共 **1198 个现有路径**。无关资源、文档、其他构建工具、服务模板、Worker、历史材料均原位保留。缓存与生成文件不作迁移输入。每项文件处置以第 3–8 节的具体限制为准。

<details>
<summary>.github · 3 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `.github/workflows/` | 148 | `android-hotfix-ci.yml`、`android-hotfix.yml`、`kmp-package.yml` |

</details>

<details>
<summary>M/androidApp · 19 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `M/androidApp/` | 148 | `build.gradle.kts`、`proguard-rules.pro` |
| `M/androidApp/src/debug/` | 原位 | `AndroidManifest.xml` |
| `M/androidApp/src/debug/kotlin/team/bjtuss/bjtuselfservice/kmp/` | 原位 | `AppUpdatePreviewActivity.kt`、`LiveUpdateSmokeActivity.kt`、`SecuritySmokeActivity.kt` |
| `M/androidApp/src/debug/kotlin/team/bjtuss/bjtuselfservice/kmp/playback/` | 原位 | `PlaybackSelfTestActivity.kt`、`PlaybackVisualTestActivity.kt` |
| `M/androidApp/src/hotfixCi/kotlin/team/bjtuss/bjtuselfservice/kmp/update/` | 148 | `HotfixSource.kt` |
| `M/androidApp/src/hotfixTest/kotlin/team/bjtuss/bjtuselfservice/kmp/update/` | 148 | `HotfixSource.kt` |
| `M/androidApp/src/main/` | 148 | `AndroidManifest.xml` |
| `M/androidApp/src/main/java/team/bjtuss/bjtuselfservice/kmp/` | 148 | `BjtuApplication.java`、`HotfixDelegate.java`、`StartupGuard.java` |
| `M/androidApp/src/main/java/team/bjtuss/bjtuselfservice/kmp/hotfix/` | 148 | `HotfixRules.java` |
| `M/androidApp/src/online/kotlin/team/bjtuss/bjtuselfservice/kmp/update/` | 148 | `HotfixSource.kt` |
| `M/androidApp/src/test/kotlin/team/bjtuss/bjtuselfservice/kmp/` | 148 | `StartupGuardTest.kt` |
| `M/androidApp/src/test/kotlin/team/bjtuss/bjtuselfservice/kmp/update/` | 148 | `HotfixInstallTest.kt`、`HotfixVerificationTest.kt` |

</details>

<details>
<summary>K · 22 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `K/` | 原位 | `AndroidAppRuntimeOwner.kt`、`AndroidAuthenticatedSessionRegistry.kt`、`AndroidEdgeToEdge.kt`、`AndroidExternalUrls.kt`、`AndroidFileGateway.kt`、`AndroidRefreshRate.kt` |
| `K/` | 148 | `BjtuApplication.kt` |
| `K/` | 桥 + 148 | `MainActivity.kt` |
| `K/` | 桥 | `NativeDetailActivity.kt` |
| `K/live/` | 原位 | `CourseLiveUpdates.kt` |
| `K/playback/` | 原位 | `AndroidPlaybackRecovery.kt`、`PlaybackForegroundService.kt` |
| `K/update/` | 148 | `AndroidAppUpdateDownloads.kt`、`AndroidHotfix.kt`、`AndroidUpdateHost.kt`、`HotfixHttp.kt`、`HotfixVerification.kt` |
| `K/update/` | 原位 | `AndroidUpdateDownloadService.kt`、`AndroidUpdateInstallActivity.kt` |
| `K/widget/` | 原位 | `CourseWidgetProviders.kt`、`WidgetCourseImages.kt` |
| `K/widget/` | 148 | `CourseWidgetRenderer.kt` |

</details>

<details>
<summary>M/desktopApp · 10 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `M/desktopApp/` | 原位 | `build.gradle.kts` |
| `M/desktopApp/packaging/macos/` | 原位 | `entitlements.app.plist` |
| `M/desktopApp/src/main/kotlin/team/bjtuss/bjtuselfservice/desktop/` | 原位 | `DesktopFileGateway.kt`、`DesktopSystemCalendarGateway.kt`、`Main.kt` |
| `M/desktopApp/src/main/kotlin/team/bjtuss/bjtuselfservice/desktop/update/` | 原位 | `MacosAppUpdateDownloads.kt` |
| `M/desktopApp/src/main/native/` | 原位 | `InputSourceHelper.m` |
| `M/desktopApp/src/main/swift/` | 原位 | `IndexedSideBySideCompose.swift`、`SystemCalendarHelper.swift`、`VideoFrameHelper.swift` |

</details>

<details>
<summary>M/iosApp · 31 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `M/iosApp/Configuration/` | 原位 | `Config.xcconfig`、`Widget.xcconfig` |
| `M/iosApp/CourseScheduleWidget/` | 原位 | `CourseLiveActivityAttributes.swift`、`CourseLiveActivityWidget.swift`、`CourseScheduleWidget.entitlements`、`CourseWidgetData.swift`、`CourseWidgets.swift`、`Info.plist`、`PlaybackDownloadAttributes.swift` |
| `M/iosApp/CourseScheduleWidget/` | 原位 | `PlaybackDownloadWidget.swift`、`WeekCourseWidget.swift` |
| `M/iosApp/iosApp.xcodeproj/` | 原位 | `project.pbxproj` |
| `M/iosApp/iosApp.xcodeproj/xcshareddata/xcschemes/` | 原位 | `iosApp.xcscheme` |
| `M/iosApp/iosApp/` | 原位 | `ContentView.swift`、`CourseLiveActivityCoordinator.swift`、`Info.plist`、`MisServerTrustEvaluator.swift`、`NativeChromeBar.swift`、`NativeChromeBarGlass.swift`、`NativeHostSupport.swift` |
| `M/iosApp/iosApp/` | 原位 | `NativeNavigationGlassState.swift`、`NativePageSearch.swift`、`NativeScrollHost.swift`、`NativeTabsController.swift`、`PlaybackDownloadCoordinator.swift`、`iOSApp.swift`、`iosApp.entitlements` |
| `M/iosApp/iosApp/` | 桥 | `NativeNavigationController.swift`、`TabRootNavigationController.swift` |
| `M/iosApp/tests/` | 原位 | `CourseWidgetClockTests.swift`、`NativeNavigationGlassStateTests.swift` |

</details>

<details>
<summary>M/shared · 9 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `M/shared/` | 原位 | `build.gradle.kts` |
| `M/shared/src/androidMain/` | 原位 | `AndroidManifest.xml` |
| `M/shared/src/commonMain/sqldelight/team/bjtuss/bjtuselfservice/shared/cache/db/` | 原位 | `1.sqm`、`2.sqm`、`3.sqm`、`4.sqm`、`Cache.sq` |
| `M/shared/src/iosMain/cinterop/` | 原位 | `UIKitSheetBridge.def`、`UIKitSheetBridge.h` |

</details>

<details>
<summary>A · 46 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `A/` | 原位 | `LoginFieldPlatform.android.kt`、`Platform.android.kt`、`ThemePlatform.android.kt`、`WindowMaterial.android.kt` |
| `A/agent/` | 原位 | `AgentIntegration.android.kt` |
| `A/auth/` | 原位 | `SecureRandomBytes.android.kt` |
| `A/cache/` | 原位 | `AndroidCacheStore.kt` |
| `A/cleanup/` | 原位 | `CleanupPlatform.android.kt`、`StorageContainers.android.kt`、`StoragePaths.android.kt` |
| `A/data/classroom/` | 原位 | `ClassroomPlatform.android.kt` |
| `A/data/courseware/` | 原位 | `HlsSegmentSource.android.kt` |
| `A/feature/assignment/` | R6 | `AssignmentScrollToTopButton.kt` |
| `A/feature/course/` | 原位 | `CourseWeekNavigation.android.kt`、`IosNativeDatePicker.android.kt` |
| `A/feature/courseware/` | 原位 | `PlaybackPlayerHost.android.kt`、`PlaybackPreview.android.kt`、`PlaybackSavedFileActions.android.kt` |
| `A/feature/courseware/player/` | 原位 | `AndroidPlaybackEngine.kt`、`PlaybackGestureSystem.android.kt`、`PlaybackPlayerPlatform.android.kt` |
| `A/feature/home/` | 原位 | `CampusAppLauncher.android.kt`、`LiveActivityButton.android.kt`、`QrCodeScan.android.kt` |
| `A/feature/phyvlab/` | 原位 | `PhyVlabCaptchaWeb.android.kt` |
| `A/feature/settings/` | 原位 | `AppLocalDataCleaner.android.kt`、`PasswordQr.android.kt` |
| `A/feature/shell/` | R6 | `AppleMenuPicker.android.kt` |
| `A/feature/shell/` | 原位 | `LiquidGlassPlatform.android.kt`、`PointerScreenPosition.android.kt` |
| `A/feature/widget/` | 原位 | `CourseWidgetStore.android.kt` |
| `A/files/` | 原位 | `FileDropTarget.android.kt` |
| `A/logging/` | 原位 | `AppLog.android.kt` |
| `A/media/` | 原位 | `AndroidCompositionJournal.kt`、`AndroidIndexedTsInput.kt`、`AndroidMediaCompositor.kt`、`AndroidMediaSamples.kt`、`AndroidProgressiveComposition.kt`、`EglComposerRenderer.kt`、`VideoCompositor.android.kt` |
| `A/network/` | 原位 | `KtorEngine.android.kt`、`LegacyGb18030Decoder.android.kt` |
| `A/security/` | 原位 | `AndroidAccountSecurityStore.kt` |
| `A/system/` | 原位 | `PlatformFontScale.android.kt` |
| `A/update/` | 148 | `AndroidApkDownloader.kt` |
| `A/webview/` | 原位 | `SchoolWebView.android.kt` |

</details>

<details>
<summary>P · 4 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `P/cache/` | 原位 | `AppleCacheStore.kt` |
| `P/feature/shell/` | 原位 | `LiquidGlassPlatform.apple.kt` |
| `P/security/` | 原位 | `AppleAccountSecurityStore.kt`、`AppleKeychainCredentialVault.kt` |

</details>

<details>
<summary>C · 431 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `C/` | 原位 | `AccessibilityPresentation.kt`、`AppForegroundRefreshPolicy.kt`、`CacheStorageFailureScreen.kt`、`CredentialKeyboardAvoidance.kt`、`LandingContent.kt`、`LoginFieldPlatform.kt`、`NativeSessionHandoff.kt` |
| `C/` | 原位 | `Platform.kt`、`SmartPlatformPolicy.kt`、`ThemePlatform.kt`、`WindowMaterial.kt` |
| `C/` | 桥 | `App.kt` |
| `C/` | F0/2 | `AuthenticatedSession.kt` |
| `C/` | R5 + 148 | `LoginScreen.kt` |
| `C/agent/` | 原位 | `AgentAggregates.kt`、`AgentAssignmentDetail.kt`、`AgentCommand.kt`、`AgentDataset.kt`、`AgentFormat.kt`、`AgentIntegration.kt`、`AgentQuery.kt` |
| `C/agent/` | 原位 | `AgentSkill.kt`、`AgentSnapshot.kt`、`AgentSync.kt` |
| `C/agent/remote/` | 原位 | `DevicePasswordAccounts.kt`、`PasswordSync.kt`、`RemoteAccountHash.kt`、`RemoteAgentConfig.kt`、`RemoteAgentController.kt`、`RemoteAgentRunner.kt`、`RemoteManualAssignmentSync.kt` |
| `C/agent/remote/` | 原位 | `RemotePairingInfo.kt`、`RemoteProtocol.kt`、`RemoteQuery.kt`、`RemoteSetupGuide.kt`、`RemoteSiteClient.kt`、`RemoteSnapshotBuilder.kt`、`RemoteSnapshotDiff.kt` |
| `C/agent/remote/` | 原位 | `RemoteUserStateSync.kt`、`VaultRemoteSecretStore.kt` |
| `C/agent/remote/encrypted/` | 原位 | `EncryptedManualAssignmentSync.kt`、`EncryptedPersonalPendingStore.kt`、`EncryptedPersonalStore.kt`、`LocalEncryptedPersonalRemoteStore.kt`、`PersonalSyncCrypto.kt` |
| `C/auth/` | 原位 | `AutomaticLoginCoordinator.kt`、`CaptchaRecognizer.kt`、`LoginHtmlParser.kt`、`LoginModels.kt`、`SchoolLoginProtocol.kt`、`SchoolSessionRecovery.kt`、`SsoSm2.kt` |
| `C/cache/` | 原位 | `AccountCacheMetadata.kt`、`CacheStore.kt`、`CacheValueProtector.kt`、`CacheWriteGuard.kt`、`SyncTimes.kt` |
| `C/calendar/` | 原位 | `SystemCalendarGateway.kt` |
| `C/cleanup/` | 原位 | `AccountCleanupCoordinator.kt`、`AccountCleanupService.kt`、`CleanupJournal.kt`、`CleanupPlatform.kt`、`StorageScanner.kt`、`StoredPlaybackCleanup.kt` |
| `C/data/classroom/` | 原位 | `ClassroomJsonParser.kt`、`ClassroomRemoteDataSource.kt`、`ClassroomRepository.kt` |
| `C/data/classroomoccupancy/` | 原位 | `ClassroomOccupancyHtmlParser.kt`、`ClassroomOccupancyRemoteDataSource.kt`、`ClassroomOccupancyRepository.kt` |
| `C/data/course/` | 原位 | `CourseScheduleHtmlParser.kt`、`CourseScheduleRemoteDataSource.kt`、`CourseScheduleRepository.kt`、`SelectionScheduleHtmlParser.kt` |
| `C/data/courseware/` | 原位 | `CoursewareCacheCodec.kt`、`CoursewareJsonParser.kt`、`CoursewareRemoteDataSource.kt`、`CoursewareRepository.kt`、`CoursewareTeachingCalendarHtmlParser.kt`、`HlsRecordingDownloader.kt`、`HlsSegmentCheckpoint.kt` |
| `C/data/courseware/` | 原位 | `ParallelDownload.kt` |
| `C/data/exam/` | 原位 | `ExamScheduleHtmlParser.kt`、`ExamScheduleRemoteDataSource.kt`、`ExamScheduleRepository.kt` |
| `C/data/grade/` | 原位 | `GradeHtmlParser.kt`、`GradeRemoteDataSource.kt`、`GradeRepository.kt`、`TrainingProgramHtmlParser.kt`、`TrainingProgramRemoteDataSource.kt` |
| `C/data/home/` | 原位 | `HomeChangeFeedRepository.kt`、`HomeStatusJsonParser.kt`、`HomeStatusRemoteDataSource.kt`、`HomeStatusRepository.kt`、`IndependentAccountChangeRecorders.kt` |
| `C/data/homework/` | 148 | `HomeworkJsonParser.kt`、`HomeworkSubmissionHtmlParser.kt` |
| `C/data/homework/` | 原位 | `HomeworkRemoteDataSource.kt`、`HomeworkRepository.kt`、`SmartPlatformEndpoint.kt`、`SmartPlatformHandshake.kt`、`StrictJson.kt` |
| `C/data/library/` | 原位 | `DefaultLibraryRepository.kt`、`LibraryEndpoints.kt`、`LibraryLoginProtocol.kt`、`LibraryModels.kt`、`LibraryRemoteDataSource.kt` |
| `C/data/libraryseat/` | 原位 | `DefaultLibrarySeatRepository.kt`、`LibrarySeatCheckIn.kt`、`LibrarySeatEndpoints.kt`、`LibrarySeatLoginProtocol.kt`、`LibrarySeatModels.kt`、`LibrarySeatRemoteDataSource.kt`、`LibrarySeatReservationCache.kt` |
| `C/data/libraryseat/` | 原位 | `LibrarySeatRuleModels.kt`、`LibrarySeatRuleParsing.kt`、`LibrarySeatVerify.kt` |
| `C/data/mailbox/` | 原位 | `MailboxJsonParser.kt`、`MailboxRemoteDataSource.kt` |
| `C/data/moodle/` | 原位 | `MoodleAssignment.kt`、`MoodleSubmissionStatement.kt` |
| `C/data/otherfunction/` | 原位 | `OtherFunctionRemoteDataSource.kt`、`OtherFunctionRepository.kt` |
| `C/data/phyvlab/` | 原位 | `PhyVlabCacheCodec.kt`、`PhyVlabDebug.kt`、`PhyVlabHtmlParser.kt`、`PhyVlabRemoteDataSource.kt`、`PhyVlabRepository.kt`、`PhyVlabSessionProtocol.kt` |
| `C/domain/assignment/` | 原位 | `AssignmentGrade.kt` |
| `C/domain/calendar/` | 原位 | `AcademicCalendarExport.kt`、`ManagedCourseCalendarReconciliation.kt`、`SelectionScheduleJsonExport.kt` |
| `C/domain/change/` | 原位 | `DataChange.kt` |
| `C/domain/classroom/` | 原位 | `Classroom.kt` |
| `C/domain/classroomoccupancy/` | 原位 | `AcademicWeekSlot.kt`、`ClassroomOccupancy.kt` |
| `C/domain/course/` | 148 | `Course.kt` |
| `C/domain/course/` | 原位 | `StaggeredClassTime.kt` |
| `C/domain/courseware/` | 原位 | `CoursePlayback.kt`、`Courseware.kt` |
| `C/domain/exam/` | 原位 | `ExamSchedule.kt` |
| `C/domain/grade/` | 原位 | `Grade.kt`、`GradeSelection.kt` |
| `C/domain/grade/` | 148 | `GradeRules.kt` |
| `C/domain/home/` | 原位 | `HomeAgenda.kt`、`HomeChange.kt`、`HomeNowSession.kt`、`HomeStatus.kt` |
| `C/domain/homework/` | 原位 | `DeadlineScope.kt`、`Homework.kt`、`ManualAssignment.kt` |
| `C/domain/mailbox/` | 原位 | `Mailbox.kt` |
| `C/domain/otherfunction/` | 原位 | `OtherFunction.kt` |
| `C/domain/phyvlab/` | 原位 | `PhyVlabModels.kt` |
| `C/domain/time/` | 原位 | `DeadlineText.kt`、`DueSoonWindow.kt`、`SchoolTime.kt` |
| `C/feature/assignment/` | R5 | `AggregatedAssignmentScreen.kt`、`ManualAssignmentDetail.kt`、`ManualAssignmentsWorkspace.kt` |
| `C/feature/assignment/` | 原位 | `AggregatedAssignments.kt`、`AssignmentCardHeader.kt`、`AssignmentCompletionStore.kt`、`AssignmentDetailComponents.kt`、`AssignmentFilterControls.kt`、`AssignmentFilters.kt`、`AssignmentIgnoreUi.kt` |
| `C/feature/assignment/` | 原位 | `AssignmentMarkdown.kt`、`AssignmentNavigation.kt`、`AssignmentUi.kt`、`ManualAssignmentDeadlinePicker.kt`、`ManualAssignmentForm.kt`、`ManualAssignmentModel.kt`、`ManualAssignmentUi.kt` |
| `C/feature/assignment/` | R6 | `AssignmentListWithScrollToTop.kt` |
| `C/feature/calendar/` | 原位 | `CalendarExportSheet.kt` |
| `C/feature/changelog/` | 148 | `ChangelogWorkspace.kt` |
| `C/feature/citel/` | 原位 | `CitelBatchCache.kt`、`CitelBatchCacheScreen.kt`、`CitelModels.kt`、`CitelProblem.kt`、`CitelProblemMarkdown.kt`、`CitelProgrammingSubmission.kt`、`CitelRemote.kt` |
| `C/feature/citel/` | 原位 | `CitelSettingsScreen.kt` |
| `C/feature/citel/` | 保留 | `CitelModel.kt` |
| `C/feature/citel/` | R5 | `CitelParser.kt`、`CitelScreen.kt` |
| `C/feature/classroom/` | R5 | `ClassroomScreen.kt` |
| `C/feature/classroom/` | 原位 | `ClassroomScreenModel.kt` |
| `C/feature/classroomoccupancy/` | R5 | `ClassroomOccupancyScreen.kt` |
| `C/feature/classroomoccupancy/` | 原位 | `ClassroomOccupancyScreenModel.kt`、`ClassroomPeople.kt` |
| `C/feature/common/` | R6 | `ConnectedChoiceRow.kt`、`ExpressiveDetailPane.kt`、`ExpressivePress.kt`、`ExpressiveShapeMark.kt`、`ExpressiveStatusIndicator.kt`、`FocusVisible.kt`、`GroupedCardRow.kt` |
| `C/feature/common/` | R6 | `WorkspaceStates.kt` |
| `C/feature/course/` | 原位 | `AcademicWeeksCache.kt`、`CompactCourseControls.kt`、`CourseWeekCapsuleAdaptive.kt`、`CourseWeekNavigation.kt`、`IosNativeDatePicker.kt`、`ScheduleEvents.kt` |
| `C/feature/course/` | R3/5 | `CourseScheduleScreen.kt`、`CourseScheduleScreenModel.kt` |
| `C/feature/courseware/` | R5 | `CoursewareScreen.kt`、`PlaybackWorkspace.kt` |
| `C/feature/courseware/` | 原位 | `CoursewareScreenModel.kt`、`DownloadSpeedMeter.kt`、`PlaybackBackgroundState.kt`、`PlaybackInteraction.kt`、`PlaybackPlayerHost.kt`、`PlaybackPlayerPage.kt`、`PlaybackPlayerWebTemplate.kt` |
| `C/feature/courseware/` | 原位 | `PlaybackPreview.kt`、`PlaybackSavedFileActions.kt`、`PlaybackScreenModel.kt`、`PlaybackTaskManager.kt`、`PlaybackTaskPersistence.kt`、`ProgressiveRecordingPipeline.kt`、`RemainingTimeEstimator.kt` |
| `C/feature/courseware/player/` | 原位 | `PlaybackGestureArbitration.kt`、`PlaybackGestureLayer.kt`、`PlaybackGestureSystem.kt`、`PlaybackMediaGate.kt`、`PlaybackPlayerContract.kt`、`PlaybackPlayerIcons.kt`、`PlaybackPlayerScreen.kt` |
| `C/feature/courseware/player/` | 原位 | `PlaybackPlayerTokens.kt` |
| `C/feature/courseware/player/` | R5 | `PlaybackPlayerChrome.kt` |
| `C/feature/exam/` | R2 | `ExamScheduleScreen.kt` |
| `C/feature/exam/` | 原位 | `ExamScheduleScreenModel.kt` |
| `C/feature/experiment/` | 原位 | `ExperimentSections.kt` |
| `C/feature/grade/` | R5 | `GradeScreen.kt` |
| `C/feature/grade/` | 原位 | `GradeScreenModel.kt` |
| `C/feature/home/` | 原位 | `CampusAccountEntryDialogs.kt`、`CampusAppLauncher.kt`、`CampusCardDestination.kt`、`CampusPayment.kt`、`FlowerLibraryContext.kt`、`FlowerQuoteRepository.kt`、`FlowerQuotes.kt` |
| `C/feature/home/` | 原位 | `HomeAssignmentReminders.kt`、`HomeCard.kt`、`HomeIdleStatus.kt`、`HomeNowCard.kt`、`HomeSchedule.kt`、`HomeScreenModel.kt`、`HomeSyncStatus.kt` |
| `C/feature/home/` | 原位 | `HomeWeekProjection.kt`、`LiveActivityButton.kt`、`LiveActivityPlan.kt`、`MorphingFlower.kt`、`QrCodeScan.kt` |
| `C/feature/home/` | 保留 | `HomeIdleQuotes.kt` |
| `C/feature/home/` | R5 | `HomeScreen.kt` |
| `C/feature/homework/` | R5 | `HomeworkScreen.kt` |
| `C/feature/homework/` | 原位 | `HomeworkScreenModel.kt` |
| `C/feature/library/` | 原位 | `LibraryModel.kt`、`LibraryUiState.kt` |
| `C/feature/library/` | R5 | `LibraryScreen.kt` |
| `C/feature/libraryseat/` | 原位 | `LibrarySeatModel.kt`、`LibrarySeatPalette.kt`、`LibrarySeatUiState.kt` |
| `C/feature/libraryseat/` | R5 | `LibrarySeatRulePanel.kt`、`LibrarySeatScreen.kt` |
| `C/feature/mailbox/` | 原位 | `MailAttachmentPreview.kt`、`MailAttachmentUi.kt`、`MailboxScreenModel.kt` |
| `C/feature/mailbox/` | R5 | `MailboxScreen.kt` |
| `C/feature/otherfunction/` | R5 | `OtherFunctionScreen.kt` |
| `C/feature/otherfunction/` | 原位 | `OtherFunctionScreenModel.kt` |
| `C/feature/phydemo/` | 原位 | `PhysicsDemo.kt`、`PhysicsDemoModel.kt`、`PhysicsDemoRemote.kt` |
| `C/feature/phydemo/` | R5 | `PhysicsDemoScreen.kt` |
| `C/feature/physicslab/` | 原位 | `ExperimentRefresh.kt`、`PhysicsLab.kt`、`PhysicsLabModel.kt`、`PhysicsLabRemote.kt` |
| `C/feature/physicslab/` | R5 | `PhysicsLabSettings.kt` |
| `C/feature/phyvlab/` | R5 | `PhyVlabAccount.kt`、`PhyVlabScreen.kt` |
| `C/feature/phyvlab/` | 原位 | `PhyVlabActivityStatus.kt`、`PhyVlabCaptchaSheet.kt`、`PhyVlabEnrollment.kt`、`PhyVlabScreenModel.kt` |
| `C/feature/presentation/` | 原位 | `AccountPageStateModel.kt`、`HomeSyncPresentation.kt`、`PresentationRules.kt`、`PresentationSources.kt` |
| `C/feature/publicdata/` | 原位 | `PublicBackendEndpoints.kt`、`PublicDataActivities.kt`、`PublicDataActivityCard.kt`、`PublicDataActivityUi.kt`、`PublicDataAnnouncementUi.kt`、`PublicDataAnnouncements.kt`、`PublicDataContract.kt` |
| `C/feature/publicdata/` | 原位 | `PublicDataFixture.kt`、`PublicDataSource.kt`、`PublicDataSourceCard.kt`、`PublicDataSourceRepository.kt`、`PublicDataStatus.kt` |
| `C/feature/scroll/` | R6 | `DesktopPagerWheel.kt`、`DesktopTouchScroll.kt` |
| `C/feature/settings/` | 原位 | `AgentAssistantCard.kt`、`AiAssistantSettingsScreen.kt`、`AppLocalDataCleaner.kt`、`AppearanceScreen.kt`、`BottomNavigationSettings.kt`、`IndependentAccountGuide.kt`、`IndependentAccountGuideSheet.kt` |
| `C/feature/settings/` | 原位 | `IndependentAccountSettings.kt`、`NavigationGuideSheet.kt`、`PasswordSyncSettings.kt`、`RemoteAgentCard.kt`、`RepositoryBrandIcons.kt`、`SettingsGroupRows.kt`、`StartupSection.kt` |
| `C/feature/settings/` | 原位 | `StorageUsageScreen.kt` |
| `C/feature/settings/` | R5 | `FlowerQuotesSettingsScreen.kt` |
| `C/feature/settings/` | R5 + 148 | `SettingsScreen.kt` |
| `C/feature/settings/` | F1查 | `SettingsScreenModel.kt` |
| `C/feature/shell/` | 原位 | `AppCommand.kt`、`AppErrorBanner.kt`、`AppSidebar.kt`、`AppleAlert.kt`、`AppleSheet.kt`、`BottomBarClearance.kt`、`CompactDockBackdrop.kt` |
| `C/feature/shell/` | 原位 | `DesktopWindowChrome.kt`、`DockPhysics.kt`、`FlClashGlyphs.kt`、`FloatingActionPill.kt`、`FrostedChromeSurface.kt`、`HomeSyncItems.kt`、`LiquidGlassPane.kt` |
| `C/feature/shell/` | 原位 | `LiquidGlassPlatform.kt`、`LiquidGlassStyle.kt`、`MobileRemoteAgent.kt`、`NativeHostState.kt`、`NativeSheetPresenter.kt`、`NewMigrationUiProbe.kt`、`PageSearch.kt` |
| `C/feature/shell/` | 原位 | `PointerScreenPosition.kt`、`ShellGating.kt`、`ShellOverlays.kt`、`ShellPageScaffold.kt`、`ShellRefresher.kt`、`SystemBarInsets.kt`、`TopBarClearance.kt` |
| `C/feature/shell/` | 原位 | `TopScrollContainers.kt` |
| `C/feature/shell/` | R6 + F2 | `AppRoute.kt` |
| `C/feature/shell/` | R6 | `AppleMenuPicker.kt`、`SessionRefreshCoordinator.kt` |
| `C/feature/shell/` | R3 | `ApplicationHiddenSheet.kt`、`ApplicationLayout.kt`、`MoreWorkspace.kt` |
| `C/feature/shell/` | F2 | `AuthenticatedAppShell.kt`、`NativeShell.kt`、`ShellActions.kt`、`ShellData.kt`、`ShellNavigator.kt` |
| `C/feature/shell/` | R5 | `CompactAppTopBar.kt`、`CompactBottomNavigation.kt` |
| `C/feature/shell/` | R2–4 + F2 | `ShellDestinations.kt` |
| `C/feature/shell/` | R1 | `ShellLayout.kt` |
| `C/feature/shell/` | 桥 | `ShellUi.kt` |
| `C/feature/theme/` | 原位 | `ExpressiveSurfaces.kt`、`ExpressiveTokens.kt`、`MonetColorScience.kt`、`MonetPalettes.kt`、`MonetSemantics.kt`、`PublicDataActivityPalette.kt`、`ThemeMode.kt` |
| `C/feature/theme/` | 原位 | `ThemeResolution.kt` |
| `C/feature/widget/` | 原位 | `CourseWidgetModel.kt`、`CourseWidgetSnapshot.kt`、`CourseWidgetStore.kt` |
| `C/files/` | 原位 | `DirectoryGateway.kt`、`FileDropTarget.kt`、`FileGateway.kt` |
| `C/hotfix/` | 148 | `AcademicRules.kt` |
| `C/logging/` | 原位 | `AppLog.kt`、`SyncTiming.kt` |
| `C/media/` | 原位 | `AacSampleNormalizer.kt`、`TsToMp4Remuxer.kt`、`VideoCompositor.kt`、`WorkFiles.kt` |
| `C/network/` | 原位 | `HostRequestPolicy.kt`、`KtorSchoolHttpTransport.kt`、`ParseOffMain.kt`、`SchoolEndpoints.kt`、`SchoolHttpTransport.kt`、`SchoolIntermediate.kt`、`SchoolResponseClassifier.kt` |
| `C/presentation/course/` | 原位 | `CourseCategoryPalette.kt` |
| `C/runtime/` | 原位 | `AccountCourseWidgetPublisher.kt`、`AccountSchoolTransport.kt`、`AccountWork.kt`、`AppRuntime.kt`、`LoginAccountBinding.kt`、`LoginRuntimeContext.kt`、`RefreshSessionProbe.kt` |
| `C/runtime/` | 原位 | `RuntimeHostServices.kt` |
| `C/runtime/` | F2查 | `AccountRefresher.kt`、`AccountSyncTasks.kt` |
| `C/runtime/` | F0/2 | `AccountSession.kt` |
| `C/security/` | 原位 | `AccountSecurityStore.kt`、`CredentialPayloadCodec.kt`、`CredentialVault.kt` |
| `C/sync/` | 原位 | `AppDataGraph.kt`、`AppRefreshCoordinator.kt`、`AppRefreshModels.kt`、`AppRefreshSources.kt` |
| `C/system/` | 原位 | `PlatformFontScale.kt` |
| `C/update/` | 148 | `AndroidHotfixAsset.kt`、`AppUpdateChecker.kt` |
| `C/update/` | 原位 | `AppUpdateCoordinator.kt`、`BundledChangelog.kt`、`PackageBuildId.kt`、`ReleaseNotesMarkdown.kt` |
| `C/util/` | 原位 | `JsonEscape.kt`、`SchoolRichText.kt` |
| `C/webview/` | 原位 | `SchoolWebView.kt`、`WebPageModels.kt` |

</details>

<details>
<summary>CT · 203 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `CT/` | 原位 | `AccessibilityPresentationTest.kt`、`AppForegroundRefreshPolicyTest.kt`、`AuthenticatedSessionRouteTest.kt`、`IndependentAccountNativeRouteTest.kt`、`LandingContentTest.kt`、`NativeSessionHandoffTest.kt`、`NativeShellBridgeTest.kt` |
| `CT/` | 原位 | `SmartPlatformPolicyTest.kt` |
| `CT/auth/` | 原位 | `AutomaticLoginCoordinatorTest.kt`、`CaptchaRecognizerTest.kt`、`LoginHtmlParserTest.kt`、`LoginModelsTest.kt`、`SchoolLoginProtocolTest.kt`、`SchoolSessionRecoveryTest.kt`、`SsoSm2Test.kt` |
| `CT/data/classroom/` | 原位 | `ClassroomJsonParserTest.kt`、`ClassroomRemoteDataSourceTest.kt` |
| `CT/data/classroomoccupancy/` | 原位 | `ClassroomOccupancyHtmlParserTest.kt`、`ClassroomOccupancyRemoteDataSourceTest.kt` |
| `CT/data/course/` | 原位 | `CourseScheduleHtmlParserTest.kt`、`CourseScheduleRemoteDataSourceTest.kt`、`CourseScheduleRepositoryTest.kt` |
| `CT/data/courseware/` | 原位 | `CoursewareCacheCodecTest.kt`、`CoursewareJsonParserTest.kt`、`CoursewarePlaybackTest.kt`、`CoursewareRemoteDataSourceTest.kt`、`CoursewareRepositoryTest.kt`、`CoursewareTeachingCalendarHtmlParserTest.kt`、`HlsParallelDownloadTest.kt` |
| `CT/data/courseware/` | 原位 | `HlsRetryTest.kt` |
| `CT/data/exam/` | 原位 | `ExamScheduleHtmlParserTest.kt`、`ExamScheduleRemoteDataSourceTest.kt`、`ExamScheduleRepositoryTest.kt` |
| `CT/data/grade/` | 原位 | `GradeHtmlParserTest.kt`、`GradeRemoteDataSourceTest.kt`、`GradeRepositoryTest.kt`、`TrainingProgramHtmlParserTest.kt`、`TrainingProgramRemoteDataSourceTest.kt` |
| `CT/data/home/` | 原位 | `GradeSemanticEqualityTest.kt`、`HomeChangeFeedCodecTest.kt`、`HomeStatusJsonParserTest.kt`、`HomeStatusRemoteDataSourceTest.kt`、`HomeStatusRepositoryTest.kt`、`HomeworkChangeRecorderTest.kt`、`PhyVlabChangeRecorderTest.kt` |
| `CT/data/homework/` | 148 | `HomeworkJsonParserTest.kt` |
| `CT/data/homework/` | 原位 | `HomeworkRemoteDataSourceTest.kt`、`HomeworkRepositoryTest.kt`、`HomeworkSubmissionHtmlParserTest.kt`、`SmartPlatformEndpointTest.kt`、`SmartPlatformFallbackTest.kt` |
| `CT/data/library/` | 原位 | `LibraryLoginProtocolTest.kt`、`LibraryRemoteDataSourceTest.kt` |
| `CT/data/libraryseat/` | 原位 | `LibrarySeatCheckInTest.kt`、`LibrarySeatProtocolTest.kt`、`LibrarySeatRuleDegradationTest.kt`、`LibrarySeatRuleProtocolTest.kt`、`LibrarySeatRuleRemoteTest.kt`、`LibrarySeatRuleRepositoryTest.kt` |
| `CT/data/mailbox/` | 原位 | `MailboxJsonParserTest.kt`、`MailboxRemoteDataSourceTest.kt` |
| `CT/data/otherfunction/` | 原位 | `OtherFunctionRemoteDataSourceTest.kt` |
| `CT/data/phyvlab/` | 原位 | `PhyVlabCacheCodecTest.kt`、`PhyVlabHtmlParserTest.kt`、`PhyVlabRemoteDataSourceTest.kt`、`PhyVlabSessionProtocolTest.kt` |
| `CT/domain/assignment/` | 原位 | `AssignmentGradeTest.kt` |
| `CT/domain/calendar/` | 原位 | `AcademicCalendarExportTest.kt`、`ManagedCourseCalendarReconciliationTest.kt`、`SelectionScheduleJsonExportTest.kt` |
| `CT/domain/change/` | 原位 | `DataChangeTest.kt` |
| `CT/domain/classroomoccupancy/` | 原位 | `AcademicWeekSlotTest.kt` |
| `CT/domain/course/` | 原位 | `CourseDisplayTest.kt`、`StaggeredClassTimeTest.kt` |
| `CT/domain/course/` | 148 | `CourseRulesTest.kt` |
| `CT/domain/courseware/` | 原位 | `CoursewareRulesTest.kt` |
| `CT/domain/exam/` | 原位 | `ExamTimeZoneTest.kt` |
| `CT/domain/grade/` | 148 | `GradeRulesTest.kt` |
| `CT/domain/grade/` | 原位 | `GradeSelectionTest.kt` |
| `CT/domain/home/` | 原位 | `HomeAgendaTest.kt`、`HomeChangeFieldTest.kt`、`HomeNowSessionTest.kt`、`HomeStatusTest.kt` |
| `CT/domain/homework/` | 原位 | `HomeworkRulesTest.kt`、`ManualAssignmentTest.kt` |
| `CT/domain/time/` | 原位 | `AssignmentTimeTextTest.kt`、`DeadlineTextTest.kt`、`SchoolTimeTest.kt` |
| `CT/feature/` | 原位 | `WaveETokensTest.kt` |
| `CT/feature/assignment/` | 原位 | `AssignmentCompletionFilterTest.kt`、`AssignmentCompletionStoreTest.kt`、`AssignmentMarkdownTest.kt`、`DeadlineDateFilterTest.kt`、`ManualAssignmentFormTest.kt`、`PageSearchTest.kt` |
| `CT/feature/calendar/` | 原位 | `CalendarExportPresentationTest.kt` |
| `CT/feature/classroom/` | 原位 | `ClassroomScreenModelTest.kt` |
| `CT/feature/classroomoccupancy/` | 原位 | `ClassroomOccupancyNowTest.kt`、`ClassroomOccupancyPerfTest.kt`、`ClassroomOccupancyScreenModelTest.kt`、`ClassroomPeopleIntegrationTest.kt`、`ClassroomPeopleTest.kt` |
| `CT/feature/common/` | 原位 | `FocusVisibleTrackerTest.kt` |
| `CT/feature/course/` | 原位 | `AcademicWeeksCacheTest.kt`、`CourseScheduleScreenModelTest.kt`、`CourseWeekNavigationGroupTest.kt`、`ScheduleEventMergeTest.kt` |
| `CT/feature/courseware/` | 原位 | `CoursewareScreenModelTest.kt`、`CoursewareSizeFormatTest.kt`、`DownloadSpeedMeterTest.kt`、`PlaybackPreviewTest.kt`、`PlaybackRecordingTasksUiTest.kt` |
| `CT/feature/courseware/player/` | 原位 | `PlaybackGestureArbitrationTest.kt`、`PlaybackMediaGateTest.kt`、`PlaybackPlayerControllerTest.kt` |
| `CT/feature/exam/` | 原位 | `ExamScheduleScreenModelTest.kt` |
| `CT/feature/grade/` | 原位 | `GradeScreenModelTest.kt`、`GradeScreenNavigationTest.kt` |
| `CT/feature/home/` | 原位 | `CampusCardDestinationTest.kt`、`DecorativeRingProgressTest.kt`、`FlowerQuotesTest.kt`、`FlowerQuotesV3Test.kt`、`HomeAgendaTimeZoneTest.kt`、`HomeAgendaWeekFollowTest.kt`、`HomeAssignmentRemindersTest.kt` |
| `CT/feature/home/` | 原位 | `HomeBookReturnTest.kt`、`HomeDiscountAgendaTest.kt`、`HomeDueSoonSummaryTest.kt`、`HomeIdleQuotesTest.kt`、`HomeIdleStatusTest.kt`、`HomeManualAssignmentTest.kt`、`HomeScheduleTest.kt` |
| `CT/feature/home/` | 原位 | `HomeScreenModelTest.kt`、`HomeSyncStatusTest.kt`、`HomeWaveBTest.kt`、`HomeWeekAgendaLayoutTest.kt`、`LiveActivityPlanTest.kt`、`LiveActivityTargetTest.kt`、`PetalSpinPulseTest.kt` |
| `CT/feature/home/` | 原位 | `QrCodeImageTest.kt` |
| `CT/feature/homework/` | 原位 | `HomeworkScreenModelTest.kt` |
| `CT/feature/library/` | 原位 | `LibraryModelTest.kt` |
| `CT/feature/libraryseat/` | 原位 | `LibrarySeatBookingLabelTest.kt`、`LibrarySeatModelTest.kt`、`LibrarySeatRulePanelModelTest.kt` |
| `CT/feature/mailbox/` | 原位 | `MailAttachmentPreviewTest.kt`、`MailboxScreenModelTest.kt` |
| `CT/feature/otherfunction/` | 原位 | `OtherFunctionScreenModelTest.kt` |
| `CT/feature/phydemo/` | 原位 | `PhysicsDemoTest.kt` |
| `CT/feature/physicslab/` | 原位 | `PhysicsLabTest.kt` |
| `CT/feature/phyvlab/` | 原位 | `PhyVlabActivityOrderTest.kt`、`PhyVlabActivityStatusTest.kt`、`PhyVlabCaptchaHtmlTest.kt`、`PhyVlabEnrollmentTest.kt`、`PhyVlabScreenModelTest.kt` |
| `CT/feature/publicdata/` | 原位 | `PublicDataActivityTest.kt`、`PublicDataAnnouncementsTest.kt`、`PublicDataContractTest.kt`、`PublicDataStatusTest.kt` |
| `CT/feature/scroll/` | 原位 | `DesktopTouchScrollTest.kt`、`DesktopWheelPagerTest.kt` |
| `CT/feature/settings/` | 148 | `AppUpdateDownloadUiTest.kt` |
| `CT/feature/settings/` | 原位 | `AppearancePaletteSelectionTest.kt`、`PreviewCardContrastTest.kt`、`SettingsScreenModelTest.kt`、`SettingsUninstallTest.kt` |
| `CT/feature/shell/` | 原位 | `AppCommandBusTest.kt`、`DestinationBottomClearanceTest.kt`、`FlClashDockPhysicsAndStyleTest.kt`、`NewMigrationNavigationTest.kt`、`PhyVlabAutoSyncTest.kt`、`PhyVlabExternalUrlTest.kt`、`VisualTopScrollOffsetTest.kt` |
| `CT/feature/shell/` | R3 | `ApplicationLayoutTest.kt` |
| `CT/feature/shell/` | R6 | `SessionRefreshCoordinatorTest.kt` |
| `CT/feature/theme/` | 原位 | `ExpressiveSurfacesTest.kt`、`MonetColorScienceTest.kt`、`MonetPalettesTest.kt`、`MonetSemanticsCacheTest.kt`、`MonetSemanticsTest.kt`、`MonetVariantTest.kt`、`PublicDataActivityThemeTest.kt` |
| `CT/feature/widget/` | 原位 | `CourseWidgetModelTest.kt`、`CourseWidgetSnapshotTest.kt` |
| `CT/files/` | 原位 | `DirectoryGatewayTest.kt`、`FileGatewayTest.kt` |
| `CT/logging/` | 原位 | `SyncTimingTest.kt` |
| `CT/media/` | 原位 | `IndexedSampleCursorDrainTest.kt` |
| `CT/network/` | 原位 | `SchoolHttpResponseSessionDetectionTest.kt`、`SchoolHttpTransportTest.kt`、`SchoolResponseClassifierTest.kt` |
| `CT/security/` | 原位 | `AccountSecurityCoordinatorTest.kt`、`CredentialPayloadCodecTest.kt` |
| `CT/system/` | 原位 | `PlatformFontScaleTest.kt` |
| `CT/update/` | 148 | `AndroidHotfixAssetTest.kt`、`AppUpdateCheckerTest.kt`、`AppUpdateCoordinatorTest.kt`、`UpdateSourceTest.kt` |
| `CT/update/` | 原位 | `BundledChangelogTest.kt`、`ReleaseNotesMarkdownTest.kt`、`WindowsReleaseAssetsTest.kt` |
| `CT/util/` | 原位 | `SchoolRichTextTest.kt` |
| `CT/webview/` | 原位 | `WebPageModelsTest.kt` |

</details>

<details>
<summary>J · 67 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `J/` | 原位 | `DesktopAgentUiSmoke.kt`、`DesktopPlaybackUiHarness.kt`、`DesktopRemoteAgentSmoke.kt`、`DesktopScheduleEventsSmoke.kt`、`DesktopSyncStatusSmoke.kt`、`DesktopUpdateSourceSmoke.kt`、`LoginFieldPlatform.desktop.kt` |
| `J/` | 原位 | `Platform.desktop.kt`、`ThemePlatform.desktop.kt`、`WindowMaterial.desktop.kt` |
| `J/agent/` | 原位 | `AgentCacheUpdate.kt`、`AgentCitel.kt`、`AgentCli.kt`、`AgentHomework.kt`、`DesktopAgentIntegration.kt`、`MacAppTrash.kt`、`MacUninstallCleaner.kt` |
| `J/agent/host/` | 原位 | `RefreshHosts.kt`、`RefreshIpc.kt` |
| `J/auth/` | 原位 | `SecureRandomBytes.desktop.kt` |
| `J/cache/` | 原位 | `DesktopCacheStore.kt`、`JvmAesCacheValueProtector.kt` |
| `J/cleanup/` | 原位 | `CleanupPlatform.desktop.kt`、`StorageContainers.desktop.kt`、`StoragePaths.desktop.kt` |
| `J/data/classroom/` | 原位 | `ClassroomPlatform.desktop.kt` |
| `J/data/courseware/` | 原位 | `HlsSegmentSource.desktop.kt` |
| `J/feature/assignment/` | R6 | `AssignmentScrollToTopButton.kt` |
| `J/feature/course/` | 原位 | `CourseWeekNavigation.desktop.kt`、`IosNativeDatePicker.desktop.kt` |
| `J/feature/courseware/` | 原位 | `PlaybackPlayerHost.desktop.kt`、`PlaybackPreview.desktop.kt`、`PlaybackSavedFileActions.desktop.kt` |
| `J/feature/courseware/player/` | 原位 | `PlaybackGestureSystem.desktop.kt`、`PlaybackPlayerPlatform.desktop.kt` |
| `J/feature/home/` | 原位 | `CampusAppLauncher.desktop.kt`、`LiveActivityButton.desktop.kt`、`QrCodeScan.desktop.kt` |
| `J/feature/phyvlab/` | 原位 | `PhyVlabCaptchaWeb.desktop.kt` |
| `J/feature/settings/` | 原位 | `AppLocalDataCleaner.desktop.kt`、`PasswordQr.desktop.kt` |
| `J/feature/shell/` | R6 | `AppleMenuPicker.desktop.kt` |
| `J/feature/shell/` | 原位 | `LiquidGlassPlatform.desktop.kt`、`PointerScreenPosition.desktop.kt` |
| `J/feature/widget/` | 原位 | `CourseWidgetStore.desktop.kt` |
| `J/files/` | 原位 | `FileDropTarget.desktop.kt`、`LocalFileRead.kt` |
| `J/logging/` | 原位 | `AppLog.desktop.kt` |
| `J/media/` | 原位 | `MacProgressiveComposition.kt`、`PlaybackHelperProcess.kt`、`VideoCompositor.desktop.kt`、`WindowsIndexedTsInput.kt`、`WindowsPlaybackCompositor.kt`、`WindowsProgressiveComposition.kt` |
| `J/network/` | 原位 | `KtorEngine.desktop.kt`、`LegacyGb18030Decoder.desktop.kt` |
| `J/security/` | 原位 | `DesktopAccountSecurityStore.kt`、`MacOsKeychainCredentialVault.kt`、`MacOsSecretBag.kt` |
| `J/system/` | 原位 | `DesktopStartup.kt`、`DesktopWindowAppearance.kt`、`DesktopWindowLifecycle.kt`、`DesktopWindowMaterial.kt`、`PlatformFontScale.desktop.kt` |
| `J/update/` | 原位 | `DesktopInstallerDownloader.kt`、`MacosAppUpdate.kt` |
| `J/webview/` | 原位 | `SchoolWebView.desktop.kt` |

</details>

<details>
<summary>DT · 213 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `DT/` | 原位 | `CacheStorageFailureRenderTest.kt`、`LoginFieldPlatformTest.kt`、`LoginScreenCompactHeightTest.kt`、`LoginScreenRenderTest.kt` |
| `DT/agent/` | 原位 | `AgentAssignmentDetailTest.kt`、`AgentCacheUpdateTest.kt`、`AgentCitelTest.kt`、`AgentCommandTest.kt`、`AgentHomeworkTest.kt`、`AgentQueryContractTest.kt`、`AgentReadOnlyCacheTest.kt` |
| `DT/agent/` | 原位 | `DesktopAgentIntegrationTest.kt`、`LibrarySeatAgentCommandTest.kt`、`MacUninstallCleanerTest.kt` |
| `DT/agent/host/` | 原位 | `RefreshIpcTest.kt` |
| `DT/agent/remote/` | 原位 | `MobileRemoteAgentTest.kt`、`PairingFixture.kt`、`PasswordSyncTest.kt`、`RemoteAgentControllerTest.kt`、`RemoteAgentRunnerTest.kt`、`RemoteDeliverySafetyTest.kt`、`RemoteManualAssignmentSyncTest.kt` |
| `DT/agent/remote/` | 原位 | `RemotePairingAccessTest.kt`、`RemotePairingInfoTest.kt`、`RemoteProtocolContractTest.kt`、`RemoteQueryTest.kt`、`RemoteSnapshotDeltaTest.kt`、`RemoteTrayPreferenceTest.kt`、`RemoteUserStateSyncTest.kt` |
| `DT/agent/remote/encrypted/` | 原位 | `EncryptedPersonalSyncTest.kt`、`LocalPersonalSyncTestService.kt` |
| `DT/cache/` | 原位 | `AccountCacheCleanupTest.kt`、`CacheStoreTest.kt`、`JvmAesCacheValueProtectorTest.kt`、`ManualAssignmentMergeTest.kt`、`ManualAssignmentModelTest.kt` |
| `DT/cleanup/` | 原位 | `AccountCleanupCoordinatorTest.kt`、`AccountCleanupDesktopRecoveryTest.kt`、`AccountCleanupPlaybackTest.kt`、`AccountCleanupRecoveryTest.kt`、`StorageMaintenanceTest.kt` |
| `DT/data/course/` | 原位 | `CourseScheduleSelectionScheduleCacheTest.kt` |
| `DT/data/home/` | 原位 | `HomeChangeFeedRepositoryTest.kt`、`HomeStatusCacheTest.kt`、`IndependentAccountChangeFeedTest.kt`、`IndependentAccountChangeFeedVisualTest.kt` |
| `DT/data/moodle/` | 原位 | `MoodleSubmissionStatementTest.kt`、`PhysicsStatementFixture.kt` |
| `DT/diagnostics/` | 原位 | `LiveCourseScheduleProbeTest.kt`、`LiveLibraryProbeTest.kt`、`LivePlaybackStreamsExportTest.kt`、`LiveSmartPlaybackProbeTest.kt` |
| `DT/feature/assignment/` | 原位 | `AssignmentCompletionPersistenceTest.kt`、`AssignmentCompletionUiTest.kt`、`AssignmentDetailPaneRenderTest.kt`、`AssignmentRoutingTest.kt`、`AssignmentScrollToTopTest.kt`、`AssignmentUploadUiTest.kt`、`DeadlineFilterVisualTest.kt` |
| `DT/feature/assignment/` | 原位 | `IndependentAssignmentScrollToTopTest.kt`、`ManualAssignmentUiTest.kt`、`WaveCRenderExportTest.kt`、`WaveD1RenderTest.kt` |
| `DT/feature/changelog/` | 148 | `ChangelogWorkspaceTest.kt` |
| `DT/feature/citel/` | 原位 | `AggregateAssignmentVisualTest.kt`、`AggregatedAssignmentsTest.kt`、`AssignmentFilterPersistenceTest.kt`、`AssignmentRenderTest.kt`、`AssignmentVisualTest.kt`、`CitelFetchConcurrencyTest.kt`、`CitelProblemTest.kt` |
| `DT/feature/citel/` | 原位 | `CitelProgrammingResultTest.kt`、`CitelProgrammingSubmissionTest.kt`、`CitelRenderTest.kt`、`CitelTest.kt`、`DuoBugFixVisualTest.kt`、`HomeAccountVisualTest.kt`、`MoodleAssignmentTest.kt` |
| `DT/feature/classroomoccupancy/` | 原位 | `CurrentPeriodRenderTest.kt` |
| `DT/feature/common/` | 原位 | `ExpressiveWorkspaceTest.kt`、`FocusRingPointerInteractionTest.kt` |
| `DT/feature/course/` | 原位 | `CourseWeekCapsuleRenderTest.kt`、`CourseWeekNavigationDesktopTest.kt`、`MergedScheduleEventRenderTest.kt`、`StaggeredClassTimeRenderTest.kt` |
| `DT/feature/courseware/` | 原位 | `HlsSegmentCheckpointTest.kt`、`PlaybackInteractionTest.kt`、`PlaybackPlayerRequestTest.kt`、`PlaybackPreviewDiskCacheTest.kt`、`PlaybackSavedFileActionsTest.kt`、`PlaybackScreenModelTest.kt`、`PlaybackStreamCardRenderTest.kt` |
| `DT/feature/courseware/` | 原位 | `PlaybackTaskManagerTest.kt`、`RemainingTimeEstimatorTest.kt`、`WindowsPlaybackPreviewTest.kt` |
| `DT/feature/courseware/player/` | 原位 | `PlaybackPlayerRenderTest.kt` |
| `DT/feature/grade/` | 原位 | `GradeCourseTypeFilterLayoutTest.kt`、`GradeHeroAndPillRenderTest.kt` |
| `DT/feature/home/` | 原位 | `CampusPaymentUiTest.kt`、`CourseRingRenderTest.kt`、`FlowerQuoteRepositorySyncTest.kt`、`FlowerQuoteRepositoryV3Test.kt`、`HomeAgendaLazyItemsRenderTest.kt`、`HomeAgendaPendingBadgeRenderTest.kt`、`HomeAssignmentRemindersUiTest.kt` |
| `DT/feature/home/` | 原位 | `HomeDiscountRemindersUiTest.kt`、`HomeDueSoonCardUiTest.kt`、`HomeDueSoonWidthTrackingTest.kt`、`HomeFlowerHostRenderTest.kt`、`HomeIdleQuotesRenderTest.kt`、`HomeLiveActivityPaperRenderTest.kt`、`HomeManualAssignmentNavigationUiTest.kt` |
| `DT/feature/home/` | 原位 | `HomeNowCardCompactWidthTest.kt`、`LegacyFlowerQuoteV204CompatTest.kt` |
| `DT/feature/home/legacyv204/` | 原位 | `LegacyFlowerQuoteParserV204.kt` |
| `DT/feature/library/` | 原位 | `LibraryLiveTest.kt` |
| `DT/feature/libraryseat/` | 原位 | `LibrarySeatDetailInteractionTest.kt`、`LibrarySeatFeedbackRenderTest.kt`、`LibrarySeatLiveTest.kt`、`LibrarySeatPickerRenderTest.kt`、`LibrarySeatReservationCacheSyncTest.kt`、`LibrarySeatRulePanelRenderTest.kt`、`LibrarySeatRulePanelUiTest.kt` |
| `DT/feature/libraryseat/` | 原位 | `LibrarySeatScreenRenderTest.kt`、`LibrarySeatWorkspaceRegressionTest.kt` |
| `DT/feature/mailbox/` | 原位 | `MailAttachmentRenderTest.kt` |
| `DT/feature/phydemo/` | 原位 | `PhysicsDemoLiveTest.kt`、`PhysicsDemoModelTest.kt` |
| `DT/feature/physicslab/` | 原位 | `PhysicsLabLiveTest.kt`、`PhysicsLabModelTest.kt`、`ScheduleEventsRenderTest.kt`、`TwoWeekLabRenderTest.kt` |
| `DT/feature/phyvlab/` | 原位 | `PhyVlabAccountModelTest.kt`、`PhyVlabCaptchaSheetDismissTest.kt`、`PhyVlabSubmissionVisualTest.kt` |
| `DT/feature/presentation/` | 原位 | `AccountPageStateModelTest.kt`、`PresentationComposerTest.kt` |
| `DT/feature/publicdata/` | 原位 | `PublicDataActivityPreviewUiTest.kt`、`PublicDataActivityRepositoryTest.kt`、`PublicDataActivityUiTest.kt`、`PublicDataSourceProductionUrlTest.kt`、`PublicDataSourceRepositoryTest.kt`、`PublicDataUiTest.kt`、`PublicDataV3LiveE2ETest.kt` |
| `DT/feature/settings/` | 原位 | `AgentPluginsRenderTest.kt`、`AppearanceLayoutTest.kt`、`FlowerQuotesSettingsRenderTest.kt`、`IndependentAccountGuideTest.kt`、`IndependentAccountGuideUiTest.kt`、`PreviewCardRenderTest.kt`、`SettingsGroupLayoutTest.kt` |
| `DT/feature/settings/` | 原位 | `StorageUsageRenderTest.kt`、`StorageUsageSettingsTest.kt`、`VersionAndProjectCardRenderTest.kt` |
| `DT/feature/shell/` | 原位 | `AppSidebarCollapsedAlignmentTest.kt`、`AppSidebarMaterialTest.kt`、`AppSidebarRenderTest.kt`、`AppleAlertTest.kt`、`BottomUnderlapRenderTest.kt`、`DesktopWindowChromeMetricsTest.kt`、`FlClashDockGlassRenderTest.kt` |
| `DT/feature/shell/` | 原位 | `FloatingActionPillLifecycleTest.kt`、`FrostedChromeAndSidebarTest.kt`、`MacDesktopTopBarBandTest.kt`、`NativeNavigationBoundaryTest.kt`、`NativeSheetOwnershipTest.kt`、`TopScrollContainersTest.kt`、`WaveD2RenderTest.kt` |
| `DT/feature/shell/` | 原位 | `WaveERenderTest.kt` |
| `DT/feature/shell/` | R3 | `ApplicationLayoutPersistenceTest.kt`、`MoreWorkspaceEditingRenderTest.kt`、`MoreWorkspaceGridRenderTest.kt` |
| `DT/feature/theme/` | 原位 | `MonetPaletteRenderTest.kt`、`ThemeResolutionDesktopTest.kt` |
| `DT/feature/widget/` | 原位 | `AndroidWidgetPaletteTest.kt` |
| `DT/files/` | 原位 | `DroppedFilesTest.kt` |
| `DT/media/` | 原位 | `AacSampleNormalizerTest.kt`、`CodecCandidatePolicyTest.kt`、`EncodedPartIndexTest.kt`、`FastMp4PartJoinerTest.kt`、`MacIndexedComposeErrorTest.kt`、`MacIndexedFullLessonHeadlessTest.kt`、`MacIndexedRealClipSmokeTest.kt` |
| `DT/media/` | 原位 | `MacProgressiveCompositionTest.kt`、`MacVideoFrameHelperLifecycleTest.kt`、`PlaybackHelperProcessTest.kt`、`RemuxSampleProbeTest.kt`、`TsToMp4RemuxerTest.kt`、`WindowsIndexedTsInputTest.kt`、`WindowsPlaybackCompositorTest.kt` |
| `DT/network/` | 原位 | `HostRequestGateTest.kt`、`KtorSchoolStreamingTest.kt`、`SchoolTlsTrustManagerTest.kt`、`TransportConcurrencyTest.kt` |
| `DT/packaging/` | 原位 | `PackagingCiAsciiConfigTest.kt`、`SecurityReleaseConfigTest.kt` |
| `DT/runtime/` | 原位 | `AccountCourseWidgetPublisherTest.kt`、`AccountWorkTest.kt`、`AppRuntimeTest.kt`、`DevicePublicDataSourceTest.kt`、`OfflineIndependentSyncTest.kt`、`RefreshSessionProbeTest.kt`、`RuntimeHostServicesTest.kt` |
| `DT/security/` | 原位 | `MacOsFullWipeIntegrationTest.kt`、`MacOsKeychainCredentialVaultTest.kt`、`MacOsSecretBagTest.kt` |
| `DT/sync/` | 原位 | `AppRefreshCoordinatorTest.kt` |
| `DT/system/` | 原位 | `DesktopStartupTest.kt`、`DesktopWindowAppearanceTest.kt`、`DesktopWindowLifecycleTest.kt`、`DesktopWindowMaterialTest.kt` |
| `DT/update/` | 原位 | `DesktopInstallerDownloaderTest.kt`、`MacosAppUpdateTest.kt` |

</details>

<details>
<summary>I · 55 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `I/` | 原位 | `CoursewarePickerProbeViewController.kt`、`IosHostBackground.kt`、`IosNativeAlertPresentation.kt`、`IosNativeSheetPresenter.kt`、`LoginFieldPlatform.ios.kt`、`NativeSheetSmokeViewController.kt`、`NewMigrationProbeViewController.kt` |
| `I/` | 原位 | `OfflineLayoutProbe.kt`、`Platform.ios.kt`、`SecuritySmokeViewController.kt`、`ThemePlatform.ios.kt`、`WindowMaterial.ios.kt` |
| `I/` | 桥 | `MainViewController.kt` |
| `I/agent/` | 原位 | `AgentIntegration.ios.kt` |
| `I/agent/remote/` | 原位 | `RemoteAccountHash.iosMain.kt` |
| `I/auth/` | 原位 | `SecureRandomBytes.ios.kt` |
| `I/calendar/` | 原位 | `IosSystemCalendarGateway.kt` |
| `I/cleanup/` | 原位 | `CleanupPlatform.ios.kt`、`StorageContainers.ios.kt`、`StorageFiles.ios.kt`、`StoragePaths.ios.kt` |
| `I/data/classroom/` | 原位 | `ClassroomPlatform.ios.kt` |
| `I/data/courseware/` | 原位 | `HlsSegmentSource.ios.kt` |
| `I/feature/assignment/` | R6 | `AssignmentScrollToTopButton.ios.kt` |
| `I/feature/course/` | 原位 | `CourseWeekNavigation.ios.kt`、`IosNativeDatePicker.ios.kt` |
| `I/feature/courseware/` | 原位 | `PlaybackPlayerHost.ios.kt`、`PlaybackPreview.ios.kt`、`PlaybackSavedFileActions.ios.kt` |
| `I/feature/courseware/player/` | 原位 | `IosPlaybackEngine.kt`、`IosPlaybackLayersView.kt`、`PlaybackGestureSystem.ios.kt`、`PlaybackPlayerPlatform.ios.kt` |
| `I/feature/home/` | 原位 | `CampusAppLauncher.ios.kt`、`LiveActivityButton.ios.kt`、`QrCodeScan.ios.kt` |
| `I/feature/phyvlab/` | 原位 | `PhyVlabCaptchaWeb.ios.kt` |
| `I/feature/settings/` | 原位 | `AppLocalDataCleaner.ios.kt`、`PasswordQr.ios.kt` |
| `I/feature/shell/` | R6 | `AppleMenuPicker.ios.kt` |
| `I/feature/shell/` | 原位 | `PointerScreenPosition.ios.kt` |
| `I/feature/widget/` | 原位 | `CourseWidgetStore.ios.kt` |
| `I/files/` | 原位 | `FileDropTarget.ios.kt`、`IosFileGateway.kt` |
| `I/logging/` | 原位 | `AppLog.ios.kt` |
| `I/media/` | 原位 | `AppleVideoCompositor.kt`、`IosPlaybackBackground.kt`、`VideoCompositor.ios.kt`、`WorkFiles.ios.kt` |
| `I/network/` | 原位 | `KtorEngine.ios.kt`、`LegacyGb18030Decoder.ios.kt` |
| `I/runtime/` | 原位 | `AccountMutationLock.ios.kt` |
| `I/system/` | 原位 | `PlatformFontScale.ios.kt` |
| `I/update/` | 原位 | `PackageBuildId.ios.kt` |
| `I/webview/` | 原位 | `SchoolWebView.ios.kt` |

</details>

<details>
<summary>IT · 4 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `IT/feature/widget/` | 原位 | `CourseWidgetStoreIosTest.kt` |
| `IT/media/` | 原位 | `AppleVideoCompositorTest.kt`、`SyntheticTsFixtures.kt` |
| `IT/security/` | 原位 | `IosKeychainReinstallTest.kt` |

</details>

<details>
<summary>MJ · 10 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `MJ/agent/remote/` | 原位 | `RemoteAccountHash.mediaJvmMain.kt` |
| `MJ/cleanup/` | 原位 | `StorageFiles.jvm.kt` |
| `MJ/feature/settings/` | 原位 | `PasswordQr.jvm.kt` |
| `MJ/media/` | 原位 | `CodecCandidatePolicy.kt`、`EncodedPartIndex.kt`、`FastMp4PartJoiner.kt`、`WorkFiles.jvm.kt` |
| `MJ/network/` | 原位 | `SchoolTlsTrustManager.kt` |
| `MJ/runtime/` | 原位 | `AccountMutationLock.jvm.kt` |
| `MJ/update/` | 原位 | `PackageBuildId.jvm.kt` |

</details>

<details>
<summary>M/tools · 14 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `M/tools/android-hotfix/` | 148 | `README.md`、`archive_base.py`、`build.gradle`、`check_base.py`、`check_ci.py`、`ci-example.diff`、`ci-feature.diff` |
| `M/tools/android-hotfix/` | 148 | `config.xml`、`dex.py`、`generate.py`、`settings.gradle`、`test_hotfix.py` |
| `M/tools/android-hotfix/src/main/java/` | 148 | `PatchRunner.java`、`SignManifest.java` |

</details>

<details>
<summary>M/windowsApp · 55 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `M/windowsApp/` | 原位 | `build.gradle.kts` |
| `M/windowsApp/packaging/` | 原位 | `JpackageShim.cs`、`LegacyInstallNotice.cpp`、`LegacyInstallNoticeTest.cpp`、`Setup.cs`、`SetupExitTest.cs` |
| `M/windowsApp/src/bootstrapMain/java/team/bjtuss/bjtuselfservice/windows/bootstrap/` | 原位 | `HotpatchArtifactTool.java`、`HotpatchManifestCodec.java`、`HotpatchVerifier.java`、`WindowsBootstrapMain.java` |
| `M/windowsApp/src/main/native/` | 原位 | `BJTUPlaybackCompositor.cpp`、`PlaybackGpuPipeline.h`、`PlaybackGpuSelection.h`、`PlaybackLiveSource.h` |
| `M/windowsApp/src/windowsMain/kotlin/team/bjtuss/bjtuselfservice/windows/` | 原位 | `Main.kt`、`WindowsAccountSecurityStore.kt`、`WindowsAgentCli.kt`、`WindowsCacheStore.kt`、`WindowsFileDialog.kt`、`WindowsFileGateway.kt`、`WindowsPersonalSyncStores.kt` |
| `M/windowsApp/src/windowsMain/kotlin/team/bjtuss/bjtuselfservice/windows/` | 原位 | `WindowsPlaybackRecovery.kt`、`WindowsRemoteAgent.kt`、`WindowsTray.kt` |
| `M/windowsApp/src/windowsMain/kotlin/team/bjtuss/bjtuselfservice/windows/update/` | 原位 | `WindowsAppUpdateDownloads.kt`、`WindowsHotpatchUpdater.kt`、`WindowsInstallMigration.kt`、`WindowsSetupUpdater.kt` |
| `M/windowsApp/src/windowsTest/kotlin/team/bjtuss/bjtuselfservice/windows/` | 原位 | `LocalPersonalSyncTestService.kt`、`PersonalSyncRestartProbe.kt`、`PlaybackUiHarness.kt`、`WindowsCacheKeyTest.kt`、`WindowsDpapiCredentialVaultTest.kt`、`WindowsMainDispatcherTest.kt`、`WindowsPersonalSyncPrototypeTest.kt` |
| `M/windowsApp/src/windowsTest/kotlin/team/bjtuss/bjtuselfservice/windows/` | 原位 | `WindowsPlaybackCrashTest.kt`、`WindowsPlaybackHardwareAcceptanceTest.kt`、`WindowsPlaybackLifecycleHarness.kt`、`WindowsPlaybackRecoveryTest.kt`、`WindowsRemoteSecretStoreTest.kt`、`WindowsRemoteSiteAccessTest.kt`、`WindowsRemoteSiteLiveTest.kt` |
| `M/windowsApp/src/windowsTest/kotlin/team/bjtuss/bjtuselfservice/windows/` | 原位 | `WindowsStartupHostTest.kt`、`WindowsTrayPositionTest.kt` |
| `M/windowsApp/src/windowsTest/kotlin/team/bjtuss/bjtuselfservice/windows/update/` | 原位 | `HotpatchTestFixtures.kt`、`WindowsAppUpdateDownloadsTest.kt`、`WindowsBootstrapLoaderLifecycleTest.kt`、`WindowsBootstrapMainTest.kt`、`WindowsHotpatchSelectionTest.kt`、`WindowsHotpatchUpdaterTest.kt`、`WindowsInstallMigrationRealProbeTest.kt` |
| `M/windowsApp/src/windowsTest/kotlin/team/bjtuss/bjtuselfservice/windows/update/` | 原位 | `WindowsInstallMigrationTest.kt`、`WindowsRealHotpatchSmokeTest.kt`、`WindowsSetupUpdaterTest.kt` |
| `M/windowsApp/src/windowsTest/native/` | 原位 | `PlaybackGpuSelectionTest.cpp` |

</details>

<details>
<summary>scripts · 2 个文件</summary>

| 现有目录 | 工单 | 文件名 |
|---|---|---|
| `scripts/` | 148 | `mirror-gitee-release.py` |
| `scripts/tests/` | 148 | `test_mirror_gitee_release.py` |

</details>

<a id="part-11"></a>

## 11. 全仓目标目录树

本节按仓库相对路径展示目标快照，包含四个宿主、共享层九个源码集、测试、资源、构建工具、工作流、后端和文档。与[第 1.1 节](#ui-tree)采用同一组路径。第 10 节回答“现有文件由谁处理”，这一节回答“最后放在哪里”。建议在编辑器中搜索相对目录或文件名，折叠列表若未展开可切换 Markdown 源文查看。

| 路径口径 | 数量 | 解释 |
|---|---:|---|
| 基线 | 1765 | `c9c39f1` 中 Git 跟踪的全部文件 |
| 原路径继续存在 | 1732 | 包括原位拆分、接线、更新引用和无需修改的路径 |
| 迁移后路径 | 33 | 与第 1.4 节逐项对应，旧路径不重复计入 |
| 新建 Kotlin 文件 | 159 | 包括各批次拆出的文件、新增论坛代码和计划测试 |
| 规划文档 | 1 | 当前这份 Markdown 在基线之外 |
| 目标合计 | **1925** | 以上原位、迁移后、新建文件及规划文档之和 |

树中每个路径只出现一次。`#` 右侧是工单提示。“新增”包括从已有文件抽出的声明，“迁入”包括同目录改名。保持路径不代表内容冻结。下列文件不参与本轮统计：

- 未跟踪的 IDE 缓存、`.git/`、`.artifacts/`、个人配置、密钥和编译产物。这些目录随本机环境变化，不据此清理任何文件。
- F3 可选收藏 `C/domain/forum/ForumBookmark.kt`、`C/data/forum/ForumBookmarkStore.kt`，以及 F4 暂缓的 `C/domain/forum/ForumIdentity.kt`、`C/data/forum/ForumAuthRepository.kt`、`F/forum/ForumComposerScreen.kt`、`F/forum/ForumReportSheet.kt`。获批后再补实际存储、测试与迁移路径。
- 尚无独立验收依据的二次拆分 `F/mailbox/MailboxBackPolicy.kt` 和 `F/shell/ShellRouteEffects.kt`。先保留第 4.4 节描述的原位置和时序。

<details>
<summary>展开全仓目标树 · 1925 个文件路径</summary>

```text
BJTUselfService-KMP-Refreshed-main/
├── multiplatform/
│   ├── androidApp/
│   │   ├── src/
│   │   │   ├── debug/
│   │   │   │   ├── kotlin/
│   │   │   │   │   └── team/
│   │   │   │   │       └── bjtuss/
│   │   │   │   │           └── bjtuselfservice/
│   │   │   │   │               └── kmp/
│   │   │   │   │                   ├── playback/
│   │   │   │   │                   │   ├── PlaybackSelfTestActivity.kt
│   │   │   │   │                   │   └── PlaybackVisualTestActivity.kt
│   │   │   │   │                   ├── AppUpdatePreviewActivity.kt
│   │   │   │   │                   ├── LiveUpdateSmokeActivity.kt
│   │   │   │   │                   └── SecuritySmokeActivity.kt
│   │   │   │   └── AndroidManifest.xml
│   │   │   ├── hotfixCi/
│   │   │   │   └── kotlin/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── kmp/
│   │   │   │                       └── update/
│   │   │   │                           └── HotfixSource.kt
│   │   │   ├── hotfixTest/
│   │   │   │   └── kotlin/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── kmp/
│   │   │   │                       └── update/
│   │   │   │                           └── HotfixSource.kt
│   │   │   ├── main/
│   │   │   │   ├── java/
│   │   │   │   │   └── team/
│   │   │   │   │       └── bjtuss/
│   │   │   │   │           └── bjtuselfservice/
│   │   │   │   │               └── kmp/
│   │   │   │   │                   ├── hotfix/
│   │   │   │   │                   │   └── HotfixRules.java
│   │   │   │   │                   ├── BjtuApplication.java
│   │   │   │   │                   ├── HotfixDelegate.java
│   │   │   │   │                   └── StartupGuard.java
│   │   │   │   ├── kotlin/
│   │   │   │   │   └── team/
│   │   │   │   │       └── bjtuss/
│   │   │   │   │           └── bjtuselfservice/
│   │   │   │   │               └── kmp/
│   │   │   │   │                   ├── live/
│   │   │   │   │                   │   └── CourseLiveUpdates.kt
│   │   │   │   │                   ├── playback/
│   │   │   │   │                   │   ├── AndroidPlaybackRecovery.kt
│   │   │   │   │                   │   └── PlaybackForegroundService.kt
│   │   │   │   │                   ├── update/
│   │   │   │   │                   │   ├── AndroidAppUpdateDownloads.kt
│   │   │   │   │                   │   ├── AndroidHotfix.kt
│   │   │   │   │                   │   ├── AndroidUpdateDownloadService.kt
│   │   │   │   │                   │   ├── AndroidUpdateHost.kt
│   │   │   │   │                   │   ├── AndroidUpdateInstallActivity.kt
│   │   │   │   │                   │   ├── HotfixHttp.kt
│   │   │   │   │                   │   └── HotfixVerification.kt
│   │   │   │   │                   ├── widget/
│   │   │   │   │                   │   ├── CourseWidgetProviders.kt
│   │   │   │   │                   │   ├── CourseWidgetRenderer.kt
│   │   │   │   │                   │   └── WidgetCourseImages.kt
│   │   │   │   │                   ├── AndroidAppRuntimeOwner.kt
│   │   │   │   │                   ├── AndroidAuthenticatedSessionRegistry.kt
│   │   │   │   │                   ├── AndroidEdgeToEdge.kt
│   │   │   │   │                   ├── AndroidExternalUrls.kt
│   │   │   │   │                   ├── AndroidFileGateway.kt
│   │   │   │   │                   ├── AndroidRefreshRate.kt
│   │   │   │   │                   ├── BjtuApplication.kt
│   │   │   │   │                   ├── MainActivity.kt
│   │   │   │   │                   └── NativeDetailActivity.kt
│   │   │   │   ├── res/
│   │   │   │   │   ├── drawable/
│   │   │   │   │   │   ├── ic_live_kind_course.xml
│   │   │   │   │   │   ├── ic_live_kind_exam.xml
│   │   │   │   │   │   ├── ic_live_kind_lab.xml
│   │   │   │   │   │   ├── ic_live_kind_pe.xml
│   │   │   │   │   │   ├── ic_playback_download.xml
│   │   │   │   │   │   ├── ic_widget_calendar.xml
│   │   │   │   │   │   ├── ic_widget_check_filled.xml
│   │   │   │   │   │   ├── ic_widget_check_outline.xml
│   │   │   │   │   │   ├── widget_background.xml
│   │   │   │   │   │   ├── widget_badge_outline.xml
│   │   │   │   │   │   ├── widget_bar_elective.xml
│   │   │   │   │   │   ├── widget_bar_exam.xml
│   │   │   │   │   │   ├── widget_bar_lab.xml
│   │   │   │   │   │   ├── widget_bar_limited.xml
│   │   │   │   │   │   ├── widget_bar_pe.xml
│   │   │   │   │   │   ├── widget_bar_required.xml
│   │   │   │   │   │   ├── widget_bar_unknown.xml
│   │   │   │   │   │   ├── widget_bar.xml
│   │   │   │   │   │   ├── widget_block_elective_ongoing.xml
│   │   │   │   │   │   ├── widget_block_elective.xml
│   │   │   │   │   │   ├── widget_block_exam_ongoing.xml
│   │   │   │   │   │   ├── widget_block_exam.xml
│   │   │   │   │   │   ├── widget_block_lab_ongoing.xml
│   │   │   │   │   │   ├── widget_block_lab.xml
│   │   │   │   │   │   ├── widget_block_limited_ongoing.xml
│   │   │   │   │   │   ├── widget_block_limited.xml
│   │   │   │   │   │   ├── widget_block_pe_ongoing.xml
│   │   │   │   │   │   ├── widget_block_pe.xml
│   │   │   │   │   │   ├── widget_block_required_ongoing.xml
│   │   │   │   │   │   ├── widget_block_required.xml
│   │   │   │   │   │   ├── widget_block_unknown_ongoing.xml
│   │   │   │   │   │   ├── widget_block_unknown.xml
│   │   │   │   │   │   ├── widget_capsule.xml
│   │   │   │   │   │   ├── widget_compact_row_background.xml
│   │   │   │   │   │   ├── widget_compact_row_elective.xml
│   │   │   │   │   │   ├── widget_compact_row_exam.xml
│   │   │   │   │   │   ├── widget_compact_row_lab.xml
│   │   │   │   │   │   ├── widget_compact_row_limited.xml
│   │   │   │   │   │   ├── widget_compact_row_pe.xml
│   │   │   │   │   │   ├── widget_compact_row_required.xml
│   │   │   │   │   │   ├── widget_compact_row_unknown.xml
│   │   │   │   │   │   ├── widget_divider.xml
│   │   │   │   │   │   ├── widget_row_background.xml
│   │   │   │   │   │   ├── widget_row_elective.xml
│   │   │   │   │   │   ├── widget_row_exam.xml
│   │   │   │   │   │   ├── widget_row_lab.xml
│   │   │   │   │   │   ├── widget_row_limited.xml
│   │   │   │   │   │   ├── widget_row_pe.xml
│   │   │   │   │   │   ├── widget_row_required.xml
│   │   │   │   │   │   ├── widget_row_unknown.xml
│   │   │   │   │   │   └── widget_today_column.xml
│   │   │   │   │   ├── layout/
│   │   │   │   │   │   ├── widget_block_detailed.xml
│   │   │   │   │   │   ├── widget_block_title.xml
│   │   │   │   │   │   ├── widget_column_empty.xml
│   │   │   │   │   │   ├── widget_column.xml
│   │   │   │   │   │   ├── widget_columns.xml
│   │   │   │   │   │   ├── widget_compact_row.xml
│   │   │   │   │   │   ├── widget_dim.xml
│   │   │   │   │   │   ├── widget_empty.xml
│   │   │   │   │   │   ├── widget_frame.xml
│   │   │   │   │   │   ├── widget_group.xml
│   │   │   │   │   │   ├── widget_header.xml
│   │   │   │   │   │   ├── widget_hidden_summary.xml
│   │   │   │   │   │   ├── widget_loading.xml
│   │   │   │   │   │   ├── widget_message.xml
│   │   │   │   │   │   ├── widget_next_day_header.xml
│   │   │   │   │   │   ├── widget_next_day_row.xml
│   │   │   │   │   │   ├── widget_preview_today.xml
│   │   │   │   │   │   ├── widget_preview_up_next.xml
│   │   │   │   │   │   ├── widget_preview_week.xml
│   │   │   │   │   │   ├── widget_rest.xml
│   │   │   │   │   │   ├── widget_spacer.xml
│   │   │   │   │   │   ├── widget_status_line.xml
│   │   │   │   │   │   ├── widget_today_row.xml
│   │   │   │   │   │   ├── widget_week_axis.xml
│   │   │   │   │   │   ├── widget_week_block_1.xml
│   │   │   │   │   │   ├── widget_week_block_2.xml
│   │   │   │   │   │   ├── widget_week_block_3.xml
│   │   │   │   │   │   ├── widget_week_block_4.xml
│   │   │   │   │   │   ├── widget_week_block_5.xml
│   │   │   │   │   │   ├── widget_week_block_6.xml
│   │   │   │   │   │   ├── widget_week_block_7.xml
│   │   │   │   │   │   ├── widget_week_block_body.xml
│   │   │   │   │   │   ├── widget_week_block_dim_1.xml
│   │   │   │   │   │   ├── widget_week_block_dim_2.xml
│   │   │   │   │   │   ├── widget_week_block_dim_3.xml
│   │   │   │   │   │   ├── widget_week_block_dim_4.xml
│   │   │   │   │   │   ├── widget_week_block_dim_5.xml
│   │   │   │   │   │   ├── widget_week_block_dim_6.xml
│   │   │   │   │   │   ├── widget_week_block_dim_7.xml
│   │   │   │   │   │   ├── widget_week_column.xml
│   │   │   │   │   │   ├── widget_week_empty.xml
│   │   │   │   │   │   ├── widget_week_gap_1.xml
│   │   │   │   │   │   ├── widget_week_gap_2.xml
│   │   │   │   │   │   ├── widget_week_gap_3.xml
│   │   │   │   │   │   ├── widget_week_gap_4.xml
│   │   │   │   │   │   ├── widget_week_gap_5.xml
│   │   │   │   │   │   ├── widget_week_gap_6.xml
│   │   │   │   │   │   ├── widget_week_gap_7.xml
│   │   │   │   │   │   ├── widget_week_grid.xml
│   │   │   │   │   │   ├── widget_week_lane.xml
│   │   │   │   │   │   ├── widget_week_slot_label.xml
│   │   │   │   │   │   ├── widget_week_span_1.xml
│   │   │   │   │   │   ├── widget_week_span_2.xml
│   │   │   │   │   │   ├── widget_week_span_3.xml
│   │   │   │   │   │   ├── widget_week_span_4.xml
│   │   │   │   │   │   ├── widget_week_span_5.xml
│   │   │   │   │   │   ├── widget_week_span_6.xml
│   │   │   │   │   │   └── widget_week_span_7.xml
│   │   │   │   │   ├── mipmap-anydpi-v26/
│   │   │   │   │   │   ├── ic_launcher_round.xml
│   │   │   │   │   │   └── ic_launcher.xml
│   │   │   │   │   ├── mipmap-hdpi/
│   │   │   │   │   │   ├── ic_launcher_foreground.webp
│   │   │   │   │   │   ├── ic_launcher_round.webp
│   │   │   │   │   │   ├── ic_launcher.webp
│   │   │   │   │   │   └── loading_icon.png
│   │   │   │   │   ├── mipmap-mdpi/
│   │   │   │   │   │   ├── ic_launcher_foreground.webp
│   │   │   │   │   │   ├── ic_launcher_round.webp
│   │   │   │   │   │   └── ic_launcher.webp
│   │   │   │   │   ├── mipmap-xhdpi/
│   │   │   │   │   │   ├── ic_launcher_foreground.webp
│   │   │   │   │   │   ├── ic_launcher_round.webp
│   │   │   │   │   │   └── ic_launcher.webp
│   │   │   │   │   ├── mipmap-xxhdpi/
│   │   │   │   │   │   ├── ic_launcher_foreground.webp
│   │   │   │   │   │   ├── ic_launcher_round.webp
│   │   │   │   │   │   └── ic_launcher.webp
│   │   │   │   │   ├── mipmap-xxxhdpi/
│   │   │   │   │   │   ├── ic_launcher_foreground.webp
│   │   │   │   │   │   ├── ic_launcher_round.webp
│   │   │   │   │   │   └── ic_launcher.webp
│   │   │   │   │   ├── values/
│   │   │   │   │   │   ├── ic_launcher_background.xml
│   │   │   │   │   │   ├── strings.xml
│   │   │   │   │   │   ├── widget_accents.xml
│   │   │   │   │   │   ├── widget_colors.xml
│   │   │   │   │   │   └── widget_dimens.xml
│   │   │   │   │   ├── values-night/
│   │   │   │   │   │   └── widget_colors.xml
│   │   │   │   │   ├── values-v31/
│   │   │   │   │   │   └── widget_dimens.xml
│   │   │   │   │   └── xml/
│   │   │   │   │       ├── file_previews.xml
│   │   │   │   │       ├── file_updates.xml
│   │   │   │   │       ├── network_security_config.xml
│   │   │   │   │       ├── widget_today_info.xml
│   │   │   │   │       ├── widget_up_next_info.xml
│   │   │   │   │       └── widget_week_info.xml
│   │   │   │   └── AndroidManifest.xml
│   │   │   ├── online/
│   │   │   │   └── kotlin/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── kmp/
│   │   │   │                       └── update/
│   │   │   │                           └── HotfixSource.kt
│   │   │   └── test/
│   │   │       └── kotlin/
│   │   │           └── team/
│   │   │               └── bjtuss/
│   │   │                   └── bjtuselfservice/
│   │   │                       └── kmp/
│   │   │                           ├── update/
│   │   │                           │   ├── HotfixInstallTest.kt
│   │   │                           │   └── HotfixVerificationTest.kt
│   │   │                           └── StartupGuardTest.kt
│   │   ├── build.gradle.kts
│   │   └── proguard-rules.pro
│   ├── branding/
│   │   ├── MacIcon-v2.xcassets/
│   │   │   ├── AppIcon.appiconset/
│   │   │   │   ├── Contents.json
│   │   │   │   ├── icon_128x128.png
│   │   │   │   ├── icon_128x128@2x.png
│   │   │   │   ├── icon_16x16.png
│   │   │   │   ├── icon_16x16@2x.png
│   │   │   │   ├── icon_256x256.png
│   │   │   │   ├── icon_256x256@2x.png
│   │   │   │   ├── icon_32x32.png
│   │   │   │   ├── icon_32x32@2x.png
│   │   │   │   ├── icon_512x512.png
│   │   │   │   └── icon_512x512@2x.png
│   │   │   └── Contents.json
│   │   ├── MacIcon.xcassets/
│   │   │   ├── AppIcon.appiconset/
│   │   │   │   ├── Contents.json
│   │   │   │   ├── icon_128x128.png
│   │   │   │   ├── icon_128x128@2x.png
│   │   │   │   ├── icon_16x16.png
│   │   │   │   ├── icon_16x16@2x.png
│   │   │   │   ├── icon_256x256.png
│   │   │   │   ├── icon_256x256@2x.png
│   │   │   │   ├── icon_32x32.png
│   │   │   │   ├── icon_32x32@2x.png
│   │   │   │   ├── icon_512x512.png
│   │   │   │   └── icon_512x512@2x.png
│   │   │   └── Contents.json
│   │   ├── AppIcon-iOS-v1.png
│   │   ├── AppIconMaster-v1.png
│   │   ├── AppIconMaster-v2.png
│   │   ├── MacVolumeIconInstaller-v2.png
│   │   └── README.md
│   ├── desktopApp/
│   │   ├── packaging/
│   │   │   └── macos/
│   │   │       └── entitlements.app.plist
│   │   ├── src/
│   │   │   └── main/
│   │   │       ├── appResources/
│   │   │       │   └── macos/
│   │   │       │       └── PrivacyInfo.xcprivacy
│   │   │       ├── kotlin/
│   │   │       │   └── team/
│   │   │       │       └── bjtuss/
│   │   │       │           └── bjtuselfservice/
│   │   │       │               └── desktop/
│   │   │       │                   ├── update/
│   │   │       │                   │   └── MacosAppUpdateDownloads.kt
│   │   │       │                   ├── DesktopFileGateway.kt
│   │   │       │                   ├── DesktopSystemCalendarGateway.kt
│   │   │       │                   └── Main.kt
│   │   │       ├── native/
│   │   │       │   └── InputSourceHelper.m
│   │   │       ├── resources/
│   │   │       │   ├── BJTUselfServiceKMP-installer-volume-v2.icns
│   │   │       │   ├── BJTUselfServiceKMP-v2.icns
│   │   │       │   └── BJTUselfServiceKMP.icns
│   │   │       └── swift/
│   │   │           ├── IndexedSideBySideCompose.swift
│   │   │           ├── SystemCalendarHelper.swift
│   │   │           └── VideoFrameHelper.swift
│   │   └── build.gradle.kts
│   ├── gradle/
│   │   ├── wrapper/
│   │   │   ├── gradle-wrapper.jar
│   │   │   └── gradle-wrapper.properties
│   │   ├── desktop-native-filter.gradle.kts
│   │   └── libs.versions.toml
│   ├── iosApp/
│   │   ├── Configuration/
│   │   │   ├── Config.xcconfig
│   │   │   └── Widget.xcconfig
│   │   ├── CourseScheduleWidget/
│   │   │   ├── CourseLiveActivityAttributes.swift
│   │   │   ├── CourseLiveActivityWidget.swift
│   │   │   ├── CourseScheduleWidget.entitlements
│   │   │   ├── CourseWidgetData.swift
│   │   │   ├── CourseWidgets.swift
│   │   │   ├── Info.plist
│   │   │   ├── PlaybackDownloadAttributes.swift
│   │   │   ├── PlaybackDownloadWidget.swift
│   │   │   └── WeekCourseWidget.swift
│   │   ├── iosApp/
│   │   │   ├── Assets.xcassets/
│   │   │   │   ├── AppIcon.appiconset/
│   │   │   │   │   ├── AppIcon-v2.png
│   │   │   │   │   └── Contents.json
│   │   │   │   └── Contents.json
│   │   │   ├── ContentView.swift
│   │   │   ├── CourseLiveActivityCoordinator.swift
│   │   │   ├── Info.plist
│   │   │   ├── iosApp.entitlements
│   │   │   ├── iOSApp.swift
│   │   │   ├── MisServerTrustEvaluator.swift
│   │   │   ├── NativeChromeBar.swift
│   │   │   ├── NativeChromeBarGlass.swift
│   │   │   ├── NativeHostSupport.swift
│   │   │   ├── NativeNavigationController.swift
│   │   │   ├── NativeNavigationGlassState.swift
│   │   │   ├── NativePageSearch.swift
│   │   │   ├── NativeScrollHost.swift
│   │   │   ├── NativeTabsController.swift
│   │   │   ├── PlaybackDownloadCoordinator.swift
│   │   │   ├── PrivacyInfo.xcprivacy
│   │   │   └── TabRootNavigationController.swift
│   │   ├── iosApp.xcodeproj/
│   │   │   ├── xcshareddata/
│   │   │   │   └── xcschemes/
│   │   │   │       └── iosApp.xcscheme
│   │   │   └── project.pbxproj
│   │   └── tests/
│   │       ├── CourseWidgetClockTests.swift
│   │       └── NativeNavigationGlassStateTests.swift
│   ├── remote-site-template/
│   │   ├── .openai/
│   │   │   └── hosting.json
│   │   ├── drizzle/
│   │   │   ├── meta/
│   │   │   │   └── _journal.json
│   │   │   ├── 0001_init.sql
│   │   │   ├── 0002_multi_device.sql
│   │   │   ├── 0003_attachments.sql
│   │   │   ├── 0004_device_polling.sql
│   │   │   ├── 0005_manual_assignments.sql
│   │   │   ├── 0006_manual_assignment_completion.sql
│   │   │   ├── 0007_user_sync_state.sql
│   │   │   └── 0008_private_vault.sql
│   │   ├── fixtures/
│   │   │   ├── agent-query/
│   │   │   │   ├── dataset.json
│   │   │   │   ├── expected.json
│   │   │   │   └── queries.json
│   │   │   ├── manual-assignments-v2.json
│   │   │   ├── pair-request-v1.json
│   │   │   ├── snapshot-patch-v1.json
│   │   │   ├── snapshot-v2.json
│   │   │   └── task-result-v1.json
│   │   ├── migrations/
│   │   │   ├── 0001_init.sql
│   │   │   ├── 0002_multi_device.sql
│   │   │   ├── 0003_attachments.sql
│   │   │   ├── 0004_device_polling.sql
│   │   │   ├── 0005_manual_assignments.sql
│   │   │   ├── 0006_manual_assignment_completion.sql
│   │   │   ├── 0007_user_sync_state.sql
│   │   │   └── 0008_private_vault.sql
│   │   ├── plugin/
│   │   │   ├── server/
│   │   │   │   └── stdio.mjs
│   │   │   ├── skills/
│   │   │   │   └── bjtuss-remote/
│   │   │   │       └── SKILL.md
│   │   │   ├── mcp.json
│   │   │   └── plugin.json
│   │   ├── scripts/
│   │   │   ├── build.mjs
│   │   │   ├── package-site.mjs
│   │   │   ├── package-template.mjs
│   │   │   ├── preview.mjs
│   │   │   ├── sync-site.mjs
│   │   │   └── update-agent-query-fixture.mjs
│   │   ├── src/
│   │   │   ├── agent-query.js
│   │   │   ├── core.js
│   │   │   ├── dashboard-page.js
│   │   │   ├── dashboard-view.js
│   │   │   ├── dashboard.js
│   │   │   ├── device-status.js
│   │   │   ├── index.js
│   │   │   ├── mcp.js
│   │   │   ├── page-style.js
│   │   │   ├── page.js
│   │   │   ├── private-vault.js
│   │   │   ├── protocol.js
│   │   │   ├── query.js
│   │   │   └── refresh-monitor.js
│   │   ├── test/
│   │   │   ├── agent-query.test.js
│   │   │   ├── dashboard.test.js
│   │   │   ├── delta.test.js
│   │   │   ├── device-status.test.js
│   │   │   ├── docs.test.js
│   │   │   ├── helpers.js
│   │   │   ├── library.test.js
│   │   │   ├── manual-assignments.test.js
│   │   │   ├── mcp-manual.test.js
│   │   │   ├── mcp.test.js
│   │   │   ├── migrations.test.js
│   │   │   ├── multi-device.test.js
│   │   │   ├── owner-bootstrap.test.js
│   │   │   ├── persistence.test.js
│   │   │   ├── private-vault.test.js
│   │   │   ├── refresh-monitor.test.js
│   │   │   ├── remote.test.js
│   │   │   ├── scope-revision.test.js
│   │   │   ├── setup.test.js
│   │   │   ├── source-merge.test.js
│   │   │   ├── user-state.test.js
│   │   │   └── vault-bridge.mjs
│   │   ├── .env.example
│   │   ├── .gitignore
│   │   ├── agent-query-contract.md
│   │   ├── package.json
│   │   ├── PROMPT.md
│   │   ├── README.md
│   │   ├── SETUP.md
│   │   └── UPGRADE.md
│   ├── scripts/
│   │   ├── build-macos-sdk-launcher.py
│   │   ├── generate-qr-matrix.swift
│   │   ├── macos_signing.py
│   │   ├── macos-launcher-sources.json
│   │   ├── require-ios-signing.sh
│   │   ├── run-with-heartbeat.sh
│   │   ├── sign-ios-sideload-app.sh
│   │   ├── stage-actions-artifact.py
│   │   └── verify-apple-release-metadata.sh
│   ├── shared/
│   │   ├── src/
│   │   │   ├── androidMain/
│   │   │   │   ├── kotlin/
│   │   │   │   │   └── team/
│   │   │   │   │       └── bjtuss/
│   │   │   │   │           └── bjtuselfservice/
│   │   │   │   │               └── shared/
│   │   │   │   │                   ├── agent/
│   │   │   │   │                   │   └── AgentIntegration.android.kt
│   │   │   │   │                   ├── auth/
│   │   │   │   │                   │   └── SecureRandomBytes.android.kt
│   │   │   │   │                   ├── cache/
│   │   │   │   │                   │   └── AndroidCacheStore.kt
│   │   │   │   │                   ├── cleanup/
│   │   │   │   │                   │   ├── CleanupPlatform.android.kt
│   │   │   │   │                   │   ├── StorageContainers.android.kt
│   │   │   │   │                   │   └── StoragePaths.android.kt
│   │   │   │   │                   ├── data/
│   │   │   │   │                   │   ├── classroom/
│   │   │   │   │                   │   │   └── ClassroomPlatform.android.kt
│   │   │   │   │                   │   ├── courseware/
│   │   │   │   │                   │   │   └── HlsSegmentSource.android.kt
│   │   │   │   │                   │   └── forum/
│   │   │   │   │                   │       └── ForumEngine.android.kt  # F2 新增
│   │   │   │   │                   ├── feature/
│   │   │   │   │                   │   ├── components/
│   │   │   │   │                   │   │   ├── input/
│   │   │   │   │                   │   │   │   └── AppleMenuPicker.android.kt  # R6 迁入
│   │   │   │   │                   │   │   └── scroll/
│   │   │   │   │                   │   │       └── AssignmentScrollToTopButton.kt  # R6 迁入
│   │   │   │   │                   │   ├── course/
│   │   │   │   │                   │   │   ├── CourseWeekNavigation.android.kt
│   │   │   │   │                   │   │   └── IosNativeDatePicker.android.kt
│   │   │   │   │                   │   ├── courseware/
│   │   │   │   │                   │   │   ├── player/
│   │   │   │   │                   │   │   │   ├── AndroidPlaybackEngine.kt
│   │   │   │   │                   │   │   │   ├── PlaybackGestureSystem.android.kt
│   │   │   │   │                   │   │   │   └── PlaybackPlayerPlatform.android.kt
│   │   │   │   │                   │   │   ├── PlaybackPlayerHost.android.kt
│   │   │   │   │                   │   │   ├── PlaybackPreview.android.kt
│   │   │   │   │                   │   │   └── PlaybackSavedFileActions.android.kt
│   │   │   │   │                   │   ├── home/
│   │   │   │   │                   │   │   ├── CampusAppLauncher.android.kt
│   │   │   │   │                   │   │   ├── LiveActivityButton.android.kt
│   │   │   │   │                   │   │   └── QrCodeScan.android.kt
│   │   │   │   │                   │   ├── phyvlab/
│   │   │   │   │                   │   │   └── PhyVlabCaptchaWeb.android.kt
│   │   │   │   │                   │   ├── settings/
│   │   │   │   │                   │   │   ├── AppLocalDataCleaner.android.kt
│   │   │   │   │                   │   │   └── PasswordQr.android.kt
│   │   │   │   │                   │   ├── shell/
│   │   │   │   │                   │   │   ├── LiquidGlassPlatform.android.kt
│   │   │   │   │                   │   │   └── PointerScreenPosition.android.kt
│   │   │   │   │                   │   └── widget/
│   │   │   │   │                   │       └── CourseWidgetStore.android.kt
│   │   │   │   │                   ├── files/
│   │   │   │   │                   │   └── FileDropTarget.android.kt
│   │   │   │   │                   ├── logging/
│   │   │   │   │                   │   └── AppLog.android.kt
│   │   │   │   │                   ├── media/
│   │   │   │   │                   │   ├── AndroidCompositionJournal.kt
│   │   │   │   │                   │   ├── AndroidIndexedTsInput.kt
│   │   │   │   │                   │   ├── AndroidMediaCompositor.kt
│   │   │   │   │                   │   ├── AndroidMediaSamples.kt
│   │   │   │   │                   │   ├── AndroidProgressiveComposition.kt
│   │   │   │   │                   │   ├── EglComposerRenderer.kt
│   │   │   │   │                   │   └── VideoCompositor.android.kt
│   │   │   │   │                   ├── network/
│   │   │   │   │                   │   ├── KtorEngine.android.kt
│   │   │   │   │                   │   └── LegacyGb18030Decoder.android.kt
│   │   │   │   │                   ├── security/
│   │   │   │   │                   │   └── AndroidAccountSecurityStore.kt
│   │   │   │   │                   ├── system/
│   │   │   │   │                   │   └── PlatformFontScale.android.kt
│   │   │   │   │                   ├── update/
│   │   │   │   │                   │   └── AndroidApkDownloader.kt
│   │   │   │   │                   ├── webview/
│   │   │   │   │                   │   └── SchoolWebView.android.kt
│   │   │   │   │                   ├── LoginFieldPlatform.android.kt
│   │   │   │   │                   ├── Platform.android.kt
│   │   │   │   │                   ├── ThemePlatform.android.kt
│   │   │   │   │                   └── WindowMaterial.android.kt
│   │   │   │   └── AndroidManifest.xml
│   │   │   ├── appleMain/
│   │   │   │   └── kotlin/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── shared/
│   │   │   │                       ├── cache/
│   │   │   │                       │   └── AppleCacheStore.kt
│   │   │   │                       ├── feature/
│   │   │   │                       │   └── shell/
│   │   │   │                       │       └── LiquidGlassPlatform.apple.kt
│   │   │   │                       └── security/
│   │   │   │                           ├── AppleAccountSecurityStore.kt
│   │   │   │                           └── AppleKeychainCredentialVault.kt
│   │   │   ├── commonMain/
│   │   │   │   ├── composeResources/
│   │   │   │   │   ├── drawable/
│   │   │   │   │   │   └── app_mark.png
│   │   │   │   │   └── values/
│   │   │   │   │       └── strings.xml
│   │   │   │   ├── kotlin/
│   │   │   │   │   └── team/
│   │   │   │   │       └── bjtuss/
│   │   │   │   │           └── bjtuselfservice/
│   │   │   │   │               └── shared/
│   │   │   │   │                   ├── agent/
│   │   │   │   │                   │   ├── remote/
│   │   │   │   │                   │   │   ├── encrypted/
│   │   │   │   │                   │   │   │   ├── EncryptedManualAssignmentSync.kt
│   │   │   │   │                   │   │   │   ├── EncryptedPersonalPendingStore.kt
│   │   │   │   │                   │   │   │   ├── EncryptedPersonalStore.kt
│   │   │   │   │                   │   │   │   ├── LocalEncryptedPersonalRemoteStore.kt
│   │   │   │   │                   │   │   │   └── PersonalSyncCrypto.kt
│   │   │   │   │                   │   │   ├── DevicePasswordAccounts.kt
│   │   │   │   │                   │   │   ├── PasswordSync.kt
│   │   │   │   │                   │   │   ├── RemoteAccountHash.kt
│   │   │   │   │                   │   │   ├── RemoteAgentConfig.kt
│   │   │   │   │                   │   │   ├── RemoteAgentController.kt
│   │   │   │   │                   │   │   ├── RemoteAgentRunner.kt
│   │   │   │   │                   │   │   ├── RemoteManualAssignmentSync.kt
│   │   │   │   │                   │   │   ├── RemotePairingInfo.kt
│   │   │   │   │                   │   │   ├── RemoteProtocol.kt
│   │   │   │   │                   │   │   ├── RemoteQuery.kt
│   │   │   │   │                   │   │   ├── RemoteSetupGuide.kt
│   │   │   │   │                   │   │   ├── RemoteSiteClient.kt
│   │   │   │   │                   │   │   ├── RemoteSnapshotBuilder.kt
│   │   │   │   │                   │   │   ├── RemoteSnapshotDiff.kt
│   │   │   │   │                   │   │   ├── RemoteUserStateSync.kt
│   │   │   │   │                   │   │   └── VaultRemoteSecretStore.kt
│   │   │   │   │                   │   ├── AgentAggregates.kt
│   │   │   │   │                   │   ├── AgentAssignmentDetail.kt
│   │   │   │   │                   │   ├── AgentCommand.kt
│   │   │   │   │                   │   ├── AgentDataset.kt
│   │   │   │   │                   │   ├── AgentFormat.kt
│   │   │   │   │                   │   ├── AgentIntegration.kt
│   │   │   │   │                   │   ├── AgentQuery.kt
│   │   │   │   │                   │   ├── AgentSkill.kt
│   │   │   │   │                   │   ├── AgentSnapshot.kt
│   │   │   │   │                   │   └── AgentSync.kt
│   │   │   │   │                   ├── auth/
│   │   │   │   │                   │   ├── AutomaticLoginCoordinator.kt
│   │   │   │   │                   │   ├── CaptchaRecognizer.kt
│   │   │   │   │                   │   ├── LoginHtmlParser.kt
│   │   │   │   │                   │   ├── LoginModels.kt
│   │   │   │   │                   │   ├── SchoolLoginProtocol.kt
│   │   │   │   │                   │   ├── SchoolSessionRecovery.kt
│   │   │   │   │                   │   └── SsoSm2.kt
│   │   │   │   │                   ├── cache/
│   │   │   │   │                   │   ├── AccountCacheMetadata.kt
│   │   │   │   │                   │   ├── CacheStore.kt
│   │   │   │   │                   │   ├── CacheValueProtector.kt
│   │   │   │   │                   │   ├── CacheWriteGuard.kt
│   │   │   │   │                   │   └── SyncTimes.kt
│   │   │   │   │                   ├── calendar/
│   │   │   │   │                   │   └── SystemCalendarGateway.kt
│   │   │   │   │                   ├── cleanup/
│   │   │   │   │                   │   ├── AccountCleanupCoordinator.kt
│   │   │   │   │                   │   ├── AccountCleanupService.kt
│   │   │   │   │                   │   ├── CleanupJournal.kt
│   │   │   │   │                   │   ├── CleanupPlatform.kt
│   │   │   │   │                   │   ├── StorageScanner.kt
│   │   │   │   │                   │   └── StoredPlaybackCleanup.kt
│   │   │   │   │                   ├── data/
│   │   │   │   │                   │   ├── classroom/
│   │   │   │   │                   │   │   ├── ClassroomJsonParser.kt
│   │   │   │   │                   │   │   ├── ClassroomRemoteDataSource.kt
│   │   │   │   │                   │   │   └── ClassroomRepository.kt
│   │   │   │   │                   │   ├── classroomoccupancy/
│   │   │   │   │                   │   │   ├── ClassroomOccupancyHtmlParser.kt
│   │   │   │   │                   │   │   ├── ClassroomOccupancyRemoteDataSource.kt
│   │   │   │   │                   │   │   └── ClassroomOccupancyRepository.kt
│   │   │   │   │                   │   ├── course/
│   │   │   │   │                   │   │   ├── CourseScheduleHtmlParser.kt
│   │   │   │   │                   │   │   ├── CourseScheduleRemoteDataSource.kt
│   │   │   │   │                   │   │   ├── CourseScheduleRepository.kt
│   │   │   │   │                   │   │   └── SelectionScheduleHtmlParser.kt
│   │   │   │   │                   │   ├── courseware/
│   │   │   │   │                   │   │   ├── CoursewareCacheCodec.kt
│   │   │   │   │                   │   │   ├── CoursewareJsonParser.kt
│   │   │   │   │                   │   │   ├── CoursewareRemoteDataSource.kt
│   │   │   │   │                   │   │   ├── CoursewareRepository.kt
│   │   │   │   │                   │   │   ├── CoursewareTeachingCalendarHtmlParser.kt
│   │   │   │   │                   │   │   ├── HlsRecordingDownloader.kt
│   │   │   │   │                   │   │   ├── HlsSegmentCheckpoint.kt
│   │   │   │   │                   │   │   └── ParallelDownload.kt
│   │   │   │   │                   │   ├── exam/
│   │   │   │   │                   │   │   ├── ExamScheduleHtmlParser.kt
│   │   │   │   │                   │   │   ├── ExamScheduleRemoteDataSource.kt
│   │   │   │   │                   │   │   └── ExamScheduleRepository.kt
│   │   │   │   │                   │   ├── forum/
│   │   │   │   │                   │   │   ├── DefaultForumRepository.kt  # F2 新增
│   │   │   │   │                   │   │   ├── FlarumApiClient.kt  # F2 新增
│   │   │   │   │                   │   │   ├── FlarumEndpoints.kt  # F0 新增
│   │   │   │   │                   │   │   ├── FlarumMapper.kt  # F2 新增
│   │   │   │   │                   │   │   ├── FlarumModels.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumEngine.kt  # F2 新增
│   │   │   │   │                   │   │   └── ForumPostParser.kt  # F3 新增
│   │   │   │   │                   │   ├── grade/
│   │   │   │   │                   │   │   ├── GradeHtmlParser.kt
│   │   │   │   │                   │   │   ├── GradeRemoteDataSource.kt
│   │   │   │   │                   │   │   ├── GradeRepository.kt
│   │   │   │   │                   │   │   ├── TrainingProgramHtmlParser.kt
│   │   │   │   │                   │   │   └── TrainingProgramRemoteDataSource.kt
│   │   │   │   │                   │   ├── home/
│   │   │   │   │                   │   │   ├── HomeChangeFeedRepository.kt
│   │   │   │   │                   │   │   ├── HomeStatusJsonParser.kt
│   │   │   │   │                   │   │   ├── HomeStatusRemoteDataSource.kt
│   │   │   │   │                   │   │   ├── HomeStatusRepository.kt
│   │   │   │   │                   │   │   └── IndependentAccountChangeRecorders.kt
│   │   │   │   │                   │   ├── homework/
│   │   │   │   │                   │   │   ├── HomeworkJsonParser.kt
│   │   │   │   │                   │   │   ├── HomeworkRemoteDataSource.kt
│   │   │   │   │                   │   │   ├── HomeworkRepository.kt
│   │   │   │   │                   │   │   ├── HomeworkSubmissionHtmlParser.kt
│   │   │   │   │                   │   │   ├── SmartPlatformEndpoint.kt
│   │   │   │   │                   │   │   ├── SmartPlatformHandshake.kt
│   │   │   │   │                   │   │   └── StrictJson.kt
│   │   │   │   │                   │   ├── library/
│   │   │   │   │                   │   │   ├── DefaultLibraryRepository.kt
│   │   │   │   │                   │   │   ├── LibraryEndpoints.kt
│   │   │   │   │                   │   │   ├── LibraryLoginProtocol.kt
│   │   │   │   │                   │   │   ├── LibraryModels.kt
│   │   │   │   │                   │   │   └── LibraryRemoteDataSource.kt
│   │   │   │   │                   │   ├── libraryseat/
│   │   │   │   │                   │   │   ├── DefaultLibrarySeatRepository.kt
│   │   │   │   │                   │   │   ├── LibrarySeatCheckIn.kt
│   │   │   │   │                   │   │   ├── LibrarySeatEndpoints.kt
│   │   │   │   │                   │   │   ├── LibrarySeatLoginProtocol.kt
│   │   │   │   │                   │   │   ├── LibrarySeatModels.kt
│   │   │   │   │                   │   │   ├── LibrarySeatRemoteDataSource.kt
│   │   │   │   │                   │   │   ├── LibrarySeatReservationCache.kt
│   │   │   │   │                   │   │   ├── LibrarySeatRuleModels.kt
│   │   │   │   │                   │   │   ├── LibrarySeatRuleParsing.kt
│   │   │   │   │                   │   │   └── LibrarySeatVerify.kt
│   │   │   │   │                   │   ├── mailbox/
│   │   │   │   │                   │   │   ├── MailboxJsonParser.kt
│   │   │   │   │                   │   │   └── MailboxRemoteDataSource.kt
│   │   │   │   │                   │   ├── moodle/
│   │   │   │   │                   │   │   ├── MoodleAssignment.kt
│   │   │   │   │                   │   │   └── MoodleSubmissionStatement.kt
│   │   │   │   │                   │   ├── otherfunction/
│   │   │   │   │                   │   │   ├── OtherFunctionRemoteDataSource.kt
│   │   │   │   │                   │   │   └── OtherFunctionRepository.kt
│   │   │   │   │                   │   └── phyvlab/
│   │   │   │   │                   │       ├── PhyVlabCacheCodec.kt
│   │   │   │   │                   │       ├── PhyVlabDebug.kt
│   │   │   │   │                   │       ├── PhyVlabHtmlParser.kt
│   │   │   │   │                   │       ├── PhyVlabRemoteDataSource.kt
│   │   │   │   │                   │       ├── PhyVlabRepository.kt
│   │   │   │   │                   │       └── PhyVlabSessionProtocol.kt
│   │   │   │   │                   ├── domain/
│   │   │   │   │                   │   ├── assignment/
│   │   │   │   │                   │   │   └── AssignmentGrade.kt
│   │   │   │   │                   │   ├── calendar/
│   │   │   │   │                   │   │   ├── AcademicCalendarExport.kt
│   │   │   │   │                   │   │   ├── ManagedCourseCalendarReconciliation.kt
│   │   │   │   │                   │   │   └── SelectionScheduleJsonExport.kt
│   │   │   │   │                   │   ├── change/
│   │   │   │   │                   │   │   └── DataChange.kt
│   │   │   │   │                   │   ├── citel/
│   │   │   │   │                   │   │   └── CitelStatus.kt  # R5 可选 新增
│   │   │   │   │                   │   ├── classroom/
│   │   │   │   │                   │   │   └── Classroom.kt
│   │   │   │   │                   │   ├── classroomoccupancy/
│   │   │   │   │                   │   │   ├── AcademicWeekSlot.kt
│   │   │   │   │                   │   │   └── ClassroomOccupancy.kt
│   │   │   │   │                   │   ├── course/
│   │   │   │   │                   │   │   ├── Course.kt
│   │   │   │   │                   │   │   └── StaggeredClassTime.kt
│   │   │   │   │                   │   ├── courseware/
│   │   │   │   │                   │   │   ├── CoursePlayback.kt
│   │   │   │   │                   │   │   └── Courseware.kt
│   │   │   │   │                   │   ├── exam/
│   │   │   │   │                   │   │   └── ExamSchedule.kt
│   │   │   │   │                   │   ├── forum/
│   │   │   │   │                   │   │   ├── ForumAccess.kt  # F0 新增
│   │   │   │   │                   │   │   ├── ForumAuthor.kt  # F3 新增
│   │   │   │   │                   │   │   ├── ForumDiscussion.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumFailure.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumLinkPolicy.kt  # F0 新增
│   │   │   │   │                   │   │   ├── ForumPage.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumPost.kt  # F3 新增
│   │   │   │   │                   │   │   ├── ForumRepository.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumSearchIntent.kt  # F0 新增
│   │   │   │   │                   │   │   └── ForumTag.kt  # F2 新增
│   │   │   │   │                   │   ├── grade/
│   │   │   │   │                   │   │   ├── Grade.kt
│   │   │   │   │                   │   │   ├── GradeRules.kt
│   │   │   │   │                   │   │   └── GradeSelection.kt
│   │   │   │   │                   │   ├── home/
│   │   │   │   │                   │   │   ├── HomeAgenda.kt
│   │   │   │   │                   │   │   ├── HomeChange.kt
│   │   │   │   │                   │   │   ├── HomeNowSession.kt
│   │   │   │   │                   │   │   └── HomeStatus.kt
│   │   │   │   │                   │   ├── homework/
│   │   │   │   │                   │   │   ├── DeadlineScope.kt
│   │   │   │   │                   │   │   ├── Homework.kt
│   │   │   │   │                   │   │   └── ManualAssignment.kt
│   │   │   │   │                   │   ├── mailbox/
│   │   │   │   │                   │   │   └── Mailbox.kt
│   │   │   │   │                   │   ├── otherfunction/
│   │   │   │   │                   │   │   └── OtherFunction.kt
│   │   │   │   │                   │   ├── phyvlab/
│   │   │   │   │                   │   │   └── PhyVlabModels.kt
│   │   │   │   │                   │   └── time/
│   │   │   │   │                   │       ├── DeadlineText.kt
│   │   │   │   │                   │       ├── DueSoonWindow.kt
│   │   │   │   │                   │       └── SchoolTime.kt
│   │   │   │   │                   ├── feature/
│   │   │   │   │                   │   ├── assignment/
│   │   │   │   │                   │   │   ├── AggregatedAssignmentDetailScreen.kt  # R4g 新增
│   │   │   │   │                   │   │   ├── AggregatedAssignments.kt
│   │   │   │   │                   │   │   ├── AggregatedAssignmentScreen.kt
│   │   │   │   │                   │   │   ├── AssignmentCardHeader.kt
│   │   │   │   │                   │   │   ├── AssignmentCompletionStore.kt
│   │   │   │   │                   │   │   ├── AssignmentDestination.kt  # R4g 新增
│   │   │   │   │                   │   │   ├── AssignmentDetailComponents.kt
│   │   │   │   │                   │   │   ├── AssignmentFilterControls.kt
│   │   │   │   │                   │   │   ├── AssignmentFilters.kt
│   │   │   │   │                   │   │   ├── AssignmentIgnoreUi.kt
│   │   │   │   │                   │   │   ├── AssignmentMarkdown.kt
│   │   │   │   │                   │   │   ├── AssignmentNavigation.kt
│   │   │   │   │                   │   │   ├── AssignmentOpenActions.kt  # R4g 新增
│   │   │   │   │                   │   │   ├── AssignmentUi.kt
│   │   │   │   │                   │   │   ├── ManualAssignmentDeadlinePicker.kt
│   │   │   │   │                   │   │   ├── ManualAssignmentDestination.kt  # R4g 新增
│   │   │   │   │                   │   │   ├── ManualAssignmentDetailScreen.kt  # R5 迁入
│   │   │   │   │                   │   │   ├── ManualAssignmentForm.kt
│   │   │   │   │                   │   │   ├── ManualAssignmentModel.kt
│   │   │   │   │                   │   │   ├── ManualAssignmentScreen.kt  # R5 迁入
│   │   │   │   │                   │   │   └── ManualAssignmentUi.kt
│   │   │   │   │                   │   ├── calendar/
│   │   │   │   │                   │   │   └── CalendarExportSheet.kt
│   │   │   │   │                   │   ├── changelog/
│   │   │   │   │                   │   │   ├── ChangelogDestination.kt  # R4a 新增
│   │   │   │   │                   │   │   └── ChangelogWorkspace.kt
│   │   │   │   │                   │   ├── citel/
│   │   │   │   │                   │   │   ├── CitelBatchCache.kt
│   │   │   │   │                   │   │   ├── CitelBatchCacheScreen.kt
│   │   │   │   │                   │   │   ├── CitelDestination.kt  # R4f 新增
│   │   │   │   │                   │   │   ├── CitelDetailScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── CitelModel.kt
│   │   │   │   │                   │   │   ├── CitelModels.kt
│   │   │   │   │                   │   │   ├── CitelParser.kt
│   │   │   │   │                   │   │   ├── CitelProblem.kt
│   │   │   │   │                   │   │   ├── CitelProblemMarkdown.kt
│   │   │   │   │                   │   │   ├── CitelProgrammingSubmission.kt
│   │   │   │   │                   │   │   ├── CitelRemote.kt
│   │   │   │   │                   │   │   ├── CitelScreen.kt
│   │   │   │   │                   │   │   └── CitelSettingsScreen.kt
│   │   │   │   │                   │   ├── classroom/
│   │   │   │   │                   │   │   ├── ClassroomDestination.kt  # R4b 新增
│   │   │   │   │                   │   │   ├── ClassroomDetailScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── ClassroomFilters.kt  # R5 新增
│   │   │   │   │                   │   │   ├── ClassroomScreen.kt
│   │   │   │   │                   │   │   └── ClassroomScreenModel.kt
│   │   │   │   │                   │   ├── classroomoccupancy/
│   │   │   │   │                   │   │   ├── ClassroomOccupancyDestination.kt  # R4b 新增
│   │   │   │   │                   │   │   ├── ClassroomOccupancyDetailScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── ClassroomOccupancyScreen.kt
│   │   │   │   │                   │   │   ├── ClassroomOccupancyScreenModel.kt
│   │   │   │   │                   │   │   ├── ClassroomPeople.kt
│   │   │   │   │                   │   │   ├── OccupancyLegend.kt  # R5 新增
│   │   │   │   │                   │   │   └── OccupancyWeekPicker.kt  # R5 新增
│   │   │   │   │                   │   ├── components/
│   │   │   │   │                   │   │   ├── card/
│   │   │   │   │                   │   │   │   └── GroupedCardRow.kt  # R6 迁入
│   │   │   │   │                   │   │   ├── input/
│   │   │   │   │                   │   │   │   ├── AppleMenuPicker.kt  # R6 迁入
│   │   │   │   │                   │   │   │   └── ConnectedChoiceRow.kt  # R6 迁入
│   │   │   │   │                   │   │   ├── interaction/
│   │   │   │   │                   │   │   │   ├── ExpressivePress.kt  # R6 迁入
│   │   │   │   │                   │   │   │   └── FocusVisible.kt  # R6 迁入
│   │   │   │   │                   │   │   ├── layout/
│   │   │   │   │                   │   │   │   └── ExpressiveDetailPane.kt  # R6 迁入
│   │   │   │   │                   │   │   ├── scroll/
│   │   │   │   │                   │   │   │   ├── AssignmentListWithScrollToTop.kt  # R6 迁入
│   │   │   │   │                   │   │   │   ├── DesktopPagerWheel.kt  # R6 迁入
│   │   │   │   │                   │   │   │   └── DesktopTouchScroll.kt  # R6 迁入
│   │   │   │   │                   │   │   ├── shape/
│   │   │   │   │                   │   │   │   └── ExpressiveShapeMark.kt  # R6 迁入
│   │   │   │   │                   │   │   └── state/
│   │   │   │   │                   │   │       ├── ExpressiveStatusIndicator.kt  # R6 迁入
│   │   │   │   │                   │   │       └── WorkspaceStates.kt  # R6 迁入
│   │   │   │   │                   │   ├── course/
│   │   │   │   │                   │   │   ├── controls/
│   │   │   │   │                   │   │   │   ├── CourseControlBar.kt  # R5 新增
│   │   │   │   │                   │   │   │   └── CourseDatePicker.kt  # R5 新增
│   │   │   │   │                   │   │   ├── detail/
│   │   │   │   │                   │   │   │   └── CourseDetailContent.kt  # R3b 新增
│   │   │   │   │                   │   │   ├── grid/
│   │   │   │   │                   │   │   │   ├── CompactWeekGrid.kt  # R5 新增
│   │   │   │   │                   │   │   │   ├── CourseGridLayout.kt  # R5 新增
│   │   │   │   │                   │   │   │   ├── CourseWeekGrid.kt  # R5 新增
│   │   │   │   │                   │   │   │   └── CourseWeekPager.kt  # R5 新增
│   │   │   │   │                   │   │   ├── AcademicWeeksCache.kt
│   │   │   │   │                   │   │   ├── CompactCourseControls.kt
│   │   │   │   │                   │   │   ├── CourseDestination.kt  # R3 新增
│   │   │   │   │                   │   │   ├── CourseScheduleScreen.kt
│   │   │   │   │                   │   │   ├── CourseScheduleScreenModel.kt
│   │   │   │   │                   │   │   ├── CourseScheduleUiState.kt  # R5 新增
│   │   │   │   │                   │   │   ├── CourseWeekCapsuleAdaptive.kt
│   │   │   │   │                   │   │   ├── CourseWeekMapping.kt  # R5 新增
│   │   │   │   │                   │   │   ├── CourseWeekNavigation.kt
│   │   │   │   │                   │   │   ├── IosNativeDatePicker.kt
│   │   │   │   │                   │   │   └── ScheduleEvents.kt
│   │   │   │   │                   │   ├── courseware/
│   │   │   │   │                   │   │   ├── player/
│   │   │   │   │                   │   │   │   ├── PlaybackGestureArbitration.kt
│   │   │   │   │                   │   │   │   ├── PlaybackGestureGuide.kt  # R5 新增
│   │   │   │   │                   │   │   │   ├── PlaybackGestureLayer.kt
│   │   │   │   │                   │   │   │   ├── PlaybackGestureSystem.kt
│   │   │   │   │                   │   │   │   ├── PlaybackMediaGate.kt
│   │   │   │   │                   │   │   │   ├── PlaybackMoreDrawer.kt  # R5 新增
│   │   │   │   │                   │   │   │   ├── PlaybackPlayerChrome.kt
│   │   │   │   │                   │   │   │   ├── PlaybackPlayerContract.kt
│   │   │   │   │                   │   │   │   ├── PlaybackPlayerIcons.kt
│   │   │   │   │                   │   │   │   ├── PlaybackPlayerScreen.kt
│   │   │   │   │                   │   │   │   ├── PlaybackPlayerTokens.kt
│   │   │   │   │                   │   │   │   ├── PlaybackProgressControls.kt  # R5 新增
│   │   │   │   │                   │   │   │   └── PlaybackStatusOverlay.kt  # R5 新增
│   │   │   │   │                   │   │   ├── CoursewareDestination.kt  # R4e 新增
│   │   │   │   │                   │   │   ├── CoursewareDetailContent.kt  # R5 新增
│   │   │   │   │                   │   │   ├── CoursewarePresentation.kt  # R5 新增
│   │   │   │   │                   │   │   ├── CoursewareScreen.kt
│   │   │   │   │                   │   │   ├── CoursewareScreenModel.kt
│   │   │   │   │                   │   │   ├── CoursewareTree.kt  # R5 新增
│   │   │   │   │                   │   │   ├── DownloadSpeedMeter.kt
│   │   │   │   │                   │   │   ├── PlaybackBackgroundState.kt
│   │   │   │   │                   │   │   ├── PlaybackDestination.kt  # R4e 新增
│   │   │   │   │                   │   │   ├── PlaybackDetailScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── PlaybackInteraction.kt
│   │   │   │   │                   │   │   ├── PlaybackPlayerHost.kt
│   │   │   │   │                   │   │   ├── PlaybackPlayerPage.kt
│   │   │   │   │                   │   │   ├── PlaybackPlayerWebTemplate.kt
│   │   │   │   │                   │   │   ├── PlaybackPreview.kt
│   │   │   │   │                   │   │   ├── PlaybackSavedFileActions.kt
│   │   │   │   │                   │   │   ├── PlaybackScreen.kt  # R5 迁入
│   │   │   │   │                   │   │   ├── PlaybackScreenModel.kt
│   │   │   │   │                   │   │   ├── PlaybackTaskManager.kt
│   │   │   │   │                   │   │   ├── PlaybackTaskPersistence.kt
│   │   │   │   │                   │   │   ├── PlaybackTasksScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── ProgressiveRecordingPipeline.kt
│   │   │   │   │                   │   │   └── RemainingTimeEstimator.kt
│   │   │   │   │                   │   ├── exam/
│   │   │   │   │                   │   │   ├── ExamComponents.kt  # R2 新增
│   │   │   │   │                   │   │   ├── ExamDestination.kt  # R2 新增
│   │   │   │   │                   │   │   ├── ExamDetailContent.kt  # R2 新增
│   │   │   │   │                   │   │   ├── ExamDetailScreen.kt  # R2 新增
│   │   │   │   │                   │   │   ├── ExamScheduleScreen.kt
│   │   │   │   │                   │   │   └── ExamScheduleScreenModel.kt
│   │   │   │   │                   │   ├── experiment/
│   │   │   │   │                   │   │   └── ExperimentSections.kt
│   │   │   │   │                   │   ├── forum/
│   │   │   │   │                   │   │   ├── ForumDestination.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumDiscussionContent.kt  # F3 新增
│   │   │   │   │                   │   │   ├── ForumDiscussionRow.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumDiscussionScreen.kt  # F3 新增
│   │   │   │   │                   │   │   ├── ForumDiscussionScreenModel.kt  # F3 新增
│   │   │   │   │                   │   │   ├── ForumEntryActions.kt  # F1 新增
│   │   │   │   │                   │   │   ├── ForumExternalLauncher.kt  # F1 新增
│   │   │   │   │                   │   │   ├── ForumNavigationState.kt  # F2 桥接 新增
│   │   │   │   │                   │   │   ├── ForumScreen.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumScreenModel.kt  # F2 新增
│   │   │   │   │                   │   │   ├── ForumSearchConfirmSheet.kt  # F1 新增
│   │   │   │   │                   │   │   ├── ForumSearchContent.kt  # F2 新增
│   │   │   │   │                   │   │   └── ForumUiState.kt  # F2 新增
│   │   │   │   │                   │   ├── grade/
│   │   │   │   │                   │   │   ├── GradeDestination.kt  # R4a 新增
│   │   │   │   │                   │   │   ├── GradeDetailContent.kt  # R5 新增
│   │   │   │   │                   │   │   ├── GradeFilterSheet.kt  # R5 新增
│   │   │   │   │                   │   │   ├── GradeList.kt  # R5 新增
│   │   │   │   │                   │   │   ├── GradeScreen.kt
│   │   │   │   │                   │   │   ├── GradeScreenModel.kt
│   │   │   │   │                   │   │   └── GradeSummary.kt  # R5 新增
│   │   │   │   │                   │   ├── home/
│   │   │   │   │                   │   │   ├── CampusAccountEntryDialogs.kt
│   │   │   │   │                   │   │   ├── CampusAppLauncher.kt
│   │   │   │   │                   │   │   ├── CampusCardDestination.kt
│   │   │   │   │                   │   │   ├── CampusPayment.kt
│   │   │   │   │                   │   │   ├── FlowerLibraryContext.kt
│   │   │   │   │                   │   │   ├── FlowerQuoteRepository.kt
│   │   │   │   │                   │   │   ├── FlowerQuotes.kt
│   │   │   │   │                   │   │   ├── HomeAgendaCalendar.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeAgendaEntries.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeAssignmentReminders.kt
│   │   │   │   │                   │   │   ├── HomeCard.kt
│   │   │   │   │                   │   │   ├── HomeChanges.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeDestination.kt  # R4h 新增
│   │   │   │   │                   │   │   ├── HomeDueSoon.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeIdleQuotes.kt
│   │   │   │   │                   │   │   ├── HomeIdleStatus.kt
│   │   │   │   │                   │   │   ├── HomeNowCard.kt
│   │   │   │   │                   │   │   ├── HomeSchedule.kt
│   │   │   │   │                   │   │   ├── HomeScreen.kt
│   │   │   │   │                   │   │   ├── HomeScreenModel.kt
│   │   │   │   │                   │   │   ├── HomeSyncStatus.kt
│   │   │   │   │                   │   │   ├── HomeWeekProjection.kt
│   │   │   │   │                   │   │   ├── LiveActivityButton.kt
│   │   │   │   │                   │   │   ├── LiveActivityPlan.kt
│   │   │   │   │                   │   │   ├── MorphingFlower.kt
│   │   │   │   │                   │   │   └── QrCodeScan.kt
│   │   │   │   │                   │   ├── homework/
│   │   │   │   │                   │   │   ├── HomeworkAttachments.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeworkDestination.kt  # R4f 新增
│   │   │   │   │                   │   │   ├── HomeworkDetailLoader.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeworkDetailScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeworkFilters.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeworkMarkdown.kt  # R5 新增
│   │   │   │   │                   │   │   ├── HomeworkScreen.kt
│   │   │   │   │                   │   │   ├── HomeworkScreenModel.kt
│   │   │   │   │                   │   │   ├── HomeworkTransferState.kt  # R5 新增
│   │   │   │   │                   │   │   └── HomeworkUploadDialog.kt  # R5 新增
│   │   │   │   │                   │   ├── library/
│   │   │   │   │                   │   │   ├── LibraryDestination.kt  # R4a 新增
│   │   │   │   │                   │   │   ├── LibraryLoans.kt  # R5 新增
│   │   │   │   │                   │   │   ├── LibraryModel.kt
│   │   │   │   │                   │   │   ├── LibraryRenewal.kt  # R5 新增
│   │   │   │   │                   │   │   ├── LibraryScreen.kt
│   │   │   │   │                   │   │   └── LibraryUiState.kt
│   │   │   │   │                   │   ├── libraryseat/
│   │   │   │   │                   │   │   ├── LibrarySeatDestination.kt  # R4a 新增
│   │   │   │   │                   │   │   ├── LibrarySeatModel.kt
│   │   │   │   │                   │   │   ├── LibrarySeatOverview.kt  # R5 新增
│   │   │   │   │                   │   │   ├── LibrarySeatPalette.kt
│   │   │   │   │                   │   │   ├── LibrarySeatReservations.kt  # R5 新增
│   │   │   │   │                   │   │   ├── LibrarySeatRoomDetailSheet.kt  # R5 新增
│   │   │   │   │                   │   │   ├── LibrarySeatRulePanel.kt
│   │   │   │   │                   │   │   ├── LibrarySeatRuleRecords.kt  # R5 新增
│   │   │   │   │                   │   │   ├── LibrarySeatRuleStats.kt  # R5 新增
│   │   │   │   │                   │   │   ├── LibrarySeatRuleText.kt  # R5 新增
│   │   │   │   │                   │   │   ├── LibrarySeatScreen.kt
│   │   │   │   │                   │   │   ├── LibrarySeatUiState.kt
│   │   │   │   │                   │   │   ├── SeatBookingLabels.kt  # R5 新增
│   │   │   │   │                   │   │   ├── SeatMapCanvas.kt  # R5 新增
│   │   │   │   │                   │   │   └── SeatMapGesture.kt  # R5 新增
│   │   │   │   │                   │   ├── mailbox/
│   │   │   │   │                   │   │   ├── MailAttachmentPreview.kt
│   │   │   │   │                   │   │   ├── MailAttachmentUi.kt
│   │   │   │   │                   │   │   ├── MailboxComposeScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── MailboxDestination.kt  # R4d 新增
│   │   │   │   │                   │   │   ├── MailboxDetailScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── MailboxFolderPane.kt  # R5 新增
│   │   │   │   │                   │   │   ├── MailboxListPane.kt  # R5 新增
│   │   │   │   │                   │   │   ├── MailboxScreen.kt
│   │   │   │   │                   │   │   └── MailboxScreenModel.kt
│   │   │   │   │                   │   ├── more/
│   │   │   │   │                   │   │   ├── ApplicationGrid.kt  # R3a 新增
│   │   │   │   │                   │   │   ├── ApplicationHiddenSheet.kt  # R3a 迁入
│   │   │   │   │                   │   │   ├── ApplicationLayout.kt  # R3a 迁入
│   │   │   │   │                   │   │   ├── ApplicationTileContent.kt  # R3a 新增
│   │   │   │   │                   │   │   ├── MoreDestination.kt  # R3 新增
│   │   │   │   │                   │   │   └── MoreScreen.kt  # R3a 迁入
│   │   │   │   │                   │   ├── navigation/
│   │   │   │   │                   │   │   ├── NavigationSections.kt  # R6 新增
│   │   │   │   │                   │   │   ├── RouteLayoutPolicy.kt  # R1 新增
│   │   │   │   │                   │   │   └── RouteRegistry.kt  # R1 新增
│   │   │   │   │                   │   ├── otherfunction/
│   │   │   │   │                   │   │   ├── OtherFunctionComponents.kt  # R5 迁入
│   │   │   │   │                   │   │   ├── OtherFunctionDestination.kt  # R4a 新增
│   │   │   │   │                   │   │   ├── OtherFunctionScreenModel.kt
│   │   │   │   │                   │   │   ├── ReportCardDownloadScreen.kt  # R5 新增
│   │   │   │   │                   │   │   └── SchoolCalendarScreen.kt  # R5 新增
│   │   │   │   │                   │   ├── phydemo/
│   │   │   │   │                   │   │   ├── PhysicsDemo.kt
│   │   │   │   │                   │   │   ├── PhysicsDemoDestination.kt  # R4c 新增
│   │   │   │   │                   │   │   ├── PhysicsDemoModel.kt
│   │   │   │   │                   │   │   ├── PhysicsDemoRemote.kt
│   │   │   │   │                   │   │   ├── PhysicsDemoScreen.kt
│   │   │   │   │                   │   │   └── PhysicsDemoSettingsScreen.kt  # R5 新增
│   │   │   │   │                   │   ├── physicslab/
│   │   │   │   │                   │   │   ├── ExperimentRefresh.kt
│   │   │   │   │                   │   │   ├── PhysicsLab.kt
│   │   │   │   │                   │   │   ├── PhysicsLabDestination.kt  # R4c 新增
│   │   │   │   │                   │   │   ├── PhysicsLabModel.kt
│   │   │   │   │                   │   │   ├── PhysicsLabRemote.kt
│   │   │   │   │                   │   │   └── PhysicsLabSettingsScreen.kt  # R5 迁入
│   │   │   │   │                   │   ├── phyvlab/
│   │   │   │   │                   │   │   ├── PhyVlabAccountModel.kt  # R5 迁入
│   │   │   │   │                   │   │   ├── PhyVlabActivityRow.kt  # R5 新增
│   │   │   │   │                   │   │   ├── PhyVlabActivityStatus.kt
│   │   │   │   │                   │   │   ├── PhyVlabCaptchaSheet.kt
│   │   │   │   │                   │   │   ├── PhyVlabDestination.kt  # R4f 新增
│   │   │   │   │                   │   │   ├── PhyVlabDetailScreen.kt  # R5 新增
│   │   │   │   │                   │   │   ├── PhyVlabEnrollment.kt
│   │   │   │   │                   │   │   ├── PhyVlabFinalizationDialog.kt  # R5 新增
│   │   │   │   │                   │   │   ├── PhyVlabScreen.kt
│   │   │   │   │                   │   │   ├── PhyVlabScreenModel.kt
│   │   │   │   │                   │   │   └── PhyVlabSettingsScreen.kt  # R5 新增
│   │   │   │   │                   │   ├── presentation/
│   │   │   │   │                   │   │   ├── AccountPageStateModel.kt
│   │   │   │   │                   │   │   ├── HomeSyncPresentation.kt
│   │   │   │   │                   │   │   ├── PresentationRules.kt
│   │   │   │   │                   │   │   └── PresentationSources.kt
│   │   │   │   │                   │   ├── publicdata/
│   │   │   │   │                   │   │   ├── PublicBackendEndpoints.kt
│   │   │   │   │                   │   │   ├── PublicDataActivities.kt
│   │   │   │   │                   │   │   ├── PublicDataActivityCard.kt
│   │   │   │   │                   │   │   ├── PublicDataActivityUi.kt
│   │   │   │   │                   │   │   ├── PublicDataAnnouncements.kt
│   │   │   │   │                   │   │   ├── PublicDataAnnouncementUi.kt
│   │   │   │   │                   │   │   ├── PublicDataContract.kt
│   │   │   │   │                   │   │   ├── PublicDataFixture.kt
│   │   │   │   │                   │   │   ├── PublicDataSource.kt
│   │   │   │   │                   │   │   ├── PublicDataSourceCard.kt
│   │   │   │   │                   │   │   ├── PublicDataSourceRepository.kt
│   │   │   │   │                   │   │   └── PublicDataStatus.kt
│   │   │   │   │                   │   ├── settings/
│   │   │   │   │                   │   │   ├── AgentAssistantCard.kt
│   │   │   │   │                   │   │   ├── AiAssistantSettingsScreen.kt
│   │   │   │   │                   │   │   ├── AppearanceScreen.kt
│   │   │   │   │                   │   │   ├── AppLocalDataCleaner.kt
│   │   │   │   │                   │   │   ├── BottomNavigationSettings.kt
│   │   │   │   │                   │   │   ├── FlowerProviderPanels.kt  # R5 新增
│   │   │   │   │                   │   │   ├── FlowerQuotePreview.kt  # R5 新增
│   │   │   │   │                   │   │   ├── FlowerQuotesSettingsScreen.kt
│   │   │   │   │                   │   │   ├── IndependentAccountGuide.kt
│   │   │   │   │                   │   │   ├── IndependentAccountGuideSheet.kt
│   │   │   │   │                   │   │   ├── IndependentAccountSettings.kt
│   │   │   │   │                   │   │   ├── NavigationGuideSheet.kt
│   │   │   │   │                   │   │   ├── PasswordSyncSettings.kt
│   │   │   │   │                   │   │   ├── ReleaseNotesContent.kt  # R5 新增
│   │   │   │   │                   │   │   ├── RemoteAgentCard.kt
│   │   │   │   │                   │   │   ├── RepositoryBrandIcons.kt
│   │   │   │   │                   │   │   ├── SettingsDestination.kt  # R4c 新增
│   │   │   │   │                   │   │   ├── SettingsDetailDestination.kt  # R4c 新增
│   │   │   │   │                   │   │   ├── SettingsFeatureSwitches.kt  # R5 新增
│   │   │   │   │                   │   │   ├── SettingsGroupRows.kt
│   │   │   │   │                   │   │   ├── SettingsScreen.kt
│   │   │   │   │                   │   │   ├── SettingsScreenModel.kt
│   │   │   │   │                   │   │   ├── StartupSection.kt
│   │   │   │   │                   │   │   ├── StorageUsageScreen.kt
│   │   │   │   │                   │   │   └── VersionAndProjectCard.kt  # R5 新增
│   │   │   │   │                   │   ├── shell/
│   │   │   │   │                   │   │   ├── AppCommand.kt
│   │   │   │   │                   │   │   ├── AppErrorBanner.kt
│   │   │   │   │                   │   │   ├── AppleAlert.kt
│   │   │   │   │                   │   │   ├── AppleSheet.kt
│   │   │   │   │                   │   │   ├── AppRoute.kt
│   │   │   │   │                   │   │   ├── AppSidebar.kt
│   │   │   │   │                   │   │   ├── AuthenticatedAppShell.kt
│   │   │   │   │                   │   │   ├── BottomBarClearance.kt
│   │   │   │   │                   │   │   ├── CompactAppTopBar.kt
│   │   │   │   │                   │   │   ├── CompactBottomNavigation.kt
│   │   │   │   │                   │   │   ├── CompactDockBackdrop.kt
│   │   │   │   │                   │   │   ├── CompactTabItems.kt  # R5 新增
│   │   │   │   │                   │   │   ├── DesktopWindowChrome.kt
│   │   │   │   │                   │   │   ├── DockPhysics.kt
│   │   │   │   │                   │   │   ├── FlClashGlyphs.kt
│   │   │   │   │                   │   │   ├── FloatingActionPill.kt
│   │   │   │   │                   │   │   ├── FloatingDock.kt  # R5 新增
│   │   │   │   │                   │   │   ├── FrostedChromeSurface.kt
│   │   │   │   │                   │   │   ├── HomeSyncItems.kt
│   │   │   │   │                   │   │   ├── LiquidGlassPane.kt
│   │   │   │   │                   │   │   ├── LiquidGlassPlatform.kt
│   │   │   │   │                   │   │   ├── LiquidGlassStyle.kt
│   │   │   │   │                   │   │   ├── MobileRemoteAgent.kt
│   │   │   │   │                   │   │   ├── NativeHostState.kt
│   │   │   │   │                   │   │   ├── NativeSheetPresenter.kt
│   │   │   │   │                   │   │   ├── NativeShell.kt
│   │   │   │   │                   │   │   ├── NewMigrationUiProbe.kt
│   │   │   │   │                   │   │   ├── PageSearch.kt
│   │   │   │   │                   │   │   ├── PointerScreenPosition.kt
│   │   │   │   │                   │   │   ├── ShellActions.kt
│   │   │   │   │                   │   │   ├── ShellData.kt
│   │   │   │   │                   │   │   ├── ShellDestinations.kt
│   │   │   │   │                   │   │   ├── ShellGating.kt
│   │   │   │   │                   │   │   ├── ShellLayout.kt
│   │   │   │   │                   │   │   ├── ShellNavigator.kt
│   │   │   │   │                   │   │   ├── ShellOverlays.kt
│   │   │   │   │                   │   │   ├── ShellPageScaffold.kt
│   │   │   │   │                   │   │   ├── ShellRefresher.kt
│   │   │   │   │                   │   │   ├── ShellUi.kt
│   │   │   │   │                   │   │   ├── SyncStatusDialogs.kt  # R5 新增
│   │   │   │   │                   │   │   ├── SystemBarInsets.kt
│   │   │   │   │                   │   │   ├── TopBarActions.kt  # R5 新增
│   │   │   │   │                   │   │   ├── TopBarClearance.kt
│   │   │   │   │                   │   │   └── TopScrollContainers.kt
│   │   │   │   │                   │   ├── theme/
│   │   │   │   │                   │   │   ├── ExpressiveSurfaces.kt
│   │   │   │   │                   │   │   ├── ExpressiveTokens.kt
│   │   │   │   │                   │   │   ├── MonetColorScience.kt
│   │   │   │   │                   │   │   ├── MonetPalettes.kt
│   │   │   │   │                   │   │   ├── MonetSemantics.kt
│   │   │   │   │                   │   │   ├── PublicDataActivityPalette.kt
│   │   │   │   │                   │   │   ├── ThemeMode.kt
│   │   │   │   │                   │   │   └── ThemeResolution.kt
│   │   │   │   │                   │   └── widget/
│   │   │   │   │                   │       ├── CourseWidgetModel.kt
│   │   │   │   │                   │       ├── CourseWidgetSnapshot.kt
│   │   │   │   │                   │       └── CourseWidgetStore.kt
│   │   │   │   │                   ├── files/
│   │   │   │   │                   │   ├── DirectoryGateway.kt
│   │   │   │   │                   │   ├── FileDropTarget.kt
│   │   │   │   │                   │   └── FileGateway.kt
│   │   │   │   │                   ├── hotfix/
│   │   │   │   │                   │   └── AcademicRules.kt
│   │   │   │   │                   ├── logging/
│   │   │   │   │                   │   ├── AppLog.kt
│   │   │   │   │                   │   └── SyncTiming.kt
│   │   │   │   │                   ├── media/
│   │   │   │   │                   │   ├── AacSampleNormalizer.kt
│   │   │   │   │                   │   ├── TsToMp4Remuxer.kt
│   │   │   │   │                   │   ├── VideoCompositor.kt
│   │   │   │   │                   │   └── WorkFiles.kt
│   │   │   │   │                   ├── network/
│   │   │   │   │                   │   ├── HostRequestPolicy.kt
│   │   │   │   │                   │   ├── KtorSchoolHttpTransport.kt
│   │   │   │   │                   │   ├── ParseOffMain.kt
│   │   │   │   │                   │   ├── SchoolEndpoints.kt
│   │   │   │   │                   │   ├── SchoolHttpTransport.kt
│   │   │   │   │                   │   ├── SchoolIntermediate.kt
│   │   │   │   │                   │   └── SchoolResponseClassifier.kt
│   │   │   │   │                   ├── presentation/
│   │   │   │   │                   │   └── course/
│   │   │   │   │                   │       └── CourseCategoryPalette.kt
│   │   │   │   │                   ├── runtime/
│   │   │   │   │                   │   ├── AccountCourseWidgetPublisher.kt
│   │   │   │   │                   │   ├── AccountRefresher.kt
│   │   │   │   │                   │   ├── AccountSchoolTransport.kt
│   │   │   │   │                   │   ├── AccountSession.kt
│   │   │   │   │                   │   ├── AccountSyncTasks.kt
│   │   │   │   │                   │   ├── AccountWork.kt
│   │   │   │   │                   │   ├── AppRuntime.kt
│   │   │   │   │                   │   ├── ForumLaunchStore.kt  # F2 桥接 新增
│   │   │   │   │                   │   ├── ForumRuntime.kt  # F2 新增
│   │   │   │   │                   │   ├── LoginAccountBinding.kt
│   │   │   │   │                   │   ├── LoginRuntimeContext.kt
│   │   │   │   │                   │   ├── RefreshSessionProbe.kt
│   │   │   │   │                   │   └── RuntimeHostServices.kt
│   │   │   │   │                   ├── security/
│   │   │   │   │                   │   ├── AccountSecurityStore.kt
│   │   │   │   │                   │   ├── CredentialPayloadCodec.kt
│   │   │   │   │                   │   └── CredentialVault.kt
│   │   │   │   │                   ├── sync/
│   │   │   │   │                   │   ├── AppDataGraph.kt
│   │   │   │   │                   │   ├── AppRefreshCoordinator.kt
│   │   │   │   │                   │   ├── AppRefreshModels.kt
│   │   │   │   │                   │   ├── AppRefreshSources.kt
│   │   │   │   │                   │   └── SessionRefreshCoordinator.kt  # R6 可选 迁入
│   │   │   │   │                   ├── system/
│   │   │   │   │                   │   └── PlatformFontScale.kt
│   │   │   │   │                   ├── update/
│   │   │   │   │                   │   ├── AndroidHotfixAsset.kt
│   │   │   │   │                   │   ├── AppUpdateChecker.kt
│   │   │   │   │                   │   ├── AppUpdateCoordinator.kt
│   │   │   │   │                   │   ├── BundledChangelog.kt
│   │   │   │   │                   │   ├── PackageBuildId.kt
│   │   │   │   │                   │   └── ReleaseNotesMarkdown.kt
│   │   │   │   │                   ├── util/
│   │   │   │   │                   │   ├── JsonEscape.kt
│   │   │   │   │                   │   └── SchoolRichText.kt
│   │   │   │   │                   ├── webview/
│   │   │   │   │                   │   ├── SchoolWebView.kt
│   │   │   │   │                   │   └── WebPageModels.kt
│   │   │   │   │                   ├── AccessibilityPresentation.kt
│   │   │   │   │                   ├── App.kt
│   │   │   │   │                   ├── AppForegroundRefreshPolicy.kt
│   │   │   │   │                   ├── AuthenticatedSession.kt
│   │   │   │   │                   ├── CacheStorageFailureScreen.kt
│   │   │   │   │                   ├── CredentialKeyboardAvoidance.kt
│   │   │   │   │                   ├── LandingContent.kt
│   │   │   │   │                   ├── LoginBackdrop.kt  # R5 新增
│   │   │   │   │                   ├── LoginCaptcha.kt  # R5 新增
│   │   │   │   │                   ├── LoginCredentials.kt  # R5 新增
│   │   │   │   │                   ├── LoginFieldPlatform.kt
│   │   │   │   │                   ├── LoginScreen.kt
│   │   │   │   │                   ├── NativeSessionHandoff.kt
│   │   │   │   │                   ├── Platform.kt
│   │   │   │   │                   ├── SmartPlatformPolicy.kt
│   │   │   │   │                   ├── ThemePlatform.kt
│   │   │   │   │                   └── WindowMaterial.kt
│   │   │   │   └── sqldelight/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── shared/
│   │   │   │                       └── cache/
│   │   │   │                           └── db/
│   │   │   │                               ├── 1.sqm
│   │   │   │                               ├── 2.sqm
│   │   │   │                               ├── 3.sqm
│   │   │   │                               ├── 4.sqm
│   │   │   │                               └── Cache.sq
│   │   │   ├── commonTest/
│   │   │   │   └── kotlin/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── shared/
│   │   │   │                       ├── auth/
│   │   │   │                       │   ├── AutomaticLoginCoordinatorTest.kt
│   │   │   │                       │   ├── CaptchaRecognizerTest.kt
│   │   │   │                       │   ├── LoginHtmlParserTest.kt
│   │   │   │                       │   ├── LoginModelsTest.kt
│   │   │   │                       │   ├── SchoolLoginProtocolTest.kt
│   │   │   │                       │   ├── SchoolSessionRecoveryTest.kt
│   │   │   │                       │   └── SsoSm2Test.kt
│   │   │   │                       ├── data/
│   │   │   │                       │   ├── classroom/
│   │   │   │                       │   │   ├── ClassroomJsonParserTest.kt
│   │   │   │                       │   │   └── ClassroomRemoteDataSourceTest.kt
│   │   │   │                       │   ├── classroomoccupancy/
│   │   │   │                       │   │   ├── ClassroomOccupancyHtmlParserTest.kt
│   │   │   │                       │   │   └── ClassroomOccupancyRemoteDataSourceTest.kt
│   │   │   │                       │   ├── course/
│   │   │   │                       │   │   ├── CourseScheduleHtmlParserTest.kt
│   │   │   │                       │   │   ├── CourseScheduleRemoteDataSourceTest.kt
│   │   │   │                       │   │   └── CourseScheduleRepositoryTest.kt
│   │   │   │                       │   ├── courseware/
│   │   │   │                       │   │   ├── CoursewareCacheCodecTest.kt
│   │   │   │                       │   │   ├── CoursewareJsonParserTest.kt
│   │   │   │                       │   │   ├── CoursewarePlaybackTest.kt
│   │   │   │                       │   │   ├── CoursewareRemoteDataSourceTest.kt
│   │   │   │                       │   │   ├── CoursewareRepositoryTest.kt
│   │   │   │                       │   │   ├── CoursewareTeachingCalendarHtmlParserTest.kt
│   │   │   │                       │   │   ├── HlsParallelDownloadTest.kt
│   │   │   │                       │   │   └── HlsRetryTest.kt
│   │   │   │                       │   ├── exam/
│   │   │   │                       │   │   ├── ExamScheduleHtmlParserTest.kt
│   │   │   │                       │   │   ├── ExamScheduleRemoteDataSourceTest.kt
│   │   │   │                       │   │   └── ExamScheduleRepositoryTest.kt
│   │   │   │                       │   ├── forum/
│   │   │   │                       │   │   ├── FlarumMapperTest.kt  # F2 新增
│   │   │   │                       │   │   ├── ForumPaginationTest.kt  # F2 新增
│   │   │   │                       │   │   └── ForumPostParserTest.kt  # F3 新增
│   │   │   │                       │   ├── grade/
│   │   │   │                       │   │   ├── GradeHtmlParserTest.kt
│   │   │   │                       │   │   ├── GradeRemoteDataSourceTest.kt
│   │   │   │                       │   │   ├── GradeRepositoryTest.kt
│   │   │   │                       │   │   ├── TrainingProgramHtmlParserTest.kt
│   │   │   │                       │   │   └── TrainingProgramRemoteDataSourceTest.kt
│   │   │   │                       │   ├── home/
│   │   │   │                       │   │   ├── GradeSemanticEqualityTest.kt
│   │   │   │                       │   │   ├── HomeChangeFeedCodecTest.kt
│   │   │   │                       │   │   ├── HomeStatusJsonParserTest.kt
│   │   │   │                       │   │   ├── HomeStatusRemoteDataSourceTest.kt
│   │   │   │                       │   │   ├── HomeStatusRepositoryTest.kt
│   │   │   │                       │   │   ├── HomeworkChangeRecorderTest.kt
│   │   │   │                       │   │   └── PhyVlabChangeRecorderTest.kt
│   │   │   │                       │   ├── homework/
│   │   │   │                       │   │   ├── HomeworkJsonParserTest.kt
│   │   │   │                       │   │   ├── HomeworkRemoteDataSourceTest.kt
│   │   │   │                       │   │   ├── HomeworkRepositoryTest.kt
│   │   │   │                       │   │   ├── HomeworkSubmissionHtmlParserTest.kt
│   │   │   │                       │   │   ├── SmartPlatformEndpointTest.kt
│   │   │   │                       │   │   └── SmartPlatformFallbackTest.kt
│   │   │   │                       │   ├── library/
│   │   │   │                       │   │   ├── LibraryLoginProtocolTest.kt
│   │   │   │                       │   │   └── LibraryRemoteDataSourceTest.kt
│   │   │   │                       │   ├── libraryseat/
│   │   │   │                       │   │   ├── LibrarySeatCheckInTest.kt
│   │   │   │                       │   │   ├── LibrarySeatProtocolTest.kt
│   │   │   │                       │   │   ├── LibrarySeatRuleDegradationTest.kt
│   │   │   │                       │   │   ├── LibrarySeatRuleProtocolTest.kt
│   │   │   │                       │   │   ├── LibrarySeatRuleRemoteTest.kt
│   │   │   │                       │   │   └── LibrarySeatRuleRepositoryTest.kt
│   │   │   │                       │   ├── mailbox/
│   │   │   │                       │   │   ├── MailboxJsonParserTest.kt
│   │   │   │                       │   │   └── MailboxRemoteDataSourceTest.kt
│   │   │   │                       │   ├── otherfunction/
│   │   │   │                       │   │   └── OtherFunctionRemoteDataSourceTest.kt
│   │   │   │                       │   └── phyvlab/
│   │   │   │                       │       ├── PhyVlabCacheCodecTest.kt
│   │   │   │                       │       ├── PhyVlabHtmlParserTest.kt
│   │   │   │                       │       ├── PhyVlabRemoteDataSourceTest.kt
│   │   │   │                       │       └── PhyVlabSessionProtocolTest.kt
│   │   │   │                       ├── domain/
│   │   │   │                       │   ├── assignment/
│   │   │   │                       │   │   └── AssignmentGradeTest.kt
│   │   │   │                       │   ├── calendar/
│   │   │   │                       │   │   ├── AcademicCalendarExportTest.kt
│   │   │   │                       │   │   ├── ManagedCourseCalendarReconciliationTest.kt
│   │   │   │                       │   │   └── SelectionScheduleJsonExportTest.kt
│   │   │   │                       │   ├── change/
│   │   │   │                       │   │   └── DataChangeTest.kt
│   │   │   │                       │   ├── classroomoccupancy/
│   │   │   │                       │   │   └── AcademicWeekSlotTest.kt
│   │   │   │                       │   ├── course/
│   │   │   │                       │   │   ├── CourseDisplayTest.kt
│   │   │   │                       │   │   ├── CourseRulesTest.kt
│   │   │   │                       │   │   └── StaggeredClassTimeTest.kt
│   │   │   │                       │   ├── courseware/
│   │   │   │                       │   │   └── CoursewareRulesTest.kt
│   │   │   │                       │   ├── exam/
│   │   │   │                       │   │   └── ExamTimeZoneTest.kt
│   │   │   │                       │   ├── forum/
│   │   │   │                       │   │   ├── ForumAccessTest.kt  # F0 新增
│   │   │   │                       │   │   ├── ForumLinkPolicyTest.kt  # F0 新增
│   │   │   │                       │   │   └── ForumSearchIntentTest.kt  # F0 新增
│   │   │   │                       │   ├── grade/
│   │   │   │                       │   │   ├── GradeRulesTest.kt
│   │   │   │                       │   │   └── GradeSelectionTest.kt
│   │   │   │                       │   ├── home/
│   │   │   │                       │   │   ├── HomeAgendaTest.kt
│   │   │   │                       │   │   ├── HomeChangeFieldTest.kt
│   │   │   │                       │   │   ├── HomeNowSessionTest.kt
│   │   │   │                       │   │   └── HomeStatusTest.kt
│   │   │   │                       │   ├── homework/
│   │   │   │                       │   │   ├── HomeworkRulesTest.kt
│   │   │   │                       │   │   └── ManualAssignmentTest.kt
│   │   │   │                       │   └── time/
│   │   │   │                       │       ├── AssignmentTimeTextTest.kt
│   │   │   │                       │       ├── DeadlineTextTest.kt
│   │   │   │                       │       └── SchoolTimeTest.kt
│   │   │   │                       ├── feature/
│   │   │   │                       │   ├── assignment/
│   │   │   │                       │   │   ├── AssignmentCompletionFilterTest.kt
│   │   │   │                       │   │   ├── AssignmentCompletionStoreTest.kt
│   │   │   │                       │   │   ├── AssignmentMarkdownTest.kt
│   │   │   │                       │   │   ├── DeadlineDateFilterTest.kt
│   │   │   │                       │   │   ├── ManualAssignmentFormTest.kt
│   │   │   │                       │   │   └── PageSearchTest.kt
│   │   │   │                       │   ├── calendar/
│   │   │   │                       │   │   └── CalendarExportPresentationTest.kt
│   │   │   │                       │   ├── classroom/
│   │   │   │                       │   │   └── ClassroomScreenModelTest.kt
│   │   │   │                       │   ├── classroomoccupancy/
│   │   │   │                       │   │   ├── ClassroomOccupancyNowTest.kt
│   │   │   │                       │   │   ├── ClassroomOccupancyPerfTest.kt
│   │   │   │                       │   │   ├── ClassroomOccupancyScreenModelTest.kt
│   │   │   │                       │   │   ├── ClassroomPeopleIntegrationTest.kt
│   │   │   │                       │   │   └── ClassroomPeopleTest.kt
│   │   │   │                       │   ├── common/
│   │   │   │                       │   │   └── FocusVisibleTrackerTest.kt
│   │   │   │                       │   ├── course/
│   │   │   │                       │   │   ├── AcademicWeeksCacheTest.kt
│   │   │   │                       │   │   ├── CourseScheduleScreenModelTest.kt
│   │   │   │                       │   │   ├── CourseWeekNavigationGroupTest.kt
│   │   │   │                       │   │   └── ScheduleEventMergeTest.kt
│   │   │   │                       │   ├── courseware/
│   │   │   │                       │   │   ├── player/
│   │   │   │                       │   │   │   ├── PlaybackGestureArbitrationTest.kt
│   │   │   │                       │   │   │   ├── PlaybackMediaGateTest.kt
│   │   │   │                       │   │   │   └── PlaybackPlayerControllerTest.kt
│   │   │   │                       │   │   ├── CoursewareScreenModelTest.kt
│   │   │   │                       │   │   ├── CoursewareSizeFormatTest.kt
│   │   │   │                       │   │   ├── DownloadSpeedMeterTest.kt
│   │   │   │                       │   │   ├── PlaybackPreviewTest.kt
│   │   │   │                       │   │   └── PlaybackRecordingTasksUiTest.kt
│   │   │   │                       │   ├── exam/
│   │   │   │                       │   │   └── ExamScheduleScreenModelTest.kt
│   │   │   │                       │   ├── forum/
│   │   │   │                       │   │   └── ForumScreenModelTest.kt  # F2 新增
│   │   │   │                       │   ├── grade/
│   │   │   │                       │   │   ├── GradeScreenModelTest.kt
│   │   │   │                       │   │   └── GradeScreenNavigationTest.kt
│   │   │   │                       │   ├── home/
│   │   │   │                       │   │   ├── CampusCardDestinationTest.kt
│   │   │   │                       │   │   ├── DecorativeRingProgressTest.kt
│   │   │   │                       │   │   ├── FlowerQuotesTest.kt
│   │   │   │                       │   │   ├── FlowerQuotesV3Test.kt
│   │   │   │                       │   │   ├── HomeAgendaTimeZoneTest.kt
│   │   │   │                       │   │   ├── HomeAgendaWeekFollowTest.kt
│   │   │   │                       │   │   ├── HomeAssignmentRemindersTest.kt
│   │   │   │                       │   │   ├── HomeBookReturnTest.kt
│   │   │   │                       │   │   ├── HomeDiscountAgendaTest.kt
│   │   │   │                       │   │   ├── HomeDueSoonSummaryTest.kt
│   │   │   │                       │   │   ├── HomeIdleQuotesTest.kt
│   │   │   │                       │   │   ├── HomeIdleStatusTest.kt
│   │   │   │                       │   │   ├── HomeManualAssignmentTest.kt
│   │   │   │                       │   │   ├── HomeScheduleTest.kt
│   │   │   │                       │   │   ├── HomeScreenModelTest.kt
│   │   │   │                       │   │   ├── HomeSyncStatusTest.kt
│   │   │   │                       │   │   ├── HomeWaveBTest.kt
│   │   │   │                       │   │   ├── HomeWeekAgendaLayoutTest.kt
│   │   │   │                       │   │   ├── LiveActivityPlanTest.kt
│   │   │   │                       │   │   ├── LiveActivityTargetTest.kt
│   │   │   │                       │   │   ├── PetalSpinPulseTest.kt
│   │   │   │                       │   │   └── QrCodeImageTest.kt
│   │   │   │                       │   ├── homework/
│   │   │   │                       │   │   └── HomeworkScreenModelTest.kt
│   │   │   │                       │   ├── library/
│   │   │   │                       │   │   └── LibraryModelTest.kt
│   │   │   │                       │   ├── libraryseat/
│   │   │   │                       │   │   ├── LibrarySeatBookingLabelTest.kt
│   │   │   │                       │   │   ├── LibrarySeatModelTest.kt
│   │   │   │                       │   │   └── LibrarySeatRulePanelModelTest.kt
│   │   │   │                       │   ├── mailbox/
│   │   │   │                       │   │   ├── MailAttachmentPreviewTest.kt
│   │   │   │                       │   │   └── MailboxScreenModelTest.kt
│   │   │   │                       │   ├── more/
│   │   │   │                       │   │   └── ApplicationLayoutTest.kt  # R3a 迁入
│   │   │   │                       │   ├── otherfunction/
│   │   │   │                       │   │   └── OtherFunctionScreenModelTest.kt
│   │   │   │                       │   ├── phydemo/
│   │   │   │                       │   │   └── PhysicsDemoTest.kt
│   │   │   │                       │   ├── physicslab/
│   │   │   │                       │   │   └── PhysicsLabTest.kt
│   │   │   │                       │   ├── phyvlab/
│   │   │   │                       │   │   ├── PhyVlabActivityOrderTest.kt
│   │   │   │                       │   │   ├── PhyVlabActivityStatusTest.kt
│   │   │   │                       │   │   ├── PhyVlabCaptchaHtmlTest.kt
│   │   │   │                       │   │   ├── PhyVlabEnrollmentTest.kt
│   │   │   │                       │   │   └── PhyVlabScreenModelTest.kt
│   │   │   │                       │   ├── publicdata/
│   │   │   │                       │   │   ├── PublicDataActivityTest.kt
│   │   │   │                       │   │   ├── PublicDataAnnouncementsTest.kt
│   │   │   │                       │   │   ├── PublicDataContractTest.kt
│   │   │   │                       │   │   └── PublicDataStatusTest.kt
│   │   │   │                       │   ├── scroll/
│   │   │   │                       │   │   ├── DesktopTouchScrollTest.kt
│   │   │   │                       │   │   └── DesktopWheelPagerTest.kt
│   │   │   │                       │   ├── settings/
│   │   │   │                       │   │   ├── AppearancePaletteSelectionTest.kt
│   │   │   │                       │   │   ├── AppUpdateDownloadUiTest.kt
│   │   │   │                       │   │   ├── PreviewCardContrastTest.kt
│   │   │   │                       │   │   ├── SettingsScreenModelTest.kt
│   │   │   │                       │   │   └── SettingsUninstallTest.kt
│   │   │   │                       │   ├── shell/
│   │   │   │                       │   │   ├── AppCommandBusTest.kt
│   │   │   │                       │   │   ├── DestinationBottomClearanceTest.kt
│   │   │   │                       │   │   ├── ExistingRouteContractTest.kt  # R0 新增
│   │   │   │                       │   │   ├── FlClashDockPhysicsAndStyleTest.kt
│   │   │   │                       │   │   ├── NewMigrationNavigationTest.kt
│   │   │   │                       │   │   ├── PhyVlabAutoSyncTest.kt
│   │   │   │                       │   │   ├── PhyVlabExternalUrlTest.kt
│   │   │   │                       │   │   └── VisualTopScrollOffsetTest.kt
│   │   │   │                       │   ├── theme/
│   │   │   │                       │   │   ├── ExpressiveSurfacesTest.kt
│   │   │   │                       │   │   ├── MonetColorScienceTest.kt
│   │   │   │                       │   │   ├── MonetPalettesTest.kt
│   │   │   │                       │   │   ├── MonetSemanticsCacheTest.kt
│   │   │   │                       │   │   ├── MonetSemanticsTest.kt
│   │   │   │                       │   │   ├── MonetVariantTest.kt
│   │   │   │                       │   │   └── PublicDataActivityThemeTest.kt
│   │   │   │                       │   ├── widget/
│   │   │   │                       │   │   ├── CourseWidgetModelTest.kt
│   │   │   │                       │   │   └── CourseWidgetSnapshotTest.kt
│   │   │   │                       │   └── WaveETokensTest.kt
│   │   │   │                       ├── files/
│   │   │   │                       │   ├── DirectoryGatewayTest.kt
│   │   │   │                       │   └── FileGatewayTest.kt
│   │   │   │                       ├── logging/
│   │   │   │                       │   └── SyncTimingTest.kt
│   │   │   │                       ├── media/
│   │   │   │                       │   └── IndexedSampleCursorDrainTest.kt
│   │   │   │                       ├── network/
│   │   │   │                       │   ├── SchoolHttpResponseSessionDetectionTest.kt
│   │   │   │                       │   ├── SchoolHttpTransportTest.kt
│   │   │   │                       │   └── SchoolResponseClassifierTest.kt
│   │   │   │                       ├── runtime/
│   │   │   │                       │   └── ForumLaunchStoreTest.kt  # F2 桥接 新增
│   │   │   │                       ├── security/
│   │   │   │                       │   ├── AccountSecurityCoordinatorTest.kt
│   │   │   │                       │   └── CredentialPayloadCodecTest.kt
│   │   │   │                       ├── sync/
│   │   │   │                       │   └── SessionRefreshCoordinatorTest.kt  # R6 可选 迁入
│   │   │   │                       ├── system/
│   │   │   │                       │   └── PlatformFontScaleTest.kt
│   │   │   │                       ├── update/
│   │   │   │                       │   ├── AndroidHotfixAssetTest.kt
│   │   │   │                       │   ├── AppUpdateCheckerTest.kt
│   │   │   │                       │   ├── AppUpdateCoordinatorTest.kt
│   │   │   │                       │   ├── BundledChangelogTest.kt
│   │   │   │                       │   ├── ReleaseNotesMarkdownTest.kt
│   │   │   │                       │   ├── UpdateSourceTest.kt
│   │   │   │                       │   └── WindowsReleaseAssetsTest.kt
│   │   │   │                       ├── util/
│   │   │   │                       │   └── SchoolRichTextTest.kt
│   │   │   │                       ├── webview/
│   │   │   │                       │   └── WebPageModelsTest.kt
│   │   │   │                       ├── AccessibilityPresentationTest.kt
│   │   │   │                       ├── AppForegroundRefreshPolicyTest.kt
│   │   │   │                       ├── AuthenticatedSessionRouteTest.kt
│   │   │   │                       ├── IndependentAccountNativeRouteTest.kt
│   │   │   │                       ├── LandingContentTest.kt
│   │   │   │                       ├── NativeSessionHandoffTest.kt
│   │   │   │                       ├── NativeShellBridgeTest.kt
│   │   │   │                       └── SmartPlatformPolicyTest.kt
│   │   │   ├── desktopMain/
│   │   │   │   ├── kotlin/
│   │   │   │   │   └── team/
│   │   │   │   │       └── bjtuss/
│   │   │   │   │           └── bjtuselfservice/
│   │   │   │   │               └── shared/
│   │   │   │   │                   ├── agent/
│   │   │   │   │                   │   ├── host/
│   │   │   │   │                   │   │   ├── RefreshHosts.kt
│   │   │   │   │                   │   │   └── RefreshIpc.kt
│   │   │   │   │                   │   ├── AgentCacheUpdate.kt
│   │   │   │   │                   │   ├── AgentCitel.kt
│   │   │   │   │                   │   ├── AgentCli.kt
│   │   │   │   │                   │   ├── AgentHomework.kt
│   │   │   │   │                   │   ├── DesktopAgentIntegration.kt
│   │   │   │   │                   │   ├── MacAppTrash.kt
│   │   │   │   │                   │   └── MacUninstallCleaner.kt
│   │   │   │   │                   ├── auth/
│   │   │   │   │                   │   └── SecureRandomBytes.desktop.kt
│   │   │   │   │                   ├── cache/
│   │   │   │   │                   │   ├── DesktopCacheStore.kt
│   │   │   │   │                   │   └── JvmAesCacheValueProtector.kt
│   │   │   │   │                   ├── cleanup/
│   │   │   │   │                   │   ├── CleanupPlatform.desktop.kt
│   │   │   │   │                   │   ├── StorageContainers.desktop.kt
│   │   │   │   │                   │   └── StoragePaths.desktop.kt
│   │   │   │   │                   ├── data/
│   │   │   │   │                   │   ├── classroom/
│   │   │   │   │                   │   │   └── ClassroomPlatform.desktop.kt
│   │   │   │   │                   │   ├── courseware/
│   │   │   │   │                   │   │   └── HlsSegmentSource.desktop.kt
│   │   │   │   │                   │   └── forum/
│   │   │   │   │                   │       └── ForumEngine.desktop.kt  # F2 新增
│   │   │   │   │                   ├── feature/
│   │   │   │   │                   │   ├── components/
│   │   │   │   │                   │   │   ├── input/
│   │   │   │   │                   │   │   │   └── AppleMenuPicker.desktop.kt  # R6 迁入
│   │   │   │   │                   │   │   └── scroll/
│   │   │   │   │                   │   │       └── AssignmentScrollToTopButton.kt  # R6 迁入
│   │   │   │   │                   │   ├── course/
│   │   │   │   │                   │   │   ├── CourseWeekNavigation.desktop.kt
│   │   │   │   │                   │   │   └── IosNativeDatePicker.desktop.kt
│   │   │   │   │                   │   ├── courseware/
│   │   │   │   │                   │   │   ├── player/
│   │   │   │   │                   │   │   │   ├── PlaybackGestureSystem.desktop.kt
│   │   │   │   │                   │   │   │   └── PlaybackPlayerPlatform.desktop.kt
│   │   │   │   │                   │   │   ├── PlaybackPlayerHost.desktop.kt
│   │   │   │   │                   │   │   ├── PlaybackPreview.desktop.kt
│   │   │   │   │                   │   │   └── PlaybackSavedFileActions.desktop.kt
│   │   │   │   │                   │   ├── home/
│   │   │   │   │                   │   │   ├── CampusAppLauncher.desktop.kt
│   │   │   │   │                   │   │   ├── LiveActivityButton.desktop.kt
│   │   │   │   │                   │   │   └── QrCodeScan.desktop.kt
│   │   │   │   │                   │   ├── phyvlab/
│   │   │   │   │                   │   │   └── PhyVlabCaptchaWeb.desktop.kt
│   │   │   │   │                   │   ├── settings/
│   │   │   │   │                   │   │   ├── AppLocalDataCleaner.desktop.kt
│   │   │   │   │                   │   │   └── PasswordQr.desktop.kt
│   │   │   │   │                   │   ├── shell/
│   │   │   │   │                   │   │   ├── LiquidGlassPlatform.desktop.kt
│   │   │   │   │                   │   │   └── PointerScreenPosition.desktop.kt
│   │   │   │   │                   │   └── widget/
│   │   │   │   │                   │       └── CourseWidgetStore.desktop.kt
│   │   │   │   │                   ├── files/
│   │   │   │   │                   │   ├── FileDropTarget.desktop.kt
│   │   │   │   │                   │   └── LocalFileRead.kt
│   │   │   │   │                   ├── logging/
│   │   │   │   │                   │   └── AppLog.desktop.kt
│   │   │   │   │                   ├── media/
│   │   │   │   │                   │   ├── MacProgressiveComposition.kt
│   │   │   │   │                   │   ├── PlaybackHelperProcess.kt
│   │   │   │   │                   │   ├── VideoCompositor.desktop.kt
│   │   │   │   │                   │   ├── WindowsIndexedTsInput.kt
│   │   │   │   │                   │   ├── WindowsPlaybackCompositor.kt
│   │   │   │   │                   │   └── WindowsProgressiveComposition.kt
│   │   │   │   │                   ├── network/
│   │   │   │   │                   │   ├── KtorEngine.desktop.kt
│   │   │   │   │                   │   └── LegacyGb18030Decoder.desktop.kt
│   │   │   │   │                   ├── security/
│   │   │   │   │                   │   ├── DesktopAccountSecurityStore.kt
│   │   │   │   │                   │   ├── MacOsKeychainCredentialVault.kt
│   │   │   │   │                   │   └── MacOsSecretBag.kt
│   │   │   │   │                   ├── system/
│   │   │   │   │                   │   ├── DesktopStartup.kt
│   │   │   │   │                   │   ├── DesktopWindowAppearance.kt
│   │   │   │   │                   │   ├── DesktopWindowLifecycle.kt
│   │   │   │   │                   │   ├── DesktopWindowMaterial.kt
│   │   │   │   │                   │   └── PlatformFontScale.desktop.kt
│   │   │   │   │                   ├── update/
│   │   │   │   │                   │   ├── DesktopInstallerDownloader.kt
│   │   │   │   │                   │   └── MacosAppUpdate.kt
│   │   │   │   │                   ├── webview/
│   │   │   │   │                   │   └── SchoolWebView.desktop.kt
│   │   │   │   │                   ├── DesktopAgentUiSmoke.kt
│   │   │   │   │                   ├── DesktopPlaybackUiHarness.kt
│   │   │   │   │                   ├── DesktopRemoteAgentSmoke.kt
│   │   │   │   │                   ├── DesktopScheduleEventsSmoke.kt
│   │   │   │   │                   ├── DesktopSyncStatusSmoke.kt
│   │   │   │   │                   ├── DesktopUpdateSourceSmoke.kt
│   │   │   │   │                   ├── LoginFieldPlatform.desktop.kt
│   │   │   │   │                   ├── Platform.desktop.kt
│   │   │   │   │                   ├── ThemePlatform.desktop.kt
│   │   │   │   │                   └── WindowMaterial.desktop.kt
│   │   │   │   └── resources/
│   │   │   │       └── playback/
│   │   │   │           ├── hls.js-LICENSE
│   │   │   │           └── hls.light.min.js
│   │   │   ├── desktopTest/
│   │   │   │   ├── javascript/
│   │   │   │   │   └── PlaybackWebPlayer.test.cjs
│   │   │   │   ├── kotlin/
│   │   │   │   │   └── team/
│   │   │   │   │       └── bjtuss/
│   │   │   │   │           └── bjtuselfservice/
│   │   │   │   │               └── shared/
│   │   │   │   │                   ├── agent/
│   │   │   │   │                   │   ├── host/
│   │   │   │   │                   │   │   └── RefreshIpcTest.kt
│   │   │   │   │                   │   ├── remote/
│   │   │   │   │                   │   │   ├── encrypted/
│   │   │   │   │                   │   │   │   ├── EncryptedPersonalSyncTest.kt
│   │   │   │   │                   │   │   │   └── LocalPersonalSyncTestService.kt
│   │   │   │   │                   │   │   ├── MobileRemoteAgentTest.kt
│   │   │   │   │                   │   │   ├── PairingFixture.kt
│   │   │   │   │                   │   │   ├── PasswordSyncTest.kt
│   │   │   │   │                   │   │   ├── RemoteAgentControllerTest.kt
│   │   │   │   │                   │   │   ├── RemoteAgentRunnerTest.kt
│   │   │   │   │                   │   │   ├── RemoteDeliverySafetyTest.kt
│   │   │   │   │                   │   │   ├── RemoteManualAssignmentSyncTest.kt
│   │   │   │   │                   │   │   ├── RemotePairingAccessTest.kt
│   │   │   │   │                   │   │   ├── RemotePairingInfoTest.kt
│   │   │   │   │                   │   │   ├── RemoteProtocolContractTest.kt
│   │   │   │   │                   │   │   ├── RemoteQueryTest.kt
│   │   │   │   │                   │   │   ├── RemoteSnapshotDeltaTest.kt
│   │   │   │   │                   │   │   ├── RemoteTrayPreferenceTest.kt
│   │   │   │   │                   │   │   └── RemoteUserStateSyncTest.kt
│   │   │   │   │                   │   ├── AgentAssignmentDetailTest.kt
│   │   │   │   │                   │   ├── AgentCacheUpdateTest.kt
│   │   │   │   │                   │   ├── AgentCitelTest.kt
│   │   │   │   │                   │   ├── AgentCommandTest.kt
│   │   │   │   │                   │   ├── AgentHomeworkTest.kt
│   │   │   │   │                   │   ├── AgentQueryContractTest.kt
│   │   │   │   │                   │   ├── AgentReadOnlyCacheTest.kt
│   │   │   │   │                   │   ├── DesktopAgentIntegrationTest.kt
│   │   │   │   │                   │   ├── LibrarySeatAgentCommandTest.kt
│   │   │   │   │                   │   └── MacUninstallCleanerTest.kt
│   │   │   │   │                   ├── cache/
│   │   │   │   │                   │   ├── AccountCacheCleanupTest.kt
│   │   │   │   │                   │   ├── CacheStoreTest.kt
│   │   │   │   │                   │   ├── JvmAesCacheValueProtectorTest.kt
│   │   │   │   │                   │   ├── ManualAssignmentMergeTest.kt
│   │   │   │   │                   │   └── ManualAssignmentModelTest.kt
│   │   │   │   │                   ├── cleanup/
│   │   │   │   │                   │   ├── AccountCleanupCoordinatorTest.kt
│   │   │   │   │                   │   ├── AccountCleanupDesktopRecoveryTest.kt
│   │   │   │   │                   │   ├── AccountCleanupPlaybackTest.kt
│   │   │   │   │                   │   ├── AccountCleanupRecoveryTest.kt
│   │   │   │   │                   │   └── StorageMaintenanceTest.kt
│   │   │   │   │                   ├── data/
│   │   │   │   │                   │   ├── course/
│   │   │   │   │                   │   │   └── CourseScheduleSelectionScheduleCacheTest.kt
│   │   │   │   │                   │   ├── forum/
│   │   │   │   │                   │   │   └── FlarumApiClientTest.kt  # F2 新增
│   │   │   │   │                   │   ├── home/
│   │   │   │   │                   │   │   ├── HomeChangeFeedRepositoryTest.kt
│   │   │   │   │                   │   │   ├── HomeStatusCacheTest.kt
│   │   │   │   │                   │   │   ├── IndependentAccountChangeFeedTest.kt
│   │   │   │   │                   │   │   └── IndependentAccountChangeFeedVisualTest.kt
│   │   │   │   │                   │   └── moodle/
│   │   │   │   │                   │       ├── MoodleSubmissionStatementTest.kt
│   │   │   │   │                   │       └── PhysicsStatementFixture.kt
│   │   │   │   │                   ├── diagnostics/
│   │   │   │   │                   │   ├── LiveCourseScheduleProbeTest.kt
│   │   │   │   │                   │   ├── LiveLibraryProbeTest.kt
│   │   │   │   │                   │   ├── LivePlaybackStreamsExportTest.kt
│   │   │   │   │                   │   └── LiveSmartPlaybackProbeTest.kt
│   │   │   │   │                   ├── feature/
│   │   │   │   │                   │   ├── assignment/
│   │   │   │   │                   │   │   ├── AssignmentCompletionPersistenceTest.kt
│   │   │   │   │                   │   │   ├── AssignmentCompletionUiTest.kt
│   │   │   │   │                   │   │   ├── AssignmentDetailPaneRenderTest.kt
│   │   │   │   │                   │   │   ├── AssignmentRoutingTest.kt
│   │   │   │   │                   │   │   ├── AssignmentScrollToTopTest.kt
│   │   │   │   │                   │   │   ├── AssignmentUploadUiTest.kt
│   │   │   │   │                   │   │   ├── DeadlineFilterVisualTest.kt
│   │   │   │   │                   │   │   ├── IndependentAssignmentScrollToTopTest.kt
│   │   │   │   │                   │   │   ├── ManualAssignmentUiTest.kt
│   │   │   │   │                   │   │   ├── WaveCRenderExportTest.kt
│   │   │   │   │                   │   │   └── WaveD1RenderTest.kt
│   │   │   │   │                   │   ├── changelog/
│   │   │   │   │                   │   │   └── ChangelogWorkspaceTest.kt
│   │   │   │   │                   │   ├── citel/
│   │   │   │   │                   │   │   ├── AggregateAssignmentVisualTest.kt
│   │   │   │   │                   │   │   ├── AggregatedAssignmentsTest.kt
│   │   │   │   │                   │   │   ├── AssignmentFilterPersistenceTest.kt
│   │   │   │   │                   │   │   ├── AssignmentRenderTest.kt
│   │   │   │   │                   │   │   ├── AssignmentVisualTest.kt
│   │   │   │   │                   │   │   ├── CitelFetchConcurrencyTest.kt
│   │   │   │   │                   │   │   ├── CitelProblemTest.kt
│   │   │   │   │                   │   │   ├── CitelProgrammingResultTest.kt
│   │   │   │   │                   │   │   ├── CitelProgrammingSubmissionTest.kt
│   │   │   │   │                   │   │   ├── CitelRenderTest.kt
│   │   │   │   │                   │   │   ├── CitelTest.kt
│   │   │   │   │                   │   │   ├── DuoBugFixVisualTest.kt
│   │   │   │   │                   │   │   ├── HomeAccountVisualTest.kt
│   │   │   │   │                   │   │   └── MoodleAssignmentTest.kt
│   │   │   │   │                   │   ├── classroomoccupancy/
│   │   │   │   │                   │   │   └── CurrentPeriodRenderTest.kt
│   │   │   │   │                   │   ├── common/
│   │   │   │   │                   │   │   ├── ExpressiveWorkspaceTest.kt
│   │   │   │   │                   │   │   └── FocusRingPointerInteractionTest.kt
│   │   │   │   │                   │   ├── course/
│   │   │   │   │                   │   │   ├── CourseDetailParityTest.kt  # R0 新增
│   │   │   │   │                   │   │   ├── CourseWeekCapsuleRenderTest.kt
│   │   │   │   │                   │   │   ├── CourseWeekNavigationDesktopTest.kt
│   │   │   │   │                   │   │   ├── MergedScheduleEventRenderTest.kt
│   │   │   │   │                   │   │   └── StaggeredClassTimeRenderTest.kt
│   │   │   │   │                   │   ├── courseware/
│   │   │   │   │                   │   │   ├── player/
│   │   │   │   │                   │   │   │   └── PlaybackPlayerRenderTest.kt
│   │   │   │   │                   │   │   ├── HlsSegmentCheckpointTest.kt
│   │   │   │   │                   │   │   ├── PlaybackInteractionTest.kt
│   │   │   │   │                   │   │   ├── PlaybackPlayerRequestTest.kt
│   │   │   │   │                   │   │   ├── PlaybackPreviewDiskCacheTest.kt
│   │   │   │   │                   │   │   ├── PlaybackSavedFileActionsTest.kt
│   │   │   │   │                   │   │   ├── PlaybackScreenModelTest.kt
│   │   │   │   │                   │   │   ├── PlaybackStreamCardRenderTest.kt
│   │   │   │   │                   │   │   ├── PlaybackTaskManagerTest.kt
│   │   │   │   │                   │   │   ├── RemainingTimeEstimatorTest.kt
│   │   │   │   │                   │   │   └── WindowsPlaybackPreviewTest.kt
│   │   │   │   │                   │   ├── exam/
│   │   │   │   │                   │   │   └── ExamDetailParityTest.kt  # R0 新增
│   │   │   │   │                   │   ├── forum/
│   │   │   │   │                   │   │   └── ForumEntryRenderTest.kt  # F1 新增
│   │   │   │   │                   │   ├── grade/
│   │   │   │   │                   │   │   ├── GradeCourseTypeFilterLayoutTest.kt
│   │   │   │   │                   │   │   └── GradeHeroAndPillRenderTest.kt
│   │   │   │   │                   │   ├── home/
│   │   │   │   │                   │   │   ├── legacyv204/
│   │   │   │   │                   │   │   │   └── LegacyFlowerQuoteParserV204.kt
│   │   │   │   │                   │   │   ├── CampusPaymentUiTest.kt
│   │   │   │   │                   │   │   ├── CourseRingRenderTest.kt
│   │   │   │   │                   │   │   ├── FlowerQuoteRepositorySyncTest.kt
│   │   │   │   │                   │   │   ├── FlowerQuoteRepositoryV3Test.kt
│   │   │   │   │                   │   │   ├── HomeAgendaLazyItemsRenderTest.kt
│   │   │   │   │                   │   │   ├── HomeAgendaPendingBadgeRenderTest.kt
│   │   │   │   │                   │   │   ├── HomeAssignmentRemindersUiTest.kt
│   │   │   │   │                   │   │   ├── HomeDiscountRemindersUiTest.kt
│   │   │   │   │                   │   │   ├── HomeDueSoonCardUiTest.kt
│   │   │   │   │                   │   │   ├── HomeDueSoonWidthTrackingTest.kt
│   │   │   │   │                   │   │   ├── HomeFlowerHostRenderTest.kt
│   │   │   │   │                   │   │   ├── HomeIdleQuotesRenderTest.kt
│   │   │   │   │                   │   │   ├── HomeLiveActivityPaperRenderTest.kt
│   │   │   │   │                   │   │   ├── HomeManualAssignmentNavigationUiTest.kt
│   │   │   │   │                   │   │   ├── HomeNowCardCompactWidthTest.kt
│   │   │   │   │                   │   │   └── LegacyFlowerQuoteV204CompatTest.kt
│   │   │   │   │                   │   ├── library/
│   │   │   │   │                   │   │   └── LibraryLiveTest.kt
│   │   │   │   │                   │   ├── libraryseat/
│   │   │   │   │                   │   │   ├── LibrarySeatDetailInteractionTest.kt
│   │   │   │   │                   │   │   ├── LibrarySeatFeedbackRenderTest.kt
│   │   │   │   │                   │   │   ├── LibrarySeatLiveTest.kt
│   │   │   │   │                   │   │   ├── LibrarySeatPickerRenderTest.kt
│   │   │   │   │                   │   │   ├── LibrarySeatReservationCacheSyncTest.kt
│   │   │   │   │                   │   │   ├── LibrarySeatRulePanelRenderTest.kt
│   │   │   │   │                   │   │   ├── LibrarySeatRulePanelUiTest.kt
│   │   │   │   │                   │   │   ├── LibrarySeatScreenRenderTest.kt
│   │   │   │   │                   │   │   └── LibrarySeatWorkspaceRegressionTest.kt
│   │   │   │   │                   │   ├── mailbox/
│   │   │   │   │                   │   │   └── MailAttachmentRenderTest.kt
│   │   │   │   │                   │   ├── more/
│   │   │   │   │                   │   │   ├── ApplicationLayoutPersistenceTest.kt  # R3a 迁入
│   │   │   │   │                   │   │   ├── MoreWorkspaceEditingRenderTest.kt  # R3a 迁入
│   │   │   │   │                   │   │   └── MoreWorkspaceGridRenderTest.kt  # R3a 迁入
│   │   │   │   │                   │   ├── phydemo/
│   │   │   │   │                   │   │   ├── PhysicsDemoLiveTest.kt
│   │   │   │   │                   │   │   └── PhysicsDemoModelTest.kt
│   │   │   │   │                   │   ├── physicslab/
│   │   │   │   │                   │   │   ├── PhysicsLabLiveTest.kt
│   │   │   │   │                   │   │   ├── PhysicsLabModelTest.kt
│   │   │   │   │                   │   │   ├── ScheduleEventsRenderTest.kt
│   │   │   │   │                   │   │   └── TwoWeekLabRenderTest.kt
│   │   │   │   │                   │   ├── phyvlab/
│   │   │   │   │                   │   │   ├── PhyVlabAccountModelTest.kt
│   │   │   │   │                   │   │   ├── PhyVlabCaptchaSheetDismissTest.kt
│   │   │   │   │                   │   │   └── PhyVlabSubmissionVisualTest.kt
│   │   │   │   │                   │   ├── presentation/
│   │   │   │   │                   │   │   ├── AccountPageStateModelTest.kt
│   │   │   │   │                   │   │   └── PresentationComposerTest.kt
│   │   │   │   │                   │   ├── publicdata/
│   │   │   │   │                   │   │   ├── PublicDataActivityPreviewUiTest.kt
│   │   │   │   │                   │   │   ├── PublicDataActivityRepositoryTest.kt
│   │   │   │   │                   │   │   ├── PublicDataActivityUiTest.kt
│   │   │   │   │                   │   │   ├── PublicDataSourceProductionUrlTest.kt
│   │   │   │   │                   │   │   ├── PublicDataSourceRepositoryTest.kt
│   │   │   │   │                   │   │   ├── PublicDataUiTest.kt
│   │   │   │   │                   │   │   └── PublicDataV3LiveE2ETest.kt
│   │   │   │   │                   │   ├── settings/
│   │   │   │   │                   │   │   ├── AgentPluginsRenderTest.kt
│   │   │   │   │                   │   │   ├── AppearanceLayoutTest.kt
│   │   │   │   │                   │   │   ├── FlowerQuotesSettingsRenderTest.kt
│   │   │   │   │                   │   │   ├── IndependentAccountGuideTest.kt
│   │   │   │   │                   │   │   ├── IndependentAccountGuideUiTest.kt
│   │   │   │   │                   │   │   ├── PreviewCardRenderTest.kt
│   │   │   │   │                   │   │   ├── SettingsGroupLayoutTest.kt
│   │   │   │   │                   │   │   ├── StorageUsageRenderTest.kt
│   │   │   │   │                   │   │   ├── StorageUsageSettingsTest.kt
│   │   │   │   │                   │   │   └── VersionAndProjectCardRenderTest.kt
│   │   │   │   │                   │   ├── shell/
│   │   │   │   │                   │   │   ├── AppleAlertTest.kt
│   │   │   │   │                   │   │   ├── AppSidebarCollapsedAlignmentTest.kt
│   │   │   │   │                   │   │   ├── AppSidebarMaterialTest.kt
│   │   │   │   │                   │   │   ├── AppSidebarRenderTest.kt
│   │   │   │   │                   │   │   ├── BottomUnderlapRenderTest.kt
│   │   │   │   │                   │   │   ├── DesktopWindowChromeMetricsTest.kt
│   │   │   │   │                   │   │   ├── ExistingEffectsParityTest.kt  # R0 新增
│   │   │   │   │                   │   │   ├── FlClashDockGlassRenderTest.kt
│   │   │   │   │                   │   │   ├── FloatingActionPillLifecycleTest.kt
│   │   │   │   │                   │   │   ├── FrostedChromeAndSidebarTest.kt
│   │   │   │   │                   │   │   ├── MacDesktopTopBarBandTest.kt
│   │   │   │   │                   │   │   ├── NativeNavigationBoundaryTest.kt
│   │   │   │   │                   │   │   ├── NativeSheetOwnershipTest.kt
│   │   │   │   │                   │   │   ├── RouteRegistryParityTest.kt  # R0 新增
│   │   │   │   │                   │   │   ├── TopScrollContainersTest.kt
│   │   │   │   │                   │   │   ├── WaveD2RenderTest.kt
│   │   │   │   │                   │   │   └── WaveERenderTest.kt
│   │   │   │   │                   │   ├── theme/
│   │   │   │   │                   │   │   ├── MonetPaletteRenderTest.kt
│   │   │   │   │                   │   │   └── ThemeResolutionDesktopTest.kt
│   │   │   │   │                   │   └── widget/
│   │   │   │   │                   │       └── AndroidWidgetPaletteTest.kt
│   │   │   │   │                   ├── files/
│   │   │   │   │                   │   └── DroppedFilesTest.kt
│   │   │   │   │                   ├── media/
│   │   │   │   │                   │   ├── AacSampleNormalizerTest.kt
│   │   │   │   │                   │   ├── CodecCandidatePolicyTest.kt
│   │   │   │   │                   │   ├── EncodedPartIndexTest.kt
│   │   │   │   │                   │   ├── FastMp4PartJoinerTest.kt
│   │   │   │   │                   │   ├── MacIndexedComposeErrorTest.kt
│   │   │   │   │                   │   ├── MacIndexedFullLessonHeadlessTest.kt
│   │   │   │   │                   │   ├── MacIndexedRealClipSmokeTest.kt
│   │   │   │   │                   │   ├── MacProgressiveCompositionTest.kt
│   │   │   │   │                   │   ├── MacVideoFrameHelperLifecycleTest.kt
│   │   │   │   │                   │   ├── PlaybackHelperProcessTest.kt
│   │   │   │   │                   │   ├── RemuxSampleProbeTest.kt
│   │   │   │   │                   │   ├── TsToMp4RemuxerTest.kt
│   │   │   │   │                   │   ├── WindowsIndexedTsInputTest.kt
│   │   │   │   │                   │   └── WindowsPlaybackCompositorTest.kt
│   │   │   │   │                   ├── network/
│   │   │   │   │                   │   ├── HostRequestGateTest.kt
│   │   │   │   │                   │   ├── KtorSchoolStreamingTest.kt
│   │   │   │   │                   │   ├── SchoolTlsTrustManagerTest.kt
│   │   │   │   │                   │   └── TransportConcurrencyTest.kt
│   │   │   │   │                   ├── packaging/
│   │   │   │   │                   │   ├── PackagingCiAsciiConfigTest.kt
│   │   │   │   │                   │   └── SecurityReleaseConfigTest.kt
│   │   │   │   │                   ├── runtime/
│   │   │   │   │                   │   ├── AccountCourseWidgetPublisherTest.kt
│   │   │   │   │                   │   ├── AccountWorkTest.kt
│   │   │   │   │                   │   ├── AppRuntimeTest.kt
│   │   │   │   │                   │   ├── DevicePublicDataSourceTest.kt
│   │   │   │   │                   │   ├── ForumRuntimeTest.kt  # F2 新增
│   │   │   │   │                   │   ├── OfflineIndependentSyncTest.kt
│   │   │   │   │                   │   ├── RefreshSessionProbeTest.kt
│   │   │   │   │                   │   └── RuntimeHostServicesTest.kt
│   │   │   │   │                   ├── security/
│   │   │   │   │                   │   ├── MacOsFullWipeIntegrationTest.kt
│   │   │   │   │                   │   ├── MacOsKeychainCredentialVaultTest.kt
│   │   │   │   │                   │   └── MacOsSecretBagTest.kt
│   │   │   │   │                   ├── sync/
│   │   │   │   │                   │   └── AppRefreshCoordinatorTest.kt
│   │   │   │   │                   ├── system/
│   │   │   │   │                   │   ├── DesktopStartupTest.kt
│   │   │   │   │                   │   ├── DesktopWindowAppearanceTest.kt
│   │   │   │   │                   │   ├── DesktopWindowLifecycleTest.kt
│   │   │   │   │                   │   └── DesktopWindowMaterialTest.kt
│   │   │   │   │                   ├── update/
│   │   │   │   │                   │   ├── DesktopInstallerDownloaderTest.kt
│   │   │   │   │                   │   └── MacosAppUpdateTest.kt
│   │   │   │   │                   ├── CacheStorageFailureRenderTest.kt
│   │   │   │   │                   ├── LoginFieldPlatformTest.kt
│   │   │   │   │                   ├── LoginScreenCompactHeightTest.kt
│   │   │   │   │                   └── LoginScreenRenderTest.kt
│   │   │   │   └── resources/
│   │   │   │       └── media/
│   │   │   │           ├── synthetic-0.ts
│   │   │   │           ├── synthetic-1.ts
│   │   │   │           └── synthetic-muxer.mp4
│   │   │   ├── iosMain/
│   │   │   │   ├── cinterop/
│   │   │   │   │   ├── UIKitSheetBridge.def
│   │   │   │   │   └── UIKitSheetBridge.h
│   │   │   │   └── kotlin/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── shared/
│   │   │   │                       ├── agent/
│   │   │   │                       │   ├── remote/
│   │   │   │                       │   │   └── RemoteAccountHash.iosMain.kt
│   │   │   │                       │   └── AgentIntegration.ios.kt
│   │   │   │                       ├── auth/
│   │   │   │                       │   └── SecureRandomBytes.ios.kt
│   │   │   │                       ├── calendar/
│   │   │   │                       │   └── IosSystemCalendarGateway.kt
│   │   │   │                       ├── cleanup/
│   │   │   │                       │   ├── CleanupPlatform.ios.kt
│   │   │   │                       │   ├── StorageContainers.ios.kt
│   │   │   │                       │   ├── StorageFiles.ios.kt
│   │   │   │                       │   └── StoragePaths.ios.kt
│   │   │   │                       ├── data/
│   │   │   │                       │   ├── classroom/
│   │   │   │                       │   │   └── ClassroomPlatform.ios.kt
│   │   │   │                       │   ├── courseware/
│   │   │   │                       │   │   └── HlsSegmentSource.ios.kt
│   │   │   │                       │   └── forum/
│   │   │   │                       │       └── ForumEngine.ios.kt  # F2 新增
│   │   │   │                       ├── feature/
│   │   │   │                       │   ├── components/
│   │   │   │                       │   │   ├── input/
│   │   │   │                       │   │   │   └── AppleMenuPicker.ios.kt  # R6 迁入
│   │   │   │                       │   │   └── scroll/
│   │   │   │                       │   │       └── AssignmentScrollToTopButton.ios.kt  # R6 迁入
│   │   │   │                       │   ├── course/
│   │   │   │                       │   │   ├── CourseWeekNavigation.ios.kt
│   │   │   │                       │   │   └── IosNativeDatePicker.ios.kt
│   │   │   │                       │   ├── courseware/
│   │   │   │                       │   │   ├── player/
│   │   │   │                       │   │   │   ├── IosPlaybackEngine.kt
│   │   │   │                       │   │   │   ├── IosPlaybackLayersView.kt
│   │   │   │                       │   │   │   ├── PlaybackGestureSystem.ios.kt
│   │   │   │                       │   │   │   └── PlaybackPlayerPlatform.ios.kt
│   │   │   │                       │   │   ├── PlaybackPlayerHost.ios.kt
│   │   │   │                       │   │   ├── PlaybackPreview.ios.kt
│   │   │   │                       │   │   └── PlaybackSavedFileActions.ios.kt
│   │   │   │                       │   ├── home/
│   │   │   │                       │   │   ├── CampusAppLauncher.ios.kt
│   │   │   │                       │   │   ├── LiveActivityButton.ios.kt
│   │   │   │                       │   │   └── QrCodeScan.ios.kt
│   │   │   │                       │   ├── phyvlab/
│   │   │   │                       │   │   └── PhyVlabCaptchaWeb.ios.kt
│   │   │   │                       │   ├── settings/
│   │   │   │                       │   │   ├── AppLocalDataCleaner.ios.kt
│   │   │   │                       │   │   └── PasswordQr.ios.kt
│   │   │   │                       │   ├── shell/
│   │   │   │                       │   │   └── PointerScreenPosition.ios.kt
│   │   │   │                       │   └── widget/
│   │   │   │                       │       └── CourseWidgetStore.ios.kt
│   │   │   │                       ├── files/
│   │   │   │                       │   ├── FileDropTarget.ios.kt
│   │   │   │                       │   └── IosFileGateway.kt
│   │   │   │                       ├── logging/
│   │   │   │                       │   └── AppLog.ios.kt
│   │   │   │                       ├── media/
│   │   │   │                       │   ├── AppleVideoCompositor.kt
│   │   │   │                       │   ├── IosPlaybackBackground.kt
│   │   │   │                       │   ├── VideoCompositor.ios.kt
│   │   │   │                       │   └── WorkFiles.ios.kt
│   │   │   │                       ├── network/
│   │   │   │                       │   ├── KtorEngine.ios.kt
│   │   │   │                       │   └── LegacyGb18030Decoder.ios.kt
│   │   │   │                       ├── runtime/
│   │   │   │                       │   └── AccountMutationLock.ios.kt
│   │   │   │                       ├── system/
│   │   │   │                       │   └── PlatformFontScale.ios.kt
│   │   │   │                       ├── update/
│   │   │   │                       │   └── PackageBuildId.ios.kt
│   │   │   │                       ├── webview/
│   │   │   │                       │   └── SchoolWebView.ios.kt
│   │   │   │                       ├── CoursewarePickerProbeViewController.kt
│   │   │   │                       ├── IosHostBackground.kt
│   │   │   │                       ├── IosNativeAlertPresentation.kt
│   │   │   │                       ├── IosNativeSheetPresenter.kt
│   │   │   │                       ├── LoginFieldPlatform.ios.kt
│   │   │   │                       ├── MainViewController.kt
│   │   │   │                       ├── NativeSheetSmokeViewController.kt
│   │   │   │                       ├── NewMigrationProbeViewController.kt
│   │   │   │                       ├── OfflineLayoutProbe.kt
│   │   │   │                       ├── Platform.ios.kt
│   │   │   │                       ├── SecuritySmokeViewController.kt
│   │   │   │                       ├── ThemePlatform.ios.kt
│   │   │   │                       └── WindowMaterial.ios.kt
│   │   │   ├── iosTest/
│   │   │   │   └── kotlin/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── shared/
│   │   │   │                       ├── feature/
│   │   │   │                       │   ├── forum/
│   │   │   │                       │   │   └── ForumNavigationTest.kt  # F2 桥接 新增
│   │   │   │                       │   └── widget/
│   │   │   │                       │       └── CourseWidgetStoreIosTest.kt
│   │   │   │                       ├── media/
│   │   │   │                       │   ├── AppleVideoCompositorTest.kt
│   │   │   │                       │   └── SyntheticTsFixtures.kt
│   │   │   │                       └── security/
│   │   │   │                           └── IosKeychainReinstallTest.kt
│   │   │   └── mediaJvmMain/
│   │   │       └── kotlin/
│   │   │           └── team/
│   │   │               └── bjtuss/
│   │   │                   └── bjtuselfservice/
│   │   │                       └── shared/
│   │   │                           ├── agent/
│   │   │                           │   └── remote/
│   │   │                           │       └── RemoteAccountHash.mediaJvmMain.kt
│   │   │                           ├── cleanup/
│   │   │                           │   └── StorageFiles.jvm.kt
│   │   │                           ├── feature/
│   │   │                           │   └── settings/
│   │   │                           │       └── PasswordQr.jvm.kt
│   │   │                           ├── media/
│   │   │                           │   ├── CodecCandidatePolicy.kt
│   │   │                           │   ├── EncodedPartIndex.kt
│   │   │                           │   ├── FastMp4PartJoiner.kt
│   │   │                           │   └── WorkFiles.jvm.kt
│   │   │                           ├── network/
│   │   │                           │   └── SchoolTlsTrustManager.kt
│   │   │                           ├── runtime/
│   │   │                           │   └── AccountMutationLock.jvm.kt
│   │   │                           └── update/
│   │   │                               └── PackageBuildId.jvm.kt
│   │   └── build.gradle.kts
│   ├── tools/
│   │   ├── android-hotfix/
│   │   │   ├── src/
│   │   │   │   └── main/
│   │   │   │       └── java/
│   │   │   │           ├── PatchRunner.java
│   │   │   │           └── SignManifest.java
│   │   │   ├── archive_base.py
│   │   │   ├── build.gradle
│   │   │   ├── check_base.py
│   │   │   ├── check_ci.py
│   │   │   ├── ci-example.diff
│   │   │   ├── ci-feature.diff
│   │   │   ├── config.xml
│   │   │   ├── dex.py
│   │   │   ├── generate.py
│   │   │   ├── README.md
│   │   │   ├── settings.gradle
│   │   │   └── test_hotfix.py
│   │   ├── captcha/
│   │   │   └── README.md
│   │   └── personal-sync-test-service/
│   │       └── server.mjs
│   ├── windowsApp/
│   │   ├── packaging/
│   │   │   ├── jpackage/
│   │   │   │   └── main.wxs
│   │   │   ├── compile-legacy-notice.cmd
│   │   │   ├── hotpatch-baseline.json
│   │   │   ├── JpackageShim.cs
│   │   │   ├── LegacyInstallNotice.cpp
│   │   │   ├── LegacyInstallNoticeTest.cpp
│   │   │   ├── rewrite-msi-product-code.ps1
│   │   │   ├── Setup.cs
│   │   │   └── SetupExitTest.cs
│   │   ├── src/
│   │   │   ├── bootstrapMain/
│   │   │   │   └── java/
│   │   │   │       └── team/
│   │   │   │           └── bjtuss/
│   │   │   │               └── bjtuselfservice/
│   │   │   │                   └── windows/
│   │   │   │                       └── bootstrap/
│   │   │   │                           ├── HotpatchArtifactTool.java
│   │   │   │                           ├── HotpatchManifestCodec.java
│   │   │   │                           ├── HotpatchVerifier.java
│   │   │   │                           └── WindowsBootstrapMain.java
│   │   │   ├── main/
│   │   │   │   └── native/
│   │   │   │       ├── BJTUPlaybackCompositor.cpp
│   │   │   │       ├── PlaybackGpuPipeline.h
│   │   │   │       ├── PlaybackGpuSelection.h
│   │   │   │       └── PlaybackLiveSource.h
│   │   │   ├── windowsMain/
│   │   │   │   ├── kotlin/
│   │   │   │   │   └── team/
│   │   │   │   │       └── bjtuss/
│   │   │   │   │           └── bjtuselfservice/
│   │   │   │   │               └── windows/
│   │   │   │   │                   ├── update/
│   │   │   │   │                   │   ├── WindowsAppUpdateDownloads.kt
│   │   │   │   │                   │   ├── WindowsHotpatchUpdater.kt
│   │   │   │   │                   │   ├── WindowsInstallMigration.kt
│   │   │   │   │                   │   └── WindowsSetupUpdater.kt
│   │   │   │   │                   ├── Main.kt
│   │   │   │   │                   ├── WindowsAccountSecurityStore.kt
│   │   │   │   │                   ├── WindowsAgentCli.kt
│   │   │   │   │                   ├── WindowsCacheStore.kt
│   │   │   │   │                   ├── WindowsFileDialog.kt
│   │   │   │   │                   ├── WindowsFileGateway.kt
│   │   │   │   │                   ├── WindowsPersonalSyncStores.kt
│   │   │   │   │                   ├── WindowsPlaybackRecovery.kt
│   │   │   │   │                   ├── WindowsRemoteAgent.kt
│   │   │   │   │                   └── WindowsTray.kt
│   │   │   │   └── resources/
│   │   │   │       ├── app-icon-256.png
│   │   │   │       ├── app-icon-alpha.png
│   │   │   │       ├── app-icon.png
│   │   │   │       └── BJTUselfServiceKMP.ico
│   │   │   └── windowsTest/
│   │   │       ├── kotlin/
│   │   │       │   └── team/
│   │   │       │       └── bjtuss/
│   │   │       │           └── bjtuselfservice/
│   │   │       │               └── windows/
│   │   │       │                   ├── update/
│   │   │       │                   │   ├── HotpatchTestFixtures.kt
│   │   │       │                   │   ├── WindowsAppUpdateDownloadsTest.kt
│   │   │       │                   │   ├── WindowsBootstrapLoaderLifecycleTest.kt
│   │   │       │                   │   ├── WindowsBootstrapMainTest.kt
│   │   │       │                   │   ├── WindowsHotpatchSelectionTest.kt
│   │   │       │                   │   ├── WindowsHotpatchUpdaterTest.kt
│   │   │       │                   │   ├── WindowsInstallMigrationRealProbeTest.kt
│   │   │       │                   │   ├── WindowsInstallMigrationTest.kt
│   │   │       │                   │   ├── WindowsRealHotpatchSmokeTest.kt
│   │   │       │                   │   └── WindowsSetupUpdaterTest.kt
│   │   │       │                   ├── LocalPersonalSyncTestService.kt
│   │   │       │                   ├── PersonalSyncRestartProbe.kt
│   │   │       │                   ├── PlaybackUiHarness.kt
│   │   │       │                   ├── WindowsCacheKeyTest.kt
│   │   │       │                   ├── WindowsDpapiCredentialVaultTest.kt
│   │   │       │                   ├── WindowsMainDispatcherTest.kt
│   │   │       │                   ├── WindowsPersonalSyncPrototypeTest.kt
│   │   │       │                   ├── WindowsPlaybackCrashTest.kt
│   │   │       │                   ├── WindowsPlaybackHardwareAcceptanceTest.kt
│   │   │       │                   ├── WindowsPlaybackLifecycleHarness.kt
│   │   │       │                   ├── WindowsPlaybackRecoveryTest.kt
│   │   │       │                   ├── WindowsRemoteSecretStoreTest.kt
│   │   │       │                   ├── WindowsRemoteSiteAccessTest.kt
│   │   │       │                   ├── WindowsRemoteSiteLiveTest.kt
│   │   │       │                   ├── WindowsStartupHostTest.kt
│   │   │       │                   └── WindowsTrayPositionTest.kt
│   │   │       └── native/
│   │   │           └── PlaybackGpuSelectionTest.cpp
│   │   └── build.gradle.kts
│   ├── .gitignore
│   ├── build.gradle.kts
│   ├── gradle.properties
│   ├── gradlew
│   ├── gradlew.bat
│   └── settings.gradle.kts
├── docs/
│   ├── agent/
│   │   ├── agent-query-contract.md
│   │   ├── ai-agent-plan.md
│   │   ├── encrypted-personal-sync-device-pairing-design.md
│   │   ├── encrypted-personal-sync-product-decisions.md
│   │   ├── encrypted-personal-sync-prototype.md
│   │   └── remote-setup.md
│   ├── archive/
│   │   ├── 2.0.4-alpha/
│   │   │   ├── 2.0.4-alpha-plan.md
│   │   │   ├── 2.0.4-g1-experiment-ui.md
│   │   │   ├── 2.0.4-g2-storage-scan.md
│   │   │   ├── 2.0.4-g3-monet-palette.md
│   │   │   ├── 2.0.4-g4-playback-player.md
│   │   │   ├── 2.0.4-g4-research.md
│   │   │   ├── 2.0.4-g5-cloud-replica.md
│   │   │   ├── 2.0.4-g6-manual-assignment.md
│   │   │   ├── 2.0.4-g6a-design.md
│   │   │   ├── 2.0.4-ipa-feedback.md
│   │   │   └── README.md
│   │   ├── 2.0.4-plans/
│   │   │   ├── 2.0.4-appearance-plan.md
│   │   │   ├── m3-expressive-redesign.md
│   │   │   ├── m3-expressive-research.md
│   │   │   ├── README.md
│   │   │   ├── wave-d-audit-and-plan.md
│   │   │   └── wave6-playback-and-storage.md
│   │   ├── agent/
│   │   │   ├── agent-remote-plan-2026-10-21.md
│   │   │   ├── handoff-2026-10-14.md
│   │   │   ├── setup-audit-2026-10-22.md
│   │   │   ├── spike-2026-10-14.md
│   │   │   └── windows-local-verification-2026-10-21.md
│   │   ├── migration/
│   │   │   ├── m1-evidence/
│   │   │   │   ├── android-device-current.png
│   │   │   │   ├── android-kmp-expanded.png
│   │   │   │   ├── android-kmp.png
│   │   │   │   ├── ios-kmp-expanded.png
│   │   │   │   ├── ios-kmp.png
│   │   │   │   ├── macos-compact.png
│   │   │   │   ├── macos-expanded.png
│   │   │   │   └── macos-resize-check.png
│   │   │   ├── m3-evidence/
│   │   │   │   ├── android-login.jpg
│   │   │   │   ├── ios-captcha-cropped.jpg
│   │   │   │   ├── ios-login.jpg
│   │   │   │   └── macos-login.jpg
│   │   │   ├── visual-baseline/
│   │   │   │   ├── android-v1.7.0-apps-redacted.png
│   │   │   │   ├── android-v1.7.0-classroom-details-redacted.png
│   │   │   │   ├── android-v1.7.0-classroom-redacted.png
│   │   │   │   ├── android-v1.7.0-classroom-schedule-redacted.png
│   │   │   │   ├── android-v1.7.0-course-schedule-redacted.png
│   │   │   │   ├── android-v1.7.0-courseware-expanded-redacted.png
│   │   │   │   ├── android-v1.7.0-courseware-redacted.png
│   │   │   │   ├── android-v1.7.0-ecard-dialog-redacted.png
│   │   │   │   ├── android-v1.7.0-email-redacted.png
│   │   │   │   ├── android-v1.7.0-exams-redacted.png
│   │   │   │   ├── android-v1.7.0-grade-detail-redacted.png
│   │   │   │   ├── android-v1.7.0-grade-redacted.png
│   │   │   │   ├── android-v1.7.0-grade-selection-redacted.png
│   │   │   │   ├── android-v1.7.0-home-redacted.png
│   │   │   │   ├── android-v1.7.0-homework-redacted.png
│   │   │   │   ├── android-v1.7.0-net-dialog-redacted.png
│   │   │   │   ├── android-v1.7.0-other-functions-redacted.png
│   │   │   │   ├── android-v1.7.0-settings-bottom-redacted.png
│   │   │   │   ├── android-v1.7.0-settings-top-redacted.png
│   │   │   │   └── README.md
│   │   │   ├── android-hyperos-refresh-rate-test-procedure.md
│   │   │   ├── citel-interface-research-2026-10-07.md
│   │   │   ├── citel-programming-result-2026-10-08.md
│   │   │   ├── desktop-assignment-courseware-followup-2026-10-09.md
│   │   │   ├── duo-bugfix-result-2026-10-08.md
│   │   │   ├── duo-ios-adaptation-result-2026-10-08.md
│   │   │   ├── duo-ios-followup-2026-10-08.md
│   │   │   ├── duo-landscape-adaptation-research-2026-10-08.md
│   │   │   ├── feature-matrix.md
│   │   │   ├── ios-home-elastic-glass-2026-10-04.md
│   │   │   ├── ios-home-glass-history-2026-10-04.md
│   │   │   ├── m0-baseline.md
│   │   │   ├── m1-frozen-boundary.md
│   │   │   ├── m1-kmp-skeleton-plan.md
│   │   │   ├── m1-result.md
│   │   │   ├── m12-course-schedule-plan.md
│   │   │   ├── m13-phyvlab-integration-plan.md
│   │   │   ├── m13-phyvlab-integration-result.md
│   │   │   ├── m15-mail-frontend-plan.md
│   │   │   ├── m16-campus-vpn-plan.md
│   │   │   ├── m17-apple-liquid-glass-shell-plan.md
│   │   │   ├── m2-result.md
│   │   │   ├── m3-login-protocol.md
│   │   │   ├── m4-security.md
│   │   │   ├── m5-classroom-plan.md
│   │   │   ├── m5-course-schedule-plan.md
│   │   │   ├── m5-course-schedule-result.md
│   │   │   ├── m5-courseware-plan.md
│   │   │   ├── m5-exams-plan.md
│   │   │   ├── m5-grades-plan.md
│   │   │   ├── m5-grades-result.md
│   │   │   ├── m5-home-agenda-result.md
│   │   │   ├── m5-home-changes-result.md
│   │   │   ├── m5-home-status-plan.md
│   │   │   ├── m5-homework-plan.md
│   │   │   ├── m5-other-function-plan.md
│   │   │   ├── m5-settings-plan.md
│   │   │   ├── m6-homework-files-plan.md
│   │   │   ├── m6-macos-lifecycle.md
│   │   │   ├── m6-macos-menu-plan.md
│   │   │   ├── m6-mailbox-plan.md
│   │   │   ├── m7-apple-real-audit.md
│   │   │   ├── m8-apple-release-readiness.md
│   │   │   ├── m8-release-notes-draft.md
│   │   │   ├── m9-grade-course-type-plan.md
│   │   │   ├── native-platform-navigation-plan.md
│   │   │   ├── new-migration-followup-2026-10-05.md
│   │   │   ├── new-migration-result-2026-10-05.md
│   │   │   ├── physics-demo-result-2026-10-11.md
│   │   │   ├── physics-lab-schedule-result-2026-10-05.md
│   │   │   ├── phyvlab-browser-policy-limit.md
│   │   │   ├── phyvlab-final-submission-check-2026-10-08.md
│   │   │   └── windows-port-plan.md
│   │   ├── plans/
│   │   │   ├── design-legacy-cleanup.md
│   │   │   └── library-opac-protocol.md
│   │   ├── playback/
│   │   │   ├── playback-android-performance.md
│   │   │   ├── playback-composite-android-windows.md
│   │   │   ├── playback-four-platform-acceptance.md
│   │   │   └── playback-macos-acceptance.md
│   │   └── refactor/
│   │       ├── code-quality-audit-2026-09-17.md
│   │       └── code-quality-audit-2026-09-29.md
│   ├── assets/
│   │   ├── screenshots/
│   │   │   ├── phone-appearance-dark.png
│   │   │   ├── phone-appearance.png
│   │   │   ├── phone-apps-dark.png
│   │   │   ├── phone-apps.png
│   │   │   ├── phone-grades-sunrise-dark.png
│   │   │   ├── phone-grades-sunrise.png
│   │   │   ├── phone-home-camellia-dark.png
│   │   │   ├── phone-home-camellia.png
│   │   │   ├── phone-home-dark.png
│   │   │   ├── phone-home-iris-dark.png
│   │   │   ├── phone-home-iris.png
│   │   │   ├── phone-home-lagoon-dark.png
│   │   │   ├── phone-home-lagoon.png
│   │   │   ├── phone-home.png
│   │   │   ├── phone-homework-dark.png
│   │   │   ├── phone-homework.png
│   │   │   ├── phone-login-dark.png
│   │   │   ├── phone-login.png
│   │   │   ├── phone-schedule-dark.png
│   │   │   ├── phone-schedule.png
│   │   │   ├── tablet-grades-dark.png
│   │   │   ├── tablet-grades.png
│   │   │   ├── tablet-home-dark.png
│   │   │   ├── tablet-home.png
│   │   │   ├── tablet-library-seat-dark.png
│   │   │   ├── tablet-library-seat.png
│   │   │   ├── tablet-mailbox-dark.png
│   │   │   ├── tablet-mailbox.png
│   │   │   ├── tablet-schedule-dark.png
│   │   │   └── tablet-schedule.png
│   │   ├── app_mark.png
│   │   ├── poster.jpg
│   │   └── share.jpg
│   ├── build/
│   │   ├── dual-update-sources.md
│   │   ├── gitee-mirror.md
│   │   ├── macos-sdk-launcher.md
│   │   └── macos-signing.md
│   ├── images/
│   │   └── promo.jpg
│   ├── plans/
│   │   ├── forum-ready-refactor.md                    # 本文 · 文档
│   │   └── README.md
│   ├── public-data/
│   │   ├── data-contract-v1.md
│   │   └── public-data.v1.fixture.json
│   ├── releases/
│   │   ├── v1.7.4-KMP.md
│   │   ├── v1.7.5-KMP.md
│   │   ├── v1.7.6-KMP.md
│   │   ├── v1.7.7-KMP.md
│   │   ├── v1.7.8-Liquid.md
│   │   ├── v1.7.9.md
│   │   ├── v1.8.0.md
│   │   ├── v1.8.1.md
│   │   ├── v1.8.2-KMP.md
│   │   ├── v1.8.3-KMP.md
│   │   ├── v1.8.4-KMP.md
│   │   ├── v1.8.5-EmergencyFix1.md
│   │   ├── v1.8.5-EmergencyFix2.md
│   │   ├── v1.8.6-KMP.md
│   │   ├── v2.0.0-KMP.md
│   │   ├── v2.0.1-KMP.md
│   │   ├── v2.0.2-fix.md
│   │   ├── v2.0.3-KMP.md
│   │   ├── v2.0.4-Expressive.md
│   │   └── v2.0.5-Beta.md
│   ├── security/
│   │   ├── audit-fix-summary-2026-09-29.md
│   │   ├── audit-sync-fixes-2026-10-04.md
│   │   ├── audit-verification-2026-10-03.md
│   │   ├── physics-lab-ip-backup-2026-11-02.md
│   │   ├── security-audit-2026-09-17.md
│   │   ├── security-audit-2026-09-21.md
│   │   └── security-audit-2026-09-29.md
│   ├── .nojekyll
│   ├── index.html
│   ├── iOS-sign-guide.md
│   └── README.md
├── cloudflare/
│   ├── flower-quotes-worker/
│   │   ├── src/
│   │   │   ├── admin.ts
│   │   │   ├── adminPage.ts
│   │   │   ├── auth.ts
│   │   │   ├── config.ts
│   │   │   ├── context.ts
│   │   │   ├── corpus.ts
│   │   │   ├── errors.ts
│   │   │   ├── generation.ts
│   │   │   ├── http.ts
│   │   │   ├── index.ts
│   │   │   ├── llm.ts
│   │   │   ├── prompt.ts
│   │   │   ├── publicData.ts
│   │   │   ├── quotes.ts
│   │   │   ├── security.ts
│   │   │   ├── store.ts
│   │   │   ├── types.ts
│   │   │   └── weather.ts
│   │   ├── test/
│   │   │   ├── corpus.test.ts
│   │   │   ├── helpers.ts
│   │   │   ├── library-v3.test.ts
│   │   │   ├── llm.test.ts
│   │   │   ├── publicData.test.ts
│   │   │   ├── quotes.test.ts
│   │   │   ├── upgrade.test.ts
│   │   │   ├── weather.test.ts
│   │   │   └── worker.test.ts
│   │   ├── .dev.vars.example
│   │   ├── .gitignore
│   │   ├── package-lock.json
│   │   ├── package.json
│   │   ├── README.md
│   │   ├── tsconfig.json
│   │   └── wrangler.toml
│   └── public-data-worker/
│       ├── config/
│       │   └── public-data.v1.json
│       ├── src/
│       │   ├── index.ts
│       │   ├── publicData.ts
│       │   └── text-imports.d.ts
│       ├── test/
│       │   └── publicData.test.ts
│       ├── .gitignore
│       ├── package-lock.json
│       ├── package.json
│       ├── README.md
│       ├── tsconfig.json
│       └── wrangler.toml
├── scripts/
│   ├── promo/
│   │   ├── README.md
│   │   └── render.py
│   ├── tests/
│   │   ├── test_generate_windows_hotpatch_keys.py
│   │   ├── test_macos_signing_workflow.py
│   │   ├── test_macos_signing.py
│   │   ├── test_mirror_gitee_release.py
│   │   ├── test_windows_hotpatch_release_metadata.py
│   │   └── test_windows_hotpatch_workflow.py
│   ├── generate-windows-hotpatch-keys.py
│   ├── mirror-gitee-release.py
│   ├── sync-bundled-changelog.py
│   ├── windows-cli-smoke.ps1
│   └── windows-hotpatch-release-metadata.py
├── .github/
│   ├── actions/
│   │   └── setup-jbr/
│   │       ├── action.yml
│   │       └── install.py
│   └── workflows/
│       ├── android-hotfix-ci.yml
│       ├── android-hotfix.yml
│       ├── auto-label.yml
│       ├── gitee-release-mirror.yml
│       ├── kmp-package.yml
│       └── kmp-security-check.yml
├── .idea/
│   ├── inspectionProfiles/
│   │   └── Project_Default.xml
│   ├── .gitignore
│   ├── compiler.xml
│   ├── gradle.xml
│   ├── kotlinc.xml
│   ├── migrations.xml
│   ├── misc.xml
│   ├── runConfigurations.xml
│   └── vcs.xml
├── .gitattributes
├── .gitignore
├── .node-version
├── AGENTS.md
├── DESIGN.md
├── history_full.md
├── LICENSE
├── memory.md
├── README.md
└── 体育课疑惑.md
```

</details>

[回到 UI 目录树](#ui-tree) · [文件命名](#naming) · [组件归属](#ownership) · [迁移对照](#migration-map) · [验收和回退](#part-9)
