# 获奖名单离线 OCR

此服务用于有清晰横竖边框、文字横排且页面方向正确的中文扫描名单。第一页必须有能识别的学校、考生姓名、科目、组别、奖项五列表头，列顺序可以改变，后续页需保持相同分栏。最后一页可以只含印章或少量落款。手写、倾斜、跨行合并、缺少边框或表头的文件可能需要人工核对。

## 构建与验证

在本目录使用 Docker 构建 Linux x86_64 镜像。首次构建需要访问 Amazon ECR 的 Docker 官方 Python 镜像、PyPI 和 GitHub 的 Noto 字体仓库。部署时可以直接导入构建好的镜像，运行时没有下载步骤。

```powershell
docker build --platform linux/amd64 -t paaweb-award-ocr:20261229-v1 .
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)
Get-Content -Raw -Encoding UTF8 .\test_ocr.py | docker run --rm --network none --read-only --memory 600m --cpus 4 -i paaweb-award-ocr:20261229-v1 python -
```

测试在断网容器内生成两页示例 PDF，使用真实模型读取并检查 JSON 的字段和列位置，同时覆盖无效文档、体积与页数上限、并发拦截及健康检查。无需挂载或复制实际名单。

若构建机无法稳定访问 GitHub，可将下方指定版本的公开字体及其许可证分别保存为 `NotoSansCJKsc-Regular.otf` 和 `LICENSE`，单独放在代码库外的目录。构建时在 `docker build` 后添加 `--build-context font_cache=该目录的绝对路径`。使用本地字体时执行相同的哈希校验。

### 资源来源和校验

- [RapidOCR 3.10.1](https://pypi.org/project/rapidocr/3.10.1/) 的官方 wheel 内含 PP-OCRv6 小型中文识别模型。构建只下载 wheel 并读取其中的 ONNX 文件，无需安装 RapidOCR 全套推理库。模型使用内置字表。Apache-2.0 文本位于镜像的 `/usr/share/common-licenses/Apache-2.0`。
- [Noto Sans CJK SC Regular](https://github.com/notofonts/noto-cjk/tree/Sans2.004) 用于核对低置信度或疑似漏字的姓名。构建时从公开字体生成基本汉字的灰度字形索引。镜像包含索引和 [SIL Open Font License 1.1](https://github.com/notofonts/noto-cjk/blob/Sans2.004/LICENSE)，无需安装系统字体。
- `model.py` 校验 wheel、识别模型、字体和许可证的 SHA-256。任一文件不符时构建失败。`requirements.txt` 固定 Python 依赖及对应平台 wheel 的哈希。模型、字体、字形索引和名单均不应提交到代码库。

| 文件 | SHA-256 |
| --- | --- |
| rapidocr-3.10.1-py3-none-any.whl | `2ee479ab844a802aaffb22b8dd3ae05b5a5f73094578cfdd533c16bf8431a31d` |
| PP-OCRv6_rec_small.onnx | `6f327246b50388f3c176ae304bd95767ea6dc0c9ae92153ef8cbe210b3c14884` |
| NotoSansCJKsc-Regular.otf | `2c76254f6fc379fddfce0a7e84fb5385bb135d3e399294f6eeb6680d0365b74b` |
| OFL.txt | `6a73f9541c2de74158c0e7cf6b0a58ef774f5a780bf191f2d7ec9cc53efe2bf2` |

## 内网接口

容器监听 8091 端口，仅允许后端通过内部网络访问。部署时不要映射宿主机端口。建议启用只读文件系统和无外网出口的 Docker 内部网络。服务以非 root 用户运行，使用管道传递文件，关闭 ONNX Runtime 遥测，不保存上传文件或记录识别文本。每次识别使用单独子进程。

- `GET /health` 返回 `{"status":"ok"}`。
- `POST /recognize` 使用 `Content-Type: application/pdf` 及明确的 `Content-Length`，请求体直接放 PDF 字节。上限为 10 MiB、12 页、每页 80 行含表头、合计 400 条数据，每个识别进程限时 75 秒。
- 成功响应为 UTF-8 JSON。每页对应 `pages` 数组中的一个字符串，行间用换行符、列间用制表符分隔。标题占单独一行，保留首尾空列，纯印章页返回空字符串。准考证号、教师等非目标列只保留空位。
- 姓名置信度不足或字数异常时会变换留白复核。疑似漏掉一个汉字时，只有整行字形吻合、缺字的相似度与候选区分度均足够，且其余文字与模型输出一致，才会补回该字。单字有分歧时也用字形库比对两个识别候选。无法确认的字段留空，导入预览需提示人工检查。OCR 仍可能误判，匹配和写入决定由业务后端处理。

| HTTP 状态 | 含义 |
| --- | --- |
| 400 / 411 / 413 / 415 | 文件头或长度错误、缺少长度、体积越界或内容类型不符 |
| 422 | PDF 损坏、无法读取、超过页数行数上限或表格布局不受支持 |
| 500 | 识别进程异常退出 |
| 503 | 已有识别任务在运行 |
| 504 | 识别超时，子进程已停止 |
