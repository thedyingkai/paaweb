package com.cwnupaa.backend.service.competitionimport;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResultTableTests {
    private static final LocalDate DATE = LocalDate.of(2026, 4, 18);
    private static final String HOME = "北京电子科技学院";

    private static List<IncomingResult> csv(String family, String text) throws IOException {
        return ResultTable.parse(family, "名单.CSV", text.getBytes(StandardCharsets.UTF_8), null);
    }

    @Test
    void autoUsesFirstEligibleEventAndAllowsBothXcpcSeries() throws IOException {
        String input = "赛事,学校,队名,奖项\n"
                + "蓝桥杯,其他学校,,一等奖\n"
                + "国际大学生程序设计竞赛区域赛," + HOME + ",第一队,银牌\n"
                + "CCPC邀请赛," + HOME + ",第二队,铜牌";
        var results = ResultTable.parse("自动", "天梯赛.csv", input.getBytes(StandardCharsets.UTF_8), DATE);
        assertThat(results).extracting(IncomingResult::family).containsExactly("ICPC", "CCPC");
        assertThat(results).extracting(IncomingResult::row).containsExactly("第3行", "第4行");
        assertThat(csv("自动", "赛事,学校,姓名,奖项\n未知,外校,甲,一等奖")).isEmpty();
    }

    @Test
    void autoRecognizesColumnsAwardsAndFilenameFallbackIndependently() throws IOException {
        String x = "赛事,赛事类别,阶段,队名,过题数\n第十二届某站,CCPC,市赛,第一队,3";
        assertThat(csv("自动", x)).isEqualTo(csv("XCPC", x));
        String l = "赛事,组别,阶段,姓名,奖项\n第十七届,大学 B 组,省赛,甲,一等奖";
        assertThat(csv("自动", l)).isEqualTo(csv("蓝桥杯", l));
        String t = "赛事,姓名,奖项\n2026 总决赛,甲,全国个人二等奖";
        assertThat(csv("自动", t)).isEqualTo(csv("天梯赛", t));
        String ambiguous = "赛事\t姓名\t奖项\n2026 总决赛\t甲\t二等奖";
        var file = ambiguous.getBytes(StandardCharsets.UTF_8);
        assertThat(ResultTable.parse("自动", "GPLT 个人奖.tsv", file, null)).isEqualTo(csv("天梯赛", t));
        assertThatThrownBy(() -> ResultTable.parse("自动", "通用名单.tsv", file, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContainingAll("第2行", "赛种", "选择");
        assertThat(ResultTable.parse("天梯赛", "通用名单.tsv", file, null)).isEqualTo(csv("天梯赛", t));
    }

    @Test
    void autoHandlesEachRowIndependentlyAndExplicitModeRejectsMismatches() throws IOException {
        String mixed = "赛事,姓名,奖项,组别,阶段\n蓝桥杯,甲,一等奖,A组,国赛\n\n天梯赛,乙,二等奖,个人奖,国赛";
        assertThat(csv("自动", mixed)).extracting(IncomingResult::family).containsExactly("蓝桥杯", "天梯赛");
        assertThatThrownBy(() -> csv("蓝桥杯", mixed)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContainingAll("第4行", "蓝桥杯", "天梯赛", "自动");
        assertThatThrownBy(() -> csv("自动", mixed + "\n总决赛,丙,三等奖,,国赛"))
                .hasMessageContainingAll("第5行", "无法自动识别");
        assertThatThrownBy(() -> csv("自动", "赛事,赛事类别,姓名,奖项\n天梯赛,ICPC,甲,一等奖"))
                .hasMessageContainingAll("第2行", "不一致");
        assertThatThrownBy(() -> csv("自动", "\n赛事,姓名,奖项\nICPC区域赛,甲,金牌"))
                .hasMessageContainingAll("第2行", "队名");
        assertThatThrownBy(() -> ResultTable.template("自动")).hasMessageContaining("选择");
    }

    @Test
    void pastedResultsUseKnownDatesTitlesAndOfficialHeaders() throws IOException {
        String multi = "赛事,考生姓名,奖等,组别名称,科目名称,队名,日期\n"
                + "第十七届蓝桥杯省赛（类别Ⅱ）,甲,省一,大学B组,Java软件开发,,\n"
                + "第17届蓝桥杯全国总决赛（Python程序设计，大学A组）,乙,国二,,,,\n"
                + "第十一届天梯赛,丙,个人国一,,,,\n"
                + "CCPC邀请赛,甲 乙 丙,银牌,,,示例队,2026-03-15\n"
                + "第十七届蓝桥杯省赛,丁,省三,大学A组,,,\n"
                + "天梯赛,戊,个人省一,,,,";
        var results = csv("自动", multi);
        assertThat(results).extracting(IncomingResult::family).containsExactly("蓝桥杯","蓝桥杯","天梯赛","CCPC","蓝桥杯");
        assertThat(results).extracting(IncomingResult::date).containsExactly(LocalDate.of(2026,4,12),
                LocalDate.of(2026,6,6), DATE, LocalDate.of(2026,3,15), null);
        assertThat(results).extracting(IncomingResult::award).containsExactly("一等奖","二等奖","一等奖","银牌","三等奖");
        assertThat(results.getFirst().event()).endsWith("（Java软件开发，大学B组）");
        assertThat(results.get(1).division()).isEqualTo("A组");
        assertThat(results.get(3).members()).containsExactly("甲","乙","丙");
        assertThatThrownBy(() -> csv("自动","赛事,组别,姓名,奖项\n蓝桥杯国赛（大学B组）,A组,甲,国一"))
                .hasMessageContainingAll("第2行","组别不一致");
        assertThatThrownBy(() -> csv("自动","赛事,科目,姓名,奖项\n蓝桥杯国赛（Java软件开发，大学B组）,Python,甲,国一"))
                .hasMessageContainingAll("第2行","科目不一致");
        assertThat(csv("自动","赛事,科目,姓名,奖项\n蓝桥杯国赛（C/C++程序设计，大学B组）,C++,甲,国一")
                .getFirst().event()).isEqualTo("蓝桥杯国赛（C/C++程序设计，大学B组）");
        assertThat(csv("自动","赛事,科目,姓名,奖项\n蓝桥杯国赛（大学B组）,Java软件开发,甲,国一")
                .getFirst().event()).isEqualTo("蓝桥杯国赛（Java软件开发，大学B组）");
    }

    private static void row(Sheet sheet, int index, String... cells) {
        Row row = sheet.createRow(index);
        for (int i=0; i<cells.length; i++) row.createCell(i).setCellValue(cells[i]);
    }

    @Test
    void workbookSkipsNonResultsAndHiddenSheetsAndRetainsPhysicalRowLocations() throws IOException {
        try (Workbook book = new HSSFWorkbook()) {
            Sheet notes = book.createSheet("说明");
            row(notes, 0, "目录");
            row(notes, 1, "赛事", "日期", "地点");
            row(notes, 2, "天梯赛", "2026-04-18", "本校");
            Sheet first = book.createSheet("天梯赛");
            row(first, 1, "校队获奖汇总");
            row(first, 3, "赛事", "奖项", "姓名");
            row(first, 4, "2026 总决赛", "一等奖", "甲");
            Sheet second = book.createSheet("第二站");
            row(second, 0, "赛事", "队名", "排名", "奖牌");
            row(second, 1, "ICPC区域赛", "示例队", "10", "铜牌");
            Sheet draft = book.createSheet("未核实");
            row(draft, 0, "赛事", "姓名", "奖项");
            row(draft, 1, "天梯赛", "乙", "三等奖");
            book.setSheetHidden(3,true);
            var warnings = new ArrayList<String>();
            var results = ResultTable.parse("自动","混合.xls",bytes(book),DATE,warnings);
            assertThat(results).extracting(IncomingResult::family).containsExactly("天梯赛","ICPC");
            assertThat(results).extracting(IncomingResult::row).containsExactly("天梯赛 · 第5行","第二站 · 第2行");
            assertThat(warnings).singleElement().asString().contains("说明").doesNotContain("未核实");
            row(second, 2, "ICPC区域赛", "示例队", "零", "铜牌");
            assertThatThrownBy(() -> ResultTable.parse("自动","混合.xls",bytes(book),DATE))
                    .hasMessageContainingAll("第二站", "第3行", "名次");
        }
    }

    @Test
    void lanqiaoBomChineseAliasesAndExactSchoolFilter() throws IOException {
        String input = "\uFEFF\r\n竞赛名称,参赛院校,赛段,参赛组别,学生姓名,获奖等级,获奖日期,成绩\r\n"
                + "蓝桥杯,北京电子科技学院附属学校,省赛,A组,甲,一等奖,2026-13-03,\r\n"
                + "蓝桥杯,,省赛,A组,乙,一等奖,,\r\n"
                + "蓝桥杯," + HOME + ",省赛,C/C++程序设计大学Ｂ组,丙,二等奖,2026年4月18日,0\r\n"
                + "\r\n蓝桥杯," + HOME + ",全国总决赛,大学A组,丁,全国总决赛三等奖,,\r\n";
        assertThat(csv("蓝桥杯", input)).containsExactly(
                new IncomingResult("蓝桥杯", "蓝桥杯", DATE, "provincial", "B组", "", List.of("丙"), "二等奖",
                        false, null, null, null, null, 0, "", "第5行"),
                new IncomingResult("蓝桥杯", "蓝桥杯", null, "national", "A组", "", List.of("丁"), "三等奖",
                        false, null, null, null, null, null, "", "第7行"));
    }

    @Test
    void gb18030TsvDefaultsDateAndKeepsOnlyNationalIndividuals() throws IOException {
        String input = "赛事\t级别\t奖项类别\t姓名\t奖项\t个人得分\n"
                + "天梯赛\t国家级\t高校奖\t\t一等奖\t\n"
                + "天梯赛\t全国\t团体奖\t一队\t二等奖\t\n"
                + "天梯赛\t省级\t个人奖\t甲\t一等奖\t\n"
                + "天梯赛\t\t个人奖\t乙\t全国个人一等奖\t221\n";
        assertThat(ResultTable.parse("天梯赛", "名单.tsv", input.getBytes(Charset.forName("GB18030")), DATE))
                .containsExactly(new IncomingResult("天梯赛", "天梯赛", DATE, "national", "个人奖", "", List.of("乙"),
                        "一等奖", false, null, null, null, null, 221, "", "第5行"));
        assertThat(csv("天梯赛", "赛事,姓名,学校,奖项\n天梯赛,甲,北京某学院,一等奖")).isEmpty();
    }

    @Test
    void xcpcQuotedRecordsAndUnknownMembers() throws IOException {
        String input = "比赛名称,比赛日期,赛事类别,阶段,队名,队员,奖牌,排名,正式名次,过题数,罚时,是否打星\r\n"
                + "\"ICPC, 区域赛\",2026/4/18,,,\"队伍\"\"一\"\"\",\"甲，乙\r\n丙\",Silver,3,2,8,955,否\r\n"
                + "某站,20260418,ccpc,网络预选赛,队伍二,,,16,,2,0,是";
        assertThat(csv("XCPC", input)).containsExactly(
                new IncomingResult("ICPC", "ICPC, 区域赛", DATE, "regional", "", "队伍\"一\"", List.of("甲", "乙", "丙"),
                        "银牌", false, 3, 2, 8, 955, null, "", "第2行"),
                new IncomingResult("CCPC", "某站", DATE, "preliminary", "", "队伍二", List.of(),
                        "", true, 16, null, 2, 0, null, "", "第4行"));
    }

    @Test
    void separateXcpcMemberColumnsAndChineseContestNames() throws IOException {
        String input = "赛事全称,队伍名称,队长,队员1,队员2,奖项\n"
                + "中国大学生程序设计竞赛邀请赛,第一队,甲,乙,丙,铜牌\n"
                + "国际大学生程序设计竞赛总决赛,第二队,,,,金牌\n"
                + "CCPC市赛,第三队,,,,优胜奖\n";
        var results = csv("XCPC", input);
        assertThat(results).extracting(IncomingResult::stage).containsExactly("invitational", "final", "city");
        assertThat(results).extracting(IncomingResult::family).containsExactly("CCPC", "ICPC", "CCPC");
        assertThat(results).extracting(IncomingResult::award).containsExactly("铜牌", "金牌", "优胜奖");
        assertThat(results.getFirst().members()).containsExactly("甲", "乙", "丙");
    }

    @Test
    void schoolAliasMustStillFilterBeforeInterpretingResults() throws IOException {
        String input = "赛事,所属院校,队名,队员,奖项\n"
                + "未注明赛事,外校,第一队,,未知\n"
                + "CCPC邀请赛," + HOME + ",第二队,甲 乙、Ada Smith,金牌";
        var records = csv("XCPC", input);
        assertThat(records).hasSize(1);
        assertThat(records.getFirst().members()).containsExactly("甲", "乙", "Ada Smith");
    }

    @Test
    void rejectsTextFormulasAndUnquotedExtraColumns() {
        assertThatThrownBy(() -> csv("XCPC", "赛事,队名\nICPC区域赛,=1+1"))
                .hasMessageContainingAll("第2行", "公式");
        assertThatThrownBy(() -> csv("XCPC", "赛事,队名,队员\nICPC区域赛,第一队,甲,乙"))
                .hasMessageContainingAll("第2行", "表头列数");
    }

    @ParameterizedTest
    @ValueSource(strings = {"蓝桥杯", "天梯赛", "XCPC"})
    void templatesContainOnlyCommentedHeadersAndRoundTrip(String family) throws IOException {
        byte[] template = ResultTable.template(family);
        assertThat(ResultTable.parse(family, "模板.xlsx", template, null)).isEmpty();
        assertThat(ResultTable.parse("自动", "模板.xlsx", template, null)).isEmpty();
        try (Workbook book = WorkbookFactory.create(new ByteArrayInputStream(template))) {
            Sheet sheet = book.getSheetAt(0);
            assertThat(sheet.getPhysicalNumberOfRows()).isOne();
            Row header = sheet.getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("赛事全称");
            assertThat(header.getCell(2).getCellComment().getString().getString()).contains(HOME);
            Row row = sheet.createRow(2);
            row.createCell(0).setCellValue(family.equals("XCPC") ? "ICPC 区域赛" : family);
            row.createCell(1).setCellValue(DATE);
            row.createCell(2).setCellValue(HOME);
            row.createCell(5).setCellValue("甲");
            if (family.equals("XCPC")) {
                row.createCell(7).setCellValue("金牌");
                row.createCell(8).setCellValue(5);
                row.createCell(12).setCellValue(true);
            } else {
                if (family.equals("蓝桥杯")) {
                    row.createCell(3).setCellValue("国赛");
                    row.createCell(4).setCellValue("研究生组");
                }
                row.createCell(6).setCellValue("三等奖");
                row.createCell(7).setCellValue(100);
            }
            byte[] filled = bytes(book);
            var records = ResultTable.parse(family, "成绩.xlsx", filled, DATE.minusDays(1));
            assertThat(ResultTable.parse("自动", "成绩.xlsx", filled, DATE.minusDays(1))).isEqualTo(records);
            assertThat(records).hasSize(1);
            var result = records.getFirst();
            assertThat(result.date()).isEqualTo(DATE);
            assertThat(result.row()).isEqualTo("第3行");
            if (family.equals("XCPC")) {
                assertThat(result.rank()).isEqualTo(5);
                assertThat(result.starred()).isTrue();
            } else {
                assertThat(result.score()).isEqualTo(100);
            }
        }
    }

    private static byte[] bytes(Workbook book) throws IOException {
        var out = new ByteArrayOutputStream();
        book.write(out);
        return out.toByteArray();
    }

    @Test
    void legacyExcelSkipsEmptyCellsAndRejectsActualFormulas() throws IOException {
        try (Workbook book = new HSSFWorkbook()) {
            Sheet sheet = book.createSheet();
            Row header = sheet.createRow(1);
            header.createCell(0).setCellValue("赛事");
            header.createCell(2).setCellValue("日期");
            header.createCell(3).setCellValue("姓名");
            header.createCell(4).setCellValue("奖项");
            Row row = sheet.createRow(3);
            row.createCell(0).setCellValue("天梯赛");
            row.createCell(2).setCellValue(DATE);
            row.createCell(3).setCellValue("甲");
            row.createCell(4).setCellValue("二等奖");
            assertThat(ResultTable.parse("天梯赛", "名单.xls", bytes(book), null).getFirst().date()).isEqualTo(DATE);
            row.getCell(4).setCellFormula("1+1");
            assertThatThrownBy(() -> ResultTable.parse("天梯赛", "名单.xls", bytes(book), null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContainingAll("第4行", "第5列", "公式");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "国赛,,甲,一等奖,10,2026-04-18", "省赛,X组,甲,一等奖,10,2026-04-18",
            ",B组,甲,一等奖,10,2026-04-18", "省赛,B组,甲,全国总决赛一等奖,10,2026-04-18",
            "国赛,B组,甲,第一名,10,2026-04-18", "国赛,B组,甲,一等奖,10.2,2026-04-18",
            "国赛,B组,甲,一等奖,10,2026-02-29", "国赛,B组,甲、乙,一等奖,10,2026-04-18",
            "国赛,B组,\"甲,一等奖,,"
    })
    void invalidIndividualValuesHavePhysicalLineNumbers(String row) {
        String input = "赛事,阶段,组别,姓名,奖项,分数,日期\n\n蓝桥杯," + row;
        assertThatThrownBy(() -> csv("蓝桥杯", input))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("第3行");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "区域赛,,第一队,金牌,3,否", "ICPC区域赛,CCPC,第一队,金牌,3,否",
            "ICPC区域赛,,第一队,一等奖,3,否", "ICPC区域赛,,第一队,金牌,0,否",
            "ICPC区域赛,,第一队,金牌,3,不确定"
    })
    void rejectsUnclearOrInvalidTeamValues(String row) {
        assertThatThrownBy(() -> csv("XCPC", "赛事,赛事类别,队名,奖项,排名,打星\n" + row))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("第2行");
    }

    @Test
    void rejectsMalformedOrOversizedInputs() {
        assertThatThrownBy(() -> csv("天梯赛", "姓名,奖项"))
                .hasMessageContainingAll("第1行", "赛事全称");
        assertThatThrownBy(() -> csv("天梯赛", "赛事,学校,院校,姓名,奖项"))
                .hasMessageContainingAll("第1行", "表头重复");
        assertThatThrownBy(() -> csv("XCPC", "赛事,队名\nICPC区域赛," + "x".repeat(2049)))
                .hasMessageContainingAll("第2行", "过长");
        assertThatThrownBy(() -> csv("XCPC", "赛事,队名" + ",".repeat(127)))
                .hasMessageContainingAll("第1行", "列数");
        assertThatThrownBy(() -> ResultTable.parse("XCPC", "未知.xlsx", new byte[]{1, 2, 3}, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContainingAll("第1行", "Excel");
        assertThatThrownBy(() -> ResultTable.parse("XCPC", "过大.csv", new byte[10 * 1024 * 1024 + 1], null))
                .hasMessageContaining("10 MB");
    }
}
