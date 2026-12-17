# 交大自由行 KMP 宣传网页与海报源码（Material 3 Expressive）

本目录长期保存项目宣传网页（GitHub Pages）与 README 主宣传图 [`docs/images/promo.jpg`](../images/promo.jpg) 的共用排版源码、吉祥物素材与导出脚本：一份源码同时承担响应式网页浏览与固定画布海报生成。

## 目录结构

- `index.html`：响应式宣传网页与海报共源页面（默认打开为自适应网页，支持莫奈实时换肤、Releases 跳转与截图灯箱放大；追加 `?mode=poster` 自动锁为 `1200px` 静态海报画布）。
- `render.py`：使用 Playwright Chromium 无头渲染 `index.html?mode=poster`，并通过 Pillow 导出为 2200px 宽、渐进式 JPEG 的 `docs/images/promo.jpg`。
- `assets/`：吉祥物等静态矢量/位图资源。
- `screenshots/`：来自 Android 手机（API 37）与平板（API 36）模拟器的脱敏演示账号全量数据截屏（含交大蓝、威尼斯礁湖、日出·印象、山茶粉紫、睡莲、鸢尾花深色等色系）。

## 重新生成海报

需要已安装 Python `playwright`（带 Chromium）与 `Pillow`：

```bash
python docs/promo/render.py
```

脚本会在 `.artifacts/promo-preview.png` 生成高分辨率预览图（不入库），并覆盖输出 `docs/images/promo.jpg`。
