import os
import time

from playwright.sync_api import sync_playwright

FR = r"D:\Dev\tools\render3d\frames"
DONE = os.path.join(FR, "DONE.txt")

if os.path.exists(DONE):
    os.remove(DONE)
for f in os.listdir(FR):
    if f.startswith("f") and f.endswith(".png"):
        os.remove(os.path.join(FR, f))

t0 = time.time()
with sync_playwright() as p:
    browser = p.chromium.launch(
        executable_path=r"C:\Program Files\Google\Chrome\Application\chrome.exe",
        headless=True,
        args=["--enable-unsafe-swiftshader", "--use-angle=swiftshader", "--ignore-gpu-blocklist"],
    )
    page = browser.new_page(viewport={"width": 960, "height": 430})
    page.on("console", lambda m: print("console:", m.text[:300], flush=True))
    page.on("pageerror", lambda e: print("pageerror:", str(e)[:500], flush=True))
    page.goto("http://127.0.0.1:8765/render.html", timeout=120000)
    try:
        page.wait_for_function("window.__done__ === true || window.__error__", timeout=1500000)
    except Exception as e:
        print("wait failed:", str(e)[:300], flush=True)
    print("error:", page.evaluate("window.__error__ || ''"), flush=True)
    browser.close()

frames = sorted(f for f in os.listdir(FR) if f.startswith("f") and f.endswith(".png"))
print("frames:", len(frames), "in", round(time.time() - t0, 1), "s", flush=True)
