package com.cwnupaa.backend.service.competitionimport;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

/** Delimited data and visible worksheets. No formula evaluation, URL fetching or account matching. */
public final class ResultTable {
    private static final String SCHOOL_NAME = "北京电子科技学院";
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final int MAX_ROWS = 50_000;
    private static final int MAX_COLS = 128;
    private static final int MAX_CHARS = 2048;
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern MEMBERS = Pattern.compile("[,，、;；/|\\r\\n]+|(?<=\\p{IsHan})[ \\t　]+(?=\\p{IsHan})");
    private static final Pattern DATE_TEXT = Pattern.compile("(\\d{4})[-./年](\\d{1,2})[-./月](\\d{1,2})日?");

    private enum Field {
        EVENT("赛事全称", "赛事名称", "比赛全称", "比赛名称", "竞赛全称", "竞赛名称", "赛事", "比赛", "竞赛", "标题", "event", "contest", "title"),
        DATE("比赛日期", "日期", "赛事日期", "竞赛日期", "获奖日期", "比赛时间", "获奖时间", "date"),
        SCHOOL("学校", "学校名称", "学校全称", "学校名", "院校", "院校名称", "院校全称", "高校", "高校名称", "高校全称",
                "所在学校", "所在院校", "所在高校", "参赛学校", "参赛院校", "参赛高校", "所属学校", "所属院校", "所属高校",
                "单位", "参赛单位", "所在单位", "单位名称", "学校中文名", "学校(中文)", "school", "schoolname", "school_name", "university", "affiliation"),
        FAMILY("赛事类别", "赛事类型", "赛事系列", "赛事简称", "竞赛类别", "比赛类型", "系列", "family", "type"),
        STAGE("阶段", "赛事阶段", "比赛阶段", "竞赛阶段", "赛段", "赛程", "赛事级别", "比赛级别", "竞赛级别", "获奖级别", "奖项级别", "级别", "省赛/国赛", "stage", "level"),
        DIVISION("组别", "参赛组别", "比赛组别", "竞赛组别", "获奖组别", "奖项类别", "奖项类型", "组别名称", "组", "division", "group", "category"),
        SUBJECT("科目", "科目名称", "比赛科目", "竞赛科目", "赛项", "科目组", "subject"),
        TEAM("队名", "队伍", "队伍名", "队伍名称", "团队名称", "队伍中文名", "中文队名", "team", "teamname"),
        NAME("姓名", "考生姓名", "选手", "选手姓名", "学生姓名", "参赛姓名", "参赛者", "参赛者姓名", "获奖者", "获奖者姓名", "获奖姓名", "name", "student"),
        MEMBERS_LIST("队员", "队员姓名", "成员", "成员姓名", "参赛队员", "队员名单", "队伍成员", "姓名/队员", "队员/姓名", "members", "teammembers"),
        CAPTAIN("队长", "队长姓名", "captain"),
        MEMBER1("队员1", "队员一", "成员1", "成员一", "队员1姓名", "队员姓名1", "member1"),
        MEMBER2("队员2", "队员二", "成员2", "成员二", "队员2姓名", "队员姓名2", "member2"),
        MEMBER3("队员3", "队员三", "成员3", "成员三", "队员3姓名", "队员姓名3", "member3"),
        AWARD("奖项", "奖等", "获奖", "获奖奖项", "获奖等级", "获奖等次", "奖项等级", "奖级", "等级", "奖牌", "奖次", "等次", "award", "medal", "grade"),
        SCORE("分数", "成绩", "个人分数", "个人成绩", "个人得分", "得分", "总分", "score"),
        RANK("名次", "排名", "总排名", "总名次", "榜单排名", "rank"),
        OFFICIAL_RANK("正式排名", "正式名次", "正式队排名", "正式队名次", "官方排名", "officialrank", "official_rank"),
        SOLVED("解题数", "解题", "做题数", "过题", "过题数", "通过题数", "通过数", "AC", "AC数", "solved"),
        PENALTY("罚时", "总罚时", "罚时(分钟)", "penalty"),
        STARRED("打星", "是否打星", "打星队", "是否打星队", "星号", "starred", "star");

        final String label;
        final List<String> aliases;

        Field(String label, String... aliases) {
            this.label = label;
            this.aliases = List.of(aliases);
        }
    }

    private static final Map<String, Field> HEADERS = new HashMap<>();
    static {
        for (Field field : Field.values()) {
            HEADERS.put(key(field.label), field);
            for (String alias : field.aliases) HEADERS.put(key(alias), field);
        }
    }

    private final String family;
    private String sheetPrefix = "";
    private final List<String> skippedSheets = new ArrayList<>();
    private String fileHint = "";
    private final LocalDate fallback;
    private final Map<Field, Integer> columns = new EnumMap<>(Field.class);
    private final List<IncomingResult> results = new ArrayList<>();
    private int headerWidth;
    private int headerLine;
    private int line;

    private ResultTable(String family, LocalDate fallback) {
        if (!"蓝桥杯".equals(family) && !"天梯赛".equals(family) && !"XCPC".equals(family) && !"自动".equals(family))
            throw new IllegalArgumentException("仅支持蓝桥杯、XCPC 或天梯赛成绩表");
        this.family = family;
        this.fallback = fallback;
    }

    public static List<IncomingResult> parse(String family, String filename, byte[] file, LocalDate date) throws IOException {
        return parse(family, filename, file, date, new ArrayList<>());
    }

    static List<IncomingResult> parse(String family, String filename, byte[] file, LocalDate date,
                                      List<String> warnings) throws IOException {
        ResultTable table = new ResultTable(family, date);
        if (file == null || file.length == 0) throw new IllegalArgumentException("成绩文件不能为空");
        if (file.length > MAX_BYTES) throw new IllegalArgumentException("成绩文件不能超过 10 MB");
        String name = Objects.toString(filename, "").strip().toLowerCase(Locale.ROOT);
        if (family.equals("自动")) {
            String basename = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
            table.fileHint = table.familyInText(basename, false);
        }
        if (name.endsWith(".xlsx") || name.endsWith(".xls")) {
            table.excel(file);
            if (!table.skippedSheets.isEmpty()) {
                warnings.add(filename + " · 已跳过没有成绩表头的工作表：" + String.join("、", table.skippedSheets));
            }
        } else if (name.endsWith(".csv") || name.endsWith(".tsv")) {
            table.delimited(decode(file), name.endsWith(".tsv") ? '\t' : ',');
        } else {
            throw new IllegalArgumentException("请上传 CSV、TSV、XLS 或 XLSX 成绩表");
        }
        return List.copyOf(table.results);
    }

    private static String key(String value) {
        return SPACES.matcher(Normalizer.normalize(value, Normalizer.Form.NFKC)).replaceAll("").toUpperCase(Locale.ROOT);
    }

    private static final class RowError extends IllegalArgumentException {
        RowError(String sheet, int line, String reason) { super(sheet + "第" + line + "行：" + reason); }
    }

    private RowError error(String reason) {
        return new RowError(sheetPrefix, line, reason);
    }

    private static String decode(byte[] file) {
        boolean bom = file.length >= 3 && file[0] == (byte) 0xef && file[1] == (byte) 0xbb && file[2] == (byte) 0xbf;
        ByteBuffer body = ByteBuffer.wrap(file, bom ? 3 : 0, file.length - (bom ? 3 : 0));
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(body.duplicate()).toString();
        } catch (CharacterCodingException utf8Error) {
            if (!bom) {
                try {
                    return Charset.forName("GB18030").newDecoder().decode(body).toString();
                } catch (CharacterCodingException ignored) {
                    // Both supported encodings failed strict decoding.
                }
            }
            throw new IllegalArgumentException("第1行：无法读取文本编码，请另存为 UTF-8 或 GB18030");
        }
    }

    // Keep the first physical line of each record, including records with quoted line breaks.
    private void delimited(String text, char separator) {
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false, closed = false;
        int physical = 1;
        line = 1;
        for (int i = 0; i <= text.length(); i++) {
            boolean end = i == text.length();
            char c = end ? '\n' : text.charAt(i);
            if (c == '\0') throw error("含有无效字符，请检查文件编码");
            if (c == '\r') {
                if (i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                c = '\n';
            }
            if (quoted) {
                if (end) throw error("引号未闭合");
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                        closed = true;
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == separator || c == '\n') {
                if (row.size() >= MAX_COLS) throw error("列数不能超过 " + MAX_COLS);
                row.add(cell.toString().strip());
                cell.setLength(0);
                closed = false;
                if (c == '\n') {
                    accept(row);
                    row.clear();
                    line = physical + 1;
                }
            } else if (closed) {
                if (!Character.isWhitespace(c)) throw error("引号后只能有分隔符或换行");
            } else if (c == '"') {
                if (!cell.isEmpty()) throw error("字段内的双引号需要成对转义");
                quoted = true;
            } else {
                cell.append(c);
            }
            if (cell.length() > MAX_CHARS) throw error("单元格内容过长");
            if (c == '\n' && !end && ++physical > MAX_ROWS + 1 && i + 1 < text.length())
                throw error("最多支持 " + MAX_ROWS + " 行数据");
        }
    }

    // Limit total decompression before POI constructs its in-memory workbook.
    private void checkArchive(byte[] file) throws IOException {
        if (file[0] != 'P') return;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            byte[] buffer = new byte[8192];
            int total = 0, entries = 0;
            while (zip.getNextEntry() != null) {
                if (++entries > 1024) throw error("Excel 内部文件过多");
                int n;
                while ((n = zip.read(buffer)) != -1) {
                    total += n;
                    if (total > 32 * 1024 * 1024) throw error("Excel 解压后不能超过 32 MB，请拆分文件");
                }
            }
        }
    }

    private void excel(byte[] file) {
        line = 1;
        try {
            checkArchive(file);
            try (Workbook book = WorkbookFactory.create(new ByteArrayInputStream(file))) {
                if (book.getNumberOfSheets() == 0) throw error("Excel 中没有工作表");
                int visited = 0;
                boolean found = false;
                String fileFamily = fileHint;
                for (int i = 0; i < book.getNumberOfSheets(); i++) {
                    if (book.isSheetHidden(i) || book.isSheetVeryHidden(i)) continue;
                    Sheet sheet = book.getSheetAt(i);
                    sheetPrefix = book.getNumberOfSheets() > 1 ? sheet.getSheetName() + " · " : "";
                    columns.clear();
                    String sheetFamily = familyInText(sheet.getSheetName(), false);
                    fileHint = sheetFamily.isEmpty() ? fileFamily : sheetFamily;
                    for (Row row : sheet) {
                        line = row.getRowNum() + 1;
                        if (++visited > MAX_ROWS + book.getNumberOfSheets() || line > MAX_ROWS + 1)
                            throw error("工作簿最多支持 " + MAX_ROWS + " 行数据");
                        // Skip title rows and unrelated sheets without evaluating formulas.
                        if (columns.isEmpty() && !hasEventHeader(row)) continue;
                        if (row.getLastCellNum() > MAX_COLS) throw error("列数不能超过 " + MAX_COLS);
                        accept(values(row));
                    }
                    if (!columns.isEmpty()) found = true;
                    else if (sheet.getPhysicalNumberOfRows() > 0) skippedSheets.add(sheet.getSheetName());
                }
                if (!found) throw error("可见工作表中没有找到带“赛事全称”的成绩表头");
            }
        } catch (RowError e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw error("无法读取 Excel，请确认文件完整、未加密，且为有效的 XLS 或 XLSX 文件");
        }
    }

    private static boolean hasEventHeader(Row row) {
        boolean event = false;
        boolean results = false;
        for (Cell cell : row) {
            if (cell.getCellType() != CellType.STRING) continue;
            String text = cell.getStringCellValue();
            if (text.length() > MAX_CHARS) continue;
            Field field = column(text);
            if (field == Field.EVENT) event = true;
            if (field == Field.NAME || field == Field.MEMBERS_LIST || field == Field.TEAM
                    || field == Field.AWARD || field == Field.RANK || field == Field.OFFICIAL_RANK
                    || field == Field.SCORE || field == Field.SOLVED) results = true;
        }
        return event && results;
    }

    private List<String> values(Row row) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < row.getLastCellNum(); i++) {
            Cell cell = row.getCell(i);
            String value = cell == null ? "" : switch (cell.getCellType()) {
                case BLANK, _NONE -> "";
                case ERROR -> throw error("第" + (i + 1) + "列含有错误值");
                case FORMULA -> throw error("请将第" + (i + 1) + "列的公式粘贴为值");
                case BOOLEAN -> Boolean.toString(cell.getBooleanCellValue());
                case STRING -> cell.getStringCellValue().strip();
                case NUMERIC -> {
                    double number = cell.getNumericCellValue();
                    if (columns.getOrDefault(Field.DATE, -1) == i &&
                            (DateUtil.isCellDateFormatted(cell) || (number >= 10_000 && number < 100_000)))
                        yield cell.getLocalDateTimeCellValue().toLocalDate().toString();
                    yield BigDecimal.valueOf(number).stripTrailingZeros().toPlainString();
                }
            };
            if (value.length() > MAX_CHARS) throw error("单元格内容过长");
            values.add(value);
        }
        return values;
    }

    private static Field column(String label) {
        return HEADERS.get(key(label).replace("\ufeff", "").replaceFirst("(\\((必填|选填|可选)\\)|[*])$", ""));
    }

    private void header(List<String> row) {
        headerWidth = row.size();
        headerLine = line;
        for (int i = 0; i < row.size(); i++) {
            Field field = column(row.get(i));
            if (field != null && columns.putIfAbsent(field, i) != null)
                throw error("表头重复：" + field.label);
        }
        requireColumn(Field.EVENT);
        if (!family.equals("自动")) validateColumns(family);
    }

    private void validateColumns(String category) {
        if (category.equals("XCPC")) {
            requireColumn(Field.TEAM);
        } else {
            if (!columns.containsKey(Field.MEMBERS_LIST)) requireColumn(Field.NAME);
            requireColumn(Field.AWARD);
        }
    }

    private void requireColumn(Field field) {
        if (!columns.containsKey(field)) throw new RowError(sheetPrefix, headerLine, "缺少“" + field.label + "”列，请使用对应赛事模板");
    }

    private String familyInText(String raw, boolean data) {
        String text = key(raw);
        boolean lanqiao = text.contains("蓝桥杯") || text.contains("LANQIAO") || text.contains("全国软件和信息技术专业人才大赛");
        boolean gplt = text.contains("天梯赛") || text.contains("GPLT");
        boolean xcpc = text.contains("ICPC") || text.contains("CCPC") || text.contains("XCPC")
                || text.contains("国际大学生程序设计竞赛") || text.contains("中国大学生程序设计竞赛");
        if ((lanqiao && gplt) || (xcpc && (lanqiao || gplt))) {
            if (data) throw error("同一行出现多个赛种，请核对赛事全称和赛事类别");
            return "";
        }
        if (lanqiao) return "蓝桥杯";
        if (gplt) return "天梯赛";
        return xcpc ? "XCPC" : "";
    }

    // Each row must stand on its own, even when different competitions share one sheet.
    private String identifyFamily(String event, String declared, String division, String award) {
        String found = familyInText(event, true);
        String category = familyInText(declared, true);
        if (!category.isEmpty() && !found.isEmpty() && !category.equals(found))
            throw error("赛事类别和赛事全称不一致");
        if (found.isEmpty()) found = category;
        if (found.isEmpty()) {
            if (Set.of("个人", "个人奖", "全国个人奖", "个人赛", "INDIVIDUAL").contains(division)
                    || award.startsWith("全国个人") || award.startsWith("国家级个人") || award.startsWith("个人"))
                found = "天梯赛";
            else if (!division.isEmpty() && !normalizeGroup(division).isEmpty())
                found = "蓝桥杯";
            else if (columns.containsKey(Field.TEAM) && (columns.containsKey(Field.SOLVED)
                    || columns.containsKey(Field.PENALTY) || columns.containsKey(Field.STARRED)
                    || columns.containsKey(Field.OFFICIAL_RANK) || Set.of("金牌", "银牌", "铜牌", "优胜奖").contains(award)))
                found = "XCPC";
        }
        if (family.equals("自动")) {
            if (found.isEmpty()) found = fileHint;
            if (found.isEmpty()) throw error("无法自动识别赛种，请在赛事全称中注明赛种，或选择蓝桥杯、XCPC 或天梯赛");
            validateColumns(found);
            return found;
        }
        if (!found.isEmpty() && !family.equals(found))
            throw error("本行属于" + found + "，与当前赛种" + family + "不一致。混合名单请选择自动");
        return family;
    }

    private String value(List<String> row, Field field) {
        int index = columns.getOrDefault(field, -1);
        return index < 0 || index >= row.size() ? "" : row.get(index);
    }

    private void accept(List<String> row) {
        if (row.stream().allMatch(String::isEmpty)) return;
        if (columns.isEmpty()) {
            header(row);
            return;
        }
        if (columns.containsKey(Field.SCHOOL) && !SCHOOL_NAME.equals(value(row, Field.SCHOOL))) return;
        for (int i = headerWidth; i < row.size(); i++) {
            if (!row.get(i).isEmpty()) throw error("数据超过表头列数，含逗号的 CSV 字段请用双引号括起");
        }
        for (int i : columns.values()) {
            if (i < row.size() && row.get(i).startsWith("=")) throw error("第" + (i + 1) + "列不能填写公式");
        }
        String event = value(row, Field.EVENT);
        String stage = key(value(row, Field.STAGE));
        String division = key(value(row, Field.DIVISION));
        String award = key(value(row, Field.AWARD));
        String location = sheetPrefix + "第" + line + "行";
        String category = identifyFamily(event, value(row, Field.FAMILY), division, award);

        if (category.equals("XCPC")) {
            stage = xcpcStage(stage, event);
            results.add(new IncomingResult(xcpcFamily(value(row, Field.FAMILY), event), event, date(row, event, category, stage),
                    stage, "", value(row, Field.TEAM), members(row), medal(award),
                    starred(value(row, Field.STARRED)), integer(row, Field.RANK), integer(row, Field.OFFICIAL_RANK),
                    integer(row, Field.SOLVED), integer(row, Field.PENALTY), integer(row, Field.SCORE), "", location));
            return;
        }
        award = expandGrade(award);
        if (category.equals("天梯赛")) {
            if (Set.of("省赛", "省级", "省级赛", "省部级", "省奖", "PROVINCIAL").contains(stage)
                    || Set.of("团队奖", "团体奖", "团体", "团队", "高校奖", "高校", "学校奖").contains(division)
                    || award.matches(".*(省级|省赛|省奖|团体|团队|高校|学校奖).*")
                    || key(event).matches(".*(省级|省赛|省奖|团体奖|团队奖|高校奖|学校奖|团体排名|团队排名|团体等级奖|团队等级奖).*")) return;
            if (!stage.isEmpty() && !"national".equals(individualStage(stage)))
                throw error("天梯赛仅支持全国个人奖");
            if (!Set.of("", "个人", "个人奖", "个人赛", "全国个人奖", "INDIVIDUAL").contains(division))
                throw error("天梯赛组别请填写个人奖");
            stage = "national";
            division = "个人奖";
        } else {
            stage = lanqiaoStage(stage, event, award);
            String fullGroup = key(event);
            var group = EVENT_GROUP.matcher(fullGroup);
            String fromTitle = group.find() ? normalizeGroup(group.group(1)) : "";
            if (group.find()) throw error("赛事全称包含多个组别，请核对");
            division = lanqiaoDivision(division.isEmpty() ? fromTitle : division);
            if (!fromTitle.isEmpty() && !fromTitle.equals(division)) throw error("赛事全称与组别不一致");
            String subject = value(row, Field.SUBJECT);
            if (!subject.isBlank() && !event.isBlank()) {
                if (subject.length() > 32) throw error("科目名称过长");
                String named = softwareLanguage(fullGroup);
                String listed = softwareLanguage(key(subject));
                if (!named.isEmpty() && !listed.isEmpty() && !named.equals(listed))
                    throw error("赛事全称与科目不一致");
                if (!fullGroup.contains(key(subject)) && (named.isEmpty() || !named.equals(listed))) {
                    String display = division.matches("[ABC]组") ? "大学" + division : division;
                    var suffix = GROUP_SUFFIX.matcher(event);
                    if (suffix.find()) event = event.substring(0, suffix.start()) + "（" + subject + "，" + display + "）";
                    else event += "（" + subject + (fromTitle.isEmpty() ? "，" + display : "") + "）";
                }
            }
        }
        List<String> people = members(row);
        if (people.size() != 1) throw error("个人成绩每行请填写一名选手");
        results.add(new IncomingResult(category, event, date(row, event, category, stage), stage, division, "", people,
                individualAward(category, award), false, null, null, null, null, integer(row, Field.SCORE), "", location));
    }

    private List<String> members(List<String> row) {
        List<String> people = new ArrayList<>();
        for (Field field : List.of(Field.NAME, Field.MEMBERS_LIST, Field.CAPTAIN, Field.MEMBER1, Field.MEMBER2, Field.MEMBER3)) {
            String value = value(row, field);
            if (value.isEmpty()) continue;
            for (String part : MEMBERS.split(value)) {
                if (!part.isBlank()) people.add(part.strip());
            }
        }
        return people;
    }

    private LocalDate date(List<String> row, String event, String category, String stage) {
        String raw = key(value(row, Field.DATE));
        if (raw.isEmpty()) {
            try {
                LocalDate fromTitle = OfficialLists.dateForTable(category, event, stage);
                return fromTitle != null ? fromTitle : fallback;
            } catch (IllegalArgumentException e) {
                throw error(e.getMessage());
            }
        }
        var match = DATE_TEXT.matcher(raw);
        try {
            if (match.matches())
                return LocalDate.of(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)), Integer.parseInt(match.group(3)));
            if (raw.matches("[0-9]{8}"))
                return LocalDate.parse(raw, java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
        } catch (DateTimeException ignored) {
            // Report both malformed dates and impossible calendar dates against the input line.
        }
        throw error("比赛日期无效，请填写年-月-日");
    }

    private Integer integer(List<String> row, Field field) {
        String raw = value(row, field);
        if (raw.isEmpty()) return null;
        boolean rank = field == Field.RANK || field == Field.OFFICIAL_RANK;
        try {
            int number = Integer.parseInt(raw.replaceFirst("\\.0+$", ""));
            if (rank ? number > 0 : number >= 0) return number;
        } catch (NumberFormatException ignored) {
            // Overflow, fractions and non-numeric values have the same user-facing message.
        }
        throw error(field.label + (rank ? "应为正整数" : "应为非负整数"));
    }

    private String xcpcFamily(String given, String event) {
        String type = key(given);
        String title = key(event);
        boolean icpc = title.contains("ICPC") || title.contains("国际大学生程序设计竞赛");
        boolean ccpc = title.contains("CCPC") || title.contains("中国大学生程序设计竞赛");
        if (icpc && ccpc) throw error("赛事全称同时包含 ICPC 和 CCPC");
        if (type.isEmpty() || type.equals("XCPC")) {
            if (icpc || ccpc) return icpc ? "ICPC" : "CCPC";
        } else if (type.equals("ICPC") || type.equals("CCPC")) {
            if ((icpc && !type.equals("ICPC")) || (ccpc && !type.equals("CCPC")))
                throw error("赛事类别和赛事全称不一致");
            return type;
        }
        throw error("请在赛事类别或赛事全称中明确填写 ICPC 或 CCPC");
    }

    private String xcpcStage(String stage, String event) {
        String title = key(event);
        String detected="";
        if (title.contains("预选赛") || title.contains("网络赛") || title.contains("PRELIMINARY")) detected="preliminary";
        else if (title.contains("邀请赛") || title.contains("INVITATIONAL")) detected="invitational";
        else if (title.contains("市赛")) detected="city";
        else if (title.contains("总决赛") || title.contains("FINAL")) detected="final";
        else if (title.contains("区域赛") || title.contains("REGIONAL")) detected="regional";
        if (stage.isEmpty() && !detected.isEmpty()) return detected;
        String result = switch (stage) {
            case "区域赛", "亚洲区区域赛", "亚洲区域赛", "分站赛", "REGIONAL", "REGIONALS" -> "regional";
            case "总决赛", "全国总决赛", "决赛", "亚洲区决赛", "亚洲总决赛", "世界总决赛", "FINAL", "FINALS" -> "final";
            case "邀请赛", "邀请", "INVITATIONAL", "INVITE" -> "invitational";
            case "市赛", "市级赛", "CITY" -> "city";
            case "预选赛", "网络赛", "网络预选赛", "线上预选赛", "初赛", "PRELIMINARY" -> "preliminary";
            default -> throw error("XCPC 阶段请填写区域赛、总决赛、邀请赛、市赛或预选赛");
        };
        if (!detected.isEmpty() && !detected.equals(result)) throw error("赛事全称与比赛阶段不一致");
        return result;
    }

    private String medal(String award) {
        try { return normalizeMedal(award); }
        catch (IllegalArgumentException ex) { throw error(ex.getMessage()); }
    }

    static String normalizeMedal(String award) {
        return switch (key(award)) {
            case "", "-", "无", "无奖", "未获奖", "打铁", "NONE" -> "";
            case "金", "金牌", "金奖", "GOLD", "GOLDMEDAL" -> "金牌";
            case "银", "银牌", "银奖", "SILVER", "SILVERMEDAL" -> "银牌";
            case "铜", "铜牌", "铜奖", "BRONZE", "BRONZEMEDAL" -> "铜牌";
            case "优胜奖", "优胜", "HONORABLEMENTION", "HONOURABLEMENTION", "HONORABLE", "HM" -> "优胜奖";
            default -> throw new IllegalArgumentException("XCPC 奖项请填写金牌、银牌、铜牌或优胜奖，无奖留空");
        };
    }

    private boolean starred(String raw) {
        return switch (key(raw)) {
            case "是", "打星", "打星队", "1", "TRUE", "Y", "YES", "*", "★" -> true;
            case "", "否", "不打星", "正式", "正式队", "0", "FALSE", "N", "NO" -> false;
            default -> throw error("打星请填写是或否");
        };
    }

    private String individualStage(String stage) {
        return switch (stage) {
            case "省赛", "省级", "省级赛", "省奖", "省部级", "省级选拔赛", "PROVINCIAL" -> "provincial";
            case "国赛", "全国", "全国赛", "国家级", "全国级", "全国总决赛", "全国决赛", "国奖", "总决赛", "NATIONAL" -> "national";
            default -> throw error("阶段请填写省赛或国赛");
        };
    }

    private String lanqiaoStage(String stage, String event, String award) {
        String prefix = award.replaceFirst("(特|一|二|三)等奖$|优秀奖$", "");
        String title = key(event);
        String detected = title.contains("省赛") || title.contains("省级赛") ? "省赛" :
                title.contains("全国总决赛") || title.contains("全国决赛") || title.contains("国赛") ? "国赛" : "";
        if (stage.isEmpty()) stage = !prefix.isEmpty() && !prefix.equals(award) ? prefix : detected;
        String result = individualStage(stage);
        if (!detected.isEmpty() && !result.equals(individualStage(detected))) throw error("赛事全称与比赛阶段不一致");
        if (!prefix.isEmpty() && !prefix.equals(award) && !result.equals(individualStage(prefix)))
            throw error("奖项与比赛阶段不一致");
        return result;
    }

    private static final Pattern EVENT_GROUP = Pattern.compile("(?<![A-Z])(?:大学|本科)?([ABC]组|研究生组)");
    private static final Pattern SHORT_GRADE = Pattern.compile("^(个人)?([国省])([一二三])(?:等奖)?$");

    private static String expandGrade(String award) {
        var match = SHORT_GRADE.matcher(award);
        if (!match.matches()) return award;
        return ("国".equals(match.group(2)) ? "全国" : "省赛")
                + Objects.toString(match.group(1), "") + match.group(3) + "等奖";
    }

    private String lanqiaoDivision(String division) {
        String result = normalizeGroup(division);
        if (result.isEmpty()) throw error("蓝桥杯组别请明确填写 A组、B组、C组、研究生组或其他组别");
        return result;
    }

    private static final Pattern LANGUAGE = Pattern.compile("C\\+\\+|JAVA|PYTHON|WEB");
    private static final Pattern GROUP_SUFFIX = Pattern.compile("[（(](?:大学|本科)?(?:[ABCabc]组|研究生组)[）)]$");

    private static String softwareLanguage(String value) {
        var language = LANGUAGE.matcher(value);
        return language.find() ? language.group() : "";
    }

    private static String normalizeGroup(String division) {
        String group = division.replaceFirst("^(JAVA|C/C\\+\\+|C\\+\\+|PYTHON|WEB)?(程序设计|软件开发|软件类)?(大学|本科)?", "");
        return switch (group) {
            case "A", "A组", "A类" -> "A组";
            case "B", "B组", "B类" -> "B组";
            case "C", "C组", "C类" -> "C组";
            case "研究生", "研究生组" -> "研究生组";
            case "其他组别", "其他组" -> "其他组别";
            default -> "";
        };
    }

    private String individualAward(String category, String award) {
        String grade = award.replaceFirst(category.equals("天梯赛") ? "^(全国|国家级)?(个人)?" :
                "^(省赛|省级|国赛|全国总决赛|全国决赛|全国|国家级)", "");
        return switch (grade) {
            case "特等奖", "一等奖", "二等奖", "三等奖", "优秀奖" -> grade;
            default -> throw error("个人奖项请填写特等奖、一等奖、二等奖、三等奖或优秀奖");
        };
    }

    public static byte[] template(String family) throws IOException {
        if ("自动".equals(family)) throw new IllegalArgumentException("请先选择要下载的赛种模板");
        ResultTable table = new ResultTable(family, null);
        List<Field> fields = family.equals("XCPC")
                ? List.of(Field.EVENT, Field.DATE, Field.SCHOOL, Field.FAMILY, Field.STAGE, Field.TEAM,
                    Field.MEMBERS_LIST, Field.AWARD, Field.RANK, Field.OFFICIAL_RANK, Field.SOLVED, Field.PENALTY, Field.STARRED)
                : List.of(Field.EVENT, Field.DATE, Field.SCHOOL, Field.STAGE, Field.DIVISION, Field.NAME, Field.AWARD, Field.SCORE);
        try (Workbook book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet(family + "成绩");
            sheet.createFreezePane(0, 1);
            Row header = sheet.createRow(0);
            header.setHeightInPoints(28);
            Font font = book.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            CellStyle style = book.createCellStyle();
            style.setFont(font);
            style.setAlignment(HorizontalAlignment.CENTER);
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            style.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Drawing<?> notes = sheet.createDrawingPatriarch();
            CreationHelper helper = book.getCreationHelper();
            for (int i = 0; i < fields.size(); i++) {
                Field field = fields.get(i);
                Cell cell = header.createCell(i);
                cell.setCellValue(field.label);
                cell.setCellStyle(style);
                int width = switch (field) {
                    case EVENT -> 48;
                    case SCHOOL, MEMBERS_LIST, TEAM -> 24;
                    default -> 16;
                };
                sheet.setColumnWidth(i, width * 256);
                ClientAnchor anchor = helper.createClientAnchor();
                anchor.setCol1(i + 1);
                anchor.setCol2(i + 4);
                anchor.setRow1(1);
                anchor.setRow2(6);
                Comment note = notes.createCellComment(anchor);
                note.setAuthor("填写说明");
                note.setString(helper.createRichTextString(table.hint(field)));
                cell.setCellComment(note);
            }
            book.write(out);
            return out.toByteArray();
        }
    }

    private String hint(Field field) {
        return switch (field) {
            case EVENT -> "填写完整赛事名称，每行一条成绩。读取所有可见成绩工作表，公式请粘贴为值。";
            case DATE -> "填写实际日期（年-月-日）。留空时使用导入时指定的日期。";
            case SCHOOL -> "保留本列时仅导入学校为“" + SCHOOL_NAME + "”的行。若全表均为本校，可删除整列。";
            case FAMILY -> "填写 ICPC 或 CCPC。赛事全称中已明确时可留空。";
            case STAGE -> switch (family) {
                case "XCPC" -> "区域赛、总决赛、邀请赛、市赛或预选赛。";
                case "蓝桥杯" -> "省赛或国赛。";
                default -> "仅支持全国个人奖，填写国赛或留空。";
            };
            case DIVISION -> family.equals("天梯赛") ? "填写个人奖或留空。"
                    : "填写 A组、B组、C组、研究生组或其他组别。";
            case TEAM -> "填写队伍名称，每队一行。";
            case MEMBERS_LIST -> "多人用顿号、逗号、分号或换行分隔。名单未知时留空。";
            case NAME -> "每行填写一位选手的姓名。";
            case AWARD -> family.equals("XCPC") ? "金牌、银牌、铜牌或优胜奖。无奖留空。"
                    : "填写特等奖、一等奖、二等奖、三等奖或优秀奖。";
            case RANK, OFFICIAL_RANK -> "填写正整数，未知时留空。";
            case STARRED -> "填写是或否。空白按否处理。";
            default -> "填写非负整数，未知时留空。";
        };
    }
}
