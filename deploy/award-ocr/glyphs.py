"""Independent shape check for a disputed or dropped character in a CJK name."""
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

FIRST_CHAR = 0x4E00
TABLE = Path(__file__).with_name("glyphs.npy")


def descriptor(ink):
    y, x = np.where(ink < 165)
    if not len(y):
        return np.zeros(24 * 24, dtype=np.uint8)
    image = Image.fromarray(ink[y.min():y.max() + 1, x.min():x.max() + 1])
    return 255 - np.asarray(image.resize((24, 24))).ravel()


def build_table(font_path):
    """Executed only at image build time using the public Noto Sans CJK font."""
    font = ImageFont.truetype(str(font_path), size=48)
    patterns = []
    for code in range(FIRST_CHAR, 0xA000):
        image = Image.new("L", (60, 72), 255)
        ImageDraw.Draw(image).text((1, 0), chr(code), font=font, fill=0)
        patterns.append(descriptor(np.asarray(image)))
    np.save(TABLE, patterns, allow_pickle=False)


def normalize(matrix):
    matrix = matrix.astype(np.float32)
    matrix -= matrix.mean(axis=1, keepdims=True)
    matrix /= np.maximum(1, np.linalg.norm(matrix, axis=1, keepdims=True))
    return matrix


def confirm_name(ink, text, alternative=None):
    """Require agreement on every glyph before changing a single character."""
    count = len(text) + (alternative is None)
    height, width = ink.shape
    if not (2 <= count <= 6 and abs(width / height - count) < 0.35):
        return ""
    # Equal-width printed Hanzi. Split on whitespace near each expected edge.
    spaces = (ink < 170).sum(axis=0)
    radius = max(1, round(height * 0.18))
    edges = []
    for i in range(1, count):
        x = round(i * width / count)
        edge = min(range(x - radius, x + radius + 1),
                   key=lambda j: (spaces[j], abs(j - x)))
        if spaces[edge] > 1:
            return ""
        edges.append(edge)
    observed = normalize(np.array([descriptor(g) for g in np.split(ink, edges, axis=1)]))
    reference = normalize(np.load(TABLE, mmap_mode="r", allow_pickle=False))
    scores = observed @ reference.T
    best = np.argmax(scores, axis=1)
    top_two = np.partition(scores, -2, axis=1)[:, -2:]
    margins = top_two[:, 1] - top_two[:, 0]
    if top_two[:, 1].min() < 0.60 or margins.min() < 0.05:
        return ""
    name = "".join(chr(int(index) + FIRST_CHAR) for index in best)
    # A disputed character must occur in the independent OCR reading as well.
    if alternative is not None:
        if name != alternative or sum(a != b for a, b in zip(name, text)) != 1:
            return ""
        i = next(i for i in range(count) if name[i] != text[i])
        return name if top_two[i, 1] >= 0.80 and margins[i] >= 0.10 else ""
    # The missing glyph has no independent OCR vote, so demand a clear margin.
    for i in range(count):
        if (name[:i] + name[i + 1:] == text
                and top_two[i, 1] >= 0.75 and margins[i] >= 0.08):
            return name
    return ""
