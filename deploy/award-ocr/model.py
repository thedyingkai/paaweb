"""Build-time only. Verify all downloads before extracting data."""
from hashlib import sha256
from http.client import IncompleteRead
from pathlib import Path
from time import sleep
from urllib.request import urlopen
from zipfile import ZipFile


def verified(data, expected):
    if sha256(data).hexdigest() != expected:
        raise ValueError("unexpected file checksum")
    return data


wheel = Path("rapidocr-3.10.1-py3-none-any.whl")
verified(wheel.read_bytes(), "2ee479ab844a802aaffb22b8dd3ae05b5a5f73094578cfdd533c16bf8431a31d")
with ZipFile(wheel) as archive:
    model = archive.read("rapidocr/models/PP-OCRv6_rec_small.onnx")
Path("recognizer.onnx").write_bytes(verified(
    model, "6f327246b50388f3c176ae304bd95767ea6dc0c9ae92153ef8cbe210b3c14884",
))

noto = "https://raw.githubusercontent.com/notofonts/noto-cjk/Sans2.004/"
assets = [
    ("LICENSE", "OFL.txt", "6a73f9541c2de74158c0e7cf6b0a58ef774f5a780bf191f2d7ec9cc53efe2bf2"),
    ("Sans/OTF/SimplifiedChinese/NotoSansCJKsc-Regular.otf", "noto.otf",
     "2c76254f6fc379fddfce0a7e84fb5385bb135d3e399294f6eeb6680d0365b74b"),
]
for remote, target, digest in assets:
    cached = Path("/font-cache") / Path(remote).name
    if cached.is_file():
        Path(target).write_bytes(verified(cached.read_bytes(), digest))
        continue
    for attempt in range(3):
        try:
            with urlopen(noto + remote, timeout=45) as response:
                data = response.read()
            break
        except (OSError, IncompleteRead):
            if attempt == 2:
                raise
            sleep(2 ** attempt)
    Path(target).write_bytes(verified(data, digest))
