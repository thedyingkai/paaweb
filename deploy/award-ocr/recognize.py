"""OCR for upright, ruled, printed award lists. Input/output are pipes only."""
import json
import math
import re
import sys
from collections import Counter

import numpy as np
import onnxruntime as ort
import pypdfium2 as pdf
from PIL import Image, ImageOps

from glyphs import confirm_name

ort.disable_telemetry_events()

MAX_PAGES, MAX_ROWS = 12, 400
FIELDS = {
    "学校名称": ("学校名称", "院校名称", "学校", "院校", "参赛学校"),
    "考生姓名": ("考生姓名", "学生姓名", "姓名", "选手姓名", "参赛者姓名"),
    "科目名称": ("科目名称", "科目", "赛项", "比赛科目", "竞赛科目"),
    "组别名称": ("组别名称", "组别", "比赛组别", "竞赛组别"),
    "奖项": ("奖项", "获奖等级", "获奖奖项", "奖次"),
}


class Unsupported(Exception):
    pass


def spans(points, gap):
    """Half-open bounds of contiguous runs, joining small gaps."""
    if not points.size:
        return []
    groups = np.split(points, np.flatnonzero(np.diff(points) > gap) + 1)
    return [(int(g[0]), int(g[-1]) + 1) for g in groups]


def rulings(fraction, threshold):
    return [(a + b - 1) // 2 for a, b in spans(np.flatnonzero(fraction > threshold), 3)]


def grid(page, allow_footer):
    # Project horizontally first. Short tables otherwise lose vertical lines.
    # A one-pixel outer line can become pale gray after rasterization.
    ys = rulings(np.mean(page < 220, axis=1), 0.55)
    if not ys and allow_footer and np.mean(page < 160) < 0.004:
        return [], []
    if not 2 <= len(ys) <= 81 or min(np.diff(ys)) < 24:
        raise Unsupported
    xs = rulings(np.mean(page[ys[0]:ys[-1]] < 220, axis=0), 0.6)
    if not 6 <= len(xs) <= 17 or min(np.diff(xs)) < 24:
        raise Unsupported
    # Do not silently drop a row if its horizontal outer edge is absent.
    reach = int(np.median(np.diff(ys)) * 0.6)
    for edge, step in ((ys[0], -1), (ys[-1], 1)):
        y = edge + step * np.arange(5, reach)
        if y.min() < 0 or y.max() >= page.shape[0]:
            continue
        vertical = [np.mean((page[y, max(0, x - 2):x + 3] < 220).any(axis=1)) for x in xs]
        if np.median(vertical) > 0.75:
            raise Unsupported
    return xs, ys


def text_lines(cell):
    rows = np.flatnonzero((cell < 165).sum(axis=1) > 2)
    for top, bottom in spans(rows, 5):
        if bottom - top < 9:
            continue
        line = cell[top:bottom]
        xs = np.flatnonzero((line < 165).any(axis=0))
        yield line[:, xs[0]:xs[-1] + 1]


class Recognizer:
    def __init__(self):
        options = ort.SessionOptions()
        options.intra_op_num_threads = 2
        options.inter_op_num_threads = 1
        self.session = ort.InferenceSession(
            "recognizer.onnx", sess_options=options, providers=["CPUExecutionProvider"]
        )
        self.input = self.session.get_inputs()[0].name
        dictionary = self.session.get_modelmeta().custom_metadata_map["character"]
        self.chars = ["", *dictionary.splitlines(), " "]
        if self.session.get_outputs()[0].shape[-1] != len(self.chars):
            raise RuntimeError("OCR dictionary size mismatch")

    def predict(self, ink, margin=0.15, min_width=0):
        image = ImageOps.expand(
            Image.fromarray(ink), round(ink.shape[0] * margin), fill=255
        )
        width = min(1024, round(image.width * 48 / image.height))
        data = np.zeros((1, 3, 48, max(width, min_width)), dtype=np.float32)
        data[:, :, :, :width] = np.asarray(image.resize((width, 48)), np.float32) / 127.5 - 1
        # Greedy CTC. Index zero is blank. Ignore repeats until the next change.
        scores = self.session.run(None, {self.input: data})[0][0]
        ids = scores.argmax(axis=1)
        keep = np.flatnonzero((ids != 0) & (ids != np.r_[0, ids[:-1]]))
        text = "".join(self.chars[ids[i]] for i in keep)
        confidence = min((scores[i, ids[i]] for i in keep), default=0)
        return "".join(text.split()), float(confidence)

    def name(self, ink):
        text, score = self.predict(ink, 0.25, 320)
        extent = ink.shape[1] / ink.shape[0]
        # A high CTC score alone does not detect a dropped rare character.
        if score < 0.90 or extent > len(text) + 0.65:
            attempts = [(text, score)] + [self.predict(ink, m, 320) for m in (0.20, 0.30)]
            text, count = Counter(t for t, _ in attempts).most_common(1)[0]
            if count < 2 or max(s for t, s in attempts if t == text) < 0.70:
                return ""
            if extent > len(text) + 0.65:
                text = confirm_name(ink, text)
            else:
                other, other_score = self.predict(ink, 0.35, 320)
                if other != text and len(other) == len(text) and other_score >= 0.60:
                    confirmed = confirm_name(ink, text, other)
                    if confirmed:
                        text = confirmed
                    elif count < 3:
                        return ""
        # Leave uncertain fields empty so the preview can flag the row.
        return text if 2 <= len(text) <= 30 and not re.search(r"\d", text) else ""

    def cell(self, crop, name=False):
        lines = list(text_lines(crop))
        if not lines or len(lines) > 3:
            return ""
        if name:
            return self.name(lines[0]) if len(lines) == 1 else ""
        parts = [self.predict(line) for line in lines]
        if any(score < 0.60 for _, score in parts):
            return ""
        value = "".join(t for t, _ in parts)
        return "" if re.search(r"\d{6}", value) else value

    def title(self, page, xs, ys):
        area = page[max(0, ys[0] - page.shape[0] // 8):ys[0] - 5, xs[0]:xs[-1]]
        for line in reversed(list(text_lines(area))):
            title, _ = self.predict(line)
            if not re.search(r"软件赛|蓝桥杯|获奖名单", title):
                continue
            if "类别" in title:
                # Roman I/II in parentheses can be confused with punctuation.
                strokes = spans(np.flatnonzero((line < 155).any(axis=0)), 1)
                bars = 0
                for a, b in reversed(strokes[:-1]):
                    if b - a > line.shape[0] * 0.14 or (line[:, a:b] < 155).mean() < 0.52:
                        break
                    bars += 1
                if bars in (1, 2):
                    title = title.split("类别", 1)[0] + "类别" + "ⅠⅡ"[bars - 1] + "）"
            return title
        return ""


def render(page):
    width, height = page.get_size()
    if not all(math.isfinite(d) and 100 <= d <= 2000 for d in (width, height)):
        raise Unsupported
    bitmap = page.render(scale=min(4, 3400 / max(width, height)), rev_byteorder=True)
    try:
        # The red channel attenuates red official seals and retains black text.
        return bitmap.to_numpy()[:, :, 0].copy()
    finally:
        bitmap.close()


def read_document(doc, ocr):
    result, columns, layout = [], {}, None
    total = 0
    for index in range(len(doc)):
        pdf_page = doc[index]
        try:
            page = render(pdf_page)
        finally:
            pdf_page.close()
        xs, ys = grid(page, allow_footer=0 < index == len(doc) - 1)
        if not ys:
            result.append("")
            continue
        relative = (np.array(xs) - xs[0]) / (xs[-1] - xs[0])
        lines = []
        if index == 0:
            layout = relative
            title = ocr.title(page, xs, ys)
            if title:
                lines.append(title)
        elif len(relative) != len(layout) or np.max(np.abs(relative - layout)) > 0.03:
            raise Unsupported

        for top, bottom in zip(ys, ys[1:]):
            def crop(col):
                return page[top + 5:bottom - 5, xs[col] + 5:xs[col + 1] - 5]

            fields = [""] * (len(xs) - 1)
            if not columns:
                # Only inspect nonessential columns on the header row.
                header = [ocr.cell(crop(col)) for col in range(len(fields))]
                for label, synonyms in FIELDS.items():
                    hits = [n for n, text in enumerate(header) if text in synonyms]
                    if len(hits) != 1:
                        raise Unsupported
                    columns[label] = hits[0]
                    fields[hits[0]] = label
            else:
                total += 1
                if total > MAX_ROWS:
                    raise Unsupported
                for label, col in columns.items():
                    fields[col] = ocr.cell(crop(col), name=label == "考生姓名")
                if not any(fields):
                    raise Unsupported
            lines.append("\t".join(fields))
        result.append("\n".join(lines))
    if not total:
        raise Unsupported
    return result


def recognize(data):
    doc = pdf.PdfDocument(data)
    try:
        if not 1 <= len(doc) <= MAX_PAGES:
            raise Unsupported
        return read_document(doc, Recognizer())
    finally:
        doc.close()


if __name__ == "__main__":
    try:
        pages = recognize(sys.stdin.buffer.read())
    except (Unsupported, pdf.PdfiumError):
        sys.exit(2)
    sys.stdout.buffer.write(json.dumps({"pages": pages}, ensure_ascii=False).encode("utf-8"))
