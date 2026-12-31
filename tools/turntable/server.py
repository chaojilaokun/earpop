import http.server
import os
import urllib.parse

ROOT = r"D:\Dev\tools\render3d"
FRAMES = os.path.join(ROOT, "frames")
os.makedirs(FRAMES, exist_ok=True)


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **kw):
        super().__init__(*a, directory=ROOT, **kw)

    def log_message(self, fmt, *args):
        pass

    def _body(self):
        n = int(self.headers.get("Content-Length") or 0)
        return self.rfile.read(n) if n else b""

    def do_POST(self):
        parsed = urllib.parse.urlparse(self.path)
        body = self._body()
        if parsed.path == "/save":
            q = urllib.parse.parse_qs(parsed.query)
            name = (q.get("name") or ["x"])[0]
            name = os.path.basename(name)
            with open(os.path.join(FRAMES, name), "wb") as f:
                f.write(body)
            self.send_response(200)
            self.end_headers()
        elif parsed.path == "/done":
            with open(os.path.join(FRAMES, "DONE.txt"), "wb") as f:
                f.write(b"done")
            self.send_response(200)
            self.end_headers()
            print("DONE signal received", flush=True)
        elif parsed.path == "/log":
            print("PAGE:", body.decode("utf-8", "replace")[:2000], flush=True)
            self.send_response(200)
            self.end_headers()
        else:
            self.send_response(404)
            self.end_headers()


if __name__ == "__main__":
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 8765), Handler)
    print("serving on 8765", flush=True)
    srv.serve_forever()
