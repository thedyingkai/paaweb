FROM scratch AS font_cache

FROM public.ecr.aws/docker/library/python:3.11-slim-bookworm@sha256:239247b4474bd06f64928957080b8b3f0e6b889288c1d1c9cbe77ad489628254 AS runtime
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=1
WORKDIR /opt/ocr
COPY requirements.txt .
RUN python -m pip install --disable-pip-version-check --no-cache-dir --only-binary=:all: --require-hashes -r requirements.txt

FROM runtime AS assets
RUN python -m pip download --disable-pip-version-check --no-cache-dir --no-deps --only-binary=:all: rapidocr==3.10.1
COPY model.py ./
RUN --mount=type=bind,from=font_cache,target=/font-cache python model.py
COPY glyphs.py ./
RUN python -c "from glyphs import build_table; build_table('noto.otf')"

FROM runtime
COPY --from=assets /opt/ocr/recognizer.onnx /opt/ocr/glyphs.npy /opt/ocr/OFL.txt ./
COPY server.py recognize.py glyphs.py ./
USER 65532:65532
EXPOSE 8091
HEALTHCHECK --interval=30s --timeout=4s --retries=3 CMD ["python", "-c", "from urllib.request import urlopen; urlopen('http://127.0.0.1:8091/health', timeout=3).read()"]
CMD ["python", "server.py"]
