# Wave 6：课程回放播放器重做 + 空间占用二级页

> 现行计划（2026-12-06）。完成后移入 `docs/archive/`，并把结论移进 `history_full.md`。

## 0. 结论先行

- **不引入 ijkplayer，flv.js 不适用。** ijkplayer 源码无预编译产物，需 NDK r10e + B 站 FFmpeg 自编，master 停更 5 年半，只支持 GLES2；体积不是瓶颈（arm64 `.so` 4.44MB、IPA +1.4–2.7MB），但没有能力缺口，只增加 LGPL 合规与维护负担。学校回放是单变体 1080p HLS，flv.js 是 FLV+MSE，用不上。
- **解码保持系统能力**：Android 系统 `MediaPlayer`；iOS 换成两个 `AVPlayer`（WebView 做不到锁屏/后台/PiP，且有选字、系统全屏关闭键、旋转丢状态三个顽疾）；桌面继续在系统浏览器播放。
- **前端整套重写**：新增纯 Kotlin `PlaybackPlayerController` 状态机 + `PlaybackPlayerChrome`（B 站式最小完整前端），替换旧 HTML 控制条、Material 按钮行与 ±15 秒。
- **播放形态**：内嵌 360dp 小窗改为独立播放页（`PLAYBACK_PLAYER`），竖屏用原生玻璃栏 + `staticTopBar`，全屏由宿主隐藏系统栏。
- **空间占用**：从设置页 sheet 改为二级页面（`STORAGE_USAGE`）；数字改为「应用本体 / 数据 / 缓存」三段可加总，并用系统 API 对照（Android `StorageStatsManager`、iOS bundle+container、桌面安装目录 + Application Support/Caches/Logs）。
- **本轮不做**：后台播放、锁屏媒体控制、画中画（依赖引擎脱离 Activity/ViewController，下轮随状态下沉一起做）；弹幕、评论、投币、选集、投屏、清晰度切换。

## 1. 播放器契约（已提交 `8f19dbfd`）

`shared/src/commonMain/.../feature/courseware/player/PlaybackPlayerContract.kt`

| 类型 | 职责 |
| --- | --- |
| `PlaybackEngine` / `PlaybackEngineState` | 平台解码器接口：play/pause/seek/rate/audio/layout + 状态快照 |
| `PlaybackPlayerController` | 纯 Kotlin 前端状态机：控制层、拖动预览、锁屏、全屏、倍速、长按、HUD |
| `PlaybackVideoSurface`（expect） | 画面层（Android TextureView / iOS AVPlayerLayer） |
| `rememberPlaybackEngine`（expect） | 引擎创建（含续播与位置回调） |
| `PlaybackSystemChrome`（expect） | 全屏系统栏/方向/常亮 |
| `PlaybackPlayerChrome`（common） | 前端：顶栏、中央键、进度条、倍速、两路更多、手势层、HUD、锁屏 |

## 2. 最小完整前端（7 块）

1. 返回 + 标题（仅控制层可见时出现）
2. 单击画面显隐控制层（3 秒自动隐藏，交互中不计时）
3. 中央播放/暂停 + Loading/Buffering/Error/Ended 状态
4. 底部自绘进度条（拖动只预览，松手提交一次 seek）
5. 倍速菜单 `0.75/1/1.25/1.5/2`
6. 全屏/横屏（含锁屏）
7. 手势：横滑全宽 90 秒、长按 2×（400ms）、双击播放/暂停、全屏左右纵滑亮度/音量

手势仲裁：边缘 24.dp > 控件 > 长按 > 双击 > 横滑/纵滑 > 单击；读屏开启禁用整层；锁屏后只留锁按钮。

## 3. Android

- 双 `MediaPlayer` + `TextureView`，主路时钟、从路漂移修正（>0.5s 连续 2 次、冷却 1s）。
- 状态外置到 `PlaybackScreenModel`，旋转依赖现有 `configChanges`，不再用全屏 `Dialog`。
- 全屏：同 Activity 布局切换 + `WindowInsetsController` + `SENSOR_LANDSCAPE` + `KEEP_SCREEN_ON`。

## 4. iOS

- 两个 `AVPlayer` + `AVPlayerLayer`，Kotlin/Native 实现，不用 `AVPlayerViewController`。
- 主从同步 0.3s 阈值、seek 代次、`AVAudioSession.playback`、离开暂停并释放。
- 需要宿主配合的项（隐藏导航栏、状态栏）只记录，不改 Swift（Windows 无法编译 Swift，交 CI）。

## 5. 空间占用

| 数字 | Android | iOS | macOS | Windows |
| --- | --- | --- | --- | --- |
| 应用本体 | `getAppBytes()` | bundle 递归 | `.app` 递归 | 安装目录 |
| 数据 | `getDataBytes()` | Documents+Library（不含 Caches） | Application Support | `%LOCALAPPDATA%` |
| 缓存 | `getCacheBytes()` | `Library/Caches` | `~/Library/Caches` | `%TEMP%`/缓存目录 |

- 分类扩到 11 类，新增「应用本体」「系统缓存」「其它 App 自有数据」，合并“缓存数据库”与“作业详情”避免文件/记录重复计数。
- 大小格式化改 1000 进位，与系统显示一致。
- 清理语义不变：不扫导出目录、不直接删 SQLite、跳过运行中回放任务、其他账号单独选择。
- 不申请 `PACKAGE_USAGE_STATS`；`SecurityException` 回退文件估算并标注。

## 6. 验收

- 纯逻辑/渲染：`./gradlew :shared:desktopTest --tests '*PlaybackPlayer*' --tests '*Storage*'`
- Android：`BJTU_ANDROID_ABIS=x86_64 ./gradlew :androidApp:assembleDebug`，模拟器打开独立播放页、旋转、返回。
- iOS：`:shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64` + PR CI 的签名模拟器构建；真机待用户自签安装。
- 桌面：`:desktopApp:compileKotlin`、启动实例检查浏览器播放与新页面（空间占用）。
- 包体：Android release APK、macOS dmg、Windows msi、iOS IPA 全部 < 100MB（当前 6.8 / 89.4 / 91.2 / 24.9 MB）。

## 7. 交付与合并

- 分支：`feat/wave6-storage-usage`、`feat/wave6-player-chrome`、`feat/wave6-player-android`、`feat/wave6-player-ios`。
- 四个分支都会追加 shell 路由（`AppRoute` / `NativeShell` / `ShellNavigator` / `ShellLayout` / `ShellDestinations` / `AuthenticatedSession`），合并时保留双方分支。
- 合并后统一跑一遍验证，再按用户决定推 PR / 打包 / 发版。
