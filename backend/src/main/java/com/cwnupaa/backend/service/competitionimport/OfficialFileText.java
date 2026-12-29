package com.cwnupaa.backend.service.competitionimport;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.apache.commons.io.input.BoundedInputStream;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.OperatorName;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.util.XMLHelper;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Read the visible text only. No attachments, headers or document metadata. */
final class OfficialFileText {
    static final int MAX_PAGES = 500;
    static final int MAX_TEXT = 4 * 1024 * 1024;
    static final int MAX_LINES = 100_000;
    private static final int MAX_XML = 32 * 1024 * 1024;

    private OfficialFileText() {}

    static List<String> pdf(byte[] file) throws IOException {
        try (PDDocument document = PDDocument.load(new ByteArrayInputStream(file),
                MemoryUsageSetting.setupMixed(16L << 20, 128L << 20))) {
            if (document.getNumberOfPages() > MAX_PAGES) {
                throw new IllegalArgumentException("名单 PDF 超过 " + MAX_PAGES + " 页，请分批上传");
            }
            var pages = new ArrayList<>(Collections.nCopies(document.getNumberOfPages(), ""));
            StringBuilder text = new StringBuilder();
            PDFTextStripper reader = new PDFTextStripper() {
                private int glyphs;
                private boolean pageImage;

                @Override
                protected void processOperator(Operator op, List<COSBase> operands) throws IOException {
                    if (OperatorName.DRAW_OBJECT.equals(op.getName()) && !operands.isEmpty()
                            && operands.getFirst() instanceof COSName key && getResources() != null
                            && getResources().isImageXObject(key)) {
                        // Measure the placed image, not the pixel count of a small high-resolution logo.
                        var transform = getGraphicsState().getCurrentTransformationMatrix();
                        var box = getCurrentPage().getCropBox();
                        pageImage |= transform.getScalingFactorX() * transform.getScalingFactorY()
                                >= 0.3 * box.getWidth() * box.getHeight();
                    }
                    super.processOperator(op, operands);
                }

                @Override
                protected void processTextPosition(TextPosition glyph) {
                    if (++glyphs > 100_000) {
                        throw new IllegalArgumentException("名单 PDF 单页文字过多，请分批上传");
                    }
                    super.processTextPosition(glyph);
                }

                @Override
                protected void endPage(PDPage page) throws IOException {
                    super.endPage(page);
                    String value = text.toString();
                    if (value.isBlank() || (pageImage && !OfficialLists.hasResultText(value))) {
                        // Never import just the selectable pages of a mixed scan.
                        throw new OfficialLists.ScanRequiredException();
                    }
                    pages.set(getCurrentPageNo() - 1, value);
                    text.setLength(0);
                    glyphs = 0;
                    pageImage = false;
                }
            };
            reader.setSortByPosition(true);
            reader.setWordSeparator("\t");
            reader.writeText(document, new Writer() {
                private int written;

                @Override
                public void write(char[] data, int offset, int length) {
                    written += length;
                    checkSize(written);
                    text.append(data, offset, length);
                }

                @Override public void flush() {}
                @Override public void close() {}
            });
            if (pages.stream().allMatch(String::isBlank)) {
                throw new OfficialLists.ScanRequiredException();
            }
            return pages;
        }
    }

    // Read only word/document.xml. A DOM of the entire national list is much larger than its text.
    static List<String> docx(byte[] file) throws IOException, XMLStreamException {
        try (ZipFile zip = new ZipFile(new SeekableInMemoryByteChannel(file))) {
            ZipArchiveEntry part = zip.getEntry("word/document.xml");
            if (part == null || part.getSize() < 0 || part.getSize() > MAX_XML) {
                throw new IllegalArgumentException("Word 名单缺少正文或正文过大");
            }
            XMLInputFactory factory = XMLHelper.newXMLInputFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            try (var input = new BoundedInputStream(zip.getInputStream(part), MAX_XML)) {
                XMLStreamReader reader = factory.createXMLStreamReader(input);
                try {
                    return paragraphs(reader);
                } finally {
                    reader.close();
                }
            }
        }
    }

    private static List<String> paragraphs(XMLStreamReader reader) throws XMLStreamException {
        var lines = new ArrayList<String>();
        var line = new StringBuilder();
        boolean inRow = false, inText = false;
        int size = 0;
        int depth = 0;
        while (reader.hasNext()) {
            int type = reader.next();
            if (type == XMLStreamConstants.START_ELEMENT) {
                if (++depth > 128) throw new IllegalArgumentException("Word 名单结构过于复杂");
                switch (reader.getLocalName()) {
                    case "tr" -> inRow = true;
                    case "t" -> inText = true;
                    case "tab" -> line.append('\t');
                    case "br", "cr" -> line.append(inRow ? ' ' : '\n');
                }
            } else if (inText && (type == XMLStreamConstants.CHARACTERS || type == XMLStreamConstants.CDATA)) {
                checkSize(size + line.length() + reader.getTextLength());
                line.append(reader.getTextCharacters(), reader.getTextStart(), reader.getTextLength());
            } else if (type == XMLStreamConstants.END_ELEMENT) {
                depth--;
                String tag = reader.getLocalName();
                if ("t".equals(tag)) {
                    inText = false;
                } else if ("tc".equals(tag)) {
                    line.append('\t');
                } else if ("tr".equals(tag) || (!inRow && "p".equals(tag))) {
                    if (!line.isEmpty()) {
                        if (lines.size() >= MAX_LINES) throw new IllegalArgumentException("Word 名单段落过多，请分批上传");
                        lines.add(line.toString());
                        size += line.length();
                        line.setLength(0);
                    }
                    inRow = false;
                }
            } else if (type == XMLStreamConstants.DTD || type == XMLStreamConstants.ENTITY_REFERENCE) {
                throw new IllegalArgumentException("Word 名单包含不支持的文档声明");
            }
            checkSize(size + line.length());
        }
        return lines;
    }

    static void checkSize(long size) {
        if (size > MAX_TEXT) {
            throw new IllegalArgumentException("名单文本过大，请分批上传");
        }
    }
}
