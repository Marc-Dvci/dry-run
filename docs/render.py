"""Renders docs/architecture.html to docs/architecture.png at twice its size.

Run:  python docs/render.py          (needs playwright and its Chromium)
"""

from pathlib import Path

from playwright.sync_api import sync_playwright

HERE = Path(__file__).resolve().parent

with sync_playwright() as p:
    browser = p.chromium.launch()
    page = browser.new_page(viewport={"width": 880, "height": 600}, device_scale_factor=2)
    page.goto((HERE / "architecture.html").as_uri())
    page.screenshot(path=HERE / "architecture.png", full_page=True)
    browser.close()
