# Material 3 Expressive Wave D 审计与实施计划

基线为 2026-12-05 的 `t3/material-expressive-redesign` 工作树，`HEAD` 为 `9e36646b`，包含未提交的 Wave A–C。源码短路径以 `multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/` 为根。按 `ShellDestinations.kt` 追踪实际入口，再追到各页共用行、容器、状态及平台宿主。本文供审批，实施顺序和数值均为提案。

**证据范围。** 用户最初反馈来自真实平板。本轮经用户授权，通过 T3 Device panel 只读巡检已登录的 Android 16 平板和手机模拟器，另复核 Wave C 的脱敏宽屏作业明暗渲染、Wave B 的首页周历与威尼斯礁湖课表截图。手机起初被 `com.android.systemui` 无响应弹窗挡住，恢复后已打开应用。未重新登录、手动刷新或跑构建、帧性能测试。未采样的页面和颜色组合依据源码推导。旧录像仅作视觉参考，首页日期格样式以当前代码和应用为准。

**模拟器复核。** 平板 2560×1600，当前浅色主题。应用中心进入作业、成绩、课表、考试、教室查询及邮箱，检查初始面板。作业同时显示课程平台、物理在线，列表一般内容区内出现 `#FFFFFF` 与 `#FAF8FF` 两类底色，右栏和画布同为 `#EEEDF4`。考试及成绩初始页也有大面积 `#EEEDF4` 右栏，课表空格透出同一画布。教室和邮箱的右侧大面积为原始表面 `#FAF8FF`，与 `#FFFFFF` 卡片仍有区别。首页成功选中相邻日、横滑到下一教学周并返回，侧栏能在图标轨和展开态切换。手机 1080×2400，打开应用中心和首页，验证两处都显示全宽紧凑底栏并可通过当前入口切换，手机首页呈现可滑周历。这些是配色和交互终态证据，按压/折叠中间帧和卡顿仍需 trace。含账号界面的临时截图仅保存在忽略目录 `.artifacts/wave-d-audit/`，报告只记录布局、色值和交互结果。

## 一、问题总览与严重度

| 优先级 | 问题 | 审计结论 |
| --- | --- | --- |
| P0 · 移除警告的前置门槛 | 侧栏 HTTP 风险说明 | 作业与课件的提示可以关闭，教室页的引导内容也可关闭且没写明 HTTP。先补齐实际明文页面的风险提示和路由覆盖，再删侧栏通用文案。 |
| P1 | 普通卡与画布融合，宽屏空态缺失 | 物理在线与 CITEL 共用的卡片默认取 `surface`。考试、部分教室和登录也直取旧角色。作业、课表、考试、成绩详情框在 Wave C 明确设置成 `pageCanvas`。调淡色卡无法修复这条调用链。 |
| P1 | 日期格漏出矩形水波纹，壳层按压反馈被淹没 | 首页外层绘 ripple，内层才裁圆角。Chrome 圆钮的 ripple 已裁圆，但和小幅缩放同时播放，释放的正向过冲还被上限裁去。侧栏项只缩放图标和文字所在内层。 |
| P1 | 侧栏选中闪现、折叠发卡 | 背景与指示条按行直接换值。折叠逐帧改变 `Row` 分给 `NavDisplay` 的约束，同时把侧栏文字宽度和位置带进布局。已证实布局路径，实际帧代价待采样。 |
| P1 | 首页贴边、滑动发卡 | 分支间内距不同，周历和全部日详情挤在一个 Lazy 项内。移动 Pager 页与选中日分别构建周数据，格内有二级约束子组合。已定位工作发生的位置，持续滑动掉帧的主因和占比待采样。 |
| P1 | 跨功能切换有缩放、滑动或瞬切 | 宽屏主动加 0.985 缩放，紧凑 Android 的共享路径还有 slide、scale 与 fade，桌面紧凑路径瞬切。原生 push 和手势返回另有边界。 |
| P2 | 状态纸片、设置分组、非 iOS 底栏与图书馆胶囊未收口 | 已有纸片和磨砂封装的实际入口很少，设置已部分用亮卡，底栏仍是全宽 Material，图书馆沿用独立实体浮条。 |

**参考目标。** 全局左轨用独立柔和表面，功能中栏用 `pageCanvas` 托起 `contentCard` 分组，右栏使用同一 `contentCard` 的稳定圆角容器，未选择、加载、异常和选中共用该框。以用户指出的 FlClash 三栏观感为验收基准。FlClash 的公开实现另可核对到独立表面阶梯、弹性反馈和 scalloped Cookie 等空态背板。Wave D 采用应用主题与 MaterialShapes 组件表达同样的层级。 [prism_ui 表面角色](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/surface.dart) · [prism_ui 导航弹性](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/navigation_dock.dart) · [FlClash 空态架构](https://github.com/concord-net/FlClash/blob/deba70d80d2af509171f9c6465de9d14719f0399/.agents/architecture.md)

## 二、全应用逐功能页配色与容器普查

### 表面契约

- `ExpressiveSurfaces.kt:28–46` 已具备角色。浅色 `pageCanvas` 为 `surfaceContainer`（约 tone 92–94），`contentCard` 为 `surfaceContainerLowest`（标准色卡白、壁纸采用系统最亮纸面）。深色分别取 `background` 与 `surfaceContainer`，纯黑画布取 `#000000`，卡片保留约 tone 11 的暗阶。壁纸深色也用中阶卡片，最低阶可能比画布更黑。系统壁纸及与纯黑叠加分别由 `ThemeResolution.kt:26–35,48–65` 处理。普通卡内次级用 `nestedSurface`，控件槽用 `controlSurface`。`MonetPalettes.kt:158–160,198–200,243–244` 中色卡的原生 `surface` 与 `background` 同取画布基础色。它与浅色 `pageCanvas` 的容器映射可能有轻微阶差，在深/纯黑下相同，不能承担卡片角色。
- 建议让一个薄的宽屏详情容器拥有 `contentCard`、24.dp 外圆角和相应的内容色，复用调用方约束和独立滚动。详情块直接排在纸面上，有层次需要的附件、表格或工具区才用 `nestedSurface`，作业摘要保留独立的业务锚点。以 `AssignmentDetailComponents.kt:44–55,134–157` 的现有卡片为起点，宽屏内嵌模式只复用正文结构，避免出现白卡套同色白卡。中列保持画布和亮行的边界。课件、回放、邮箱按各自子栏和宽度门槛处理，紧凑页继续原有原生导航、sheet 和滚动所有权。
- 详情选中建议用亮面上的 3.dp 主色短条及选中语义，必要时加取自 `primary` 的低强度状态层。未选/选中的底色在每个主题里仍应能辨识为同一组卡片。计算勾选继续单独表达。现有 `secondaryContainer` 适合少量互斥控件，在列表大面积使用前按实际颜色组合验收。
- 两张已有 Wave C 宽屏作业渲染中，在对应无文字区域取样验证。浅色左轨 `#F5F6FA`、列表卡 `#FFFFFF`、画布与右空态均为 `#E8EFF6`。深色左轨 `#191C1F`、列表卡 `#232629`、画布与右空态均为 `#10161C`。Wave B 礁湖课表截图中的空格填色与页边画布同为 `#E7E3F5`。这两组取样针对已有探针图，分别只覆盖单一主题和指定状态。

下表的「随主题」均指同时按浅、深、纯黑及 Android 壁纸四条路径检验。凡使用原生 Material 默认表面的地方，记为库默认映射或调用方层级风险，具体像素需实测。

| 页面 | 关键文件与行号 | 现状及四类主题影响 | Wave D 统一修复方案 |
| --- | --- | --- | --- |
| 聚合作业 | `AggregatedAssignmentScreen.kt:110–134,152–162,236–247` | 聚合只在外层画 2.dp 主色边，各来源自设内部颜色，写死 `HomeworkCard(..., false)`。右栏色等于画布，未选、选中均失去外框层次。 | 统一所有来源的行容器及低彩选中态。右栏用实体详情框，按作业选中键复用框，四来源共用纸片空态。 |
| 课程平台作业 | `HomeworkScreen.kt:950–964,1009–1033,1125–1180` | 未选显式 `contentCard`，选中 `secondaryContainer`，亮/暗/纯黑/壁纸的普通卡映射正确。独立筛选横幅、列表和详情仍各管表面。 | 保留正常底色，统一选中与宽屏详情，页内 HTTP 横幅按实际传输路径常驻。 |
| 物理在线 | `PhyVlabScreen.kt:375–385,405–413` → `AssignmentIgnoreUi.kt:94–100,118–145` | 活动行未传 `containerColor`，命中 `surface` 默认值，再由 `ElevatedCard` 着底。暖色主题近粉色画布，暗/纯黑时落到背景基础层。独立课程行已有 `contentCard`，与活动行出现断层。 | 把以完成/忽略为入口的共用 `AssignmentCard` 默认提到 `contentCard`，核对其他调用者。禁用、忽略透明度仍只施加给内容。 |
| 手动作业 | `ManualAssignmentUi.kt:221–231`、`ManualAssignmentDetail.kt:60–87` | 未选显式亮卡，选中同样有独立次色路径。详情已有 Wave C 的摘要与正文卡。 | 同步共用行与右栏，保留时间、撤销和完成逻辑。 |
| CITEL | `CitelScreen.kt:81–105,132–151,200–209` → `AssignmentIgnoreUi.kt:100,122` | 活动与物理在线共用旧默认底色，独立列表与聚合均命中。详情已经开始复用 Wave C 组件。 | 与物理在线一并改共用底色。来源及完成徽标独立求色，遵循实际卡面。 |
| 课程表 | `CourseScheduleScreen.kt:327–375,938–1002,1004–1035,1287–1310,1817–1859,2034–2070,2092–2118` | 常规网格及紧凑网格只描边，非教学周也只描边。空白格和非今日表头透到有色画布。类别色浮在该画布上。课程列表已使用分组行，右侧详情则与画布同色。 | 常规、紧凑、非教学周网格共用完整 `contentCard`（含星期栏和时间轴），留清晰网格线，今日单用小范围状态色。右栏同款实体详情框。保持 Widget 原生快照、横滑和进行中状态。 |
| 教室查询／人数 | `ClassroomScreen.kt:180–230,234–255,623–640,684–696` | 教学楼列表实际为有圆角的 `ElevatedCard`，未选填 `surface`，所以观感近裸露。未选楼时右栏同样为旧 `surface`。房间卡用库默认。 | 楼栋改亮连接行，右侧空态和数据共用亮框，内部区块按语义。把人数接口风险说明加进页面主体。 |
| 教室占用／课表 | `ClassroomOccupancyScreen.kt:267–308,359–383,1023–1041,1094–1101` | 整组旧 `surface` 加透明楼栋行和细分隔线。右空态继续用 `surface`，房间卡也同阶。占用格仍有有效状态颜色。 | 楼栋用连续 `contentCard`，以 2.dp 间隙分组，右侧为实体框。空闲/占用/未知色仅作用时段格及图例。 |
| 考试安排 | `ExamScheduleScreen.kt:494–510,548–591` | 未选考试为旧 `surface`，可见细边界来自现有卡片观感，当前 `ExamCard` 未显式传 `BorderStroke`。选中使用次色。右栏直接用 `pageCanvas`，仅选中才有内文。 | 考试列表亮卡、主色标记及去冗余边框。右栏四种展示状态用同一个亮框，紧凑详情沿用现有流程。 |
| 成绩 | `GradeScreen.kt:1044–1059,1107–1134,1140–1183` → `GroupedCardRow.kt:47–53` | 正常行亮卡，`selectedForDetails` 把整行切成 `secondaryContainer`。右面板用 `pageCanvas`。睡莲主种子偏绿而标准次色目标 hue 308°，圣乔治马焦雷玫瑰主色配次色 74°，山茶粉紫标准次色 314°。撞色模式另把次色转至主色对侧，足以解释跨色对比风险，尚无使用者所称「暖粉」的精确色卡/变体截图。 | 点开详情时保留中性卡面，加主色短条和选中语义。保留类别色、计算复选框和统计锚点。按睡莲、圣乔治马焦雷、山茶粉紫的标准/撞色/浓郁实测。配方见 `MonetPalettes.kt:32–43,121–122,152,192,276–291`。 |
| 首页 | `HomeScreen.kt:299–370,747–758,1002–1030,1150–1165,1526–1548`、`HomeCard.kt:14–22` | 周历本身用亮卡，但标题、日期、图例和带底事件被塞进同一纸面。移动取 8.dp 横内边距，宽桌面分支取 16.dp。高亮今天与选中日的色容器独立于语义点。 | 统一结构与内距，日期和事件可独立成组，保留截止/完成/开始的形态区分。详见第三节。 |
| 应用中心 More | `MoreWorkspace.kt:37–89,142–174` | 入口磁贴已用 `contentCard`。校园卡和网费图标仍按 `background.luminance()` 二选固定色，含 12% 底色。壁纸、OLED 和不同色卡上需验合成与图标对比。 | 保持亮磁贴及实际应用入口，统一按压、焦点。通用入口取主题角色，涉及实际品牌映射时按当前纸面验证图标。 |
| 课件下载 | `CoursewareScreen.kt:229–233,416–440,700–746,774–811,816–849` | 功能内部已有课程/目录/详情三栏。前两列与文档详情使用默认 `ElevatedCard`，课程行另有旧 `surface` 与 `secondaryContainer`。无文件详情只居中文字。叠加左轨时小宽屏容易拥挤。 | 两组内容列采用明确角色，目录行依父层选 `contentCard` 或 `nestedSurface`，右栏居中空态。保留各列滚动、导出、下载与专门 HTTP 风险语。 |
| 课程回放 | `PlaybackWorkspace.kt:153–198,383–393,410–452,732–757,810–823,955–970` | 内部课程/节次/详情多列用默认 `ElevatedCard`。普通课程行用旧 `surface`。已有一类流选择卡显式亮面。存在独立详情回调时只有两列，三列时右空态文字无纸片。 | 使用共享的中列行与右栏框，首载及空录像各有状态。沿用平台播放宿主、双路画面、任务管理和既有详情路由。 |
| 邮箱 | `MailboxScreen.kt:458–529,573–584,594–612,860–877,925–934,1053–1105` | 工作区直铺 `background`，文件夹区域用 `pageCanvas`，普通邮件行透明，右侧直接挂滚动详情。淡分隔线承担层次，未选与首载落在同一底上。浅色会出现两种有色画布，深/纯黑容易压平，壁纸分支重新改变两底的关系。 | 工作区归一画布，文件夹作为局部轨，邮件行亮面，右侧滚动内容加亮详情框。保持分栏拖拽命中与窄宽切换，选中前景与所用背景配对。 |
| 图书馆 | `LibraryScreen.kt:185–208,244–269,275–289,435–453,536–544,587–607,773` | 账户、当前借阅、历史和提示卡多处直接用旧 `surface`。续借条单独为 `surfaceContainerHigh` 和实体阴影，所有平台同材质。 | 账户亮卡随列表滚动，借阅和历史按组，超期仅用局部状态。迁移共享浮条，按运行时实测高度与安全区让位。 |
| 校历／成绩单下载 | `OtherFunctionScreen.kt:52–73,93–147,150–185,202–223` | 校历和下载普通卡显式 `contentCard`，语言开关是本地画的轨道/胶囊。两页均为单工作区。 | 沿用正常卡面。语言组统一几何、焦点和选中语义。保留导出、校历加载与原生页面边界。 |
| 设置 | `SettingsScreen.kt:96–149,248–305,574–584,629–653,681–699`、`AppearanceScreen.kt:479–509` | 切换项、底栏、版本、数据已有亮卡，但多个单项卡碎片化，外观入口整块为次色，子设置选择器仍自绘。 | 外观首项用亮面和小纸片。按账户、课程与应用功能、导航与桌面、版本、数据/会话合并分组。保留 Switch、拖拽顺序、平台条件和破坏性确认。 |
| 外观 | `AppearanceScreen.kt:143–194,207–222,360–379,391–411,479–509` | 已有宽窗预览与控制分区、纸片和纯淡变。色卡前景用预览各自方案。应核实真实壳和预览的普通卡角色、对比及减少透明度/缩放一致。 | 复用现有舞台与色卡纸片，预览样片更新亮卡边界。纯黑开关行使用固定触区和克制状态层，保持实际设置与演示状态独立。 |
| 更新日志 | `ChangelogWorkspace.kt:39–76,79–109` | 版本选择使用原菜单，章节整块 `surfaceContainer`，浅色恰等于 `pageCanvas`。深/纯黑较好，跨主题连续性不足。 | 章节卡改 `contentCard`，保留类别短条和版本选择，移除与章节正文重复的装饰边界。 |
| Agent／ChatGPT 插件 | `AiAssistantSettingsScreen.kt:65–101,104–113`、`AgentAssistantCard.kt` | 宽窗为两个滚动区，窄端用分隔线。状态卡用默认 `ElevatedCard`，安装、连接、错误及本机信息的重心分散。 | 双栏已有结构，按设置组与状态组明确卡面，正文局部用语义色。保持连接、安装和账号状态流程。 |
| 登录 | `LoginScreen.kt:1102–1144,1162–1188`、`App.kt` 主题根 | 登录表面直取 `surface`，浅色只有微弱层次，深/OLED 容易融底。字段、开关与登录失败在同一个工作区。 | 使用一张 `contentCard` 承载表单，主操作保留主题色，输入和提示跟随有效色板。保持验证码、自动登录、隐私和键盘行为。 |
| 其它可达配置／状态 | `ShellDestinations.kt:992–1006,1144–1165`、`PhysicsDemoScreen.kt:65–72`、`CitelSettingsScreen.kt:9–25`、`CitelBatchCacheScreen.kt:319–338`、`IndependentAccountSettings.kt:66–68,104–116`、`PhysicsLabSettings.kt:102–127` | 演示实验、物理实验、独立账号和 CITEL 附属页沿用默认卡、旧容器或纯文本，部分业务进度有独立含义。 | 用同一普通卡与状态契约巡检可达子路由。保持校园网说明、下载进度/取消、旧入口风险文案和各自权限，按具体页面是否存在列表—详情应用右栏样式。 |

## 三、动效、分页与性能根因

### 3.1 矩形水波纹与按压反馈

**已确认的主故障。** `HomeScreen.kt:1313–1324` 的 `selectable(..., ripple())` 运行在外层未裁圆的 Box。内层 Column 的 `graphicsLayer` 与 `clip(shape)` 仅覆盖自己的视觉内容，父层 indication 仍以矩形触区绘制。根因是绘制与触区挂载位置，圆角参数大小不会改变这个结果。

对 `shared/src` 生产 Kotlin 同时扫描 `clickable`、`selectable`、`toggleable`、`combinedClickable` 的括号及尾随 lambda 写法，另逐个核对跨行的 `Surface(onClick…)` 和 `Card(onClick…)`。区分同层/祖先真实裁剪、圆角内部矩形整行、显式关闭 indication 与平台控件。Material 的可点 `Surface` 会按自己的 shape 裁切并自带 ripple，普通 `Surface` 也裁子节点。轮廓正确但反馈风格不一致仍需迁移。 [Material 3 Surface](https://developer.android.com/reference/kotlin/androidx/compose/material3/Surface.composable) · [Compose indication 与 ripple](https://developer.android.com/develop/ui/compose/touch-input/user-interactions/migrate-indication-ripple)

| 类别 | 源码位置 | 处理 |
| --- | --- | --- |
| 点击层位于视觉裁剪外侧 | `HomeScreen.kt:1314–1324` 日期格。`BottomNavigationSettings.kt:133–137,158–162` 列表候选行把点击作为 Surface 的外部 modifier 传入，圆角在该点击层之后生效。 | 同一交互源，日期固定语义槽取消 ripple，状态层放进软方视觉层。设置候选行把反馈落到同形轮廓。 |
| 局部未裁剪、上层卡外框可能削去边角，但行内部仍是实心矩形反馈 | `HomeworkScreen.kt:689,873–888` 筛选／作业项，`ExamScheduleScreen.kt:296` 筛选，`GradeScreen.kt:423,1119–1131` 汇总／计算勾选，`CourseScheduleScreen.kt:603,666,1476` 周次入口，`AssignmentIgnoreUi.kt:125–145` 作业行，`PlaybackWorkspace.kt:747,755,819` 画面选择与开关，`AppearanceScreen.kt:402` OLED 开关，`LoginScreen.kt:1179` 记住登录，`PhysicsLabSettings.kt:126` 实验选项 | 每处用慢动作按四角辨别祖先裁剪与实际视觉形状。按行保留触区、禁用及交互语义，行内复选/切换具备清楚的聚焦与反馈。批量选中与行导航双层分别验。 |
| 素材或逻辑上是矩形行／小目标的待复核点 | `PageSearch.kt:240` 清搜索，`StorageMaintenanceSection.kt:177` 清理类别，`AssignmentUi.kt:191` 透明上传 Surface，`ClassroomOccupancyScreen.kt:275–304` 透明楼栋与分隔线 | 有按钮边界的清除入口改同形圆钮，有背景行才画同形状态层，保证文件选取、键盘焦点和拖拽排序。 |
| 已裁圆、仍叠 Material ripple | `AppSidebar.kt:179–182,243–247`，`FrostedChromeSurface.kt:120–133,165–172`，`GroupedCardRow.kt:65–72`，`ConnectedChoiceRow.kt:92–108`，`AppearanceScreen.kt:369–379`，`CourseScheduleScreen.kt:1237–1262`，`SettingsScreen.kt:643–655`，`OtherFunctionScreen.kt:182–185`，`AssignmentListWithScrollToTop.kt:125–134`，`AssignmentIgnoreUi.kt:279–280` 已按 12.dp 裁剪，`CitelBatchCacheScreen.kt:319–329` 点按层由上层圆胶囊 Surface 裁剪 | 壳层、自定义选择、日期和分组内容统一改为弹性反馈加状态层。回顶复用现有原生/共享分支。 |
| Material 自带边界的点击卡／Surface | `MoreWorkspace.kt:149–159`、`CompactAppTopBar.kt:331,544`、`HomeNowCard.kt:71`、`HomeScreen.kt:1205,1776`、`AppleMenuPicker.kt:97–104`、`AssignmentUi.kt:55,127`、`AssignmentFilterControls.kt:187`、`HomeworkScreen.kt:709`、`GradeScreen.kt:451`、`ExamScheduleScreen.kt:317,499`、`CourseScheduleScreen.kt:625,686,707,1069,1332,1957`、`CoursewareScreen.kt:700,734,774`、`PlaybackWorkspace.kt:383,442,863`、`ClassroomScreen.kt:209`、`ClassroomOccupancyScreen.kt:318,800,889,930,979`、`MailboxScreen.kt:686,861,925,1160,1193`、`MailAttachmentUi.kt:213,249`、`LibraryScreen.kt:446`、`PhyVlabScreen.kt:375` | 无依据整批判为矩形越界。自定义磁贴、软胶囊和可点列表迁移状态层，标准 M3 输入控件、UIKit 系统菜单、触感语义按既有体系逐一验证。 |
| 已显式关闭 indication／其他平台 | `AssignmentFilterControls.kt:277–282` 分段，`LiveActivityButton.android.kt:110–112` | 检查已有焦点和按下态，保留对应系统体验。 |

**Chrome 圆钮为什么像旧底层。** `CompactAppTopBar.kt` 的返回、刷新、搜索等复用 `ChromeCircleButton`，但还应核对固定的 Busy 槽和单独的页动作 Surface（`CompactAppTopBar.kt:331–342,544–555`）。`FrostedChromeSurface.kt:90–93,110–132` 已把同一交互源接给点击与缩放，未发现按下事件绑定错误。问题是正常缩放仅 1→0.98（`ExpressiveTokens.kt:57–61`），36.dp 视觉直径总共缩约 0.72.dp，(1.00) 上限又压掉回弹的外扩。同时播放的 ripple 容易抢先成为主反馈。外层 48.dp Box 只布置视觉，点击实际挂在内层 36.dp。Compose 的最小目标可能扩命中，但外圈和相邻按钮竞争应在触屏实测。`AppSidebar.kt:243–269` 同样有 ripple，缩放仅作用给内层 Row，背景和指示条没动。`GroupedCardRow.kt:56–72` 只动连接内角，`SINGLE` 始终用外角，视觉几乎全由 ripple 负责。`ConnectedChoiceRow.kt:74–108` 已能缩放和轻退让，反馈与外层裁剪/指示叠在两层。More 的可点 Surface 目前靠库 ripple。

**实施原语。** 复用 `ContentMotion`，为自定义入口补一个轻量的视觉按压状态读取，接收外层唯一 `MutableInteractionSource`。在固定槽内继续使用 `clickable`、`selectable` 或 `toggleable`，设置 `indication = null`，各自保留 role、选中、禁用状态和可访问动作。子视觉统一绘制背景、局部状态层及轮廓层。禁用时收回按下状态，触摸拖走、父滚动取消、键盘 Space/Enter、鼠标和触笔皆通过同一个语义入口。通过 `graphicsLayer { ... }` 读取缩放/位移，颜色或圆角进度尽可能留在绘制或图层阶段。焦点轮廓和触区尺寸固定，系统读屏不重复聚焦装饰图标。

- 非 iOS 下压 `fastSpatialSpec`（ζ=0.6、k=800），先按现行规范收至 0.98，配合整块约 0.08 的有形状状态层，颜色用 `fastEffectsSpec`。放开从当前值与速度重指向到 1.0，试验上限 1.015（壳圆钮与皮肤厚度足够的短胶囊），行只弹内边形状或状态层。迅速再按从中间值反向，连续点击不要排队。32.dp 壳视觉、48.dp 固定槽以规范为目标，批准扩大触感幅度前对比 0.96 和现行 0.98。
- iOS 正文局部缩放下限 0.99，邻项位移 0，现有 UIKit 顶栏、菜单和 sheet 外壳由系统处理。降低动态效果时空间立即定位、状态色即时可见并在 120ms 以内淡变，禁用循环。焦点至少 2.dp 且与实际容器对比达标。开启减少透明度或增强对比度，壳层退到实色。
- 系统接线存在平台差异。`PlatformFontScale.android.kt:19–42` 已读取 animator scale 供减少动效，但增强对比与减少透明度仍返回 false。`PlatformFontScale.desktop.kt:9–15` 三项仍是 false。`PlatformFontScale.ios.kt:57–107` 已接 UIKit 通知。磨砂仅按 `LocalReduceTransparency` 判断实色（`FrostedChromeSurface.kt:62–69,87–96`）。实现时分开验证组件注入、根主题桥和系统切换，用现有平台适配层接可读信号。缺乏可靠系统信号的平台走经审批的可预测实色/减动路径。可点动作按需分离 `FrostedChromeSurface` 的纯材质入口与互动入口，避免把整张导航或操作条作为单按钮。

### 3.2 几何纸片的覆盖与落点

`ExpressiveShapeMark` 生产源码共有 **5 个调用点**。外观 3 处（`AppearanceScreen.kt:379,451,506`）、首页空态 1 处（`HomeScreen.kt:392`，当天无安排在 `:1440` 明确关闭 mark）、减动加载器内部 1 处（`ExpressiveStatusIndicator.kt:41`）。目前未见成绩/课程/考试/教室/邮件/作业右栏调用。通用 `WorkspaceLoadingState` 仍是普通转圈（`WorkspaceStates.kt:15–25`），而 Expressive 加载器的生产调用主要在首页首载、手动作业详情、外观预览。`ExpressiveShapeMark.kt:26–68` 是已有家族入口。

- 组件计划把右栏实体壳与内部状态分开。空态每栏最多一枚 40.dp（可在 32–48.dp 内调）的静态 `Cookie4Sided`／`Cookie9Sided`／`Clover4Leaf` 背板，中心叠本页图标，正文沿用当前选中提示。作业、成绩、考试、教室、课表、邮箱首批统一，课件和回放复用。普通无数据空态共用内容组件，只有页面无数据和未选同时可见时优先给一个位置。
- 首载无缓存用现有 `ExpressiveStatusIndicator`，当前效果按版本 API 用库形变序列。减动到静态轮廓加一句文字，已知进度走现有进度值，缓存刷新留在顶部。针对可编辑正文、下载进度、异常恢复分别保留原行为。装饰纸片使用空内容描述，状态播报归容器或文本。材料形状按项目视觉选用，刚开页和快速切页保持形状稳定。

### 3.3 宽屏侧栏

**选中。** `AppSidebar.kt:140–153` 按项即时计算 `selected`，More 承接隐藏或未固定的入口。`:233–239` 即时画选中背景及文字色，`:250–260` 以 `if (selected)` 挂载 3×18.dp 垂直短条。这里没有跨行的几何状态，只有行内按压弹簧。建议在实际滚动列表中绘一个共享胶囊和一根短条。用 `AppSection` 稳定键登记每项在同一滚动内容坐标系的布局 bounds（含实际行高与底部裁切），选中的目标位置与高度交给 `defaultSpatialSpec`（ζ=0.8、k=380），相邻点按可先对照 `fastSpatialSpec`。把动画值放在绘制层或独立指示层，固定行尺寸。滚动、RTL、用户改可见入口及大字换行后重新取有效位置并剔除旧键。目标未可见或测量未完成时延迟放置到已知边界，避免从 y=0 闪过。快速反向接续速度，减动立即定位。滚动裁剪范围、读屏的选中状态、Tab 焦点应互相独立。

**折叠。** `AppSidebar.kt:91–106` 在组合阶段读取动画的 `width` 和 `labelAlpha`，`width(width)` 在 `ShellLayout.kt:103–132` 的 Row 中改变主内容 `weight(1f)` 剩余宽度。每帧传新宽度给 NavDisplay，后代是否整棵重测取决于页面具体约束与跳过缓存。课表网格、邮箱 split、Lazy 列表会遇到实际变化。与此同时 `AppSidebar.kt:103,117–124,157–163,272–289,306–337` 的 Spacer、加权标题、宽度变化下会换行的 HTTP 文案和账户布局也增加测量/绘制机会。账户文本按布尔值直接增删。折叠路径实际由 Dp 与 alpha 动画驱动。性能优先查宽度联动、文字布局和组合态读取。

| 方案 | 布局代价与取舍 |
| --- | --- |
| 推荐 · 一次提交主内容最终宽度 + 侧栏局部 clip/reveal | Shell 保持一个 `NavDisplay` 与同一份导航键。点击时只切换一次内容约束，侧栏 overlay 内用固定测量尺寸与局部 `graphicsLayer` 平移、裁切和淡变，让主页面在收展过程只进行一次宽度调整。展开优先先让出目标槽后揭示文字，收起以短期裁切/过渡遮接缝并给互动目标明确归属。账户与标签使用固定宽度文本，Alpha 在图层读。保持实际滚动容器工作，暂停动画层的命中与重复可访问节点。必要时只在收尾提交目标约束，跳变要经大字号实拍。一次宽度跳变可能影响详情重排，验收重点检查接缝、内容遮挡与焦点。 |
| 备选 · 窄轨总是 74.dp，展开区作为临时 overlay | 主页面折叠时零宽度重测，最容易满足帧预算。展开时占住页面一部分且常驻三栏节奏变了，需 UI 审批。 |
| 备选 · 用自定义 Layout 驱动每帧约束 | 能把宽度状态读取从组合挪到测量，无法避免右侧收到不同宽度。若仍要求连续推挤整个工作区，只在同设备两档刷新率达到下述门槛时接受。避免为了过渡录制整页位图，尤其避免缓存真实详情。 |

**删侧栏 HTTP 文案。** 文案位置为 `AppSidebar.kt:157–164`。作业普通路径 `HomeworkScreen.kt:217`、带筛选的列表路径 `:962`、课件 `CoursewareScreen.kt:229–233` 均把关闭回调传给 `LegacySmartTransportWarning.kt:14–19`，并用 `ShellDestinations.kt:172–176,557–559,603–605` 的同会话标记控制显示。聚合作业 `AggregatedAssignmentScreen.kt:95–103` 挂的是作业筛选，`ShellDestinations.kt:465–480,538–558` 的独立课程平台页提示未覆盖聚合入口。教室查询在 `ClassroomScreen.kt:180–205,684–696` 的现有提示分别是引导和通道失败文案，均无法覆盖真实启用的日常明文访问。它用精确的第三方 origin，访问许可由各平台 `ClassroomPlatform.*.kt:3–7` 与 `ClassroomRemoteDataSource.kt:51–79,95–103` 联动。教室占用是单独的入口（`ShellDestinations.kt:747–752`），根据自己的数据源决定提示，不能靠同名页面继承。

实施顺序是把实际传输能力和提示接到聚合/课程平台、课件以及复用智慧教学课程源的回放入口，教室人数页用针对该数据源的风险说明。列表把它作为首项，首次加载、离线、报错、空数据和原生直接进入详情的覆盖一并核验。不可关闭意味着无关闭控件，滚动行为沿用规范 §11。验证紧凑和宽屏入口都能看到后删通用侧栏句子及仅供该关闭路径的状态。当前 `AGENTS.md` 所列 Android 授权边界比 `SmartPlatformPolicy.kt:8–18`、`history_full.md:194–196,258` 更窄，后者记录既有 2026-08-04 授权及教室路径。本波只根据已运行的代码恢复可见提示，端点、白名单、会话、ATS 与 Android 网络配置均按原路径。文档授权表述冲突交仓库所有者确认。

### 3.4 首页周历排版与掉帧

**贴边由内距产生。** `HomeScreen.kt:299–310` 在外层已经给页面左右 16/24.dp、区块间 12.dp。`:747–751` 的移动过渡分支给周历卡只有 8.dp 横向、12.dp 纵向内距，`:1002–1005` 非 Pager 分支为 16.dp。选中日期标题和事件组同跨容器宽度，`:1159–1165` 已有 12.dp 垂直间距，`:1526–1544` 事件行只隔 2.dp 且各行本身又有 12.dp 内距。密集事件由一张 24.dp 外卡包住，多条近贴外框的底色叠满整张卡。建议共享日历内容布局，周卡横内距 16.dp、纵 14–16.dp，日历+图例和日期+列表分成两组，日期标题到首事件保留 12.dp、组之间用 10–12.dp。选中日的事件按类型分组或作为同一组的连续 Lazy 项。验证大字允许换行，在紧凑 4 列／常规 7 列下仍保有 48.dp 触区。用键绑定日期与事件，保留原本从日详情左/右滑切周的入口。

| 路径 | 可确认的问题 | 如何测与修 |
| --- | --- | --- |
| 周历单一的超大 Lazy 项 | `HomeScreen.kt:299–310,346–367,1427–1520,1526–1548`。日内所有项目在 Column 构建，父列表只能整块组合/测量，为作业密集日引入可复现的线性成本。 | 固定同一日分别载入 0、8、30、80 条脱敏事件，从周历上方经过全组快甩。拆成周历、日期标题、以稳定业务键（必要时加事件种类和日期）标识的 Lazy 事件项，保留分组位置、课表详情入口和周手势。对比 Lazy 首屏组合和 measure 数量、P95/P99。 |
| 横向 Pager 进入页面与 settle | `HomeScreen.kt:722–731,752–817,852–896,985–997`。每个新可见页在 composition 中按输入 `remember` 构建日历，选中日 transition 又各自构建。模型对课程/手动/实验/考试数据过滤排序，见 `HomeAgenda.kt:64–104` 和 `HomeSchedule.kt:121–127`。一次垂直滑动且周页已缓存时 `remember` 通常命中。 | 分别记录首次滑入周历和首次横滑、来回滑周、settle、随后纯垂直滚动。复用同一按周键的数据结果，必要时将稳定输入索引与构造移到工作协程。以同一数据代际加 `weekStartDate` 缓存当前及邻周，限制容量，保留旧内容并取消过时结果。按日期键给 Pager，独立事件按稳定键。改宽/字号时用可重置的一次高度求解，现有 `calendarHeightPx` 在 `:722,812–815` 只增且高度又回灌给 Pager，避免增长回路和停留在旧字号。保留 settledPage 与手选周约束。 |
| 7 个日期格中的子组合与动画 | `HomeScreen.kt:1112–1127,1273–1311,1330–1347`。外层为分列的 `BoxWithConstraints`，每格再建一个用来决定红条宽和是否显示绿勾。颜色按背景的 `remember(background)` 已存在（`MonetSemantics.kt:114–115`），背景、主题变更及格子首建才会重新求解。每格有两个动画，圆角值在组合读，缩放在 layer 内读。 | 只留一次响应式断点。用已测列宽或轻量绘制/布局决定 70% 红条与勾宽。按未选/今天/选中和实际 hover/pressed 面最多预解几套颜色，标记与实际背景对比。把动态圆角限定在视觉节点，保留触区固定。分别测轻点、按住后滚动取消和普通滚动。 |
| 时钟范围、更新来源与列表稳定性 | `HomeNowCard.kt:51–59` 每 30 秒更新的是 `rememberHomeSchoolTime`，根 `HomeWorkspace` 在 `HomeScreen.kt:275–277` 读取返回值并以分钟求 sessions。不是 `HomeNowSection` 自己定时。原始 `nowInstant` 来自 `ShellDestinations.kt:297–299` 及作业 model 的 `HomeworkScreenModel.kt:109–113`，作业状态刷新时才变化。它进入 `HomeScreen.kt:258–271,761–783,859–885` 的数据 key。最外层 Lazy 项均已有 key。格内 `:1116–1122` 使用 `chunked` 和日期 lambda，事件组 `:1526–1534` 用遍历排列。 | trace 对照 tick 前后及数据刷新时滚动。把会话倒计时的观察压到锚点小范围，分钟/上课结束触发由共享时钟提供，保留空态锚点切换。周历依赖真正会影响它的快照和时间粒度，按时间区和实际 `Instant` 边界保持 DST／北京时区及 24:00 语义。仅在 trace 表明跳过失效时调整参数结构与回调。 |
| 壳层滚动报告 | `TopScrollContainers.kt:43–72,101–152` 用 `snapshotFlow` 跟随滚动，`ShellPageScaffold.kt:205–225,359–375` 消费通报。一直属于随滚实际热路径，报告会不会连整页重组待 trace。 | 纯纵向稳态与去掉报告的诊断构建对照。若存在壳层热读则促使消费落在玻璃绘制和业务阈值，将 UIKit 桥、回弹和短页玻璃排序保留。 |

**量化。** Stage D0 在真实平板做固定系统设置的 profileable 或 release 等价基线和改后采样，同一版本数据、脱敏账号或本地样例，同方向同速度，先预热再各不少于 10 轮。分开采纯纵滚、周历首入视口、来回横滑/settle、跨计时 tick、同步/缓存刷新、侧栏折叠与连续切页。用 Perfetto FrameTimeline 和可用的 Compose tracing 定位 UI/RenderThread/GC/SurfaceFlinger，记录事件、组合/重测/绘制和进程内耗时。能运行 Macrobenchmark 时记录 `frameDurationCpuMs` 和 `frameOverrunMs` P50/P90/P95/P99 及超过 deadline 的比例。60 Hz 预算 16.67ms、120 Hz 预算 8.33ms，按实测刷新模式分别记录。提议固定交互的 P95 overrun ≤ 0、超时帧 < 1%、P99 公开对比且不出现连续掉两帧，侧栏 NavDisplay 每次稳定折叠产生至多一次目标宽度变更。模拟器验证布局和手势功能，实机 trace 决定耗时结论。 [Compose 绘制阶段](https://developer.android.com/develop/ui/compose/performance/phases) · [Android 帧指标](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics#frametimingmetric)

### 3.5 功能切换统一为纯淡入淡出

| 入口 | 当前行为与证据 | 提议 |
| --- | --- | --- |
| 宽屏 NavDisplay | `ShellLayout.kt:122–135` 的 `fadeIn(defaultEffectsSpec()) + scaleIn(initialScale = 0.985f, …)`，所有 push/pop/predictive spec 共用，出口单 fade。 | 改为同一纯 opacity spec，去掉 scale，所有宽屏壳应用。 |
| 非 iOS 紧凑共享导航 | `ShellLayout.kt:313–343,345–375,377–407`，Android push：slide+0.96→1.0，pop/predictive：slide+1.10→1.0，出口 1.0→0.90。Desktop 三处走 None。 | Compose 接管的一级与应用级路由统一 fade，可 seek 的返回沿当前进度反向、取消。 |
| Android 原生二级页面 | `ShellNavigator.kt:165–189` 直接转系统 Activity 的路径绕过 NavDisplay，`MainActivity.kt:59`、`NativeDetailActivity.kt:88` 直接 `startActivity`，代码上无本地显式 crossfade。强制路由 `ShellLayout.kt:92–99` 直接画目标页。 | 常规跨功能入口包含这种页面时，单独评估 Android 宿主 open/close 动效及系统 predictive-back 边界，保持 Activity 与生命周期分工。 |
| iOS 原生导航／Tabs | `ShellLayout.kt:315–316,347–348,380–381` 原生分支 None，Compose fallback 单独保有 slide（`:334–341,366–373,399–406`）。UIKit `TabRootNavigationController.swift:195` 和 `NativeNavigationController.swift:107` 执行原生 push。`NativeTabsController.swift:332,462` 分别应用原生 Tab 选择。 | 原生动画遵循 UIKit/仓库规范。iPad 若使用共享宽屏 NavDisplay，则适用宽屏 fade。 |
| 页内场景 | 首页日切换 `HomeScreen.kt:852–855,1025–1029` 已淡变，课表 `CourseScheduleScreen.kt:327–355` 的周切换为有方向的日历导航，外观 `AppearanceScreen.kt:214–219` 为 Crossfade，搜索壳 `ShellPageScaffold.kt:312–329` 的动效是局部控件展开。 | 路由规范只用于功能和 Tab。页内切周、原生系统返回、底栏与胶囊的状态动效按各自语义验收。 |

正常统一 `fadeIn(tween(180, easing = FastOutSlowInEasing)) togetherWith fadeOut(tween(180, easing = FastOutSlowInEasing))`，减动改两端 120ms `LinearEasing`，禁用 `SizeTransform`。壳底固定为当前 `pageCanvas`。若两张页面同时半透明形成明显中间亮度凹陷，测试错峰淡出或底层共用恒定画布，不加空间变化。保留快速连点、重复选择和 Android predictive cancel 的语义。验收时检查不重复处理输入、旧页离场后无可达焦点、shell 顶栏标题与当前路由一致。

`ShellNavigator.kt:63–64,165–198` 的普通 Tab 跳转会 `backStack.clear/add` 并先 `yield()`，更换目标会移除旧 entry。会话持有 model，界面局部滚动、过滤、当前详情、搜索状态未必与 entry 同寿命。先标记状态所有者，保持相同 route/entry key，首页/课表/作业/邮箱等把确需跨 Tab 恢复的 scroll/selection 留在已有 owner 或明确的 SaveableStateHolder key。临时表单和详情按各自的返回约定恢复。对照重复进入、快速交替、More 子目的地和持有缓存的加载/失败，确认没有因重新请求或重新初始化引起空白闪烁。

## 四、Wave D 实施计划与验收

[原蓝图 §2.6](m3-expressive-redesign.md#26-设置和回退壳--wave-d) 的设置、底栏和图书馆纳入同一轮。以真实设备的宽屏表现作为设计验收，保留各端原生导航与平台能力。

### 4.1 按依赖实施

| 阶段 | 改动及预计文件 | 单独回退边界 |
| --- | --- | --- |
| D0 · 证据基线与提示覆盖 | 留存 Wave C 同机明暗、暖粉/睡莲宽屏空态及四来源作业的脱敏基线，采 §3.4 帧时序。更新页内 HTTP 提示与触发条件，涉及 `LegacySmartTransportWarning.kt`、`ShellDestinations.kt`、`ShellUi.kt`、`AuthenticatedSession.kt`、`HomeworkScreen.kt`、`AggregatedAssignmentScreen.kt`、`CoursewareScreen.kt`、`PlaybackWorkspace.kt`、`ClassroomScreen.kt`、`AppSidebar.kt`。占用页单独核查（`ClassroomOccupancyRemoteDataSource.kt:19` 的校历入口走 HTTPS）。 | 安全提示覆盖与 UI 调色独立提交。回退壳时保留经验证的页内提示。 |
| D1 · 统一表面与状态 | 优先 `ExpressiveSurfaces.kt`、`WorkspaceStates.kt`、`ExpressiveShapeMark.kt`、`ExpressiveStatusIndicator.kt`，按需加入薄详情外框。分别迁移 `AssignmentIgnoreUi.kt` 和四来源、`AssignmentDetailComponents.kt`、`CourseScheduleScreen.kt`、`ClassroomScreen.kt`、`ClassroomOccupancyScreen.kt`、`ExamScheduleScreen.kt`、`GradeScreen.kt`、`MailboxScreen.kt`。再迁课件、回放、图书馆和其余页按表核差。 | 分页或分组回退外框和选中样式，继续使用现有主题 ID 与业务状态。 |
| D2 · 按压、侧栏和功能过渡 | `ExpressiveTokens.kt`、`GroupedCardRow.kt`、`ConnectedChoiceRow.kt`、`FrostedChromeSurface.kt`、`CompactAppTopBar.kt`、`AssignmentListWithScrollToTop.kt`、`MoreWorkspace.kt`、`HomeScreen.kt`。完成 `AppSidebar.kt` 与 `ShellLayout.kt` 的单次宽度提交、共享指示器和 fade。需要跨 Activity 或平台无障碍接线时走对应宿主文件。 | 纯 fade、侧栏测量方案、按压组件独立回退，优先保留修正过的触区与可访问反馈。 |
| D3 · 首页性能与周历节奏 | `HomeScreen.kt`、`HomeCard.kt`、`HomeNowCard.kt`、`HomeSchedule.kt`、必要的 `HomeAgenda.kt`。按 D0 采样结果实施事件懒化、周缓存、计时读隔离或约束降级，分别采样复核，减少一次同时改动多条热路径。 | 周数据构造、布局、动画各自可回退，保留日历与提醒正确性。 |
| D4 · 设置、底栏、图书馆收口 | `SettingsScreen.kt`、`AppearanceScreen.kt`、`CompactBottomNavigation.kt`、`AuthenticatedAppShell.kt`、`ShellLayout.kt`、`ShellPageScaffold.kt`、`BottomBarClearance.kt`、`FloatingActionPill.kt`、`LibraryScreen.kt`。补齐 §3.1 剩余自定义交互，回归 `GradeScreen.kt` 胶囊。 | 先提交底栏 underlap 和净空合约，再换材质/指示器。必要时回退底栏外观并保留正确的净空计算。 |

### 4.2 原定三项的具体落地

**设置。** `SettingsScreen.kt:248–305,681–699` 已使用部分亮卡。以当前外观入口为首组，复用亮面和选色小纸片，组内顺序按账户/登录、课程体验与功能、导航及本机行为、更新与关于、本地数据/会话收拢。同组直接排可访问行，内侧只在有状态意义时着色。现有开关及时反馈，保存失败留原有提示。平台仅有的后台启动与托盘仍在它的组。清缓存、全量清理、退出各走原来的确认和范围。

**紧凑非 iOS 底栏。**

- `CompactBottomNavigation.kt:188–218` 是全宽 `NavigationBar` 与每个 `NavigationBarItem`，由 `bottomNavSections` 提供自定义入口。Android/桌面共享。iOS 紧凑分支沿用 UIKit。推荐保留现有可见入口和语义后，以同层胶囊实现安定的磨砂底与共享 X 方向指示器。选中依据按钮实际 bounds，按 §3.3 的方式绘制。窄窗或大量入口时，标签重排、大字适配和 ≥48.dp 点击区域优先。只有全部通过才选 `ShortNavigationBar`，可先在现有布局换渲染。基线磨砂使用现有 tint、0.75.dp 高光和轻阴影，无需在本波增加实时背景 blur。
- `ShellLayout.kt:302,554–560` 按实际一级可见集合显示底栏。当前宿主按 `AuthenticatedAppShell.kt:76–85` 的 80.dp + 系统 inset 估算，`ShellPageScaffold.kt:134–153,372` 却用 `!showBack` 等条件预留空间，Android 根页与桌面主页面仍可能把净空加在视口外。收敛到一条真实 `showsCompactBottomBar` 与运行时完整遮挡高度来源。测量契约为栏体高度 + 底部悬浮间距 + 系统 inset，由壳层一次汇总。`destinationBottomClearance` 在列表末尾再加需要的内容间隙。首帧给稳定 fallback，获得真实尺寸后使用测高。隐藏、二级页、横屏、手势/三键导航、IME 和桌面矮窗口分别验。非滚动控件按安全区单独处理，避免 inset 叠加。固定周表已有专门占位（`ShellDestinations.kt:401–419`），浮动底栏引入后需保持可读栅格并检查静态模式边界。iOS 上报的原生完整栏 frame 不二次叠加。
- 磨砂的实色回退、键盘状态和 60/120Hz 指标共同验。底栏浮在内容上，列表最后一行能滚到上侧触达，背景在胶囊下仍可见。用 `BottomUnderlapRenderTest` 扩展普通/浮条共存、底栏隐藏、按实际测量高度和大字调整的对照。

**图书馆。** `LibraryScreen.kt:185–208,244–269,587–649` 现有续借条已经按 `actionBarHeight + actionBarBottom` 给列表留位，但材料固定，而且 inset 取值受 `LocalBottomBarClearance` 是否大于 0 的分支影响。把现有操作内容传给 `FloatingActionPill`，保留全选、续借选中数量、忙碌态与 `AppleAlert`。使用真实的底部占位加 10.dp，横向安全区应用到浮层定位。浮层的实际高度只回报一次，列表底部计算合成遮挡时去重，顶部账户、当前／历史组随列表走，空选项隐藏。iOS 走实体胶囊，Android/桌面复用磨砂。

迁移前修正两个共享时序细节。`FloatingActionPill.kt:42–45` 的隐藏早退在组合期回报 0 并跳过 `AnimatedVisibility` 的 exit。应让离场和测高生命周期对齐，退场过程中保留必要净空、结束后清零。`:50–53` 用 `it / 6` 计算入场位移，较高内容会超过 8.dp，添加上限。同步回归成绩自选胶囊（`GradeScreen.kt:837–852,906–932`）、撤销条与回顶按钮的层间避让。

### 4.3 验收矩阵

| 轴 | 验收条件 |
| --- | --- |
| 主题 | 15 色卡 × 标准/撞色/浓郁 × 浅/深/纯黑跑角色、前景和透明合成断言。真实 Android 壁纸取冷暖样本，含暗色壁纸+OLED、增强对比和减少透明度。人工必看交大蓝、日出·印象、睡莲、圣乔治马焦雷、山茶粉紫、埃特勒塔、威尼斯礁湖、日本桥和最浓样本。主体文字和状态标签 ≥4.5:1，大字、关键图标、语义 mark 与焦点 ≥3:1。对白卡/画布和选中对比留取样位置与 ARGB。如遇移动选中状态底色失配，优先修角色和配对。 |
| 三栏与业务 | 应用左轨折叠前后，中栏独立滚动，详情容器在未选择、加载、失败、已有内容保持同边界。逐页走表，重点是一屏混有四来源的作业、课程紧凑/常规/非教学网格、两类教室、考试、成绩自选、邮箱文件夹及右详情、课件/回放内部分栏。状态覆盖正常、首次加载、空、失败/部分失败、离线缓存。 |
| 按压与路由 | 触屏点中心和四角、按住、拖离取消、反向连点、键盘焦点和 Space/Enter、触笔/鼠标、1.5× 字体。记录无直角 ripple、触区 ≥48.dp、指示器连续跟随，减动无空间过冲。逐帧检查路由尺寸/坐标固定、仅不透明度变化、旧页焦点清除。验 Tab 还原、原生返回和手势取消，以及应用切页不重拉有效缓存。 |
| 底栏和悬浮层 | Android 窄屏和横屏、Windows/macOS 宽窄窗口，手势/三键导航、IME、放大文字、自定义和物理在线隐藏。内容视口到底，滚到最后一行能从 dock/浮条上方操作。图书馆空选、选中、全选、撤销选中、超期、一次/批量续借、失败、退场高度和成绩胶囊都验证。 |
| 帧时序与设备 | Android 平板真机做 §3.4 分场景可量化门槛，平板 AVD `BJTU-API36-tablet-x86_64` 及手机 AVD 走 Device panel。Windows/macOS 看折叠、窄宽、触控板、多刷新率和高 DPI。iOS 26+ 签名模拟器检查原生顶部透明、上滑玻璃、短页回弹、系统按钮及测高 sheet，支持时在 iPad 复核宽屏。 |
| 网络提示 | 所有实际启用旧 HTTP 的入口在未选/加载/错误/缓存/正常状态展示文案且无关闭控件，侧栏不存在通用占位。网络端点/协议、域路径约束和授权测试仍按现有行为。 |
| 自动化与交付 | 复用 `ExpressiveSurfacesTest`、`MonetVariantTest`、`MonetSemanticsTest`、`FrostedChromeAndSidebarTest`、`AppSidebarRenderTest`、`BottomUnderlapRenderTest`、`HomeWaveBTest`、`HomeDiscountRemindersUiTest`、`CourseWeekNavigationGroupTest`、`NativeNavigationBoundaryTest`、`GradeHeroAndPillRenderTest`、`LibraryModelTest`、作业与教室既有测试。新增用例聚焦现有覆盖缺口，包括 4 来源同图、详情各状态背景、唯一滑动指示器、窗口折叠保持 entry、各旧 HTTP 入口提示与胶囊净空。后续 PR 按 DESIGN §14 逐项填写并记录未实测边界。 |

实施时以 Java 21 从 `multiplatform/` 运行 `./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows`（Windows 用 `./gradlew.bat`，x86_64 AVD 设置 `BJTU_ANDROID_ABIS=x86_64`）。Mac 加 `./gradlew :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64 :shared:iosSimulatorArm64Test`，按仓库文档以 `CODE_SIGNING_ALLOWED=YES`、`CODE_SIGNING_REQUIRED=YES`、团队 `34S53DC6T6` 构建模拟器并验证签名。现有 Windows 全量 desktopTest 的六项平台失败记作已知基线，实施阶段仍要核对测试名称和原因，分别报告新失败。

## 五、需审定的设计决定

1. **规则勘误范围。** 新反馈与 `DESIGN.md` §7 中「侧栏底部风险提示」「fadeIn 加轻缩放」以及 Wave C 的「详情外框走画布」相冲突。按本规划先批准「风险提示迁入对应功能页」「共享功能切换纯淡变」「右栏始终亮内容卡」。这次只提交报告，正式实现前由规范所有者确认这些条目的更新范围，并处理第三节记录的历史 Android/教室授权表述差异。
2. **侧栏折叠时的页面动作。** 建议保留展开/收起两档真实宽度，将主页面重排压到一次。若要求整个三栏持续跟着侧栏逐帧动，先用 D0 基线比较实机预算。若优先零重测，可审批覆盖式展开方案。
3. **壳层触感与右栏选中强调。** 默认执行 0.98 的下压、轻微可见回弹与同形状态层，32.dp 视觉/48.dp 触区。如平板预览仍偏弱，再比较 0.96。默认成绩选中保留亮纸和主色短条，明显的 `secondaryContainer` 只保留在有明确语义的控制组或业务锚点。
4. **跨原生宿主的范围。** 共享宽屏与非 iOS 紧凑 Compose 路由统一 fade。Android 从应用中心另启 Activity 是否也完全淡变须在专项测试中确认系统返回体验后定稿。iOS UIKit 本地导航仍按项目规范。
5. **设备证据门槛。** 现有截图已证实一部分配色与布局问题。首页与折叠的掉帧主因、暖粉对应色卡及全主题矩阵需在 D0 实际捕获。建议在测试设备固定色卡、字体、窗口尺寸与高刷档，避免把环境差异写成改动收益。
