#!/usr/bin/env python3
"""Render docs/index.html (?mode=poster) to docs/assets/poster.jpg and docs/images/promo.jpg via Playwright Chromium + Pillow."""

import shutil
from pathlib import Path
from PIL import Image
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent
REPO_ROOT = ROOT.parent.parent
HTML_PATH = REPO_ROOT / "docs" / "index.html"
OUT_JPG = REPO_ROOT / "docs" / "assets" / "poster.jpg"
OUT_README_JPG = REPO_ROOT / "docs" / "images" / "promo.jpg"
OUT_PNG = REPO_ROOT / ".artifacts" / "promo-preview.png"

POSTER_WIDTH = 1200
SCALE = 2  # 2400px wide crisp canvas before downsampling to 2200px JPEG


def _find_chromium_executable() -> str | None:
    pw_root = Path.home() / "AppData" / "Local" / "ms-playwright"
    if not pw_root.is_dir():
        return None
    for candidate in sorted(pw_root.glob("chromium-*/chrome-win64/chrome.exe"), reverse=True):
        if candidate.is_file():
            return str(candidate)
    return None


def main() -> None:
    OUT_JPG.parent.mkdir(parents=True, exist_ok=True)
    OUT_PNG.parent.mkdir(parents=True, exist_ok=True)
    with sync_playwright() as p:
        launch_kwargs = {"headless": True}
        try:
            browser = p.chromium.launch(**launch_kwargs)
        except Exception:
            exe = _find_chromium_executable()
            if exe:
                browser = p.chromium.launch(executable_path=exe, **launch_kwargs)
            else:
                browser = p.chromium.launch(channel="msedge", **launch_kwargs)

        page = browser.new_page(
            viewport={"width": POSTER_WIDTH, "height": 1800},
            device_scale_factor=SCALE,
        )
        page.goto(f"{HTML_PATH.as_uri()}?mode=poster", wait_until="networkidle")
        page.evaluate("() => document.fonts.ready")
        page.wait_for_function("() => Array.from(document.images).filter(i => i.getAttribute('src')).every(i => i.complete && i.naturalWidth > 0)")
        page.screenshot(path=str(OUT_PNG), full_page=True)
        browser.close()

    with Image.open(OUT_PNG) as img:
        rgb = img.convert("RGB")
        target_w = 2200
        if rgb.width != target_w:
            target_h = round(rgb.height * target_w / rgb.width)
            rgb = rgb.resize((target_w, target_h), Image.Resampling.LANCZOS)
        rgb.save(OUT_JPG, format="JPEG", quality=92, optimize=True, progressive=True)
    shutil.copyfile(OUT_JPG, OUT_README_JPG)

    print(f"Rendered {OUT_PNG} ({OUT_PNG.stat().st_size} bytes, {rgb.width}x{rgb.height} output)")
    print(f"Exported {OUT_JPG} ({OUT_JPG.stat().st_size} bytes)")
    print(f"Synced {OUT_README_JPG} ({OUT_README_JPG.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
