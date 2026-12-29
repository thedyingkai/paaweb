"""Offline HTTP regression tests. All rows are generated, never read from disk."""
from http.client import HTTPConnection
from http.server import ThreadingHTTPServer
import io
import json
import threading
import unittest

import numpy as np
from PIL import Image, ImageDraw

from glyphs import FIRST_CHAR, TABLE, confirm_name
from server import Handler, MAX_BYTES, busy


def make_document():
    glyphs = np.load(TABLE, mmap_mode="r", allow_pickle=False)
    xs = [192, 336, 768, 960, 1152, 1344, 1632, 1902, 2046, 2199]
    header = ["省份", "学校名称", "准考证号", "考生姓名", "指导老师",
              "科目名称", "组别名称", "奖项", "入围国赛"]
    record = ["示例", "示范大学", "隐藏", "张三", "王五",
              "软件设计", "大学组", "优秀奖", "是"]

    def draw_page(rows):
        page = Image.new("L", (2382, 3368), 255)
        draw = ImageDraw.Draw(page)
        for x in xs:
            draw.line((x, 500, x, 500 + len(rows) * 80), fill=0, width=2)
        for j in range(len(rows) + 1):
            # The final gray edge used to be mistaken for blank page space.
            color = 200 if j == len(rows) else 0
            draw.line((xs[0], 500 + j * 80, xs[-1], 500 + j * 80), fill=color, width=2)
        for j, row in enumerate(rows):
            for k, value in enumerate(row):
                left = (xs[k] + xs[k + 1]) // 2 - 14 * len(value)
                for i, ch in enumerate(value):
                    glyph = glyphs[ord(ch) - FIRST_CHAR].reshape(24, 24)
                    page.paste(Image.fromarray(255 - glyph), (left + i * 28, 528 + j * 80))
        return page

    data = io.BytesIO()
    draw_page([header, record]).save(
        data, format="PDF", save_all=True, append_images=[draw_page([record])],
        quality=95, resolution=288
    )
    return data.getvalue()


class ServiceTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join()

    def call(self, data=None, content_type="application/pdf", length=None):
        client = HTTPConnection(*self.server.server_address, timeout=20)
        try:
            if data is None:
                client.request("GET", "/health")
            else:
                headers = {"Content-Type": content_type}
                if length is not None:
                    headers["Content-Length"] = str(length)
                client.request("POST", "/recognize", body=data, headers=headers)
            response = client.getresponse()
            return response.status, json.loads(response.read())
        finally:
            client.close()

    def test_recognition_and_column_minimization(self):
        status, obj = self.call(make_document())
        self.assertEqual(200, status)
        header = "\t学校名称\t\t考生姓名\t\t科目名称\t组别名称\t奖项\t"
        row = "\t示范大学\t\t张三\t\t软件设计\t大学组\t优秀奖\t"
        self.assertEqual({"pages": [header + "\n" + row, row]}, obj)

    def test_single_worker(self):
        with busy:
            self.assertEqual((200, {"status": "ok"}), self.call())
            self.assertEqual(503, self.call(b"%PDF-")[0])

    def test_glyph_confirmation_rejects_unrelated_text(self):
        glyphs = np.load(TABLE, mmap_mode="r", allow_pickle=False)
        first, last = [255 - glyphs[ord(ch) - FIRST_CHAR].reshape(24, 24) for ch in "示范"]
        ink = np.hstack([first, np.full((24, 2), 255, dtype=np.uint8), last])
        self.assertEqual("示范", confirm_name(ink, "示"))
        self.assertEqual("示范", confirm_name(ink, "示例", "示范"))
        self.assertEqual("", confirm_name(ink, "作者", "示范"))
        self.assertEqual("", confirm_name(ink, "示例", "示列"))

    def test_rejects_bad_inputs(self):
        self.assertEqual(415, self.call(b"a", "text/plain")[0])
        self.assertEqual(413, self.call(b"", length=MAX_BYTES + 1)[0])
        self.assertEqual(400, self.call(b"not a PDF")[0])
        self.assertEqual(422, self.call(b"%PDF-corrupt")[0])
        blank = Image.new("L", (300, 300), 255)
        for pages in (1, 13):
            pdf = io.BytesIO()
            blank.save(pdf, format="PDF", save_all=True, append_images=[blank] * (pages - 1))
            self.assertEqual(422, self.call(pdf.getvalue())[0])


if __name__ == "__main__":
    unittest.main(verbosity=2)
