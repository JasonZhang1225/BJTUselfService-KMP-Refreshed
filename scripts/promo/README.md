# 交大自由行 KMP 宣传网页与海报源码（Material 3 Expressive）

本目录保存项目宣传网页（GitHub Pages）与 README 主宣传图 [`docs/images/promo.jpg`](../../docs/images/promo.jpg) 的排版说明、吉祥物素材说明与导出脚本：一份源码同时承担响应式网页浏览与固定画布海报生成。

## 目录结构

- [`docs/index.html`](../../docs/index.html)：响应式宣传网页与海报共源页面（零外部依赖，内联 CSS / JS）；发布素材统一放在 `docs/assets/`。
  - **单行玻璃吸顶导航**：左侧品牌与可读文字链接（功能 / 莫奈画布 / 下载 / GitHub），右侧只保留带文字的「外观」入口；深浅模式与莫奈色盘统一收进「外观」弹层（实色不透明背景，点击外部或 `Esc` 关闭），不再堆叠无字图标或汉堡按钮；窄屏收起「莫奈画布」文字链，向下滚动时导航自动让出视野，回到顶部或向上滚动时恢复。移动端高度 `52px`、桌面端 `56px`。
  - **完整深浅色系统**：默认「自动」跟随系统 `prefers-color-scheme` 并实时响应系统切换；「外观」弹层提供 自动 / 浅色 / 深色 三态并记忆到 `localStorage["promo-theme"]`。全部颜色 token 基于 `color-scheme` + CSS `light-dark()` 声明，六套莫奈配色（`bjtublue` / `lagoon` / `sunrise` / `camellia` / `waterlily` / `iris`，`localStorage["promo-palette"]`）均含浅色与深色两套可读对比度配色。
  - **深浅双态截屏**：每个截屏槽位内置浅色 / 深色一对截图（`.shot-light` / `.shot-dark`），随当前主题自动切换；海报模式与浅色页面加载浅色截图，深色页面加载深色截图。
  - **反差反转卡片**：页面中部「宽屏总课表 · 深色模式」卡片在浅色页面中为深色墨卡并展示深色总课表截屏，在深色页面中反转为高明度的当前莫奈主题浅色卡片并展示浅色总课表截屏。
  - **下载区**：`#download` 锚点兼容；Android / iOS / macOS / Windows 轻量平台 Tab，按 UA 自动高亮并置顶标记当前设备推荐平台，主按钮直达 GitHub Releases 最新版本，历史版本与文件命名收进折叠面板，保留统一的「前往 GitHub Releases 查看全部文件」入口。
  - **交互细节**：支持截图灯箱放大（按当前主题展示对应截图）、导航滚动高亮与下滑隐藏、莫奈实时换肤（导航「外观」弹层与「莫奈画布」板块色卡双向同步）、`prefers-reduced-motion` 降级。
  - **海报模式**：追加 `?mode=poster` 自动锁定浅色 `1200px` 静态海报画布（忽略系统深浅色与已存配色，隐藏网页导航、下载区与网页 CTA）。
- `render.py`：使用 Playwright Chromium（缺失时回退本机 Edge）无头渲染 `docs/index.html?mode=poster`，并通过 Pillow 导出为 2200px 宽、渐进式 JPEG 的 `docs/assets/poster.jpg`，同时同步 `docs/images/promo.jpg`。
- `docs/assets/`：吉祥物、海报成图、分享预览与截屏等发布素材。
- `docs/assets/screenshots/`：在 Android 手机（API 37）与平板（API 36）模拟器上，用独立包名探针 APK 注入纯模拟数据（非真实账号，不含登录、报错或红色警示状态）截取的全量界面图；浅色与深色各配一套（交大蓝、威尼斯礁湖、日出·印象、山茶粉紫、睡莲、鸢尾花等色系），浅色页面加载浅色截图、深色页面加载深色截图。

## 本地预览网页

直接双击打开 `docs/index.html` 即可，或启动静态服务器：

```bash
python -m http.server 8000 -d docs
# 浏览器访问 http://localhost:8000/
```

切换深浅色与莫奈配色后若想恢复「跟随系统 + 交大蓝」，可在浏览器控制台执行：

```js
localStorage.removeItem("promo-theme");
localStorage.removeItem("promo-palette");
location.reload();
```

也可以直接追加 `?mode=poster` 预览海报画布：`docs/index.html?mode=poster`。

## 重新生成海报

需要已安装 Python `playwright` 与 `Pillow`（本地无 Playwright 自带 Chromium 时会自动回退系统 Edge）：

```bash
python scripts/promo/render.py
```

脚本会在 `.artifacts/promo-preview.png` 生成高分辨率预览图（不入库），并覆盖输出 `docs/assets/poster.jpg` 与 `docs/images/promo.jpg`。
