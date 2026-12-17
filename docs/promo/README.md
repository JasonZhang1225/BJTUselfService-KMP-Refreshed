# 交大自由行 KMP 宣传网页与海报源码（Material 3 Expressive）

本目录长期保存项目宣传网页（GitHub Pages）与 README 主宣传图 [`docs/images/promo.jpg`](../images/promo.jpg) 的共用排版源码、吉祥物素材与导出脚本：一份源码同时承担响应式网页浏览与固定画布海报生成。

## 目录结构

- `index.html`：响应式宣传网页与海报共源页面（零外部依赖，内联 CSS / JS）。
  - **单行玻璃吸顶导航**：左侧品牌、桌面端锚点链接，右侧依次为深浅色切换、莫奈调色盘弹出面板、GitHub 仓库与移动端折叠菜单；移动端高度 `52px`、桌面端 `56px`。
  - **完整深浅色系统**：默认跟随系统 `prefers-color-scheme`，导航栏可手动切换并写入 `localStorage["promo-theme"]`；全部颜色 token 基于 `color-scheme` + CSS `light-dark()` 声明，六套莫奈配色（`bjtublue` / `lagoon` / `sunrise` / `camellia` / `waterlily` / `iris`，`localStorage["promo-palette"]`）均含浅色与深色两套可读对比度配色。
  - **反差反转卡片**：页面中部「宽屏总课表 · 深色模式」卡片在浅色页面中为深色墨卡，在深色页面中反转为高明度的当前莫奈主题浅色卡片。
  - **下载区**：`#download` 锚点兼容；Android / iOS / macOS / Windows 轻量平台 Tab，按 UA 自动高亮并置顶标记当前设备推荐平台，主按钮直达 GitHub Releases 最新版本，历史版本与文件命名收进折叠面板，保留统一的「前往 GitHub Releases 查看全部文件」入口。
  - **交互细节**：支持截图灯箱放大、导航滚动高亮、莫奈实时换肤（导航弹出面板与「莫奈画布」板块色卡双向同步）、`prefers-reduced-motion` 降级。
  - **海报模式**：追加 `?mode=poster` 自动锁定浅色 `1200px` 静态海报画布（忽略系统深浅色与已存配色，隐藏网页导航、下载区与网页 CTA）。
- `render.py`：使用 Playwright Chromium（缺失时回退本机 Edge）无头渲染 `index.html?mode=poster`，并通过 Pillow 导出为 2200px 宽、渐进式 JPEG 的 `docs/images/promo.jpg`。
- `assets/`：吉祥物等静态矢量/位图资源。
- `screenshots/`：来自 Android 手机（API 37）与平板（API 36）模拟器的脱敏演示账号全量数据截屏（含交大蓝、威尼斯礁湖、日出·印象、山茶粉紫、睡莲、鸢尾花深色等色系）。

## 本地预览网页

直接双击打开 `docs/promo/index.html` 即可，或启动静态服务器：

```bash
python -m http.server 8000 -d docs/promo
# 浏览器访问 http://localhost:8000/
```

切换深浅色与莫奈配色后若想恢复「跟随系统 + 交大蓝」，可在浏览器控制台执行：

```js
localStorage.removeItem("promo-theme");
localStorage.removeItem("promo-palette");
location.reload();
```

也可以直接追加 `?mode=poster` 预览海报画布：`index.html?mode=poster`。

## 重新生成海报

需要已安装 Python `playwright` 与 `Pillow`（本地无 Playwright 自带 Chromium 时会自动回退系统 Edge）：

```bash
python docs/promo/render.py
```

脚本会在 `.artifacts/promo-preview.png` 生成高分辨率预览图（不入库），并覆盖输出 `docs/images/promo.jpg`。
