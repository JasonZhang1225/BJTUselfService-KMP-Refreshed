# Material 3 Expressive 调研

研究基线为 `t3/material-expressive-redesign` 的 `9e36646b`，与 `origin/feat/2.0.4-wave5&7` 一致。本文的 API 结论来自精确版本发布物，页面体验判断来自源码。设备上的手感、性能和视觉验收留给实现波次。逐页规格见 [重设计蓝图](m3-expressive-redesign.md)。

## 1. Material Design 与 Monet 的演进

| 阶段 | 核心变化 | 项目落点 |
| --- | --- | --- |
| Material You／M3，2021 | Android 12 把壁纸取色带进系统和应用。M3 以色调调色板、语义色角色、可定制 shape/type scale 和组件主题支撑个性化。 | Wave 5 已具备种子色、亮暗、OLED、Android 壁纸取色与对比度底座。 |
| M3 Expressive，2025 年 5 月 | 在 M3 之上扩充组件尺寸与形状、形变、15 个 Emphasized 字阶、35 个几何造型和空间／效果弹簧。Google 的研究将颜色、形状、尺寸、动效、容器组织作为影响可用性的共同手段。 | 用信息大小和容器角色突出「下一节」「48 小时内截止」「本周」「GPA」，让选中、按下、取消有明确触感。 |
| 2026 年的采用与迭代 | 规范、AndroidX、JetBrains 和颜色算法各自演进。规范已补充按文字脚本高度适配，库内 API 仍须按发行物逐项确认。MCU 上游也已出现 `SPEC_2026`，其支持范围与 `SPEC_2025` 有区别。 | 固定现有依赖版本实施内容层。把切换动效预设、引入新颜色角色算法与公开 Variant 视为独立决策。 |

来源 [Android 12](https://developer.android.com/about/versions/12/features) · [Google 的 Expressive 研究](https://design.google/library/expressive-material-design-google-research) · [Material 3 入门](https://m3.material.io/get-started) · [Material Typography](https://m3.material.io/styles/typography/overview/) · [Compose M3 指南](https://developer.android.com/develop/ui/compose/designsystems/material3)。

## 2. 五项技术支柱

### 2.1 空间弹簧与效果弹簧

第三列为两份精确版本源码中的实际值。表中 ζ 是阻尼比，k 是刚度，速度档位用于选规格，稳定耗时还受位移、初速度和收敛阈值影响。

| 属性 | MotionScheme 方法 | Expressive ζ / k | Standard ζ / k | 项目用法 |
| --- | --- | --- | --- | --- |
| 空间 | `fastSpatialSpec<T>()` | 0.6 / 800 | 0.9 / 1400 | 圆角、按压小形变、选中色标或滑块 |
| 空间 | `defaultSpatialSpec<T>()` | 0.8 / 380 | 0.9 / 700 | 内容区局部展开和浮动操作条的小幅位移 |
| 空间 | `slowSpatialSpec<T>()` | 0.8 / 200 | 0.9 / 300 | 较大内容构件的低频过渡。首批仅预览验证 |
| 效果 | `fastEffectsSpec<T>()` | 1.0 / 3800 | 1.0 / 3800 | 状态色、按压色层 |
| 效果 | `defaultEffectsSpec<T>()` | 1.0 / 1600 | 1.0 / 1600 | 内容淡入淡出、当前项背景 |
| 效果 | `slowEffectsSpec<T>()` | 1.0 / 800 | 1.0 / 800 | 预览大面积明暗效果；保证过渡帧可读 |

以零初速度的一次标准阶跃为例，ζ 为 0.6 的首次过冲约为行程的 9.5%，ζ 为 0.8 时约为 1.5%，Standard 的 0.9 约为 0.15%。因此适合先缩短行程和限制变形作用范围。颜色、透明度分开走效果弹簧。圆角、缩放等有合法范围的属性在绘制时限幅，避免越界或磨掉动画的主要变化。相邻布局可复用同一单调有效边界，避免布局过冲遮挡文字。响应中的按压取消、反向和连续点击从当前值重新指向目标。直接拖拽时距离跟手，只有释放进入弹簧，以当前位移与实测速度为起点，重新抓取时停止旧动画。

`LocalReduceMotion` 优先于平台和控件选择。当前 `ReducedMotionScheme` 的空间三档为 `snap()`，效果三档为 120／150／180 ms 的 `tween()`。主题只影响订阅主题规格的 Material 实现。手写 `animateItem()`、`AnimatedContent`、`animateContentSize()`、`AnimatedVisibility`、手势结算和循环加载均须单独治理。`LoadingIndicator` 的内部旋转使用循环动画，应在减少动态效果时提供带状态语义的静态分支。`ButtonGroup` 将主题 FastSpatial 传给按压布局，但发布源码中的作用域由 `remember` 建立，设置在已挂载控件上实时改变时须测重建与焦点恢复，或由项目薄封装直接关闭宽度形变。来源 [Material Motion](https://m3.material.io/styles/motion/overview) · [Compose 动画定制](https://developer.android.com/develop/ui/compose/animation/customize) · [对应版本源码包](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3/1.12.0-alpha03/material3-1.12.0-alpha03-sources.jar)。

### 2.2 形状与形变

- **分组容器**。Material 库已有 `ListItemDefaults.segmentedShapes`，默认用主题 `CornerLarge` 作组外角、`CornerExtraSmall` 作行基础角和 2.dp 缝隙。项目提议常用外角 24–28.dp、邻边 4–8.dp，属于项目形状策略。首项只放大顶侧角，末项只放大底侧角，中间行保留连接边，单项用完整外角。若内置 ListItem 对单项、嵌套按钮、带滑动操作的作业行或选中形态约束不够，在共享卡片用位置映射和独立角插值。让视觉层变化，保持焦点、触摸区域、列表键和阅读顺序稳定。
- **按钮与筛选**。普通主按钮可以用 `Button(shapes = …)` 的静态／按下形状重载。`ToggleButtonShapes` 同时表达静态、按下和选中。设置开关继续用 `Switch` 并保留可读的开关状态。少量互斥项采用连接边、选中形变与有限的「邻项退让」。只有实际测出有横向余量才移动邻项。多选标签保留 `FilterChip`，通过包裹层和状态色区分普通／选中。拆分按钮适合一个已有明确主动作且有同源备选的场景，左右各自拥有可访问标签。
- **几何造型**。官方 35 个形状以 `RoundedPolygon` 提供，`RoundedPolygon.toShape()` 可做裁切，`Morph.toPath(progress, …)` 可画两形之间的轮廓。首批覆盖首载指示器、色卡对勾背板、单个指标装饰与有用的空态图标。加载器的官方形变有自己的循环节奏，色卡与操作状态用可打断的空间弹簧驱动。空态仍以一句说明和一个必要操作为主，几何背板只作小范围装饰。课程格、作业标题和成绩数值以文字和状态识别。来源 [Material Shape morph](https://m3.material.io/styles/shape/shape-morph) · [Material Button groups](https://m3.material.io/components/button-groups/overview) · [版本源码包](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3/1.12.0-alpha03/material3-1.12.0-alpha03-sources.jar)。

### 2.3 强调排版

`Typography` 有 display、headline、title、body、label 五类，每类三档，另有 15 个同名 `Emphasized` 样式。强调样式经常保留同档字号与行高，改变字重等特征。例如发布物的 `displaySmallEmphasized` 是 36/44 sp、Medium，`headlineMediumEmphasized` 是 28/36 sp、Medium，`titleLargeEmphasized` 是 22/28 sp、Medium，`labelLargeEmphasized` 是 14/20 sp、Bold。层次来自选用不同档位以及相邻文字的留白和权重。系统字体和中文回退继续由平台提供。每屏以一个能帮助决策的内容锚点为主，原生栏的导航标题与业务内容锚点各司其职。文字放大时数值、标签、次级指标允许换行与换列，字体大小本身无需过冲。来源 [Material Typography](https://m3.material.io/styles/typography/overview/) · [Compose Material 3](https://developer.android.com/develop/ui/compose/designsystems/material3)。

### 2.4 Monet 2025、Variant 与容器层级

HCT 将色相、彩度、明度分开。`MonetColorScience.kt` 提供 CAM16、L*、sRGB 求解及调色板缓存的底层计算，`MonetPalettes.kt` 以每张色卡绑定的五类项目 `MonetStyle` 参数、固定角色明度表和容器彩度上限生成色板。容器彩度上限为 48，语义状态容器为 16。纯黑将页面底色置为黑并把中性色容器按明度 6 下移，保留层次。`MonetSemantics.kt` 以角色和实际背景计算语义配色，近似主题主色的标记会按规则避让。当前黄金测试核对 HCT／色板样本，颜色生成规则本身仍是项目配方。

`SPEC_2025` 主要属于 MCU 的动态配色规则。可复用现有 HCT 原语，移植的成本主要在与种子 hue、平台、明暗、对比度等级有关的调色板与角色规则、背景色和 tone delta 约束。以 MCU Java 快照 `fac5217ed82f8e9674d4b23e590afd33862fcd2b` 的 PHONE 分支为准：

| Variant | 关键差异与配色行为 | 项目取舍 |
| --- | --- | --- |
| Tonal Spot | 2021 主／次／第三目标彩度为 36／16／24，第三色为 seed + 60°。2025 主色取种子 hue，浅／暗主彩度 32／26，次色 16，第三色 28 并分 hue 段旋转，中性色彩度 5。 | 优先与现有 15 卡逐值对照，适合低彩背景与大面积容器。 |
| Expressive | 2021 的主 hue 为 seed + 240°、彩度 40。2025 PHONE 主 hue 回到种子色，浅／暗主彩度 48／36，次色 24／16，第三色 48，次色、第三色与中性色使用各自规则。 | 可作选择性预览。留意交大蓝的品牌等价性、语义强调和背景在浅／暗模式下的变化。 |
| Vibrant | 2021 主目标彩度 200 交给 HCT 色域求解，实际显示受 sRGB 限制。2025 PHONE 主／次／第三目标彩度 74／56／56，辅助 hue 分段旋转，背景依 hue 与风格变动。 | 优先评估少数小面积高强调用途。大面积容器需验证课表色条、错误色和可读性。 |
| Fidelity | 2021 主色保留源 HCT，次色彩度为 `max(seed.chroma - 32, seed.chroma * 0.5)`，第三色由源色温度补色并经 DislikeAnalyzer 调整，部分角色跟随源色明度。当前 PHONE 上请求 2025 会回到 2021。 | 只有用户明确要贴种子的变体时再评估，仍走官方 2021 规则或明确命名为项目风格。 |
| Neutral／其余 | Neutral 在 2025 PHONE 中性色目标彩度约 1.4。Content 的 2025 条件限 WATCH，Fidelity、Monochrome 等走回退。上游 2026 规则对 CMF 与若干 2025 Variant 的生效路径也有区分。 | 首批沿用项目色卡和命名。若后来开放风格，先挑 2–3 项，内部保存独立、向后兼容的 Variant id。 |

例如官方 2025 PHONE 的深色 `surface` 为 tone 4，`surfaceContainer` 为 9。浅色会对黄色中性色与 Vibrant 使用不同 tone，`onPrimaryContainer` 可依据背景和对比曲线选 tone。项目当前两值固定为 6／12（纯黑另行调整）。颜色版本不同会影响同色卡配对，禁止通过将 palette 常量替换成官方若干数字后宣称兼容完整规范。来源 [MCU 配色指南](https://github.com/material-foundation/material-color-utilities/blob/fac5217ed82f8e9674d4b23e590afd33862fcd2b/dev_guide/creating_color_scheme.md) · [ColorSpec2021](https://github.com/material-foundation/material-color-utilities/blob/fac5217ed82f8e9674d4b23e590afd33862fcd2b/java/dynamiccolor/ColorSpec2021.java) · [ColorSpec2025](https://github.com/material-foundation/material-color-utilities/blob/fac5217ed82f8e9674d4b23e590afd33862fcd2b/java/dynamiccolor/ColorSpec2025.java) · [版本路由](https://github.com/material-foundation/material-color-utilities/blob/fac5217ed82f8e9674d4b23e590afd33862fcd2b/java/dynamiccolor/DynamicScheme.java)。

**画布为何发白。** 转述的 iOS 实机反馈与代码一致。15 张中 10 张用 `RICH`，所有风格都将次色 hue 固定在主色，neutral chroma 限 2–4，浅色画布 tone 98、Low 96、Container 94。露出的画布与低层容器仅靠近白色的明度差，圣拉扎尔、喜鹊、埃特勒塔、威尼斯礁湖、睡莲、日本桥还有相邻的蓝青绿种子堆叠。只推高 primary 的饱和度会让小按钮醒目，画布和大面积容器依然容易相似。将背景色相、主辅关系、明度分层同时分配给每个色卡，保留老 id，允许重取种子。日出可采用暖橙雾画布、海蓝辅助与亮卡，日本桥、睡莲、礁湖分别用松绿、粉雾、蓝紫画布形成可辨认的颜色关系。

官方 PHONE 规则的分 hue 段旋转给出可参考的变化尺度。Expressive 在种子 hue 20° 时次／第三目标各转 −160°／−165°，neutral 转 +10°，浅色 neutral chroma 为 18，深色通常为 14、黄色区为 6。Vibrant 在 hue 20° 时次色和 neutral 转 −14°，neutral 目标彩度 28。Tonal Spot 次色同 hue，第三色分段旋转，中性彩度 5，neutralVariant 彩度 8.5。FlClash 当前 prism_ui 的 `seededColorScheme` 选择另一种层次策略，普通表面彩度 3、浅色 paper 1.5；Tinted 另取最高 10 的 tint，深色 card/block/inset 用独立 tone 和 `SurfaceLevel` 映射。Android 16 官方展示的系统界面和 Google 应用以有色背景与高对比前景强调层级，官方展示不提供逐图逐像素的角色参数。项目可参考真实的层级关系，采用明确的主题画布与亮卡对比，颜色角色在主题层自有配方中定义。来源 [ColorSpec2025](https://github.com/material-foundation/material-color-utilities/blob/fac5217ed82f8e9674d4b23e590afd33862fcd2b/java/dynamiccolor/ColorSpec2025.java) · [Material 色彩深度定制](https://m3.material.io/styles/color/advanced/adjust-existing-colors) · [prism_ui 颜色](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/color.dart) · [prism_ui 表面层次](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/surface.dart) · [Android 16 官方设计演示](https://blog.google/products-and-platforms/platforms/android/material-3-expressive-android-wearos-launch/)。

**语义色为何偏离。** `clashFreeHue()` 对所有角色执行同一个避让。距离主题主色不足 22° 时，它把目标 hue 设到离主题主色 54° 的同侧，数值 54° 相对主题主色计算，语义色本身实际偏移约 32–54°，满足条件时例如 25° 的红可跨到 331° 附近。`AgendaDayCell` 在 selected、today 与常规色背景上都用以 `scheme.surface` 求得的 mark，再画 2.dp 截止线和 4.dp 点，实际着色对比缺少这些背景的担保。`AgendaDayDetails` 根据事件 ID 给 CITEL 的折扣／开始／截止命名，并传 `done = event.submitted`；`AgendaEventRow` 对标题含「截止」或以「开始」结束的事件走同一分支，done 为 true 时用完成绿，其他一律用截止色。截图中深绿标签与这条分支吻合，未读取截图会话的实际事件数据。周历点已分别使用开始、截止、完成三色，两处规则需要合拢。

建议把业务状态和来源分成两个输入，以红（截止、紧急）、绿（完成、有利）、琥珀（即将开始、折扣）固定在可认知的窄 hue 范围。碰到同色主题时先解实际亮度与彩度，再用图形、容器、符号和文字分辨。将当前 2.dp 截止线换成 4.dp 高的胶囊条，为日期和状态计数保留足够空间。已完成的绿应连同明确的 check 或「已完成」说明，开始类活动仍按其事件类型显示。规格及每款色卡的取色方向见 [蓝图 §1.5–1.6](m3-expressive-redesign.md#15-色阶重构与-15-组色卡)。

中性色服务于底层、行、组与悬浮操作，选中或聚焦区以对应 `on…Container` 作前景。验收矩阵覆盖 15 卡 × 浅／深／OLED、系统增强对比度、减少透明度及 Android 壁纸。正文与状态标签 ≥4.5:1，大字、图标／标记及必要控件边界 ≥3:1。半透明时测量实际合成色。当前优先级为系统增强对比度、显式色卡、Android 壁纸或平台默认。纯黑在壁纸取色路径与高对比度时避让，其他深色经校对后保留黑画布和可辨的层级。Compose 与 iOS 宿主目前分别依照应用明暗和 UIKit trait 回调着色，新调色需要验证强制浅／深、纯黑和玻璃色调一致。Variant 建议先作为样板预览的比较维度。公开持久化和移植完整算法需各自审定。

### 2.5 跨平台共生

| 层 | iOS | Android／macOS／Windows |
| --- | --- | --- |
| 导航及滚动物理 | iOS 26+ 的系统 bar 按钮、底栏和搜索，以及现有 `NativeNavigationBarGlassView` 与滚动数据桥。iOS 18–25 沿用可用的系统回退。`TopScroll*`、净空、短页回弹、边缘返回保持现有所有权。 | `CompactAppTopBar`、`CompactBottomNavigation`、宽窗口 `AppSidebar` 原路由与语义不变，悬浮控件使用带高光和阴影的磨砂背板，本地按压与选中可轻弹。 |
| 弹层、菜单、回顶 | `AppleSheet`、`AppleAlert`、`AppleMenuPickerCard` 的 UIKit 入口及原生回顶按键继续工作。动态玻璃与 Sheet detent 由宿主掌控，Compose 改正文和普通业务行。 | 同一组呈现接口，回退层内部更新 Material 底色、形状和本地反馈。持续操作以现有浮动胶囊净空协议为基础。 |
| 内容与微交互 | 启用共享主题、分组、强调字阶；轻量实体内按压与选中形变。靠近边缘滑动、UIKit 滚动或 sheet 测高时停用布局过冲和邻项位移。 | 同样的内容模型，可用完整轻弹与局部退让。触屏同样保持 1:1；键盘、鼠标、焦点和滚轮保留。 |

`DestinationPage` 的实际实现位于 `ShellPageScaffold.kt`，路由接线位于 `ShellDestinations.kt`，和 `DESIGN.md` §15 的旧指向有出入。iOS 外层玻璃按滚动量直接更新，过滚 translation 只作用于滚动内容。切换 Material motion scheme 不应改变任何宿主桥接和 native inset。来源 [仓库 DESIGN](../../../DESIGN.md) · [Apple Liquid Glass](https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass)。

### 2.6 FlClash 类玻璃的可迁移部分

FlClash 使用 Dart/Flutter 的 prism_ui 自绘。返回由 AppBar 的 `AppBarActionButton` 路由到同一套栏内按钮系统，玻璃按钮组使用 `regular` 和 `ElasticPress`，导航 dock 与 foot bar 用 `pill`。`pill` 深色用 palette tint α0.48，浅色约 α0.58，主 blur 为 0，haze 为 0.72、hazeBlur 为 15.6；`regular` 深色 tint α0.62、浅色约 α0.54，rim 强度 0.28、宽 1.2 dp。菜单的 blur 为 12。shader 细边为 0.67 dp，press glow 为 120ms 进、360ms 出、发光扩展 3 dp。dock 基础高 62 dp，其通用浮动阴影为两层，半径 24／3 dp、向下偏移 8／1 dp、基础 α0.08／0.04。导航透镜和悬停轮廓由 `ElasticPress` 与弹簧按当前值、速度推动，在拉伸时分别改变 X/Y。捕获逻辑由宿主统一收集屏幕后景，将重叠玻璃分层并复用采样缓冲。项目借鉴高光、半透明、架空感和反馈，按自己已有触区、颜色角色和动画系统实现。来源 [返回动作](https://github.com/concord-net/FlClash/blob/deba70d80d2af509171f9c6465de9d14719f0399/lib/ui/scaffold/scaffold.dart) · [按钮组](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/button.dart) · [玻璃样式](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/liquid_glass.dart) · [足部工具条](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/foot_bar.dart) · [浮动导航](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/navigation_dock.dart) · [合成与捕获](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/liquid_glass_capture.dart)。

Compose 方案分两级。基线复用通用 Surface、裁剪与绘制，采用透明填色、发丝高光、阴影和按压缩放。实验路径将滚动背景记录为单一可重绘图层，给小范围取样做 blur 并正确裁切、翻页和更新位置。`Modifier.blur`、Android 12+ RenderEffect、Desktop Skia image filter 处理各自的内容图层，模糊下面已经画好的界面还需要显式记录与取样。桌面缓存的 `ui-graphics-desktop:1.12.0-beta03` JAR 已核到 `SkiaBackedRenderEffect`，对应源码的 `BlurEffect` 调用 `ImageFilter.makeBlur`，并有 `ImageFilter.asComposeRenderEffect()`，可在 Desktop 封装中候选。全窗口系统 blur 对局部条不适用。Android API <31、Desktop 后端或 GPU 受限时保留基线磨砂色，减少透明度或增强对比度时切实色。优先测同一机型、页面和滚动负载下的掉帧、P95、GPU 过绘与快速变更窗口时的清晰度，开销不可接受则维持基线。具体数值、位置和触区见 [蓝图 §1.7](m3-expressive-redesign.md#17-android桌面的磨砂玻璃壳)。来源 [Android RenderEffect](https://developer.android.com/reference/android/graphics/RenderEffect) · [Compose GraphicsLayerScope](https://developer.android.com/reference/kotlin/androidx/compose/ui/graphics/GraphicsLayerScope) · [Desktop 对应源码包](https://repo.maven.apache.org/maven2/org/jetbrains/compose/ui/ui-graphics-desktop/1.12.0-beta03/ui-graphics-desktop-1.12.0-beta03-sources.jar)。

用户已明确拍板放开 Android、macOS、Windows 壳层的玻璃材质。规则范围仅覆盖指定壳控件，iOS 仍由 UIKit 提供玻璃。共享正文的纸片、颜色容器和 pressed 状态使用适用于四端的非玻璃组件。

## 3. 依赖实测与 API 矩阵

### 3.1 产物和证据

- 工程版本为 Compose Multiplatform `1.12.0-beta03`、Material3 `1.12.0-alpha03`。Gradle 根组件的 `.module` 发布了 common metadata、desktop、Android、iOS arm64 和 iOS simulator arm64 等变体。macOS 与 Windows 应用使用项目的 Desktop JVM 路线。来源 [版本目录](../../../multiplatform/gradle/libs.versions.toml) · [Shared 配置](../../../multiplatform/shared/build.gradle.kts) · [Gradle Module Metadata](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3/1.12.0-alpha03/material3-1.12.0-alpha03.module)。
- Desktop 用本机 Gradle 缓存的 JAR 执行 `jar tf` / `javap -public`，核对 JetBrains 同版本 sources JAR 的 `commonMain` 声明、默认参数与注解。Android 本机的 JetBrains AAR 是转接包，其 `classes.jar` 只有归档和 manifest 项。发布元数据将 API 指向 AndroidX Material3 `1.5.0-alpha22`。对该版本本机 AndroidX AAR 内的 class 和 Google Maven 同版本源码进行交叉核对。来源 [Android 转接元数据](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3-android/1.12.0-alpha03/material3-android-1.12.0-alpha03.module) · [JetBrains 源码](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3/1.12.0-alpha03/material3-1.12.0-alpha03-sources.jar) · [AndroidX 源码](https://dl.google.com/dl/android/maven2/androidx/compose/material3/material3-android/1.5.0-alpha22/material3-android-1.5.0-alpha22-sources.jar)。
- Windows 本机 Gradle 缓存未见 iOS KLIB。以 Maven Central 精确版本在内存解包，核对发布模块的 SHA-256 和 `default/linkdata/package_androidx.compose.material3/*.knm` 字符串。原生 arm64 哈希前缀 `1c01d9b9`，模拟器 arm64 为 `46a55c65`。KLIB 中出现字符串只代表名字进入元数据，引用也可能出现。源码可见性和 JVM／Android 导出用于交叉判定，iOS 的项目级编译和链接仍待验证。来源 [iOS arm64 元数据](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3-iosarm64/1.12.0-alpha03/material3-iosarm64-1.12.0-alpha03.module) · [iOS 模拟器元数据](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3-iossimulatorarm64/1.12.0-alpha03/material3-iossimulatorarm64-1.12.0-alpha03.module)。

### 3.2 可调用声明

签名按锁定源码的 Kotlin 参数顺序和类型列出，问号为 nullable。下表省略大部分默认值，§3.3 给出容易误用的默认值。UI 函数均为 `@Composable`，表中 `E` 表示调用点需要 `ExperimentalMaterial3ExpressiveApi`。内部 `@OptIn` 无需调用方重复 opt-in。每个可用项都见于 JetBrains 和 AndroidX 的 `commonMain` 声明和对应二进制证据，iOS 验证范围见 §3.1。

| API | Kotlin 调用签名 | 注解与结论 |
| --- | --- | --- |
| Expressive 根主题 | `MaterialExpressiveTheme(colorScheme: ColorScheme?, motionScheme: MotionScheme?, shapes: Shapes?, typography: Typography?, content: @Composable () -> Unit)` | 无 E，直接用。四个主题参数默认 `null`。同一组合树的子主题可只覆盖颜色。 |
| 主题与弹簧 | `MaterialTheme(colorScheme: ColorScheme, motionScheme: MotionScheme, shapes: Shapes, typography: Typography, content: @Composable () -> Unit)`；`MotionScheme.Companion.expressive(): MotionScheme`、`standard(): MotionScheme`；`fun <T> fastSpatialSpec(): FiniteAnimationSpec<T>` 等六项 | 无 E。颜色、动效、形状、排版默认读取当前 `MaterialTheme`。四参数兼容重载省略 motion 也会传递当前值。 |
| 加载 | `LoadingIndicator([progress: () -> Float,] modifier: Modifier, color: Color, polygons: List<RoundedPolygon>)`；`ContainedLoadingIndicator([progress: () -> Float,] modifier: Modifier, containerColor: Color, indicatorColor: Color, containerShape: Shape, polygons: List<RoundedPolygon>)` | E，各有确定／不确定两个重载。除 progress 外皆有默认值。封装首载、减少动态效果和状态读屏。 |
| 按钮组 | `ButtonGroup(overflowIndicator: @Composable (ButtonGroupMenuState) -> Unit, modifier: Modifier, expandedRatio: Float, horizontalArrangement: Arrangement.Horizontal, verticalAlignment: Alignment.Vertical, content: ButtonGroupScope.() -> Unit)` | 无 E。`overflowIndicator` 必填。DSL 可用 `clickableItem`、`toggleableItem`、`customItem`。 |
| 连接式组合 | `ButtonGroupDefaults.connectedLeadingButtonShapes(shape: Shape, pressedShape: Shape, checkedShape: Shape): ToggleButtonShapes`，另有 `connectedMiddleButtonShapes`、`connectedTrailingButtonShapes` 同类型签名 | 工厂无 E。锁定发布物没有可调用的顶层 `ConnectedButtonGroup`，文档注释／metadata 字符串里有名称。小型互斥组以共享布局、连接式工厂和稳定语义构建，按压幅度受控。 |
| 开关按钮 | `ToggleButton(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier, enabled: Boolean, shapes: ToggleButtonShapes, colors: ToggleButtonColors, elevation: ButtonElevation?, border: BorderStroke?, contentPadding: PaddingValues, interactionSource: MutableInteractionSource?, content: @Composable RowScope.() -> Unit)` | 无 E，函数内部 opt-in。另有 `ElevatedToggleButton`、`TonalToggleButton`、`OutlinedToggleButton`。独立二态可直用，互斥项用明确 radio／选中语义的封装。 |
| 主次拆分按钮 | `SplitButtonLayout(leadingButton: @Composable () -> Unit, trailingButton: @Composable () -> Unit, modifier: Modifier, spacing: Dp)` | 无 E。子动作和菜单由调用方提供。当前没有必用的页面。 |
| 浮动工具条 | `HorizontalFloatingToolbar(expanded: Boolean, modifier: Modifier, colors: FloatingToolbarColors, contentPadding: PaddingValues, scrollBehavior: FloatingToolbarScrollBehavior?, shape: Shape, leadingContent: @Composable (RowScope.() -> Unit)?, trailingContent: @Composable (RowScope.() -> Unit)?, expandedShadowElevation: Dp, collapsedShadowElevation: Dp, content: @Composable RowScope.() -> Unit)` | 无 E，component override 的实验 opt-in 在内部。Vertical 版本将 RowScope 换为 ColumnScope。含 FAB 的重载令 `floatingActionButton: @Composable () -> Unit` 紧随 expanded，去除两侧内容槽，在 shape 后加相应方向的 `floatingActionButtonPosition` 和 `animationSpec: FiniteAnimationSpec<Float>`。先评估 Android／桌面小型浮条。 |
| 灵活底部操作栏 | `FlexibleBottomAppBar(modifier: Modifier, containerColor: Color, contentColor: Color, contentPadding: PaddingValues, horizontalArrangement: Arrangement.Horizontal, expandedHeight: Dp, windowInsets: WindowInsets, scrollBehavior: BottomAppBarScrollBehavior?, content: @Composable RowScope.() -> Unit)` | E，内部 opt-in `ExperimentalMaterial3Api`。产品规则禁止使用铺满底边的业务操作栏，暂缓采用。 |
| 短底部导航 | `ShortNavigationBar(modifier: Modifier, containerColor: Color, contentColor: Color, windowInsets: WindowInsets, arrangement: ShortNavigationBarArrangement, content: @Composable () -> Unit)`；`ShortNavigationBarItem(selected: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit, label: @Composable (() -> Unit)?, modifier: Modifier, enabled: Boolean, iconPosition: NavigationItemIconPosition, colors: NavigationItemColors, interactionSource: MutableInteractionSource?)` | 无 E，bar 的 override opt-in 在内部。Android／桌面紧凑回退候选，先测项数、标签、清空自定义入口与安全区。 |
| 几何形状 | `MaterialShapes` 为 sealed class，Companion 如 `Cookie4Sided: RoundedPolygon`、`Pill: RoundedPolygon`；`RoundedPolygon.toShape(startAngle: Int = 0): Shape`；`Morph.toPath(progress: Float, path: Path = Path(), startAngle: Int = 0): Path` | E，`toShape` 是 composable，`Morph.toPath` 是普通函数。单个装饰图案与加载可用。 |
| Shapes | `Shapes(extraSmall: CornerBasedShape, small: CornerBasedShape, medium: CornerBasedShape, large: CornerBasedShape, extraLarge: CornerBasedShape, largeIncreased: CornerBasedShape, extraLargeIncreased: CornerBasedShape, extraExtraLarge: CornerBasedShape)` | 无 E，各参数均有默认。额外档 20／32／48.dp，基础外大档 28.dp。可用角色映射，避免无差别替换全站圆角。 |
| Typography | `Typography(…displayLarge: TextStyle … labelSmall: TextStyle, displayLargeEmphasized: TextStyle … labelSmallEmphasized: TextStyle)`；五类各按 Large/Medium/Small 顺序 | 无 E，30 个角色均有默认，普通和 Emphasized 属性可直接读。 |
| 分组行 | `ListItemDefaults.segmentedShapes(index: Int, count: Int, defaultShapes: ListItemShapes): ListItemShapes`、`SegmentedGap: Dp`；`ListItem` 有 `onClick`、`selected + onClick`、`checked + onCheckedChange` 三个交互重载以及普通展示重载 | 分组 defaults 和 3 个交互重载均 E。简单行可使用库，复杂作业行的连接边与滑动容器用薄封装。没有名为 Connected Grouped Cards 的库容器。 |

### 3.3 接入点的精确默认行为

- `MaterialExpressiveTheme` 在第一个 Expressive 根用 `expressive()`、默认色板、`Shapes()`、`Typography()`，内层且仍处于同一 Expressive 组合树时读取当前值。放到独立 Compose root 后，仍须显式传四项与应用的 CompositionLocal。`MotionScheme.expressive()` 是 companion 无参函数，六个 spec 的方法无时长参数。
- `ButtonGroupDefaults.ExpandedRatio` 是 0.15。内置布局依据可压缩 padding 约束相邻按钮，连接式形状工厂不负责测量退让，三形均可显式覆盖。`ButtonGroup` 的标准 DSL 与自定义按钮的按压反馈需分别验证，避免把连接式形状当作自动布局协议。
- `FloatingToolbar` 是组件家族名，暴露 `HorizontalFloatingToolbar` 与 `VerticalFloatingToolbar`。`SplitButton` 同理，主要布局入口为 `SplitButtonLayout`。一部分旧教程中的 API 名称来自更早版本。`SPEC_2025` 属于 MCU，Material3 没有提供本项目可直接调用的跨端 Variant 生成接口。

### 3.4 35 个形状与 Morph 的发布物

`MaterialShapes.Companion` 属性的类型为 `androidx.graphics.shapes.RoundedPolygon`。同版本源码中列出全部 35 项：

| 用于查找的分类 | 属性 |
| --- | --- |
| 基础轮廓 | `Circle`、`Square`、`Slanted`、`Arch`、`Fan`、`Arrow`、`SemiCircle`、`Oval`、`Pill` |
| 多边形 | `Triangle`、`Diamond`、`ClamShell`、`Pentagon`、`Gem` |
| 太阳和花边 | `Sunny`、`VerySunny`、`Cookie4Sided`、`Cookie6Sided`、`Cookie7Sided`、`Cookie9Sided`、`Cookie12Sided` |
| 软形态 | `Ghostish`、`Clover4Leaf`、`Clover8Leaf`、`Burst`、`SoftBurst`、`Boom`、`SoftBoom`、`Flower`、`Puffy`、`PuffyDiamond` |
| 其余 | `PixelCircle`、`PixelTriangle`、`Bun`、`Heart` |

`Cookie6Sided`／`Cookie9Sided` 可表达 scallop 花边，圆润轮廓用 `Square` 或已验证的圆角 shape。「Scallop」和「Squircle」在此版本是造型描述，未导出同名属性。除非用户指定需要精准的新剪影，先用已有家族。直接复用 `Morph(start: RoundedPolygon, end: RoundedPolygon)`，在执行阶段验证两个相近造型的端点、路径稳定、连续切换。编辑过冲超出有效形变进度时，使用独立的小幅比例／旋转反馈保存触感。

JetBrains `material3` root、Desktop 和 iOS 发布变体声明 `androidx.graphics:graphics-shapes:1.1.0`，该坐标提供 common metadata、Android、Desktop JVM、iOS arm64 和 iOS simulator arm64。已有调用可经 Material3 的依赖使用加载器、形状。若项目直接 import `androidx.graphics.shapes.Morph` 或 `RoundedPolygon`，先查真实 API 依赖边界，再按需要显式声明同版坐标，以免依赖于实现作用域的传递可见性。不会因此引入第二套 shape 引擎；四端实际编译列入 Wave A。来源 [Graphics Shapes 元数据](https://dl.google.com/dl/android/maven2/androidx/graphics/graphics-shapes/1.1.0/graphics-shapes-1.1.0.module) · [Compose Shapes 技术指南](https://developer.android.com/develop/ui/compose/graphics/draw/shapes) · [Material3 对应源码包](https://repo.maven.apache.org/maven2/org/jetbrains/compose/material3/material3/1.12.0-alpha03/material3-1.12.0-alpha03-sources.jar)。

## 4. FlClash 对照与本项目源码诊断

### 4.1 已借鉴的设计与进一步差异

远端参考以 FlClash `deba70d80d2af509171f9c6465de9d14719f0399` 和其 prism_ui 子模块 `cae9a43572bddb9b20b9350ef7fde3f434a758c7` 为准。Wave 5 的历史借鉴以 [外观计划](2.0.4-appearance-plan.md) 和本仓库代码注释为证。

| 参考实现 | 已落地的本项目形态 | 下一步 |
| --- | --- | --- |
| `ThemeLivePreview` 将颜色 tween 应用于 CustomPainter 的 MiniScreen，用滑入／淡出表达页签切换。 | 已有手机框与首页／作业／成绩三种 Compose 内容预览，以及独立设置入口。预览以自绘布局和固定假数据为主。 | 样板预览与真实业务页共享 token 和少量无副作用组件，增加可按、可选、可重置的形变演示。 [FlClash 预览源码](https://github.com/concord-net/FlClash/blob/deba70d80d2af509171f9c6465de9d14719f0399/lib/views/theme_preview.dart) |
| `genColorScheme` 用 seed、brightness、ColorStyle、pureBlack 作为缓存键，调用 `seededColorScheme(…).toPureBlack(…)`，最多 64 套。色卡徽章用 `AnimatedScale` 和 `Curves.easeOutBack`。 | 15 个固定种子，项目 HCT 调色、OLED 容器层下移及彩度限制。当前色卡描边和对勾直接切换。 | 让色卡选择由同一套物理规格驱动，明确读屏选中，首先验收既有色卡。 [FlClash 调色](https://github.com/concord-net/FlClash/blob/deba70d80d2af509171f9c6465de9d14719f0399/lib/providers/state/theme.dart) · [FlClash 控件](https://github.com/concord-net/FlClash/blob/deba70d80d2af509171f9c6465de9d14719f0399/lib/views/theme.dart) |
| prism_ui 已有连接按钮、分组列表与 sheet 手感。其连接按钮选中用 240ms ease-out cubic，SnapSheet 自定义临界阻尼、1:1 手势和速度接续。FlClash 还通过 prism_ui 管理可选玻璃绘制。 | 已有作业分段滑块、顶部回滚、原生 iOS 滚动与 sheet。Wave 5 集中解决颜色和预览，没有给不同状态布置成套形状与动效。 | 用原生 UIKit 承接壳层交互，在学业内容区用连续可中断的空间弹簧。超越参考落点以跨平台一致的状态辨识、放大文字、读屏与减少动态效果验收衡量。 [连接按钮](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/connected_button.dart) · [Sheet spring](https://github.com/chen08209/prism_ui/blob/cae9a43572bddb9b20b9350ef7fde3f434a758c7/lib/snap_sheet.dart) · [FlClash 架构](https://github.com/concord-net/FlClash/blob/deba70d80d2af509171f9c6465de9d14719f0399/.agents/architecture.md) |

**同屏预览选择。** FlClash 的 `ThemeView` 是单一 ListView，顺序为预览、模式、纯黑、主题颜色和其余设置，手机主预览宽 168、比例 9:17，主选项的小预览另行裁切。该结构也无法保证选色与主预览总在一屏，适合借鉴的是画面合成与精简设置组件。M3 官方的组件示例和 Theme Builder 提供角色与控件实例，外观页是否吸顶仍是产品的空间分配决策。按用户转述，当前三张有标题、副标题和大留白的 ElevatedCard 造成预览和色卡纵向分离。建议去掉二次包装，以同一个 `TopScrollColumn` 中相邻的完整小舞台、水平色卡和模式控制解决默认手机首屏，对宽屏用左右栏。固定预览＋可滚控制区虽可利用 `staticTopBar = true`，会放弃常规滚动玻璃，且对矮屏更不利。矮屏与大字实际内容超过预算时使用独立全览选择入口继续保证联动。来源 [FlClash 主题布局](https://github.com/concord-net/FlClash/blob/deba70d80d2af509171f9c6465de9d14719f0399/lib/views/theme.dart) · [预览尺寸](https://github.com/concord-net/FlClash/blob/deba70d80d2af509171f9c6465de9d14719f0399/lib/views/theme_preview.dart) · [Material 色彩预览和角色生成](https://m3.material.io/styles/color/advanced/adjust-existing-colors)。

### 4.2 本项目的层级和调用链

以下路径相对 `multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/`。

| 文件或组件 | 已有行为 | 表现力缺口与实施入口 |
| --- | --- | --- |
| `App.kt` 的 `App`、`AuthenticatedDestinationApp`、`PlatformAppTheme` | 共用一处主题，默认 `MotionScheme.standard()`。偏好与系统辅助状态在这里解析。 | 根主题可切换；仍要适配显式 spec 与原生弹层独立根。 |
| `AccessibilityPresentation.kt` 与 `system/PlatformFontScale.kt` actuals | iOS 订阅减少动效、透明度和增对比系统通知。Android、Desktop 的三个布尔 actual 当前返回 false。 | 保留 iOS 并给非 iOS 接系统动画偏好／明确的应用内降级途径。测试注入 true 覆盖渲染决策，区分系统接线与测试。 |
| `feature/theme/{ThemeMode,ThemeResolution,MonetPalettes,MonetColorScience,MonetSemantics}.kt` | 模式、优先级、色卡、色科学和语义色职责已分离。 | 先加组件角色映射。语义色算法、缓存和系统优先级保留。 |
| `feature/shell/{AuthenticatedAppShell,ShellDestinations,ShellPageScaffold,TopScrollContainers}.kt` | 分流原生路由与 Compose 壳，处理真实滚动位移、玻璃浓度、底部净空。 | 表现力落在页内卡片与回退壳。原生导航、原生 scroll bridge、玻璃浓度保持现有数据流。 |
| `feature/shell/AppleSheet.kt` | 独立原生 Compose 根显式传颜色、字阶、形状及 `LocalContentColor`。 | 未传 motion scheme 和应用辅助功能 locals，现有 Reduce Motion / Transparency 正文有跨根丢失风险。明暗、字体密度和颜色等已有宿主行为逐项验证，生命周期仍由独立 presenter 管理。 |
| `feature/shell/{CompactAppTopBar,CompactBottomNavigation,AppSidebar,AppleMenuPicker}.kt` | 现有紧凑顶／底栏、宽屏侧栏；菜单锚点上 iOS 有透明 UIButton 和按下回传。 | 回退圆按钮、选择底色与形状可共用语义 token。系统菜单锚点保持原位置和有效触摸范围。 |
| `feature/settings/{AppearanceScreen,SettingsScreen}.kt` | 外观页 `PreviewCard` 只覆盖当前树的 colors，同树会继承原主题 motion。设置项分组含独立 switch 卡片与更新源分段。 | 预览需要显示真实的新 token 与按压变形。避免把同树继承误诊为丢失，同时在切换方案后保留预览字阶和辅助功能。 |
| `feature/home/{HomeScreen,HomeNowCard,HomeCard}.kt` | 进行中／下一节 16.dp 卡片、48 小时截止和折扣提醒、变动与日程；日程已有显示切换动画。 | 当前事件没有抢眼的时间数值和容器优先级。减少厚边框，突出紧急信息，现有日程手势维持。 |
| `feature/course/{CourseScheduleScreen,CourseWeekNavigation}.kt` | 本学期／选课学期、周次选择、前后周按钮、Pager、桌面滚动切周及 iOS 滚动接线，已构成完整导航。 | 三个独立胶囊可连接。紧凑周网格、分日列表、宽屏的形变策略应有差异，避开拉大格子和重写 Pager。 |
| `feature/assignment/{AggregatedAssignmentScreen,AssignmentFilterControls,AssignmentListWithScrollToTop,AssignmentIgnoreUi,AssignmentCardHeader,ManualAssignmentUi,ManualAssignmentDetail}.kt` | 聚合行按来源渲染；筛选分段滑块使用临界阻尼与减少动态效果 snap；部分列表 `animateItem()`、忽略展开／撤销有显式规格；手动作业详情独立。 | 提升已存在的手感和层级，统一分组容器，不中断多源卡片与 Wave 7 模型。当前回顶已处理减少动态效果，应继续复用。 |
| `feature/grade/{GradeScreen,GradeScreenModel}.kt` | 汇总、课程筛选、计算模式与详情选择均已存在。常规行和汇总均为较圆、相近重量的卡片。`GradeInfoResult.Calculated.averageScore` 来自加权平均，未见 GPA 口径或模型。 | 以加权平均分拉开字阶，把详情选择与计算勾选各自显式呈现。切换模式时浮条承接当前汇总。后续若有 GPA 指标，需明确来源与口径。 |
| `feature/library/LibraryScreen.kt` | 列表视口延伸到底，选书后 `LibraryRenewBar` 浮在其上，使用实测胶囊高度分配列表尾部留白。 | 第二层页面范式以现有行为为基础。优化组外圆角与浮条局部反馈，续借确认仍用 `AppleAlert`。 |

## 5. DESIGN.md 冲突与用户审定表

下表把明确冲突、文档现状差异和必要澄清放在同一处。实施前由用户审定并同步对应规则，尤其是与 [AGENTS.md](../../../AGENTS.md) 的同义条款。

| 现行条款 | 本案改动／风险 | 建议审定文本方向 |
| --- | --- | --- |
| §1.4、§1.5、§2、§4.4、§7、§13–14，非 iOS 玻璃、阴影和壳 | 壳层悬浮返回、动作、底栏或工具条用半透明、发丝描边、阴影。 | **用户已明确拍板放开，仅 Android／Desktop 壳层。** 将例外写进上述规范和对应 PR 清单，iOS 仍严禁 Compose 仿玻璃。Reduce Transparency 与合成对比度界限写进回退层的公共规格。 |
| §1–2 与 §3、§4.1–4.3，平台分工、顶栏标题、滚动与动作 | 首屏大字若直接复制页名，会产生重复标题。加入底部浮层可能影响滚动与玻璃。课表固定网格已有 §3 例外。 | 明确内容大字只承载业务数字或当下状态。保留 `TopScroll*`、净空、短页回弹和课表现有例外；保留现有原生动作声明。 |
| §4.4，Compose 圆形 32.dp、色槽和图标 | M3E 回退壳试验有背景明暗、选中色和局部按压形变需求。 | 保留尺寸、触区、次序及 SF Symbol 规则，允许非 iOS 回退用项目 token 和圆形内轻量状态变化。需要改变视觉轮廓时单列审定。 |
| §5.3，sheet 标题栏、测高与主题继承 | 文档说主题继承，独立根当前仅恢复部分字段。内容高度弹性可导致 detent 反复调整。 | 补充主题及无障碍快照的跨根职责。按最终布局高度测量，正文只做局部绘制形变和淡入淡出。回退外壳可独立更新。 |
| §6，按钮、筛选、回顶和浮条 | 已规定胶囊、控件类别与尺寸。形变按钮或替代分段超出字面；全宽 FlexibleBottomAppBar 触及禁止项。 | 主次动作仍使用原语义角色，允许明确的 pressed／checked 轮廓。2–3 个单选项可选择连接式变体，长标签和 iOS sheet 回退为现有分段语义。滤芯保持多选，浮条继续独立测高，下方可以滚动。 |
| §6.1 与 §14，当前项首项菜单及控件例外 | 课表导航如果用按钮组替换多周选单，会削弱任意跳周。 | 将上一周／下一周的步进组与中央现有周选择相结合，保留系统菜单或既有周选择器的具体入口，选择规则维持现行。 |
| §7，`CompactBottomNavigation`、`AppSidebar` | 回退壳升级 `ShortNavigationBar` 或局部指示椭圆改变外观与内边距。 | 底栏对外 API 继续由 `CompactBottomNavigation` 控制，内部确认允许新视觉变体。入口、底部净空、iOS `UITabBar` 沿用现状。 |
| §8，间距、卡片、字阶 | 24–28／4–8.dp 的分组形状、2.dp 组内间隙、主锚点容器超过旧范围。 | 增补集中 token；外部组间延续 10–12.dp。允许单个强调容器采用语义角色，避免双层卡片。保留系统字体和缩放。 |
| §9，颜色来源与类别色 | 现代码 Wave 5 平台默认取自交大蓝色卡，业务语义走 `MonetSemantics`。文档仍写品牌蓝来源和散落色建议，且类别文件已实际位于 `presentation/course/CourseCategoryPalette.kt`。 | 大胆重构 15 卡色阶与画布层次已获同意。明确固定红／绿语义、容器与增强对比度优先级，课程类别仍走共享 palette。Variant 的公开选项另行批准。 |
| §10，临界阻尼、无过冲和减少动态效果 | 使用欠阻尼形变会突破默认无过冲的原则。UIKit 轨迹和辅助模式需要明确例外。 | 允许内容区按压、选择、局部展开按白名单选 Spatial。Effects 临界阻尼。iOS 正文允许有界绘制形变，整行位置及由 UIKit 管理的轨迹没有附加过冲。 |
| §11，加载、空态与缓存 | 用户希望引入有机几何。变形进度和几何背板改变首次加载视觉，同步状态仍在顶栏。 | 原加载槽允许 Expressive 形变或静态辅助状态。纸片用在色卡、单个锚点与小型空态图标。缓存仍先显示。 |
| §12–14，无障碍、禁令和验收 | 新场景包括主题跨根重建、组连续选中、运动偏好实时切换、按压退让和原生弹层避让。 | 保留 §13 全部玻璃、滚动、交互路径和禁硬编码要求，把新形状集中到 token。§14 补系统动效、对比度、极端宽度、真实音触反馈与布局分层的检查证据。 |

优先审定内容可弹范围与 §10 例外、§8 分组档位、§6 连接组和 Variant 是否进入外观页。磨砂基线有明确授权，实时模糊以性能和可读性决定启用，原生玻璃边界已锁定。每波以同场景改前／改后证据验收，包含 Android 模拟器登录后的真实布局对照、iOS 原生壳检查、桌面和关键色卡矩阵。使用本机既有登录授权，观测截图避开个人数据，敏感区用脱敏样例对照。完整执行要求见 [蓝图 §3](m3-expressive-redesign.md#3-分波实施和验收)。
