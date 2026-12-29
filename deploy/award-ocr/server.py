"""Private HTTP boundary. One disposable decoder process per PDF."""
import json
import subprocess
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_BYTES = 10 * 1024 * 1024
TIMEOUT_SECONDS = 75
busy = threading.Lock()


class Handler(BaseHTTPRequestHandler):
    timeout = 15

    def log_message(self, *args):
        # Request paths and error details can include user-provided content.
        pass

    def reply(self, status, body):
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def fail(self, status, code):
        self.reply(status, json.dumps({"error": code}).encode())

    def do_GET(self):
        if self.path == "/health":
            self.reply(200, b'{"status":"ok"}')
        else:
            self.fail(404, "not_found")

    def do_POST(self):
        if self.path != "/recognize":
            return self.fail(404, "not_found")
        if self.headers.get_content_type() != "application/pdf":
            return self.fail(415, "pdf_required")
        lengths = self.headers.get_all("Content-Length", [])
        if "Transfer-Encoding" in self.headers or len(lengths) != 1:
            return self.fail(411, "length_required")
        if not lengths[0].isascii() or not lengths[0].isdigit() or len(lengths[0]) > 10:
            return self.fail(400, "invalid_length")
        size = int(lengths[0])
        if not 1 <= size <= MAX_BYTES:
            return self.fail(413, "invalid_size")
        if not busy.acquire(blocking=False):
            return self.fail(503, "busy")
        try:
            data = self.rfile.read(size)
            if len(data) != size or b"%PDF-" not in data[:1024]:
                return self.fail(400, "invalid_pdf")
            # An untrusted PDF cannot leave native libraries running past the timeout.
            result = subprocess.run(
                [sys.executable, "recognize.py"],
                input=data, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                timeout=TIMEOUT_SECONDS,
            )
            if result.returncode == 2:
                self.fail(422, "unsupported_document")
            elif result.returncode:
                self.fail(500, "recognition_failed")
            else:
                self.reply(200, result.stdout)
        except subprocess.TimeoutExpired:
            self.fail(504, "timeout")
        finally:
            busy.release()


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", 8091), Handler).serve_forever()
