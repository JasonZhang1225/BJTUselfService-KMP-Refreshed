# Material 3 Expressive 逐页重设计蓝图

基线 `9e36646b`。本稿给出待实施规格和验收条件。有关四端 API、官方颜色算法、FlClash 与现行规范的依据见 [调研](m3-expressive-research.md)。源码路径除另有说明外均以 `multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/` 为根。

首批体验应让用户扫一眼就知道接下来要做什么，也能直接看出所选主题如何改变整页。采用有色的页面画布、明度明确的容器和一个主信息锚点。对 Android、macOS、Windows 的悬浮壳层，采用有光边和层次的半透明控件。iOS 由 UIKit 呈现玻璃与管理滚动物理，Compose 正文使用实体容器、强调排版与局部形变。

## 1. 共享设计基础

### 1.1 主题和原生宿主

1. 在 `App.kt` 的 `PlatformAppTheme` 接入 `MaterialExpressiveTheme(colorScheme = colors, motionScheme = scheme, shapes = shapes, typography = typography)`。正常使用 `MotionScheme.expressive()`，`LocalReduceMotion` 为 true 时用 `ReducedMotionScheme`。登录、已认证页面、各独立原生目的地通过现有共同入口取主题。Wave A 先在样板页验证，迁移工作拆成可回退的独立改动。
2. `AppleSheet.kt` 在调用方树读取当前 colors、typography、shapes、motion scheme、`LocalReduceMotion`、`LocalReduceTransparency`，以及确实要跨根的新增 token。通过已有 presenter 正文闭包恢复它们和 `LocalContentColor`。从已有 `LocalDensity`/宿主字体缩放接线核对字体倍率，避免重复放大；系统设置变化后更新同一个 presentation。保留测高、滚动归属和 `onDispose` 的身份隔离。正文只做绘制层变化，避免弹性高度直接回报 detent。
3. `AppearanceScreen.kt` 的 `PreviewCard` 与根同树，子主题只覆盖预览色板，沿用排版、几何和有效无障碍配置。预览颜色随设置变化，测试态与演示态局部保存在外观页。真实状态仅通过现有 `SettingsScreenModel` 更新明暗、OLED 或配色。
4. Android 和桌面目前的 `rememberPlatformReduceMotion`、`rememberPlatformReduceTransparency`、`rememberPlatformIncreasedContrast` 均返回 false。先在独立的主题验收用例注入这些条件，正式全端启用前完善接线。Android 核实系统移除动画和 Compose duration scale；显式 draw 动画也受应用判断约束。桌面优先使用现有平台适配层，macOS 和 Windows 分别验证系统设置可读性。系统能力无法可靠读取时给出一项可预期的应用降级方案，再决定是否需要偏好。保留 iOS 系统通知的实时响应。
5. 新配色的页面画布与 iOS 宿主的 `appBackgroundUIColor` 必须用同一配色结果。改 `ThemeResolution.kt` 后同步核查 `ThemePlatform.kt`、iOS `ThemePlatform.ios.kt`、`IosHostBackground.kt` 与 `multiplatform/iosApp/iosApp/NativeHostSupport.swift`、`NativeChromeBarGlass.swift` 和 `ContentView.swift`。Swift 端用 UIKit trait 从 light/dark 取色，玻璃用 40% 背景染色。核对强制明暗时的有效色和原生空白缓冲帧；当前 null palette + OLED 时 Compose 命中 `MonetPalettes.brand.black`，宿主则回退 `DarkColors`，接入要统一这两条路径。预览内的模拟明暗只影响预览。UIKit 照常负责 bar 上屏、Tint 与半透明合成。

### 1.2 Token

下列 dp 数值是实施初值，Wave A 在模拟器以同一设备、字号和主题对照旧版后定稿。组内连接、内容锚点和非 iOS 玻璃各集中定义，普通页沿现有基础间距。

| 类别 | 初值 | 用法 |
| --- | --- | --- |
| Shape scale | 基础 4／8／12／16／28 dp，完整胶囊为半高。现有 14–16 dp 普通卡档可继续使用。 | 默认 Material `Shapes` 的加大档保持库兼容，业务只使用有名称的角色。 |
| 分组卡 | 默认外 24、主组或单项 28，连接内边 4，按下或选中内边到 8，组内 2，组间 10–12。 | 单项四角取外角；首／尾各一侧外角；中间四角以内角起步。定高内容允许形变，动态长文优先保证可读。 |
| 连接按钮 | 外端半高，内侧 4–8，2 dp 间距。选中外观可变为半高，按下往 8–12 收角。Android／Desktop 相邻视觉区域各退让至多 3 dp，组外尺寸不变。 | 2–3 个少量互斥项。固定互动槽位和焦点，实际宽度不足时先关退让，再换行或用现有分段。 |
| Spatial／快 | `fastSpatialSpec`，按压视觉比例 1.00→0.98，圆角作小幅调整。 | 选中、对勾、连接边。iOS 比例最低 0.99，邻项位移为 0。关闭弹性时 snap。 |
| Spatial／默认 | `defaultSpatialSpec`，局部浮动入场位移 ≤8.dp，iOS 可回落为原位淡入。 | 非 iOS 操作条、单个普通内容区展开。列表首屏、原生层和可变高 sheet 正文避开布局震荡。 |
| Spatial／慢 | `slowSpatialSpec`。 | 首批用于全览预览中低频形变；不引入路由级弹跳。 |
| Effects | fast 用于反馈色，default 用于状态淡入，slow 用于预览大区域色变。 | 临界阻尼。减少动效时效果 120／150／180ms。根主题、iOS 玻璃色调和系统栏以提交后的稳定色作为数据源，避免全 App 逐帧重设。 |
| 强调排版 | 锚点 `displaySmallEmphasized` 36/44，窄屏或周次 `headlineSmall/MediumEmphasized`。强调标题 `titleLargeEmphasized` 22/28，状态标识 `labelLargeEmphasized` 14/20。 | GPA、加权分、距离下一节、48 小时截止计数、周次。用系统字体，优先调整布局以容纳 1.5× 以上文字。 |
| 中性色容器 | 画布 `background`，主滚动底 `surface`，亮卡 `surfaceContainerLowest`，连接行 `surfaceContainerLow` 与 `surfaceContainer`，嵌入控制或高权重表面 `surfaceContainerHigh/Highest`。 | 用角色与实际明度确定层次，浅色亮卡可比画布更亮；OLED 的活动控件仍保留可区分暗色阶。 |
| 情绪色容器 | 主要锚点 `primaryContainer`，当前或选择 `secondaryContainer`，少量互补提示 `tertiaryContainer`，一律用相应 `on…`。 | 课程类别、开始／截止／完成另走共享角色，强色以单个主锚点加小范围标记出现。 |

### 1.3 建议新增的薄封装

以下签名是项目草案，实际提交时只加入该波已有调用方的封装。优先复用现有行、主题和浮层协议。

| 路径和接口草案 | 行为和边界 |
| --- | --- |
| `feature/theme/ExpressiveTokens.kt` · `expressiveShapes: Shapes`、`expressiveTypography: Typography`、`fun rememberContentMotion(): ContentMotion` | 按主题提供角色值和允许空间变形的范围。直接使用 Material 的六种 spec。提供语义用途访问，无障碍设置改变时状态及时更新。 |
| `feature/common/GroupedCardRow.kt` · `GroupedCardRow(position, selected, enabled, modifier, onClick, content)` | `position` 由稳定项目键和渲染后的分组边界决定。简单行可用 `ListItemDefaults.segmentedShapes`，复杂行复用已有 Surface／Card 内容。四角用同一状态进度插值并限定合法范围；背景、边缘、ripple 与可点击热区一致。行内按钮为独立语义，避免整行与子按钮重复触发。 |
| `feature/common/ConnectedChoiceRow.kt` · `ConnectedChoiceRow(options, selectedKey, onSelect, modifier)` | 使用连接形状工厂与稳定槽位。`selectableGroup()`、`Role.RadioButton`、选中值、禁用与键盘焦点完整。周次箭头等命令另用 `ButtonGroup` 或等宽连接按钮行，各有独立 label。真实按压从 `InteractionSource` 读取，松开/取消保留当前速度语义，触摸离开或父滚动取消应解除 pressed。 |
| `feature/common/ExpressiveStatusIndicator.kt` · `ExpressiveStatusIndicator(label, progress: (() -> Float)? = null, contained = false)` | 首载可用官方 `LoadingIndicator` / `ContainedLoadingIndicator`。温和容器与 2–4 个形状形成统一节奏。未知进度读屏说明正在加载静态内容；已知进度提供范围语义。减少动效时显示单一静态图形与文案，已知进度直接更新。缓存同步保留顶栏状态，正文仅在局部数据确实不可用时显示区域级加载。 |
| `feature/common/ExpressiveShapeMark.kt` · `ExpressiveShapeMark(role, selected, color, modifier)` | 对勾和业务图标保持固定，对 `RoundedPolygon` 做 `Morph` 后 scale/clip。以实际状态变化为触发，路径参数保持库约束，反向选择从当前进度接续。角色区分时读屏由外层拥有，装饰图形不产生第二个焦点。 |
| `feature/shell/FloatingActionPill.kt` · `FloatingActionPill(visible, modifier, onMeasuredHeight, content)` | 从 `LibraryRenewBar` 抽出已有净空和尺寸约定。常驻悬浮层与内容滚动分开，视口到底，列表内尾部留出实测高度。iOS 用可读实体容器，非 iOS 可使用下述磨砂背板。改高与消失时更新回顶、撤销和安全区占位。 |
| `feature/shell/FrostedChromeSurface.kt` · `FrostedChromeSurface(role, enabled, modifier, content)` | 仅非 iOS 壳层调用。集中半透明 tint、发丝高光、阴影及无障碍实色。触控按压和焦点可见，按钮缩放只作用视觉分组。第一版复用 Compose 通用绘制；实时模糊需要独立后端并向同一效果降级。 |

### 1.4 几何纸片家族和用量

以 `MaterialShapes` 官方造型作为基础，使用接近轮廓形状成对转换。加载器使用 `Circle / Cookie4Sided / SoftBurst / Flower` 中 2–4 只，沿用官方 morph 序列或经尺寸验收的子集。标签本身由文字和图标表达，图形提供外观层次。

| 场景 | 造型与比例 |
| --- | --- |
| 外观色卡 | 未选中为 `Circle` 或 `Square` 的圆润轮廓。选中时以同一个对勾切入 `Cookie4Sided`、`Clover4Leaf`、`Sunny` 等少量剪影。纸片可与五类色彩意象绑定，边界限定在 32–36.dp 视觉区，点击区至少 48.dp。波次内先验五家族，避免每张卡各自一套节奏。 |
| 首页、成绩 | 业务锚点可有一枚 ≤40.dp 的 `Sunny / SoftBurst / Arch` 小图章。完成用较圆的 `Clover4Leaf` 背板加 check；无课或暂无数据的图形置于文字旁，强度低于主状态。成绩锚点在数值和标签读屏时只读业务信息。 |
| 课表、作业、常规空态 | 当前节次、完成和加载三类只在能提高辨识时用。课表网格与作业密集行以形状简单、文字可读的图标为主。空态最多一处 32–48.dp 背板，不循环。 |
| 动效与缩放 | 按状态更换纸片轮廓，独立背景颜色用 Effects。降低运动时切终态，禁用循环 morph。屏幕阅读、对比度、放大和窄宽度下应保留选中含义。 |

### 1.5 色阶重构与 15 组色卡

Wave A 以新的有色画布和容器关系为目标定稿，同时保留已存的 15 个 id 和未知 id 的回退。现有列表 10/15 采用 `RICH`，5 套风格的次色色相偏移均为 0。下表给出每张卡待生成的四个取色方向。种子 HEX 与精确 HCT 在亮／暗／纯黑样本审查后固化，初始主色不满足辨识目标时允许重取。交大蓝保留品牌与默认等价。

| id · 名称 | 主色与辅助关系 | 画布意图 |
| --- | --- | --- |
| `bjtublue` · 交大蓝 | 保留 `#0068B7` 蓝，次色沉蓝灰，第三色暖杏少量点亮 | 清晰冰蓝灰 |
| `gare` · 圣拉扎尔 | 靠靛蓝的烟灰主色，钢灰次色，低彩砖铜第三色 | 带暖调的雾灰 |
| `magpie` · 喜鹊 | 将现有偏青主色退向淡雪蓝，次色软灰紫，第三色浅赭 | 暖象牙画布、冷蓝前景 |
| `cliff` · 埃特勒塔 | 鲜明海青为主，次色盐雾蓝，第三色岩石蜜黄 | 带蓝调的海雾 |
| `lagoon` · 威尼斯礁湖 | 主色偏深孔雀绿，次色冷紫，第三色砖橘 | 明显低彩蓝紫画布 |
| `waterlily` · 睡莲 | 较轻的豆绿色主色，雾紫次色，柔粉第三色 | 睡莲粉雾，前景仍是绿 |
| `japanesebridge` · 日本桥 | 松绿主色，冷墨绿次色，木质棕第三色 | 低彩松针绿 |
| `giverny` · 吉维尼草甸 | 向橄榄黄绿推移，金褐次色，低彩钴蓝第三色 | 暖叶绿与麦秆色之间 |
| `haystack` · 干草堆 | 赭黄主色，陶土次色，灰蓝第三色 | 柔暖麦色 |
| `sunflower` · 向阳金 | 向鲜金黄色移，琥珀次色，少量靛青对照 | 明亮黄奶油色，强色集中在小区 |
| `sunrise` · 日出·印象 | 橙珊瑚主色，低彩蓝灰次色，深海蓝第三色 | 暖橙雾，红色截止仍靠自己的交通灯语义 |
| `sangiorgio` · 圣乔治马焦雷 | 夕照玫瑰，琥珀次色，少量午夜蓝 | 粉橘暮霞 |
| `camellia` · 山茶粉紫 | 冷山茶品红、灰紫次色、奶青第三色 | 浅粉紫，和暖玫瑰拉开 |
| `parliament` · 议会大厦 | 深葡萄紫、煤蓝次色、琥珀第三色 | 有深度的雾紫 |
| `iris` · 鸢尾花 | 明确蓝紫、浅薰衣草次色、小面积黄绿 | 浅靛蓝，和葡萄紫分开 |

可调配方让主色、次色、第三色和中性色各走一条 tonal palette，中性变体可独立。以表驱动的 hue offset 支持风格，给每张卡明确的画布 hue 和两个辅助 hue。浅色先试画布 tone 91–96、chroma 5–12，中性变体 `neutralVariant` 稍增彩。亮卡 tone 98–100、允许低彩或近白，常规组比画布亮 3–7 tone，High 可在浅色用比画布深的对照层给控件。深色画布 tone 5–9，容器试从 11／15／21／27 递进，保留暖／冷差别。OLED 画布真黑，各个有效容器层保留区别。实际 ARGB 与角色配对需实测，再按每个配方需要的 tone 集合生成不可变查表数据，复用现有惰性缓存。

验收样本先做交大蓝、日出·印象及高相似六卡，再扩满 15。对相似配色在同一截图取样点比较页面画布、低容器、主／次／第三容器，计算实际 sRGB→OKLab 的色差，并与人工盲排联用。至少两个大面积或高频角色应能肉眼辨认，浅、深分别判断。出现两张卡名字可互换的结果就调画布 hue 或辅助色温，可在选择器把最相似者分组陈列，已存偏好仍加载原 id 与新配方。同屏控件选用统一色卡框架，色卡展示主色、画布和一个辅助色。Variant 第一版可在样板内预览「标准／撞色／浓郁」，默认值用各卡设计好的配方。另经用户审定再持久化；Android 壁纸取色和增强对比度下由系统路径主导。完整 `SPEC_2025` port 由颜色 golden、明暗矩阵和迁移成本决定，当前项目配方有自己的版本语义。

### 1.6 截止／完成色与画布解耦

建议在 `feature/theme/MonetSemantics.kt` 引入按实际背景求值的角色方法。红标记的种子 hue 取 25°、验收区间起于 18–35°，完成绿取 145°、区间 135–155°，开始／折扣提示保留琥珀 72–95°。先沿 tone 调节前景与底色的亮度，再在语义区间内选择可用彩度。测试以最终 ARGB 转回 HCT 的有效色相为准，对低彩、中性的无色辅助文字单列。对比不足时退到已验证的中性标签和带形状的语义图标，保留直观状态。截止与完成的 mark 优先验证实际格背景和描边，普通字号的事件名称应走 ≥4.5:1 的文字角色。业务语义的最终前景和容器在 selected／today／normal 的实际绘制背景上核验。

作业来源颜色与状态分开。首页给 `AgendaEventRow` 传显式事件及状态分类，源类别只是标签。`CITEL截止`、物理截止、手动截止均是 deadline；完成态文案应明确「已完成」并使用独立绿 check。`CITEL开始`、物理开始、`折扣开始` 走开始／折扣语义，不能因为源记录已提交而把事件标题染绿。下层提醒继续沿用 Wave 7 的完成过滤、北京时区分组与 24:00 归前日规则。语义事件种类可在构造时由已有 `PhyVlabEventKind` 和结构化 ID 区分，无需引入新的状态落库。

### 1.7 Android／桌面的磨砂玻璃壳

用户已批准非 iOS 壳层采用类液态玻璃。应用边界为 Android／macOS／Windows 回退顶栏返回与动作、紧凑浮动底栏、辅助悬浮控件和图书馆等操作胶囊。iOS 保留现有原生玻璃、回顶按钮、菜单、警告框、sheet 和滚动桥。业务区域和 iOS 预览不使用磨砂壳绘制。

| 材质层 | 波次初值与验收 |
| --- | --- |
| 底色 | 使用 `surfaceContainerHigh` 或与画布匹配的低彩 tint，浅色 alpha 0.72–0.86、深色 0.76–0.90。前景用与最差合成底色仍过线的 `onSurface`，任何有限背景对比无法满足时提升不透明度。OLED 和增强对比度单独核对。 |
| 高光和边界 | 0.5–1.dp 的窄高光，以主题亮暗决定强度，顶缘可稍亮，靠底缘淡出，轮廓不发白。轮廓有视觉信息时测 3:1，纯装饰高光无需承担边界识别。键盘焦点由独立可读的轮廓表达。 |
| 阴影与按压 | 32.dp 顶栏视觉圆按钮用 2–4.dp 阴影，浮动胶囊目标 6–8.dp。按压只缩放视觉层，0.98→1.00 用 FastSpatial。触点尺寸至少 48.dp，组内按压或焦点稳定。回到颜色角色一致的实色后仍可看到反馈。 |
| 基线实现 | `Surface`／`graphicsLayer` 静态透明、边缘高光、轻阴影。由绘制范围裁切，内容可滚时浮层净空不变。Android 低版本或 GPU 降级路径照常用磨砂 tint，减少透明度或增强对比度时用实色。 |
| 可选实时背景模糊 | 优先验证单一滚动内容层记录、仅对浮条背后小区域取样、材质层裁切与边缘扩边缓冲。Android 12+ 的 RenderEffect 与 Desktop Skia filter 都作用于所挂图层的内容，背景必须显式取样，不能把 blur 加在胶囊自己后就期待模糊下面。iOS 分支不可引用。万一光栅开销、上下文丢失、不同窗口比例或嵌套弹层不一致，回退磨砂 tint。 |
| 帧率门槛 | 以同机同数据量为基线，滚动、快速切 Tab、改变桌面窗口宽度及工整拖动时看帧耗时和过绘。60 Hz 以 16.7ms 帧预算看 P95／掉帧趋势，并记录高刷 8.3ms 档；贴近或超预算时关闭实时模糊。低端与透明度关的实色路径也做同等录屏。 |

## 2. 逐页规格

### 2.1 外观页 · Wave A

当前 `AppearanceScreen` 的 `PreviewCard`、`ThemeModeCard`、`PaletteCard` 叠放，说明文案和边距占垂直空间。转述的 iOS 截图反馈表明，用户滚到色卡时预览只剩一部分。新布局把整页样貌和切换动作放入同一个工作区域。

| 方案 | 行为 | 取舍 |
| --- | --- | --- |
| 紧凑同一个滚动内容块 | 用一个 `TopScrollColumn`，首项为预览舞台、紧贴色卡，之后同一控制行放明暗与纯黑。次级动效演示可横向塞入预览页签之外的短行，内容过长整体滚动。 | 推荐。完整预览与色卡在正常手机首屏同时可见，选色无需纵向移动，iOS 顶栏继续跟随同一滚动内容。 |
| 固定／吸顶预览加独立控制区 | 舞台常在，底部单独滚动长清单。 | 会形成固定内容挡在滚动区上方的情形，`staticTopBar = true` 可以合法呈现静态栏，但会牺牲顶部→玻璃体验并给矮屏留过小视口。仅待用户接受专门例外时使用。 |
| 宽屏双栏 | 左侧完整预览，右侧配色、模式和纯黑，在一个主布局中共用数据。 | 宽窗口用，较矮视口降低预览比例，同时保留完整轮廓。 |

紧凑布局顺序为「首页／作业／成绩」切换、完整业务样片、色卡横轨及当前色卡名、主题模式与纯黑。消除重复大标题、卡片外阴影和显而易见的操作说明。舞台是干净的 tonal 容器，外圆角 28，内部按角色放一张主要内容容器和两三个次层提示。预览不复制导航条和玻璃，保留示例业务画布完整轮廓。普通字阶紧凑盘点以 390×844 逻辑点、首屏可用区 ≥566.dp 为起始核对目标，按真实 available constraints 计算。页签含触区约 48、舞台约 230–310、色卡含触区与当前色卡名约 64–72、模式／OLED 约 52–72，连间距的常规预算约 450–540.dp。不得缩小触区。矮屏或大字体时先缩放仅供展示的舞台画稿，若文字或示例可读性不足，退为同一列表的紧凑样片，提供「全览与选色」入口进入纯 Compose 内容预览路由或全幅工作区。该工作区保留紧贴预览的色卡横轨，若采用新路由则声明原生标题和 underlap，真正的设置仍在同一个 model。大字体保留页面及控件的自然滚动。

| 交互 | 动效与反馈 |
| --- | --- |
| 点选色卡 | 立即选中并更新可访问状态，固定色卡槽，选中背景纸片与对勾用 FastSpatial。颜色变化单独走 Effects，保留当前位置及焦点。预览缩略内容优先整块淡入，避免交叉帧低对比。横向拖动取消正在按下的卡。 |
| 预览模式切换 | 选择指示局部弹性，内容淡出／淡入。模拟内容的语义以整体说明呈现，页签和试用控件独立可用。 |
| 形变演示 | 只有一个可按的连接式选择和一个可触发的确定形变加载示例，支持重置、按住取消、连续切换。真实偏好与样片示例状态互相独立。 |
| 主题模式／纯黑 | 明暗更新背景及容器。OLED 的控件说明集中在必要条件，系统模式实际为浅色时清楚表达夜间生效。Android 壁纸选项沿用平台能力。 |

涉及 `feature/settings/{AppearanceScreen,SettingsScreen,SettingsScreenModel}.kt`、`feature/theme/{MonetPalettes,MonetColorScience,ThemeResolution}.kt`、主题根和必要的 iOS 宿主底色桥。外观样片复用后续页面的小型无状态展示片，固定脱敏数据。新增原生预览路由时才触及 `NativeShell.kt`、`ShellDestinations.kt` 和对应 Android 路由接线。

### 2.2 首页 · Wave B

`HomeWorkspace` 的 `HomeNowSection`、临近作业、变化速览和周历分别可用，但当前主要依赖 16.dp 卡、边框和同等字阶。`AgendaDayCell` 以 2.dp 语义线和 4.dp 小点承载状态。新版首屏先回答「下一件是什么」和「最近截止多少项」，然后进入日程。

| 内容／动作 | 设计与动效 |
| --- | --- |
| 正在上／下一节 | 主指标显示「距开始 18 分钟」或「还剩 25 分钟」这类实际时间，标题、教室、开始及结束时间次之。用 `HomeNowSession.startMinutes/endMinutes` 和当前已有的学校时区时钟算差，沿用 `HomeNowSection` 的时钟刷新与跨时区显示。分钟直接更新。进行中有多场时第一场承担视觉锚点，其他场沿用可点的连接行；没课时可让 48 小时提醒成为锚点。 |
| 48 小时内与变动 | 首先表达数量和最近截止，分开截止与折扣开始。提醒和变化分组，来源清楚；已完成和忽略仍按现规则过滤。图书馆、邮件和校园入口缩为后续同组行。 |
| 周历日期格 | 选中日由容器和轮廓表达，今天有明确标识。截止格用 4.dp 高、可见宽度约为格内宽 65–80% 的红胶囊条，正常留出同高槽；窄格可用一枚带计数的短条。完成用独立 check／绿条，混合时红条优先、绿 check 仅在有空间时同列。日期与条之间用轻微语义底色或细描边辅助，避免满格纯红。 |
| 日期格点击与日详情 | FastSpatial 驱动选中形变，计算行的本地背景淡变，不移动周历整体。读屏日期含「今天／已选」「待完成 x 项」「已完成 y 项」。放大到 1.5× 后用多行或由日详情承接摘要，保留真实 48.dp 可达区。详情事件用显式角色，截止标签用红且有状态说明，完成 check 绿，折扣开始琥珀。 |
| 同步与空态 | 首次无缓存居中形变加载，减少动效时只显示静态符号；任何缓存先展示。同步详情、验证码及部分失败继续走壳层入口。无课、全部完成自然用图章加一句状态。 |

iOS 保留 `TopScrollLazyColumn`、原生「今」与课程详情 sheet，页内不会额外接管滑动。Android 和桌面可加少量卡边退让，桌面保留滚轮、触控板和点击。涉及 `feature/home/{HomeScreen,HomeNowCard,HomeCard,HomeSchedule,HomeAssignmentReminders}.kt`、`feature/theme/MonetSemantics.kt` 及 `domain/home` 中现有的日历/完成投影。具体 `CITEL截止`、`折扣开始` 的成色分支与点击行为分别回归。

### 2.3 课表 · Wave B

现有紧凑和宽屏有不同 `CourseSummary`、周网格和列表。保留本学期／选课学期、任意跳周、非教学周、今日、前往日期、日历导出及小组件数据。

| 交互 | 设计与动效 |
| --- | --- |
| 上一周／当前周／下一周 | 中央为 `headlineSmallEmphasized` 周次，次行显示日期或非教学周状态。箭头是命令按钮，中央打开当前已有类型与周次选择。可使用 `ButtonGroup` 加 connector 视觉；在 iOS 仅内容内部形变。有效值更新跟随 model，边界箭头禁用，读屏读周次与范围。 |
| 周、日切换 | 使用现有 Pager、平台切周和原生滚动协作。触屏水平拖动 1:1，避免嵌套进新手势。按钮触发的选中指示走 FastSpatial；被拖动时中断指示的迟滞轨迹。程序切周要遵守已有版本令牌和用户选择优先级。 |
| 今日与当前节次 | 工具区以 `secondaryContainer` 的轻亮区分当前日。网格今天只标头或细轨；当前课用实体课程类别色标加「进行中」，格子不增高、不抢触控。列表按时段呈现连接行，可点课程使用轻量形变进现有详情。 |
| 小组件 | 继续从 `presentation/course/CourseCategoryPalette.kt` 取类别色，核查快照里的类别标识与 Swift 侧映射一致。组件保留 WidgetKit 原生字体、适配尺寸和系统色方案。 |

iOS 的课表格既有 `staticTopBar`／`keepsTopBarInset` 例外，照当前模式分支使用；iOS 日期入口和详情仍由 UIKit。Android／桌面可验证周按钮退让，横屏、窄窗将组变为均匀等宽或分行。涉及 `feature/course/{CourseScheduleScreen,CourseScheduleScreenModel,CourseWeekNavigation,IosNativeDatePicker}.kt`、`presentation/course/CourseCategoryPalette.kt`、现有 Widget 快照及 `multiplatform/iosApp/CourseScheduleWidget/`，后两者以对照验证为主。

### 2.4 作业 · Wave C

`AggregatedAssignmentWorkspace` 以各来源卡片渲染，现有筛选、搜索、销毁与重建语义较复杂。以一个筛选摘要和按当前排序衔接的连接卡组收拢视线。

| 交互 | 设计与动效 |
| --- | --- |
| 查看／筛选 | 列表首项的现有筛选摘要开原生或回退 sheet。截止范围和提交状态的少量互斥项用连接式控件，课程多选保留 `FilterChip`。Android／桌面按压时组内退让上限 3.dp。iOS sheet 固定外侧测量，压下只变轮廓或用现有 `AppleSegmentedControl` 外观。 |
| 分组与搜索 | 先维持当前排序，以连续同类条目（如已存在的截止范围、忽略区）表现视觉组。多来源摘要展示课程、标题、时间、来源与完成状态，行键沿用现有键；切换筛选回顶，搜索匹配项保留身份。三种独立入口与聚合入口共用可抽的行容器，屏幕同时只维护一份用户滚动状态。 |
| 完成、取消、忽略 | 只有真实可完成项获得切换语义。单个 check 用 FastSpatial 和 Effects 表达，失败保留可重试说明；完成、取消完成、忽略各用原有模型和同步路径。忽略的长按和左滑继续兼容取消与详情入口。减少动效时直接显示结果。 |
| 撤销和回顶 | 沿用 `AssignmentIgnoreUndoBar` 现有六秒撤销与准确 token，叠层和回顶避让。Android／桌面只在首次出现使用小位移，iOS 原位淡入。iOS 原生回顶入口保留，减动时 `scrollToItem(0)`。宽屏浮层不遮详情 pane。 |

详情包含原 Wave 7 内容、来源、文件、时间和现有操作。时间选择器、自定义作业 revision、墓碑与离线语义沿用已实现的统一链路。首批没有关联其他提交动作的拆分按钮。涉及 `feature/assignment/{AggregatedAssignmentScreen,AssignmentFilterControls,AssignmentListWithScrollToTop,AssignmentIgnoreUi,AssignmentCardHeader,AssignmentUi,ManualAssignmentUi,ManualAssignmentDetail}.kt`，并核查 `feature/{homework/HomeworkScreen,phyvlab/PhyVlabScreen,citel/CitelScreen}.kt` 的来源展示。

### 2.5 成绩 · Wave C

`GradeSummaryCard` 当前把统计压到一段格式化字符串，`GradeRow` 同尺寸、同轮廓。新版将数值、范围和动作分开，仍以 `GradeUiState`、`GradeInfoResult` 和原有计算规则为准。

| 交互 | 设计与动效 |
| --- | --- |
| 汇总视觉锚点 | 当前 `GradeInfoResult.Calculated.averageScore` 是可直接显示的加权平均分，放为主锚点，同步显示可见／参与计算门数。抽出已有的一位小数格式，不解析 `formattedMessage`。如果后来接入有明确定义的官方 GPA 或经确认的本地计算口径，才添加 GPA 锚点。`NoGrades` 保留已有无成绩或未选课程提示。 |
| 计算模式 | 筛选 sheet 保留目前课程性质和学期设置，进入自选态后行交互为选中用于计算，查看详情与勾选采用独立语义。对勾形变、行内强调背景与汇总数字淡入发生在当前行及胶囊，数值点击后即时更新，不做滚屏动画。 |
| 浮动汇总 | 自选模式使用可操作胶囊，显示主要数值、已选门数和已存在的清空／退出入口，避免凭空增加提交步骤。选中 0 门仍显示可读指引和退出；当前无数据时优先展示明确信息。与顶部汇总减少重复读屏，布局受实测底部净空约束。 |
| 分组与详情 | 按现有筛选与排序顺序分组，跨学期全局按分数排时维持全局顺序。选中详情用容器对比，计算勾选用明确 check。宽屏详情独立滚动，紧凑使用原生内容弹层或既有单页。 |

iOS 浮条为可读的实体内容；Android／桌面可启用磨砂背板。保留按账号保存、自选跨筛选项、异常成绩排除和学校口径。涉及 `feature/grade/{GradeScreen,GradeScreenModel}.kt` 与 `domain/grade` 的现有结果和选择规则。

### 2.6 设置和回退壳 · Wave D

| 区域 | 设计与交互 |
| --- | --- |
| 设置 | 外观仍是首项，显示当前色卡小纸片及主题模式。按照已有功能把账号／应用、开关等变成逻辑分组，行内 `Switch` 与双／三选一继续按现有语义。破坏性清理和退出沿用系统警告框；不改变 OS 权限、作用范围或文案。 |
| `CompactAppTopBar` | 非 iOS 的返回、搜索、刷新、同步状态继续原有顺序和 32.dp 视觉槽，升级为集中磨砂材质、局部 FastSpatial 触感和可见焦点。刷新中的转圈与停止状态同位。Native bar 不消耗这些 token。 |
| `CompactBottomNavigation` | 仍接收 `bottomNavSections()`，自定义及隐藏项照旧。非 iOS 紧凑宽度尝试浮动短栏、选中指示和磨砂同层控制。`ShortNavigationBar` 只在安全区、足够触区、标签和选项数实测通过时承接；必要时保留现有布局只换表面与 indicator，另算列表尾部净空。 |
| `AppSidebar` | 宽屏选中采用较大的状态轮廓和低彩底，键盘与鼠标状态一致，焦点可预期。窄窗过渡复用壳选择，避免重复底栏。 |
| 图书馆及二级页范式 | `LibraryWorkspace` 的账户页头随列表滚动；当前借阅与记录可用连接式控件，续借列表用分组行。`LibraryRenewBar` 浮在真实内容上，可保留紧贴安全区的 10.dp 起点和实测让位。iOS 保留实体胶囊及 `AppleAlert` 续借确认；非 iOS 材质用 §1.7。待选、空、超期、续借成功／失败各有明确反馈。 |

涉及 `feature/settings/SettingsScreen.kt`、`feature/shell/{CompactAppTopBar,CompactBottomNavigation,AppSidebar,AppleSheet,AppleAlert,AppleMenuPicker,ShellPageScaffold}.kt`、`feature/library/LibraryScreen.kt` 和上述薄封装。iOS 上这些文件的有效路径是原生回退前的业务内容层，检验原生系统按钮、顶部透明→玻璃、回弹及 sheet 的 grabber。

## 3. 分波实施和验收

Wave A→B→C→D 依序交付，每一波独立构建和对照。颜色角色、原生主题桥、学业页交互、非 iOS 材质分开提交，便于通过普通 revert 逐项回退。基线通过后逐页开启主题样式，保留现有页面组件直到该波可回归。颜色层回退重用原 id，回滚不会丢偏好或真实数据。当前文档阶段只完成源码和依赖核验。

| 波次 | 范围、条件和回退 | 自动化验收 | 实机与模拟器对照 |
| --- | --- | --- | --- |
| A | 主题与辅助功能跨根、15 色系候选、固定红绿语义 API、外观同屏样板与几何。先确认 §8／10 和 Variant 决议。拆分颜色、样板、根主题；各自可回到旧配色或原入口布局。 | `MonetColorScienceTest`、`MonetPalettesTest`、`MonetSemanticsTest`、`MonetPaletteRenderTest`、`ThemeResolutionDesktopTest`、`AccessibilityPresentationTest`。加组角、选中状态、跨根 locals、系统优先级、配色切换保留焦点和不需要纵向来回的布局回归。 | 旧版与同主题新版对照外观单屏，验日出与蓝青绿六卡、交大蓝、纯黑。Android 模拟器进入已认证设置页，在模拟器、小屏真机、iOS 26+ 模拟器和桌面核实主题生效、UI 缩放和 native sheet。 |
| B | 首页、课表和语义配色迁移；依赖 A 的基础角色。两个页面可分次回退，周次模型和小组件快照始终保有原路径。 | `HomeAssignmentRemindersTest`、`HomeManualAssignmentTest`、`HomeAssignmentRemindersUiTest`、`CourseWeekNavigationDesktopTest`、`CourseWidgetStoreIosTest`。覆盖 48h、完成过滤、周历混合态、CITEL 开始／截止、跨日时区、非教学周、缓存和异步周选择。 | Android 模拟器已登录后的首页及课表改前／改后，核对日出紧急红条、深色密集课表、动态字体与点周连切。iOS 短页回弹、课表固定格、横滑冲突和 WidgetKit 浅／深色。桌面宽窄与触控板。 |
| C | 作业、成绩统计和测高浮条；组行运行稳定后迁移。撤销和计算模式分开回退，保留模型持久化兼容。 | `AssignmentCompletionUiTest`、`AssignmentScrollToTopTest`、`ManualAssignmentUiTest`、`AssignmentCompletionPersistenceTest`、`GradeSelectionTest`、`GradeScreenModelTest`、`GradeCourseTypeFilterLayoutTest`。覆盖连续点、取消、筛选回顶、维持键、完成失败恢复、自选零条、按账号恢复及 overlay 净空。 | Android 已登录后对照分组、完成和选课计算间的状态动画，用脱敏画面或本地样例记录。iOS 原生 sheet、回顶与撤销层避让；桌面宽详情和多输入。 |
| D | 设置、非 iOS 回退壳、浮条、图书馆与材质对照。先实装磨砂 tint，实时模糊单独隔离，以平台帧耗时为合并门槛。出现性能或兼容问题可直接切回 tint，布局可独立回退原壳。 | `AppSidebarRenderTest`、`BottomUnderlapRenderTest`、`LibraryModelTest`；覆盖 Tab 自定义、底栏遮挡、目标区域、键盘焦点、Reduce Transparency 实色、无原生叠层的快照或布局回归。 | Android 已登录后记录壳层和图书馆改前／改后，来回切 Tab、连续滚动与旧系统降级。macOS、Windows 看宽窄、DPI、悬停尖锐边缘和 60/120 Hz 帧预算；iOS 复测原生栏、搜索与 sheet。 |

**统一执行要求**

- 将改前和改后放在相同设备、分辨率、系统版本、文字大小、明暗和色卡下对照。Android 用项目 AVD `BJTU-API36-x86_64` 的测试包，通过 Device panel 及 `agent-device` 驱动。同一真实登录流程按已获授权从 `MisSecret.md` 仅以内存读取，账号凭据不进截图、日志、CLI 参数或提交。登录完只在无个人信息视图截图，敏感业务数据借相同形态的脱敏样例留档。iOS 用签名模拟器做原生视觉判断，支持时以真机核对显示器色感。Android 和桌面与 iOS 的录像均可用脱敏数据复现场景。
- 色彩用 15 × 浅／深／纯黑全跑，外加系统高对比、关闭透明度、Android 壁纸取色。大字、关键图标、语义 mark ≥ 3:1，正文及状态标签 ≥ 4.5:1。记录实际背景（含玻璃合成）、前景、比例、语义最终 hue 和暗色层级。每波的人眼关键色卡矩阵至少交大蓝、日出·印象、埃特勒塔、威尼斯礁湖、睡莲、日本桥和一张最浓色卡；Wave A 加上圣拉扎尔、喜鹊并审全 15 张。
- 在 `multiplatform/` 用 Java 21 跑 `./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows`，按失效边界拆分执行和保留结果。Android x86_64 模拟器构建设置 `BJTU_ANDROID_ABIS=x86_64`。在 macOS/Xcode 端加 `./gradlew :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64 :shared:iosSimulatorArm64Test`，用 `iosApp/iosApp.xcodeproj`、`iosApp` scheme 构建签名模拟器配置，`CODE_SIGNING_ALLOWED=YES`、`CODE_SIGNING_REQUIRED=YES`、团队 `34S53DC6T6`，核对 `codesign --verify`。macOS 和 Windows 以对应平台实际启动，按项目约定管理实例。
- 每波的 PR 描述逐项填写 [DESIGN.md §14](../../../DESIGN.md#14-提交前自查pr-描述里逐项回答)，说明顶部透明、上滑玻璃、短页回弹、原生按钮、菜单与 sheet、底边滚动和脱敏检查。每波同时验正常／加载／空／错误、浅／深／OLED、1.5× 字体、减少动效、减少透明度和键盘焦点。记录未实测的设备与边界。
