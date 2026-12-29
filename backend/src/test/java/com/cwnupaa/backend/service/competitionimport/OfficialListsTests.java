package com.cwnupaa.backend.service.competitionimport;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OfficialListsTests {
    private static final String SCHOOL = "北京电子科技学院";
    private static final String HEADING = "\t学校名称\t\t考生姓名\t\t科目名称\t组别名称\t奖项\t";
    private static final String ROW = "\t" + SCHOOL + "\t\t测试甲\t\tC/C++程序设计\t大学B组\t二等奖\t";

    @Test
    void recognizesMultiplePagesAndOnlyExactSchoolField() {
        var pages = List.of("第十七届软件赛省赛（类别Ⅰ）\n" + HEADING + "\n"
                        + ROW.replace(SCHOOL, SCHOOL + "附属中学") + "\n" + ROW.replace(SCHOOL, "某" + SCHOOL),
                ROW + "\n" + ROW.replace("测试甲", "测试乙").replace("大学B组", "研究生组")
                        .replace("二等奖", "优秀奖"));
        var results = OfficialLists.parseRecognized("蓝桥杯", "校内汇总.pdf", pages, null);
        assertThat(results).hasSize(2);
        IncomingResult first = results.getFirst();
        assertThat(first.event()).isEqualTo("第十七届蓝桥杯全国大学生软件和信息技术大赛省赛（类别Ⅰ，C/C++程序设计，大学B组）");
        assertThat(first.date()).isEqualTo(LocalDate.of(2026, 4, 11));
        assertThat(first.stage()).isEqualTo("provincial");
        assertThat(first.division()).isEqualTo("B组");
        assertThat(first.members()).containsExactly("测试甲");
        assertThat(first.row()).isEqualTo("第 2 页");
        assertThat(first.starred()).isFalse();
        assertThat(first.score()).isNull();
        assertThat(results.getLast().division()).isEqualTo("研究生组");
        assertThat(results.getLast().award()).isEqualTo("优秀奖");
    }

    @Test
    void usesExplicitRomanNumeralWhenOcrLosesAStroke() {
        var pages = List.of("第十七届软件赛省赛（类别I）\n" + HEADING + "\n"
                + ROW.replace("C/C++程序设计", "Python程序设计"));
        var result = OfficialLists.parseRecognized("蓝桥杯", "第17届软件赛省赛（类别Ⅱ）.pdf", pages, null).getFirst();
        assertThat(result.event()).endsWith("省赛（类别Ⅱ，Python程序设计，大学B组）");
        assertThat(result.date()).isEqualTo(LocalDate.of(2026, 4, 12));
    }

    @Test
    void readsMergedSoftwareColumnsAcrossPdfWordBreaksAndRestoresPerSubjectDates() {
        String header = "省份\t准考证号\t学校名称\t选手姓名\t科目名称\t奖项";
        String rows = "\n北京\t123456\t" + SCHOOL + "\t测试甲\tC/C++程序设计大学\tB组\t一等奖\t是"
                + "\n北京\t123457\t" + SCHOOL + "\t测试乙\tPython\t程序设计大学\tB\t组\t二等奖"
                + "\n北京\t123458\t" + SCHOOL + "\t测试丙\tJava\t软件开发研究生组\t三等奖"
                + "\n北京\t123459\t其他学校\t测试丁\tPython程序设计大学B组\t二等奖";
        var results = OfficialLists.parseRecognized("蓝桥杯", "北京赛区.pdf",
                List.of("第十七届蓝桥杯省赛（软件赛）北京赛区获奖名单\n" + header + rows), null);
        assertThat(results).extracting(IncomingResult::date).containsExactly(
                LocalDate.of(2026,4,11), LocalDate.of(2026,4,12), LocalDate.of(2026,4,12));
        assertThat(results).extracting(IncomingResult::division).containsExactly("B组","B组","研究生组");
        assertThat(results).extracting(IncomingResult::award).containsExactly("一等奖","二等奖","三等奖");
        assertThat(results.getFirst().event()).endsWith("省赛（类别Ⅰ，C/C++程序设计，大学B组）");
        assertThat(results.getLast().event()).endsWith("省赛（类别Ⅱ，Java软件开发，研究生组）");
        var previous = OfficialLists.parseRecognized("蓝桥杯", "北京赛区.pdf",
                List.of("第十六届蓝桥杯省赛（软件赛）北京赛区获奖名单\n" + header + rows), null);
        assertThat(previous).extracting(IncomingResult::date).containsOnly(LocalDate.of(2025,4,26));
        assertThat(previous.getFirst().event()).contains("京津冀省赛");
        var next = OfficialLists.parseRecognized("蓝桥杯", "北京赛区.pdf",
                List.of("第十八届蓝桥杯省赛（软件赛）北京赛区获奖名单\n" + header + rows), null);
        assertThat(next.getFirst().date()).isNull();
    }

    @Test
    void distinguishesNationalListFromMislabeledProvincialPdf() {
        assertThatThrownBy(() -> OfficialLists.parseRecognized("蓝桥杯",
                "第十六届蓝桥杯全国总决赛.zip / 获奖名单.pdf", List.of("第十六届蓝桥杯省赛（软件赛）山西赛区获奖名单\n" + HEADING + "\n" + ROW), null))
                .hasMessageContaining("冲突");
    }

    @Test
    void doesNotMistakeQualificationColumnForNationalRound() {
        String header = "省份 学校名称 准考证号 考生姓名 指导老师 科目名称 组别名称 奖项 入围国赛";
        String line = "北京 " + SCHOOL + " 123456 测试甲 指导乙 Java软件开发 大学B组 一等奖 是";
        var result = OfficialLists.parseRecognized("蓝桥杯", "第十六届软件赛省赛（京津冀）.pdf",
                List.of(header + "\n" + line), null).getFirst();
        assertThat(result.event()).isEqualTo("第十六届蓝桥杯全国软件和信息技术专业人才大赛京津冀省赛（Java软件开发，大学B组）");
        assertThat(result.date()).isEqualTo(LocalDate.of(2025, 4, 26));
        assertThat(result.members()).containsExactly("测试甲");
    }

    @Test
    void usesFallbackDateForUncataloguedEditionAndRespectsPrintedDate() {
        LocalDate fallback = LocalDate.of(2027, 6, 1);
        var rows = List.of("第十八届软件赛国赛\n" + ROW);
        var result = OfficialLists.parseRecognized("蓝桥杯", "本校.pdf", rows, fallback).getFirst();
        assertThat(result.date()).isEqualTo(fallback);
        assertThat(result.stage()).isEqualTo("national");
        assertThat(OfficialLists.parseRecognized("蓝桥杯", "本校.pdf", rows, null).getFirst().date()).isNull();
        var explicit = List.of("第十八届软件赛国赛于2027年6月5日举行\n" + ROW);
        assertThat(OfficialLists.parseRecognized("蓝桥杯", "本校.pdf", explicit, fallback).getFirst().date())
                .isEqualTo(LocalDate.of(2027, 6, 5));
    }

    @Test
    void excludesUncertainRowsWithLocationOnlyWarnings() {
        var warnings = new ArrayList<String>();
        var pages = List.of("第十六届软件赛国赛\n" + HEADING,
                String.join("\n", ROW, ROW.replace("二等奖", ""), ROW.replace("测试甲", ""),
                        ROW.replace(SCHOOL, ""), ROW.replace("大学B组", ""), ROW.replace("C/C++程序设计", "")));
        var result = OfficialLists.parseRecognized("蓝桥杯", "名单.pdf", pages, null, warnings);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().date()).isEqualTo(LocalDate.of(2025, 6, 15));
        assertThat(warnings).hasSize(5);
        assertThat(warnings.getFirst()).isEqualTo("第 2 页第 2 行，奖项无法识别");
        assertThat(String.join("\n", warnings)).doesNotContain("测试甲", SCHOOL);
    }

    @Test
    void readsGpltDocxRunsAndIgnoresUniversityAndTeamAwards() throws Exception {
        byte[] file;
        try (XWPFDocument word = new XWPFDocument(); var bytes = new ByteArrayOutputStream()) {
            for (String line : List.of("第十一届“中国高校计算机大赛-团体程序设计天梯赛”", "全国总决赛获奖名单",
                    "全国总决赛于2026年4月18日下午举行。", "全国高校一等奖（1）", SCHOOL, "全国团队一等奖（1）",
                    SCHOOL + " - 示例队", "个人奖（3）", "\uf026个人一等奖（2）")) {
                word.createParagraph().createRun().setText(line);
            }
            var paragraph = word.createParagraph();
            paragraph.createRun().setText("测　甲，成绩：237，来自 北京电子");
            paragraph.createRun().setText("科技学院 - 示例队");
            word.createParagraph().createRun().setText("测试乙，成绩：236，来自 其他高校 - " + SCHOOL + "队");
            word.createParagraph().createRun().setText("个人二等奖（1）");
            word.createParagraph().createRun().setText("测试丙，成绩：201，来自 " + SCHOOL + "分校 - 示例队");
            word.write(bytes);
            file = bytes.toByteArray();
        }
        var results = OfficialLists.parse("天梯赛", "国奖.docx", file, null);
        assertThat(results).hasSize(1);
        var result = results.getFirst();
        assertThat(result.event()).isEqualTo("第十一届“中国高校计算机大赛-团体程序设计天梯赛”全国总决赛（个人奖）");
        assertThat(result.members()).containsExactly("测甲");
        assertThat(result.award()).isEqualTo("一等奖");
        assertThat(result.team()).isEqualTo("示例队");
        assertThat(result.date()).isEqualTo(LocalDate.of(2026, 4, 18));
        assertThat(result.stage()).isEqualTo("national");
        assertThat(result.division()).isEqualTo("个人奖");
        assertThat(result.score()).isEqualTo(237);
        assertThat(result.row()).isEqualTo("第 10 段");
    }

    @Test
    void readsGpltTableColumnsInDocumentOrder() throws Exception {
        byte[] file;
        try (var word = new XWPFDocument(); var bytes = new ByteArrayOutputStream()) {
            word.createParagraph().createRun().setText("第十二届团体程序设计天梯赛全国总决赛");
            var table = word.createTable(2, 5);
            String[] header = {"成绩", "姓名", "学校", "队名", "奖项"};
            String[] data = {"203分", "测 试", SCHOOL, "示例队", "个人二等奖"};
            for (int i = 0; i < header.length; i++) {
                table.getRow(0).getCell(i).setText(header[i]);
                table.getRow(1).getCell(i).setText(data[i]);
            }
            word.write(bytes);
            file = bytes.toByteArray();
        }
        var result = OfficialLists.parse("天梯赛", "名单.docx", file, null).getFirst();
        assertThat(result.members()).containsExactly("测试");
        assertThat(result.score()).isEqualTo(203);
        assertThat(result.award()).isEqualTo("二等奖");
        assertThat(result.date()).isNull();
    }

    @Test
    void readsSelectableTextPdfsAcrossPageBreaks() throws Exception {
        var lanqiao = pdf("第十七届软件赛国赛\n学校名称 考生姓名 科目名称 组别名称 奖项",
                SCHOOL + " 测试甲 C/C++程序设计 大学B组 三等奖");
        var result = OfficialLists.parse("蓝桥杯", "软件赛.pdf", lanqiao, null).getFirst();
        assertThat(result.date()).isEqualTo(LocalDate.of(2026, 6, 6));
        assertThat(result.row()).isEqualTo("第 2 页");
        assertThat(result.event()).endsWith("全国总决赛（C/C++程序设计，大学B组）");
        var gplt = pdf("第十一届团体程序设计天梯赛全国总决赛\n个人三等奖（1）",
                "测试甲，成绩：173，来自 " + SCHOOL + " - 示例队");
        var person = OfficialLists.parse("天梯赛", "个人奖.pdf", gplt, null).getFirst();
        assertThat(person.award()).isEqualTo("三等奖");
        assertThat(person.team()).isEqualTo("示例队");
        assertThat(person.score()).isEqualTo(173);
        assertThat(person.row()).isEqualTo("第 2 页");
    }

    @Test
    void handsMixedPdfsToOcrEvenWhenTheScannedPageHasAPageNumber() throws Exception {
        for (String footer : List.of("", "2", "获奖名单（续表）第 2 页")) {
            var pages = pdf("第十七届软件赛国赛\n学校名称 考生姓名 科目名称 组别名称 奖项\n"
                    + SCHOOL + " 测试甲 C/C++程序设计 大学B组 三等奖", footer);
            try (var document = PDDocument.load(pages); var bytes = new ByteArrayOutputStream()) {
                var image = new BufferedImage(20, 20, BufferedImage.TYPE_BYTE_GRAY);
                try (var content = new PDPageContentStream(document, document.getPage(1),
                        PDPageContentStream.AppendMode.APPEND, true)) {
                    content.drawImage(LosslessFactory.createFromImage(document, image), 0, 0, 550, 700);
                }
                document.save(bytes);
                assertThatThrownBy(() -> OfficialLists.parse("蓝桥杯", "名单.pdf", bytes.toByteArray(), null))
                        .isInstanceOf(OfficialLists.ScanRequiredException.class);
            }
        }
    }

    @Test
    void handlesLongDocxIntroductionsAndSoftLineBreaksWithoutTeamName() throws Exception {
        byte[] file;
        try (var word = new XWPFDocument(); var bytes = new ByteArrayOutputStream()) {
            word.createParagraph().createRun().setText("第十一届天梯赛全国总决赛");
            word.createParagraph().createRun().setText("说明".repeat(3000));
            var run = word.createParagraph().createRun();
            run.setText("个人二等奖（共2人）");
            run.addBreak();
            run.setText("测试甲，成绩：201，来自 " + SCHOOL);
            run.addBreak();
            run.setText("测试乙，成绩：200，来自 其他学校");
            run.addBreak();
            run.setText("测试丙，成绩：200，来自 " + SCHOOL + "-分校 - 示例队");
            word.write(bytes);
            file = bytes.toByteArray();
        }
        var results = OfficialLists.parse("天梯赛", "获奖名单.docx", file, null);
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().members()).containsExactly("测试甲");
        assertThat(results.getFirst().team()).isEmpty();
    }

    @Test
    void rejectsNonNationalGpltListsAndBrokenXml() throws Exception {
        var lines = List.of("天梯赛省级个人奖\n个人二等奖\n测试甲，成绩：201，来自 " + SCHOOL);
        assertThatThrownBy(() -> OfficialLists.parseRecognized("天梯赛", "获奖.docx", lines, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("全国总决赛个人奖");
        for (String xml : List.of("<document><p>", "<!DOCTYPE word [<!ENTITY a 'abc'>]><word>&a;</word>",
                "<document>" + "<p>".repeat(130) + "</p>".repeat(130) + "</document>")) {
            var bytes = new ByteArrayOutputStream();
            try (var zip = new ZipOutputStream(bytes)) {
                zip.putNextEntry(new ZipEntry("word/document.xml"));
                zip.write(xml.getBytes(StandardCharsets.UTF_8));
            }
            assertThatThrownBy(() -> OfficialLists.parse("天梯赛", "名单.docx", bytes.toByteArray(), null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("名单");
        }
    }

    @Test
    void distinguishesEmptySelectionFromMalformedOrScannedFiles() throws Exception {
        var pages = List.of("第十七届软件赛国赛\n" + HEADING + "\n" + ROW.replace(SCHOOL, "其他学校"));
        assertThat(OfficialLists.parseRecognized("蓝桥杯", "名单.pdf", pages, null)).isEmpty();
        assertThatThrownBy(() -> OfficialLists.parse("蓝桥杯", "扫描.pdf", pdf(""), null))
                .isInstanceOf(OfficialLists.ScanRequiredException.class);
        for (String name : List.of("名单.docx", "名单.pdf", "名单.doc")) {
            assertThatThrownBy(() -> OfficialLists.parse("天梯赛", name, new byte[]{1, 2, 3}, null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("名单")
                    .hasMessageNotContaining("Exception");
        }
        assertThatThrownBy(() -> OfficialLists.parseRecognized("天梯赛", "无关.pdf", List.of("其他内容"), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static byte[] pdf(String... pages) throws IOException {
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream();
             var stream = OfficialListsTests.class.getResourceAsStream("/fonts/NotoSansSC.ttf")) {
            var font = PDType0Font.load(document, stream);
            for (String text : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                if (text.isEmpty()) continue;
                try (var content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(font, 11);
                    content.newLineAtOffset(30, 750);
                    for (String line : text.split("\n")) {
                        content.showText(line);
                        content.newLineAtOffset(0, -18);
                    }
                    content.endText();
                }
            }
            document.save(bytes);
            return bytes.toByteArray();
        }
    }
}
