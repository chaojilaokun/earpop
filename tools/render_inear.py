import base64
import os
import threading
import time
import urllib.parse
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

from playwright.sync_api import sync_playwright

ROOT = r"D:\Dev\tools\render3d"
OUT = r"D:\Dev\tools\hp_inear_render.png"
PORT = 8799


class Handler(SimpleHTTPRequestHandler):
    def __init__(self, *a, **k):
        super().__init__(*a, directory=ROOT, **k)

    def log_message(self, fmt, *args):
        pass

    def do_POST(self):
        if self.path.startswith("/save-inear"):
            qs = urllib.parse.urlparse(self.path).query
            data = urllib.parse.parse_qs(qs).get("data", [""])[0]
            with open(OUT, "wb") as f:
                f.write(base64.b64decode(data))
            self.send_response(200)
            self.end_headers()
            self.wfile.write(b"ok")
        else:
            self.send_response(404)
            self.end_headers()


srv = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
threading.Thread(target=srv.serve_forever, daemon=True).start()

t0 = time.time()
with sync_playwright() as p:
    browser = p.chromium.launch(
        executable_path=r"C:\Program Files\Google\Chrome\Application\chrome.exe",
        headless=True,
        args=["--enable-unsafe-swiftshader", "--use-angle=swiftshader", "--ignore-gpu-blocklist"],
    )
    page = browser.new_page(viewport={"width": 960, "height": 660})
    page.on("console", lambda m: print("console:", m.text[:300], flush=True))
    page.on("pageerror", lambda e: print("pageerror:", str(e)[:500], flush=True))
    page.goto(f"http://127.0.0.1:{PORT}/inear_static.html", timeout=120000)
    try:
        page.wait_for_function("window.__done__ === true || window.__error__", timeout=120000)
    except Exception as e:
        print("wait failed:", str(e)[:300], flush=True)
    print("error:", page.evaluate("window.__error__ || ''"), flush=True)
    data_url = page.evaluate("window.__png__ || ''")
    if data_url.startswith("data:image/png;base64,"):
        with open(OUT, "wb") as f:
            f.write(base64.b64decode(data_url.split(",", 1)[1]))
    browser.close()
srv.shutdown()
print("written:", os.path.exists(OUT), os.path.getsize(OUT) if os.path.exists(OUT) else 0, "in", round(time.time() - t0, 1), "s")
