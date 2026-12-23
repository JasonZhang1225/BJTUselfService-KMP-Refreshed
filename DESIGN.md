# BJTUselfService 外观与交互设计规范

本文件规定“交大自由行 KMP”各端界面应该长什么样、怎么交互，适用于所有开发者和 AI 编码代理。目的只有一个：**新功能第一次提交就符合现有设计，不靠用户实机挑错、来回返工。**

- 规则用 **必须 / 禁止 / 建议** 三级表述。“必须”“禁止”是硬性要求，不满足的 PR 视为未完成；“建议”可以有理由地偏离，但要在 PR 说明里写出理由。
- 本文描述的是**当前代码已经在用的做法**，每条都给出参考实现。代码与本文冲突时，先以代码为准，并把冲突告诉用户，不要自行“统一”成第三种样子。
- 本文总结自项目历次用户验收（M17 液态玻璃壳、Duo 横屏、图书馆、作业搜索、ChatGPT 插件页、2.0.4 外观与 Material 3 Expressive 升级）和 Apple Design / Google Material 3 Expressive 规范。写不进本文的新情况，**先问用户，不要自行发挥。**
- 2.0.4 Expressive 调研证据与逐页实施细则（已完成并归档）见 [`docs/archive/2.0.4-plans/m3-expressive-research.md`](docs/archive/2.0.4-plans/m3-expressive-research.md) 与 [`docs/archive/2.0.4-plans/m3-expressive-redesign.md`](docs/archive/2.0.4-plans/m3-expressive-redesign.md)。

---

## 1. 总体原则（先读这一节）

1. **让系统画系统该画的东西（iOS 纯原生红线）。** iOS 上顶栏、底栏、返回按钮、栏内按钮、弹层外壳、搜索框、日期选择器、下拉菜单都交给 UIKit 原生控件，由系统自动渲染液态玻璃。Compose 只画页面正文。**禁止在 iOS 上用 Compose 仿造玻璃、仿造导航栏、仿造 sheet 外壳。**
2. **内容在玻璃下面流过。** 玻璃要有东西可以折射才是玻璃：滚动内容必须从屏幕顶边开始画，靠内容内边距让开顶栏，滚动时穿到栏后面。顶栏下方留一条纯色带子是最常见的返工原因。
3. **静止时干净，滚动时出现材质。** 页面在顶部时顶栏透明、只有标题和按钮；内容滑进栏后才逐渐出现玻璃。
4. **分层共生：原生壳 × Expressive 内容 × 非 iOS 磨砂壳。**
   - **iOS 壳层**：100% 走 UIKit 原生液态玻璃与原生滚动物理；
   - **Android / macOS / Windows 壳层**：顶栏悬浮按钮、紧凑底栏、浮动操作胶囊与回顶按钮统一采用集中封装的类液态玻璃磨砂材质（`FrostedChromeSurface`，借鉴 FlClash 视觉配方，仅限壳层与悬浮控件，不蔓延到正文卡片）；
   - **四端共享内容层**：统一采用 **Material 3 Expressive**（有情绪张力的莫奈画布与容器层次、分组卡片形状、强调字阶、有机几何纸片点缀与有界空间弹簧反馈）。
5. **有表现力且克制。** 每屏建立一个清晰的内容视觉锚点（如下一节课倒计时、48h 截止数、加权平均分），顶栏仍至多一个页面级动作；不堆叠双层玻璃、不在卡片内再套带底色的完整卡片（信息胶囊 / 小块见 §8）、几何纸片只在指定锚点（首页状态卡、登录品牌区）与加载态 / 空状态克制使用。
6. **立即响应、Q 弹可打断。** 按下立即有弹性视觉反馈，不等网络；空间形变使用可控欠阻尼弹簧（`MotionScheme.expressive()`），颜色与透明度保持临界阻尼无过冲；手势驱动的动画 1:1 跟手、随时可抓住或反向。
7. **每个状态都有样子。** 加载、空、错误、部分失败、正常五种状态都要设计，错误就地说明，不只弹 toast。

Apple 的八条设计原则（Purpose / Agency / Responsibility / Familiarity / Flexibility / Simplicity / Craft / Delight）与 Google Material 3 Expressive（物理弹簧、形状形变、强调排版、情感化色彩与容器层次）共同构成这些规则背后的理由；遇到本文没写到的情况，用它们判断，然后问用户。

---

## 2. 平台分工

| 端 | 顶栏 | 底栏 / 导航 | 弹层 | 图标 |
| --- | --- | --- | --- | --- |
| iOS 26+（iPhone / iPad 紧凑） | 原生 `UINavigationBar`，系统液态玻璃；滚动后出现 `UIGlassEffect(.regular)` 顶栏材质 | 原生 `UITabBar`（玻璃底栏） | 原生 `UISheetPresentationController`，玻璃背景 | SF Symbols |
| iOS 18–25 | 同一套原生控件，宿主自动回退 `UIBlurEffect(.systemMaterial)` | 同上 | 同上 | SF Symbols |
| iPad 宽窗口 / 横屏宽屏 | 侧栏 + 列表—详情；宽窗口详情不走原生 push，可能由 Compose 自绘顶栏（苹果样式搜索头） | `AppSidebar` | 同 iOS | SF Symbols / 自绘 |
| Android | Compose `CompactAppTopBar`，悬浮返回与栏内按钮采用类液态玻璃磨砂材质（`FrostedChromeSurface`）；二级页由 `NativeDetailActivity` 承载 | `CompactBottomNavigation`（支持 Expressive 短栏/磨砂悬浮风格） | `AppleSheet` 回退为 Material `ModalBottomSheet`，`AppleSheetOrAlert` 与 `AppleAlert` 回退为 `AlertDialog` | Compose `Canvas` 自绘 |
| macOS / Windows | Compose 自绘顶栏，悬浮返回与动作按钮采用类液态玻璃磨砂材质，支持悬停、右键、键盘 | 宽屏侧栏 `AppSidebar` / 窄窗 `CompactBottomNavigation` | Material 回退 | Compose `Canvas` 自绘 |

页面代码**不判断 iOS 版本、不判断是否有玻璃**：只要按第 3 节接入统一骨架，平台差异由壳层和宿主处理。

> 项目不引入 Material Icons 等图标库。iOS 原生栏用 SF Symbols；Compose 里的图标沿用 `Canvas` 自绘（参考 `TopBarRefreshIcon`、`TopBarSearchIcon`、`TopBarSyncedIcon`）。

---

## 3. 新增一个功能页面：必做清单

新页面（一级入口或二级页）**必须**全部满足下列各项，才算接入了液态玻璃顶栏。参考实现：图书馆 `feature/library/LibraryScreen.kt`、更新日志 `feature/changelog/ChangelogWorkspace.kt`、ChatGPT 插件页 `feature/settings/AiAssistantSettingsScreen.kt`。

1. **路由有原生标题。** 在 `feature/shell/NativeShell.kt` 的 `nativeRouteTitle()` 给新路由返回非空标题。返回空串意味着“这页自己画顶栏”，宿主会隐藏系统导航栏，只有写信这类“返回前要先确认”的页面才允许这样做。
2. **用 `DestinationPage` 包页面，并打开 `scrollUnderTopBar = true`。** 位置在 `AuthenticatedAppShell.kt` 的 `SectionDestination`。
3. **页面主滚动容器用 `TopScrollLazyColumn` 或 `TopScrollColumn`**（`feature/shell/TopScrollContainers.kt`），不要直接用 `LazyColumn` / `verticalScroll`。只有它们会向壳层上报真实滚动偏移（驱动玻璃浓度），并在 iOS 上把滚动物理交给 UIKit。
4. **顶/底留白加在滚动内容的 `contentPadding` 上，不加在布局上：**

   ```kotlin
   val topClearance = LocalTopBarClearance.current
   val bottomClearance = LocalBottomBarClearance.current
   val listState = rememberLazyListState()
   TopScrollLazyColumn(
       state = listState,
       modifier = modifier.desktopTouchScroll(listState),
       contentPadding = PaddingValues(
           start = 16.dp, end = 16.dp,
           top = 16.dp + topClearance,        // 首项让开顶栏，但视口从屏幕顶开始
           bottom = 16.dp + bottomClearance,  // 末项让开底栏/安全区
       ),
       verticalArrangement = Arrangement.spacedBy(12.dp),
   ) { /* … */ }
   ```

   - **禁止** `Modifier.padding(top = …)`、`Spacer(height = 状态栏高度)`、`statusBarsPadding()` 之类把视口顶边压到栏下面的写法。那样栏后只剩一片纯色，玻璃没有内容可折射——这就是“顶部白条”返工。
   - **禁止**在页面里再加 `navigationBarsPadding()` 或固定底部留白；底部净空只用 `LocalBottomBarClearance`。
   - 底部同理：滚动视口一直到屏幕底边（iOS 在底栏下面），净空只作为滚动内容末尾的留白。**禁止**用 `padding(bottom = …)`、`Spacer` 或 `heightIn(max = …)` 让视口在底栏/安全区上方截止——那样滑动时内容会在离底边一条处被硬切掉，下面空一条。
5. **页头（账户卡、分段、筛选条）作为列表首项随内容滚动**，不要钉在列表上方的固定头部里。固定头部会挡住内容进入栏后，横屏矮视口还会被挤成一条缝。
6. **顶栏动作只用声明式参数**（`refreshable`、`idleStatusText`、`onStatusClick`、`topBarActionLabel` + `onTopBarActionClick`、`search`），**禁止**传 `topBarAction = { … }` 这种 Composable lambda。宿主画不了 Compose lambda，只要传了它，整条顶栏就会退回 Compose 自绘，iOS 液态玻璃顶栏随之消失。
7. **页面不画自己的标题行和返回箭头。** 原生栏已经显示居中标题和系统玻璃返回按钮；页内再写一遍大标题或返回箭头属于重复。
8. **宽屏单独看一遍。** 宽窗口下详情窗格里的 `TopScrollColumn(enabled = false)` 仍须能用滚轮/触控板滚动。

### 例外：内容滚不进栏后的页面

| 情况 | 用法 | 现有例子 |
| --- | --- | --- |
| 固定头挡在列表上方，内容永远到不了栏后 | `staticTopBar = true`（栏保持顶部样子，不做透明→玻璃过渡） | 课表、教室详情、占用详情 |
| 不可纵向滚动的全览表格 | `keepsTopBarInset = true`（整块停在栏下 + 8.dp 呼吸） | 课程表色块概览 |
| 需要把标题栏压矮 | `denseTopBar = true` | 教室查询详情 |

用例外之前先确认：能不能把固定头改成列表首项？大多数情况可以，应优先改成首项。

---

## 4. 顶栏

### 4.1 标题

- iOS：宿主居中显示一个原生标签，21pt 半粗、随动态字体缩放；`prefersLargeTitles = false`，一级页和二级页都用紧凑居中标题。**不要**改回大标题，也不要用 `UINavigationItem.title` 的系统标签显示标题（它会被右侧按钮组挤得左右漂移）。
- Compose 回退顶栏：`headlineSmall` + `FontWeight.Bold`，单行省略；一级页左缘 20.dp，二级页跟在返回箭头后；内容行固定 52.dp（`denseTopBar` 为 40.dp），保证有无状态按钮时标题都在同一高度。
- 标题用具体名词（“图书馆”“作业详情”），不用“详情”“页面”这类泛称。动态标题（选中的教学楼、邮件主题）由壳层回报覆盖静态标题。

### 4.2 玻璃材质

- 页面在顶部时顶栏**透明**，只有标题和按钮；内容滚进栏后，玻璃随滚动距离在 52.dp 内从 0 渐变到 1。
- 浓度直接跟随滚动位置，不另加动画。这样不会滞后于手指、不会过冲，也天然满足“减少动态效果”。
- iOS 顶栏玻璃是宿主的 `NativeNavigationBarGlassView`，色调向页面背景色靠（`appBackgroundUIColor` 40%），不在深色内容上显得像一条亮带。页面不需要也**禁止**自己再画一层渐变、模糊或分隔线。
- 内容不满一屏时上拉回弹，内容也会滑进栏后；`TopScroll*` 容器已把回弹位移算进去，这是不能绕开统一容器的另一个原因。iOS 宿主通过 `NativeScrollController.setOverscrollTranslation` 将 UIKit 物理回弹位移只作用在滚动容器图层上，使回顶按钮、撤销条等悬浮层保持原位、不随列表回弹移动。

### 4.3 哪些按钮放顶栏

放进顶栏的只有**导航栏级**信息和动作：

| 类型 | 声明方式 | iOS 位置与样式 | 说明 |
| --- | --- | --- | --- |
| 返回 | 壳层自动 | 左侧，系统玻璃返回按钮 | 页面不画返回箭头 |
| 刷新 | `refreshable = true` | 右侧最靠边，圆形玻璃按钮，SF Symbol `arrow.clockwise` | 项目**不使用下拉刷新**，可刷新页一律用它 |
| 同步状态 | `idleStatusText` + 可选 `onStatusClick` | 刷新按钮左侧，圆形玻璃按钮；已同步 `checkmark.circle`，失败 `exclamationmark.triangle`，其他 `info.circle` | 只有点开能看到详情时才可点；不可点时降为灰色 |
| 忙碌（登录中/同步中） | 壳层根据 `isRefreshing` / 登录状态自动替换 | 与刷新按钮**同一个 32×32 槽位**的原生转圈 | 不另起一行进度条、不改标题位置 |
| 页面级动作（至多一个） | `topBarActionLabel` + `onTopBarActionClick` | “今”“添加到日历”“导出”在左侧，其他动作的位置由宿主决定（可能并入右侧组）；圆形玻璃按钮 | 一个页面只能有一个 |
| 搜索 | `search = PageSearchState` | iOS 26+ 系统 `UISearchController` 搜索按钮，收起时在左侧，展开铺满整条栏 | 输入、展开收起动画全由系统负责 |

**不进顶栏**的：筛选、排序、视图切换、批量操作、“提交”“上传”这类业务动作。它们放在内容区，例如列表首项的筛选 banner、`FilterChip`，或浮动胶囊（第 6 节）。

### 4.4 顶栏按钮的样式规则

- **iOS 一律是系统玻璃按钮。** 由宿主用 `UIBarButtonItem` 生成，系统在 iOS 26+ 自动给出圆形液态玻璃；相邻按钮自动合并为一个玻璃胶囊组。按钮载体固定 32×32，SF Symbol 18pt semibold。
  - **禁止**在宿主里对栏内按钮设置 `sharesBackground = false`：所有按钮都退出共享背景时，UIKit 根本不创建栏背景，整条栏变成全透明（已实机验证）。
  - **禁止**在玻璃按钮里再套胶囊、描边、底色，或用 `UIButton.Configuration.glass()` 自己做玻璃——会变成“玻璃里套玻璃”，文字按钮还会被压成扁胶囊。
  - 文字型动作（如“今”）也用同一个方形载体，系统给它画成圆形玻璃；需要单独成圈时放进独立的 `UIBarButtonItemGroup`。
- **图标由文案决定。** 宿主 `ContentView.swift` 的 `symbolName(for:kind:)` 按 `topBarActionLabel` 关键字选 SF Symbol（“写信”→`square.and.pencil`，含“日历”→`calendar.badge.plus`，含“导出”→`square.and.arrow.up`，其他回落到 `ellipsis.circle`）。新增一种页面动作时，**必须**同时在这里加映射，并确认位置（左/右）符合 4.3；不要让新动作显示成 `ellipsis.circle`。
- **Compose 回退顶栏与非 iOS 类液态玻璃壳**（Android、macOS、Windows、iPad 自绘栏）沿用同一语义与槽位：视觉 32–36.dp 圆形按钮（外槽固定触区 ≥ 48.dp）、图标 16–18.dp。Android / macOS / Windows 壳层的返回、搜索、刷新与状态按钮统一通过集中材质封装 `FrostedChromeSurface` 呈现类液态玻璃质感（半透明主题 tint、0.5–0.75.dp 顶部高光发丝描边、2–4.dp 轻阴影、无默认水波纹套皮，改用同形柔和状态层 + `fastSpatialSpec` 分级按压回弹 1.00→0.92→1.02→1.00，禁用态降低不透明度）；实时背景模糊仅在满足 60/120 Hz 帧预算的前提下作为可选增强，超预算或低版本自动回落基线磨砂 tint；开启「减少透明度」或「增强对比度」时一律回退高对比实色。直接复用 `TopBarRefreshCircle`、`TopBarStatusCircle`、`TopBarSearchCircle`、`TopBarBusyStatusCapsule`，不要另写一套，且 **iOS 绝不调用该类磨砂壳**。
- 每个顶栏按钮**必须**有无障碍标签（“刷新”“已同步，点按查看同步详情”“回到今天”）。

---

## 5. 弹层：警告框（Alert）与 sheet

### 5.1 先选对类型

| 类型 | 组件 | iOS 呈现 | 什么时候用 |
| --- | --- | --- | --- |
| 警告框 | `AppleAlert`（`feature/shell/AppleAlert.kt`） | 系统 `UIAlertController`，屏幕中央的液态玻璃卡片，不能下滑或点外部关闭 | 一句话的**确认、警告、结果**，配 1–3 个按钮：清除/删除前确认、发送前确认、“已是最新版本”“检查更新失败”“自动登录失败”、部分同步失败重试 |
| 内容型弹层 | `AppleSheet` / `AppleSheetOrAlert`（`feature/shell/AppleSheet.kt`） | 系统 `UISheetPresentationController`，从底部升起，可下滑关闭 | 有**内容要看、要填、要选**：详情、筛选、列表、二维码、日期选择、验证码输入、带勾选项的提交核对、较长的版本说明 |

判断方法：正文能不能写成一句（或几行纯文字）？用户唯一要做的是不是点一个按钮？两个都是“是”就用 `AppleAlert`；正文里有列表样式、彩色分组、勾选框、输入框、图片或需要滚动阅读，就用 sheet。**禁止**把确认框做成 sheet（会被误以为“下滑就是取消”），也**禁止**把勾选、输入、二维码塞进警告框。

**禁止**在业务页直接用 `ModalBottomSheet`、`AlertDialog`、`Dialog` 或自绘弹层；`AppleSheet.kt`、`AppleAlert.kt` 内部的 Material 回退是唯一例外。

### 5.2 警告框

- 按钮用 `AppleAlertAction` 声明，角色决定样式和位置：`Cancel`（取消/关闭，最多一个）、`Default`、`Destructive`（清除、删除、舍弃，红色）。破坏性确认必须同时有 `Cancel` 和 `Destructive` 两个按钮。
- 按钮文字写清后果（“清除缓存”“舍弃全部文件”），不用“确定”。只有一个普通动作配一个取消时，iOS 自动把普通动作加粗为首选。
- 系统会在按钮被点后自己关闭警告框，`onClick` 里只需清掉显示状态并执行动作。
- 三个选项的取舍（如“取消目录导出”：保留文件 / 舍弃全部 / 继续下载）也用警告框，按钮竖排；不要为此另做 sheet。
- `message` 只放纯文字，可以用 `\n` 分行列出少量条目（≤5 条左右），更多内容改用 sheet。

### 5.3 内容型弹层（sheet）

- iOS 上弹层是真正的 `UISheetPresentationController`：圆角外壳、grabber、detent、玻璃背景、下滑关闭全由系统提供。Compose 只提供正文；**禁止**在正文里再画标题行、关闭按钮、确认按钮或外层圆角卡片（“框里套框”）。
- **标题与按钮放在弹层的原生导航栏里：** 标题居中；确认动作（`confirmLabel`）在左侧，用 Done 样式；“取消”或文字关闭在右侧最靠边；没有 `dismissLabel` 时右侧是系统圆形关闭按钮（X）；“今天”紧挨在“取消”左边。只有确实有事可做时才给确认按钮（例如同步面板有失败项才显示“重试”），不要在系统 X 旁边再放一个“关闭”。
- **`showDismissButton = false` 会去掉标题栏右侧的全部关闭入口**，包括 `dismissLabel` 给的文字按钮（iOS 只有在它为 true 时才创建取消按钮）。只在确实不该有取消/关闭的弹层上用（如必须确认的启动版本说明）；要显示“取消”“返回检查”这类按钮时保持默认 true，提交中需要禁用就用 `dismissEnabled`，不要拿 `showDismissButton` 来控制。曾因同时传 `dismissLabel` 和 `showDismissButton = false`，物理在线最终提交的“返回检查”在 iOS 上消失。
- **高度：iOS 一律按正文测高**，不直接开成半屏或全屏。`AppleSheet` 在 iOS 上默认量出正文高度作为 detent，内容超过屏幕时停在系统允许的最大高度并在 sheet 内滚动。
  - 正文需要滚动时用 `Modifier.sheetBodyScroll(state)`，**禁止**直接写 `verticalScroll`：测高时 sheet 统一负责滚动，正文再套一层会在测量时崩溃；Android/桌面上它照常滚动。
  - 正文里不要用纵向 `weight(1f)`、`fillMaxHeight()` 去“撑满”sheet，测高时它们没有意义。
  - 唯一例外是正文**自己就是**懒加载列表或整页工作区（选课列表、回放列表、附件预览、CITEL/物理在线作业详情工作区、更新说明）：传 `scrollableBody = true`，iOS 用全高 detent。
  - `needsFullHeight` 只影响 Android/桌面的底部 sheet 是否铺满；`fitContentHeight` 只影响 `AppleSheetOrAlert` 回退对话框是否可滚动。iOS 上两者都不改变“测高”。
- **底部安全区放在滚动内容末尾，滚动视口一直到 sheet 底边。** 内容可以滑到 home indicator 下面，滑到底时末尾留出安全区那么高的空白——这是允许的；**禁止**的是视口在安全区上方截止，滑动时内容在离底边一条处被硬切掉、下面空一条。
  - 测高的 sheet 由 `AppleSheet` 自动处理，正文不要再加 `navigationBarsPadding()` / `windowInsetsPadding(...bottom...)`，也不要给滚动容器加 `heightIn(max = …)` 之类的限高。
  - 全高 sheet（`scrollableBody = true`）里，`LocalBottomBarClearance` 就是底部安全区：正文的滚动容器把它加在 `contentPadding.bottom` / 末尾 padding 上（与页面一致，复用的页面组件自动生效）。
- 必须读完才能关的内容（如启动版本说明）传 `dismissible = false`：iOS 不能下滑关闭，回退对话框不响应点外部与返回键。
- `AppleSheetOrAlert` 在 Android/桌面回退为对话框，`confirmEnabled` / `dismissEnabled` 两端都生效，用它们表达“勾选后才能提交”。
- 弹层是独立的 Compose 根：`AppleSheet` **必须**将调用方当前主题的 `colorScheme`、`typography`、`shapes`、`motionScheme` 以及 `LocalReduceMotion`、`LocalReduceTransparency`、`LocalContentColor` 完整跨根传递给弹层正文，并随系统无障碍设置变化同步更新；**不要**在正文里重新硬编码颜色或私自包默认 `MaterialTheme`。测高 sheet 正文只允许绘制层轻量形变与淡入淡出，**禁止**弹性布局高度抖动反复触发 iOS detent 重测。
- 发起网络请求的弹层：用页面（宿主）级 scope 启动请求，再关闭弹层。弹层内 `rememberCoroutineScope()` 启动的协程会随弹层销毁被取消，曾导致“一直同步中”。

---

## 6. 按钮与控件

按位置和用途选控件，不要按“哪个好看”选：

| 位置 / 用途 | 控件 | 形状 |
| --- | --- | --- |
| 顶栏 | 见第 4 节，iOS 系统玻璃圆形按钮 / 非 iOS `FrostedChromeSurface` 圆形 32.dp | 圆形 |
| 弹层标题栏 | `AppleSheet` 的 `confirmLabel` / `dismissLabel` / `todayLabel` | 系统决定 |
| 内容区主操作（每屏至多一个） | `Button`（实心，`primary`，允许 Expressive pressed 形状形变） | 全圆角 ↔ 按下柔方 |
| 内容区次操作 | `FilledTonalButton` 或 `OutlinedButton`（允许按压形变） | 同上 |
| 低强调、内联链接式操作 | `TextButton` | 同上 |
| 筛选、类别、多选标签 | `FilterChip`；类别色只来自 `CourseCategoryPalette` | 胶囊 / 选中形变 |
| 从一组选项里切换当前项（版本、课程、邮箱文件夹） | **下拉选单** `AppleMenuPickerCard`，见 6.1（课表周次可在前后周连接按钮中间保留原周次选择入口） | 卡片 16–24.dp |
| 二到三选一互斥切换 | **连接式选择行** `ConnectedChoiceRow`（基于连接形状工厂：外端半高、内边 4–8.dp、2.dp 缝隙，选中形变，Android/桌面允许 ≤3.dp 组内轻退让）或分段控件 `AppleSegmentedControl`（长标签及 iOS 测高 sheet 优先沿用） | 外半高 / 内 4–8.dp |
| 开关型设置 | `Switch` | — |
| 长列表回到顶部（滚过约一屏后出现） | `AssignmentListWithScrollToTop`：视觉 44.dp / 点击 48.dp，避开底栏与撤销条；iOS 原生 `glassButtonConfiguration` + 18pt `arrow.up`，Android/桌面采用 `FrostedChromeSurface` 圆形 | 圆形 |
| 选中项需要持续操作（批量续借、批量导出、成绩自选汇总） | **浮动胶囊操作条** `FloatingActionPill`：浮在列表上方，内容在它后面继续滚动；iOS 用高可读实体容器，Android/桌面可采用 `FrostedChromeSurface` | `RoundedCornerShape(percent = 50)` |

浮动胶囊操作条参考 `LibraryRenewBar` / `FloatingActionPill`：离底 10.dp 加真实底部安全区，列表末尾按胶囊实测高度让位；没有可操作项时整条隐藏。iOS 用可读实体 `surfaceContainerHigh`（0.5.dp `outlineVariant`、`shadowElevation = 8.dp`），Android/桌面走 `FrostedChromeSurface`（6–8.dp 阴影，减少透明度时切实色）。**禁止**用铺满底部的 Material `BottomAppBar`、`FlexibleBottomAppBar` 或实心底栏，它会在底部安全区留下一条黑/白带。

通用要求：

- 点击区域不小于 44pt / 48.dp。视觉上 32.dp 的圆形按钮，周围要留出足够的可点区域。
- 按下立即有反馈（Material ripple / 系统高亮），不要等请求返回才变化。耗时动作在按钮内显示进行中（转圈 + “正在续借…”）并禁用重复点击。
- 破坏性、不可撤销的动作（删除、清除离线数据）先用 `AppleAlert` 确认（`Destructive` + `Cancel`），按钮文字写明后果；需要核对内容的（如最终提交作业）用 sheet 列出内容并以勾选控制 `confirmEnabled`。可撤销的动作（忽略作业）不弹确认，给撤销条（参考 `AssignmentIgnoreUndoBar`）。
- 桌面端文件上传区统一接入 `Modifier.fileDropTarget`（参考 `AssignmentUploadFiles`），支持点击选择或直接拖入文件，单次总大小上限 200 MiB（`readLocalFiles`），超限或拖入文件夹时就地提示。

### 6.1 下拉选单

页面内“当前是哪一个、点一下换一个”的选择（更新日志选版本、课件下载与课程回放选课程、邮箱选文件夹）**必须**用 `AppleMenuPickerCard`（`feature/shell/AppleMenuPicker.kt`），不要再做“点按钮 → 弹 sheet 列表”。

- **外观**：一张整块可点的卡片（`primaryContainer` 55% 底色、1.dp 主色描边、16.dp 圆角、最小高 64.dp）：上行小标签（“课程 · 共 15 门”），下行当前值（`titleLarge` 加粗，最多两行），右侧“切换”加下拉箭头。卡片是页面主滚动列表的**首项**（在横幅之后），随内容滚动、穿到玻璃顶栏后，不钉在列表上方。
- **iOS**：点按弹出系统 `UIMenu`——透明 `UIButton`（`showsMenuAsPrimaryAction`）叠在卡片上，触摸直接交给 UIKit。菜单是系统液态玻璃，从卡片处展开；当前项左侧打勾（`UIMenuOptionsSingleSelection`）；选项多时菜单内上下滑动；副标题（如“8 个顶层项目”）显示在选项下方。效果与 Safari 网页 `<select>` 一致。**禁止**用 Compose 自绘菜单或 sheet 仿造。原生菜单读屏够不到，卡片为每个选项提供无障碍自定义操作。
- **Android / 桌面**：Material `DropdownMenu`，锚在卡片下方，当前项加粗并用主色；读屏双击卡片打开。
- **默认值**：进入页面时已经选中一项（课程类默认第一门），下面直接显示该项内容；不要出现“先选择一门课程”的空页。
- **何时不用**：二到三选一用分段控件；选项需要搜索、多选或带大段说明时用 sheet；宽屏有侧栏列表的布局（课件、回放、邮箱三栏）保持侧栏。

---

## 7. 底栏与侧栏

- 紧凑端一级入口在底栏：iOS 是原生 `UITabBar`（SF Symbols，`AppTabBarController.symbolNames`），Android/桌面是 `CompactBottomNavigation`（支持 Expressive 短栏/磨砂悬浮风格，选中胶囊带轻弹反馈；实测触区、标签、自定义入口与底部净空通过后可采用 `ShortNavigationBar` 或同级磨砂悬浮容器）。两者的入口来源都是 `bottomNavSections()`，新增一级入口只改这一处，再在 iOS 的 `symbolNames` 补图标。
- 二级页（push 进来的页面）隐藏底栏；页面只消费 `LocalBottomBarClearance`，不自己处理。
- 宽屏用 `AppSidebar`，图标与底栏一致：
  - 支持在「展开导航栏（图标 + 标签，约 224–232.dp）」与「收起图标轨（约 72–76.dp）」之间通过顶角折叠按钮平滑展开/收起（`LocalReduceMotion` 下直接切换），以不卡顿为最高优先：主内容区单次切至目标宽度（避免每帧驱动全页重排），侧栏内文字固定宽度并在图层淡入淡出，无折行闪烁；
  - 选中项使用**单一共享垂直滑动指示器**（柔和状态胶囊 + 左侧 3.dp 主色圆角短条，按各入口实测坐标通过空间弹簧平滑滑移，禁止按项闪现）与清晰键盘焦点轮廓；账号紧凑收纳在底部，**不在侧栏底部堆放全局 HTTP 明文警示文案**（旧 HTTP 风险提示由实际使用旧 HTTP 的各功能页在列表首项不可关闭展示）。
- **桌面/宽屏模式（Android 平板、macOS、Windows、iPad 宽屏）**进入或切换功能时，统一使用 **180ms 纯淡入淡出**（`fadeIn` + `fadeOut`，零缩放零滑动；`LocalReduceMotion` 下 120ms 线性淡变）；手机紧凑端保留各自系统/原生导航转场，iOS 原生 push/pop 仍由 UIKit 负责。

---

## 8. 版面、排版、形状与几何纸片

- **字体与强调字阶**：只用系统字体和 `MaterialTheme.typography`（含 Material 3 Expressive 的 15 个 `Emphasized` 样式，如 `displaySmallEmphasized`、`headlineSmall/MediumEmphasized`、`titleLargeEmphasized`、`labelLargeEmphasized`），不引入自定义字体。每屏以一个能直接帮助决策的业务锚点为主（如下一节倒计时、48h 截止数、加权平均分、当前周次），**禁止**把页面标题再画一遍当大字。**禁止**用固定高度截断文字，大字号（≥1.5×）下内容必须能换行或换列伸长。
- **页面左右边距**：紧凑端 16.dp，宽屏 24.dp。
- **间距**：分组内相邻连接行间隙 **2.dp**；其余间距从 4 / 6 / 8 / 10 / 12 / 14 / 16 / 18 / 20 dp 中选（18 / 20 dp 只用于独立大卡的内边距，如首页状态卡 20 dp 左内距、18 dp 上下内距）。组间 / 独立卡片间距 10–12.dp，卡片内行与行之间 6–8.dp；宽屏信息分栏用 24–32.dp。不要发明 7、9、13 这类新值。
- **形状与分组卡片（Expressive Grouped Cards）**：
  - 统一由集中 Token（`ExpressiveTokens.kt`）定义，禁止业务页散落硬编码圆角；
  - **分组列表卡**（首页提醒/日程、作业、成绩、设置、图书馆等连续同类行）：默认组外角 **24.dp**、主锚点或单项外角 **28.dp**，组内连接边 **4.dp**（按下或选中时沿空间弹簧平滑形变到 **8.dp**），组内间隙 **2.dp**；首项只放大顶侧角、末项只放大底侧角、中间项四角以连接边起步、单项四角取完整外角；
  - 现有 14–16.dp 独立卡片与 10–12.dp 卡内小块继续兼容；胶囊和标签用 `RoundedCornerShape(percent = 50)`；按钮与连接式选择行支持按下/选中圆角形变。
- **语义表面层级（统一适配莫奈色卡与 Android 壁纸动态取色）**：页面**禁止**散乱猜测 `surfaceVariant` / `surfaceContainerLow` / `surfaceContainerLowest`，必须通过集中语义角色（`ExpressiveSurfaces`）按用途选色，确保在 **15 组莫奈色卡** 与 **Android 壁纸取色（`dynamicLightColorScheme` / `dynamicDarkColorScheme`）** 下都能稳定拉开前景与背景层次（类 FlClash / Android 16 Pixel 观感）：
  - **页面画布 `pageCanvas`**：浅色走 `surfaceContainer`（约 tone 93–94，自然柔和大气底色），深色走 `background`/`surface`（tone 6–8，纯黑 OLED 为 `#000000`）；`App.kt` 根底色、`IosHostBackground` 与系统栏明暗判定均以此为准；
  - **普通内容卡片 / 列表分组 / 应用磁贴 / 课表网格 / 宽屏右栏详情框 `contentCard`**：浅色走 `surfaceContainerLowest`（tone 100 近纯白，比画布高 6–7 阶），深色走 `surfaceContainer`（tone 12–16，OLED 约 tone 10–12，比暗底高 6–10 阶，避免在 Android 壁纸深色下误落入比底更黑的 `surfaceContainerLowest` tone 4）；宽屏右侧详情区**无论未选中空态、加载、失败还是已有内容，一律使用同一套独立 24–28.dp 圆角 `contentCard` 纸面**，禁止整片裸露画布底；列表点击查看详情的选中态保持中性 `contentCard` + 左侧 3.dp 主色短条与轻度主色状态层（不再大面积铺 `secondaryContainer` 导致暖色卡撞色）；
  - **卡内次级区块 `nestedSurface`**：浅色走 `surfaceContainerLow`/`surfaceContainer`，深色走 `surfaceContainerHigh`，与 `contentCard` 明确分层不粘连；
  - **未选中控件 / 轨道 / 搜索槽 `controlSurface`**：浅色走 `surfaceContainerHigh`（tone 90–92），深色走 `surfaceContainerHigh`/`Highest`（tone 18–26）；
  - **主视觉锚点 `heroCard`**：走 `primaryContainer` / `secondaryContainer`。首页「正在上课 / 即将上课」状态卡是主锚点的另一种形态：不铺 `primaryContainer`，改用 `contentCard` 纸面 + 低透明度主题色几何装饰承载情绪（见下文「有机几何纸片」）；`heroCard` 继续用于 48 小时截止、成绩等其它锚点。
  - **禁止**把普通内容卡片铺在 `surfaceVariant` 或与画布同阶的表面上；去掉外观页等处的冗余生硬投影。
  - **信息胶囊与内嵌小块是标准排版手段**：需要并列展示多个属性时，用独立圆角胶囊 / 小块分别承载（首页状态卡的地点 `SX305`、教师 `闫君`、课程性质 `必修`、状态 `进行中` 即基准实现），不用 `·` 拼接。颜色必须走集中语义角色（`nestedSurface` / `controlSurface` / 课程或语义容器色），圆角用 `ExpressiveCorners.capsule` 或集中 Token，文字与底色对比度 ≥4.5:1，字号不小于 `labelMedium`。只允许「卡片 → 胶囊 / 小块」一层：禁止在胶囊里再套带底色容器，禁止把整张可点卡片嵌进另一张卡片；胶囊本身不承担点击，点击由整卡负责。首页状态卡内**禁止**用 `·` 拼接属性，其它列表的次级说明行不受此限。
- **周历日期格与二级详情页排版**：首页周历日期格采用轻盈的大圆角胶囊/软方（未选中不铺厚重灰砖块，选中态以 `fastSpatialSpec` 弹变为柔和圆角胶囊，与外层 28.dp 卡片协调）；各来源作业二级详情页（手动作业、课程平台、物理在线、CITEL）采用统一的 M3 Expressive 详情层级：顶部摘要 Hero 卡（来源/状态胶囊 + 截止时间）→ 明亮 `surfaceContainerLowest` 正文与附件分组卡 → 清晰一致的操作按钮区，手动作业详情必须与其他来源对齐。
- **有机几何纸片（`MaterialShapes`）**：只在锚点卡、登录品牌区、外观页色卡、加载态与空状态使用，克制使用库内 35 种 `RoundedPolygon` 造型与 `Morph`：
  - **内容区首次加载器**：`LoadingIndicator` / `ContainedLoadingIndicator`（2–4 种相近轮廓循环形变，减少动态效果时退为静态图形 + 文案；iOS 顶栏原生转圈不动）；
  - **外观页色卡选中背板**：未选中为圆润轮廓，选中时按 `fastSpatialSpec` 形变为 4–5 类意象剪影（如 `Cookie4Sided`、`Clover4Leaf`、`Sunny`、`SoftBurst`）并叠加中心对勾；
  - **首页课程状态卡（大尺度几何的唯一卡片例外）**：每张卡允许「一枚前景交互几何 + 一枚背景超大裁切图形」（`feature/home/HomeNowCard.kt`、`LiveActivityButton.kt`）：
    - **前景**：视觉 **72.dp** 的花瓣按钮（触区槽位 **84.dp**）；按状态在 `Circle` 与 `Cookie9Sided` 之间形变（450 ms，正向 `easeOutBack`、反向 `easeInCubic`）；实时活动开启时填 `primary` + `onPrimary` 图标并慢转（每步 40°、约 2.2 s，约 20 s 一圈），关闭时填 `controlSurface` + `onSurfaceVariant` 并停转；按下缩放到 0.92，松手按 `Spring.DampingRatioMediumBouncy` 回弹，触感 `LongPress`；`LocalReduceMotion` 下停止旋转与形变。不支持实时活动的端（桌面等）保留同款花瓣作装饰（课中进度环 / 课前时钟），点击打开课程详情。
    - **背景**：超出卡片边界、按 **28.dp** 卡形裁切的图形（`Cookie12Sided` 贴右上 / `Clover4Leaf` 贴右下 / `PuffyDiamond` 贴右侧偏下，按卡序循环错落；直径约 0.92–1.15 倍卡高；第 2 张起透明度降一档）；进行中 = 低透明度主题色 + 按形状自身的旋转对称周期极慢旋转（3.3–7 s/步，方向可正反错开），待开始 = 中性 `nestedSurface` + 静止；纯装饰，不承载信息、不进入读屏，`LocalReduceMotion` 下静止。
    - **排版**：课名是 `titleLargeEmphasized` 的全卡第一焦点（最多 2 行）；地点 / 教师 / 课程性质 / 状态用独立胶囊，倒计时与上课时间用键值列 + 等宽数字（`tnum`），倒计时体量次于课名；卡内**禁止**用 `·` 拼接属性。多课并发时每张卡各带一套几何，同一张卡最多这两层，不得再叠第三层；宽屏（≥720 dp）恰好两条时并排双列，其余竖排堆叠。
  - **登录页品牌区**：允许大尺度几何背景（`LoginScreen.kt` 的 `LoginBackdrop`）：`Clover4Leaf` / `SoftBurst` / `Pill` / `Arch` 每种至多一枚，相对屏幕边缘用 dp 出血锚定并 `clipToBounds` 裁切，低透明度主题色 / 容器色；缓慢自转 60–65 s/圈、上下浮动 7–8 s ±4–6 dp，位移与旋转只在 `graphicsLayer` 绘制期读取、不触发重组，`LocalReduceMotion` 下静止；品牌徽章可用自定义饼干形（10 瓣、36° 周期）+ 吉祥物。所有几何图形必须位于不透明 `contentCard` 登录卡之下，不牺牲文字对比度。
  - **视觉锚点与空状态**：成绩等其它主锚点仍至多一枚 **≤40.dp** 小图章；宽屏右栏空状态与独立页空状态统一在 `contentCard` 居中呈现一枚 **64–72.dp 静态几何纸片背板**（`Cookie9Sided` / `SoftBurst` / `Clover4Leaf` 柔和容器底 + 中央功能图标 + 克制微点装饰，参考 FlClash 右栏空态，不循环动画）；课表密集网格与作业密集行保持简洁文字与图标，不滥用贴纸。
- **分隔**：用 2.dp 连接缝隙、组间间距和卡片分组，不用 1px 分隔线；顶栏下方**禁止**画分隔线（玻璃材质本身就是边界）。

---

## 9. 颜色与莫奈情绪画布

- 只用 `MaterialTheme.colorScheme` 与项目共享语义色，**禁止**在页面里写 `Color(0xFF…)` 表达通用语义。
- **自然情绪画布与 15 组莫奈色卡（与标准 M3 表面阶梯同构）**：色卡由零依赖 HCT 引擎（`MonetColorScience.kt` + `MonetPalettes.kt`）生成，保留全部 15 个既有 ID 与交大蓝默认等价。所有色卡的 `surfaceContainerLowest → Low → Container → High → Highest` 必须与 Material 3 官方 / Android 壁纸动态取色的**单调阶梯完全同构**（浅色 100 → 97 → 93–94 → 90 → 87，深色 4 → 10 → 14–16 → 20 → 26；标准浅色画布彩度克制自然、浓郁档再提升饱和度；纯黑 OLED 底色 `#000000` 并保留清晰暗色容器阶梯）。这样无论用户选 15 组色卡还是 Android 壁纸动态取色，通过 `ExpressiveSurfaces` 都能获得一致、通透的前景背景层次。iOS 宿主 `appBackgroundUIColor` 与 Compose `pageCanvas` 必须走同一份解析结果。
- **交通灯语义色铁律（解耦来源与状态）**：
  - 核心状态色固定在人类直觉窄色相区间——**待完成/截止/紧急红（HCT 18°–35°）**、**已完成/有利变化绿（135°–155°）**、**即将开始/折扣开始琥珀（72°–95°）**；**禁止**在暖红或绿色主题下通过大幅旋色相把红挪成紫红或把绿挪偏；
  - 同色系主题下通过**按实际绘制背景（normal / today / selected）求解明度与彩度** + **高辨识形态**（如首页周历 4.dp 加粗胶囊截止条、独立完成对勾图标、语义边框/底色）保证一眼可辨；
  - **来源与状态解耦**：课程/CITEL/物理实验等来源标签与截止/完成/折扣开始状态分开表达，不得因已提交把「开始/折扣」误染绿或把截止标签漂色。
- **课程类别色**（必修/限选/任选/体育/未知/实验/考试）**只**来自 `presentation/course/CourseCategoryPalette.kt`，课表、成绩、首页、小组件共用。
- **对比度与无障碍优先级**：系统「增强对比度」始终压过装饰性色卡与纯黑；正文与状态文字 ≥4.5:1，大字、图标、语义 mark 与必要边界 ≥3:1（半透明磨砂层须测最差合成底色）。所有半透明底色经由 `accessibleAlpha()` 或 `FrostedChromeSurface` 在「减少透明度」时自动退回实色。
- **文字可读性**：玻璃或半透明表面上用高对比 `onSurface`，不要用浅灰小字。

---

## 10. 动效（Material 3 Expressive 物理弹簧）

- **根主题采用 `MaterialExpressiveTheme` + `MotionScheme.expressive()`**，严格区分两类物理弹簧：
  - **Spatial 空间弹簧（欠阻尼、可控轻弹）**：用于圆角形变、按压缩放、选中标记/滑块、局部展开与非 iOS 浮动操作条入场（`fastSpatialSpec` ζ=0.6/k=800；`defaultSpatialSpec` ζ=0.8/k=380；`slowSpatialSpec` ζ=0.8/k=200）。圆角、缩放等有界属性绘制时限幅，不造成布局遮挡。
  - **Effects 效果弹簧（临界阻尼、无过冲）**：用于颜色过渡、透明度、状态淡入淡出（ζ=1.0），保证不闪烁、不过冲。
- **平台弹性边界**：
  - **Android / macOS / Windows**：启用分级 Expressive 弹性反馈——小圆形壳层按钮（32–44.dp：返回/刷新/同步/搜索/回顶/侧栏折叠）按下 `0.92`、释放轻弹至 `1.02` 回落 `1.00`；中等控件（日期软胶囊/侧栏项/应用磁贴/连接按钮）按下 `0.95–0.96`、释放轻弹至 `1.015`；分组长行按下 `0.985` + 内角 `4→10.dp` 形变；壳层与自定义控件取消默认水波纹套皮，改用固定外槽（≥48.dp 触区）+ `indication = null` + 同形柔和状态层，严禁外溢直角水波纹；连接式按钮组允许 ≤3.dp 组内轻退让（仅在实测宽度有余量且总宽不变时）、局部浮动入场位移 ≤8.dp；
  - **iOS**：内容区允许**局部绘制层轻弹**（圆角形变、选中对勾/纸片形变、按压比例最低 0.99），**邻项位移为 0**，**禁止**向 UIKit 管理的顶栏玻璃、sheet 测高 detent、原生导航转场与过滚物理叠加额外过冲。
- **手势与可打断**：进入和退出走同一路径；拖动、翻页、玻璃浓度这类跟手效果保持 1:1 直接跟随输入，不加时长动画；释放时继承当前位置与初速度进入弹簧，连续点击或反向操作立即从当前值平滑重指向。
- **“减少动态效果”（`LocalReduceMotion`）**：最高优先级——根主题切回 `ReducedMotionScheme`（空间 `snap()`，效果 120–180ms `tween()`），所有手写 `animate*`、`AnimatedContent` 与循环加载 `LoadingIndicator` 必须显式提供无位移淡入淡出或静态终态分支。
- 列表切换排序、切换筛选后回到顶部；异步结果不能覆盖用户刚刚手动做的选择（例如手动选的周）。

---

## 11. 状态与反馈

- **同步状态在顶栏**（4.3），不要在内容区另画“同步中…”横条。部分失败时顶栏显示“部分同步失败”，点开看明细；已经成功的数据和缓存**保留显示**，不要清空。
- **加载**：首次无缓存时在内容区居中显示 Expressive 变形加载器（`ExpressiveStatusIndicator` / `LoadingIndicator`，减少动效时为静态图形 + 文案）；有缓存时先显示缓存，顶栏转圈（iOS 保持原生转圈）。
- **空状态**：一句说明 + 必要时一个操作（例如“去设置开启”），居中，可配一枚 32–48.dp 静态几何纸片小背板，不放大插图、不循环动画。
- **错误**：就地说明原因和下一步（“需要校园网”“账号未登录，去设置”），可重试的给“重试”。不要只用 toast 或只写错误码。
- **校园网限定数据源**（物理实验、演示实验、物理在线）失败时，明确写“需要校园网”。
- 涉及授权的旧 HTTP 页面保留不可关闭的风险提示（见 `AGENTS.md` 安全红线），提示作为列表首项随内容滚动。

---

## 12. 无障碍

- 支持动态字体 / 文字放大到 1.5 倍以上不截断、不重叠。
- 所有只有图标的按钮都有 `contentDescription` / `accessibilityLabel`。
- “减少透明度”：经由 `accessibleAlpha()` 变实色；“减少动态效果”：见第 10 节；“增强对比度”：`platformColorScheme(increasedContrast = …)` 已处理，新颜色不要绕开它。
- macOS / Windows：可键盘操作（Tab 焦点、Esc 关闭搜索和弹层）、悬停反馈、滚轮和触控板滚动、触屏拖动（`desktopTouchScroll`）。

---

## 13. 禁止清单（每一条都对应过一次返工）

| 禁止 | 原因 |
| --- | --- |
| 新页面不开 `scrollUnderTopBar`，或用 `padding(top)` / `Spacer` 让开顶栏 | 顶栏下出现纯色白条，玻璃没有内容可折射 |
| 用 `topBarAction = { Composable }` 往顶栏放按钮 | 宿主画不了，整条顶栏退回 Compose 自绘，iOS 失去液态玻璃 |
| 页面主列表直接用 `LazyColumn` / `verticalScroll` | 玻璃浓度不跟滚动、回弹时栏后没有玻璃、iOS 滚动物理不一致 |
| 在 iOS 上用 Compose 画顶栏渐变、模糊、分隔线或仿玻璃按钮，或把非 iOS 磨砂壳延伸进正文卡片 | iOS 与系统玻璃叠成两层，深色下发灰发亮；正文卡片滥用玻璃破坏可读性（仅 Android/Desktop 壳层允许使用集中封装 `FrostedChromeSurface`） |
| 栏内按钮 `sharesBackground = false`，或玻璃按钮里再套胶囊 | 栏背景整个消失 / 玻璃套玻璃 |
| 下拉刷新（Material PTR、`UIRefreshControl`） | 与系统过滚抢手势、误触，已整体移除；刷新用顶栏圆形按钮 |
| 业务页直接用 `ModalBottomSheet` / `AlertDialog` | iOS 上背景与文字分层错位、全高顶状态栏、无法下滑关闭 |
| 确认、警告、结果提示用 sheet；或把勾选、输入、列表塞进警告框 | 确认框能被下滑“取消”、不符合系统习惯；警告框里放内容则排版失控 |
| sheet 正文里画标题、关闭按钮、外层圆角卡片 | 与系统 sheet 外壳重复，变成框中框 |
| 同时传 `dismissLabel` 和 `showDismissButton = false` | iOS 不创建取消按钮，声明的“取消/返回”不显示，只能下滑关闭；禁用请用 `dismissEnabled` |
| sheet 正文直接写 `verticalScroll`（应改用 `sheetBodyScroll`） | iOS 测高时嵌套滚动崩溃，或高度测量错误、sheet 越长越高 |
| iOS sheet 直接开成半屏/全屏（正文不是懒加载列表却传 `scrollableBody = true`） | 内容少时下面一大片空，内容多时半屏截断 |
| 滚动视口在底部安全区/底栏上方截止（视口外加底部 padding、`heightIn(max)` 限高） | 滑动时内容在离底边一条处被硬切掉，下面空一条 |
| 切换当前项（版本、课程）时弹 sheet 列表，或在 iOS 用 Compose 自绘下拉菜单 | 多一层弹层、要多点一次才能关；不是系统菜单，没有玻璃、打勾和菜单内滚动；改用 `AppleMenuPickerCard`（6.1） |
| 铺满底部的实心操作栏（`BottomAppBar`、`FlexibleBottomAppBar`） | 底部安全区出现黑/白带；改用浮动胶囊 `FloatingActionPill` |
| 固定在列表上方的页头 | 内容进不了栏后；横屏视口被挤窄 |
| 页面里自己画大标题或返回箭头（原生栏已接管时）；或把页名复制成 Expressive 大字 | 标题和返回重复出现；Expressive 大字只承载业务锚点数字或当下状态 |
| 新的硬编码颜色、课程色、圆角、间距值；或靠大幅旋转色相让截止红漂成紫、完成绿漂偏 | 各页风格漂移、语义失真；类别色必须来自 `CourseCategoryPalette`，形状走 `ExpressiveTokens`，红/绿语义锁定直觉区间 |
| 弹层内的 `rememberCoroutineScope()` 发起请求后立即关闭弹层；或独立根 `AppleSheet` 丢掉 `motionScheme` / 无障碍 locals | 协程被取消卡在“同步中”；弹层内失去减少动效/减少透明度约束 |

---

## 14. 提交前自查（PR 描述里逐项回答）

涉及界面的 PR，在描述里复制下面的清单并逐项勾选；做不到的写明原因。

- [ ] 新页面：`nativeRouteTitle` 有标题；`DestinationPage(scrollUnderTopBar = true)`；主滚动容器是 `TopScrollLazyColumn` / `TopScrollColumn`；顶/底留白来自 `LocalTopBarClearance` / `LocalBottomBarClearance` 并加在 `contentPadding` 上。
- [ ] 顶栏只用声明式动作；新增页面动作已在 `ContentView.swift` 的 `symbolName(for:kind:)` 配好 SF Symbol 和左右位置。
- [ ] 弹层按 5.1 选对类型：一句话确认/警告/结果用 `AppleAlert`，有内容的用 `AppleSheet` / `AppleSheetOrAlert`；iOS sheet 按正文测高（正文滚动用 `sheetBodyScroll`），只有懒加载列表/整页工作区才 `scrollableBody = true`，且独立根已完整传递主题与无障碍 locals。
- [ ] 切换当前项用 `AppleMenuPickerCard`（6.1）：卡片是列表首项，iOS 点开是系统 `UIMenu`，进入页面已有默认选中项；2–3 项互斥开关走 `ConnectedChoiceRow` 或 `AppleSegmentedControl`。
- [ ] 页面和 sheet 的滚动视口都到底边，底部安全区/底栏净空只作为滚动内容末尾留白；在 iOS 上滑到底确认没有被截成一条的空带。
- [ ] 形状、弹簧与配色合规：分组圆角走集中 Token，几何纸片按 §8 的锚点 / 品牌区例外使用；核心红/绿语义色未漂偏且全矩阵过对比度；没有新增硬编码颜色、图标库、下拉刷新、实心底栏；iOS 无 Compose 仿玻璃，非 iOS 磨砂壳通过 `FrostedChromeSurface` 并在减少透明度/增强对比度下退回实色。
- [ ] 动效与无障碍：Spatial/Effects 分离，`LocalReduceMotion` 下无位移动画与循环形变；iOS 内容区邻项位移为 0 且不干扰 UIKit 过滚与 detent；键盘焦点与 1.5× 文字放大通过。
- [ ] iOS 模拟器实际打开过页面：顶部时栏透明；内容上滑后出现玻璃；内容不满一屏上拉回弹时也有玻璃；栏内按钮是系统圆形玻璃。
- [ ] 浅色 / 深色 / 纯黑 OLED、加载 / 空 / 错误 / 正常、文字放大都看过；Android（含真机/模拟器改前改后对比）与桌面至少各看一次窄窗口和宽窗口。
- [ ] 截图已避开学号、姓名、成绩、邮件等个人信息，未脱敏原图只放在 `.artifacts/`。

编译通过不等于设计验收通过。涉及外观的改动，没有模拟器或真机实际观察的，在结论里写明“未目视验证”。

---

## 15. 参考实现索引

| 主题 | 文件 |
| --- | --- |
| 页面骨架、顶栏声明、玻璃浓度计算 | `multiplatform/shared/src/commonMain/.../feature/shell/ShellPageScaffold.kt`（`DestinationPage`）、`ShellDestinations.kt`、`AuthenticatedAppShell.kt` |
| 原生栏数据桥、路由标题 | `.../feature/shell/NativeShell.kt`（`NativeBarAction`、`nativeRouteTitle`） |
| 统一滚动容器 | `.../feature/shell/TopScrollContainers.kt` |
| 顶/底净空 | `.../feature/shell/TopBarClearance.kt`、`BottomBarClearance.kt` |
| Compose 回退顶栏与圆形按钮 | `.../feature/shell/CompactAppTopBar.kt`、`CompactBottomNavigation.kt`、`AppSidebar.kt` |
| 弹层 | `.../feature/shell/AppleSheet.kt`、`shared/src/iosMain/cinterop/UIKitSheetBridge.h` |
| 下拉选单 | `.../feature/shell/AppleMenuPicker.kt`（iOS：`shared/src/iosMain/.../feature/shell/AppleMenuPicker.ios.kt`） |
| 分段控件与作业筛选 | `.../feature/assignment/AssignmentFilterControls.kt`（`AppleSegmentedControl`） |
| 列表回到顶部按钮 | `.../feature/assignment/AssignmentListWithScrollToTop.kt`（iOS：`shared/src/iosMain/.../feature/assignment/AssignmentScrollToTopButton.ios.kt`） |
| 桌面文件拖放 | `.../files/FileDropTarget.kt`、`shared/src/desktopMain/.../files/LocalFileRead.kt` |
| 警告框 | `.../feature/shell/AppleAlert.kt`、`shared/src/iosMain/.../IosNativeAlertPresentation.kt` |
| 页内搜索 | `.../feature/shell/PageSearch.kt` |
| iOS 宿主：栏内按钮、SF Symbol 映射、顶栏玻璃、原生滚动与底色 | `multiplatform/iosApp/iosApp/ContentView.swift`、`NativeHostSupport.swift`、`NativeChromeBarGlass.swift` |
| 莫奈色彩引擎、色卡、语义色与主题解析 | `.../feature/theme/MonetColorScience.kt`、`MonetPalettes.kt`、`MonetSemantics.kt`、`ThemeResolution.kt`、`feature/settings/AppearanceScreen.kt` |
| 无障碍开关与减弱动效 | `.../shared/AccessibilityPresentation.kt`、`system/PlatformFontScale.kt` |
| 课程类别色 | `.../presentation/course/CourseCategoryPalette.kt` |
| 接入示例：浮动胶囊、页头随列表滚动 | `.../feature/library/LibraryScreen.kt` |
| 接入示例：最简玻璃顶栏页 | `.../feature/changelog/ChangelogWorkspace.kt` |
| M3 Expressive 调研与逐页蓝图（已完成归档） | `docs/archive/2.0.4-plans/m3-expressive-research.md`、`docs/archive/2.0.4-plans/m3-expressive-redesign.md` |
| 历史决策与实机证据 | `history_full.md`（检索“M17 Liquid”“顶栏玻璃”“下拉刷新”），`docs/archive/migration/m17-apple-liquid-glass-shell-plan.md`（其中 2026-09-19 条目是实验记录，以 2026-09-20 更正为准） |
