package com.cwnupaa.backend.service.competitionimport;

import javax.xml.stream.XMLStreamException;
import java.io.IOException;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Official Lanqiao software prize lists and GPLT individual results for this school. */
public final class OfficialLists {
    private static final String SCHOOL = "北京电子科技学院";
    private static final String LANQIAO = "蓝桥杯";
    private static final String GPLT = "天梯赛";
    private static final Pattern SPACE = Pattern.compile("[\\s\\p{Z}\\p{Co}]+");
    private static final Pattern GRADE = Pattern.compile("(?:[特一二三]等奖|优秀奖|优胜奖|鼓励奖|金奖|银奖|铜奖)");
    private static final Pattern PERSONAL_AWARD = Pattern.compile("^(?:全国)?个人(" + GRADE.pattern() + ")(?:\\(共?\\d+[人名]?\\))?$");
    private static final Pattern PERSONAL_ROW = Pattern.compile(
            "^([^，,]{1,40})[，,]\\s*(?:成绩|得分|分数)\\s*[:：]\\s*(\\d{1,4})\\s*分?[，,]\\s*"
                    + "(.{1,100}?)(?:\\s+[-—－]\\s+(.{1,150}))?$");
    private static final Pattern EDITION = Pattern.compile("第([一二三四五六七八九十〇零\\d]{1,5})届");
    private static final Pattern DATE = Pattern.compile("(20\\d{2})[年./-](\\d{1,2})[月./-](\\d{1,2})日?(?!\\d)");
    private static final Pattern CATEGORY = Pattern.compile("类别(II|I|2|1)(?![I\\d])", Pattern.CASE_INSENSITIVE);
    // In the official per-province and per-subject PDFs the project and group
    // share one column. PDFBox can put tabs around every Latin word/letter.
    private static final Pattern SOFTWARE_RESULT = Pattern.compile(
            "^(.{1,32}?)(大学[ABC]组|研究生组|职业院校组|大学组|[ABC]组)(" + GRADE.pattern() + ")(?:是|否)?$",
            Pattern.CASE_INSENSITIVE);

    private OfficialLists() {}

    public static final class ScanRequiredException extends IllegalArgumentException {
        public ScanRequiredException() {
            super("名单 PDF 含无法提取文字的页面，请启用离线文字识别或上传完整文字版名单");
        }
    }

    public static List<IncomingResult> parse(String family, String filename, byte[] file, LocalDate date)
            throws IOException {
        if (file == null || file.length == 0) {
            throw new IllegalArgumentException("请上传非空的官方获奖名单");
        }
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        boolean docx = name.endsWith(".docx");
        List<String> text;
        try {
            if (name.endsWith(".pdf")) {
                text = OfficialFileText.pdf(file);
            } else if (docx && (GPLT.equals(family) || "自动".equals(family))) {
                text = OfficialFileText.docx(file);
            } else {
                throw new IllegalArgumentException("蓝桥杯名单请上传 PDF，天梯赛名单请上传 DOCX 或 PDF");
            }
        } catch (IOException | XMLStreamException ex) {
            throw new IllegalArgumentException("无法读取官方名单，请检查文件格式、加密状态及文件是否完整", ex);
        }
        if ("自动".equals(family)) {
            String heading = compact(String.join("", text.stream().limit(8).map(line ->
                    line.substring(0, Math.min(1200, line.length()))).toList()));
            family = docx || heading.contains("天梯赛") || compact(filename).contains("天梯赛") ? GPLT : LANQIAO;
        }
        return read(family, filename, text, date, docx, null);
    }

    /** One string per page. OCR rows use tabs between cells, including empty cells. */
    public static List<IncomingResult> parseRecognized(String family, String filename,
                                                       List<String> pages, LocalDate date) {
        return read(family, filename, pages, date, false, null);
    }

    public static List<IncomingResult> parseRecognized(String family, String filename, List<String> pages,
                                                       LocalDate date, List<String> warnings) {
        return read(family, filename, pages, date, false, warnings);
    }

    private static List<IncomingResult> read(String family, String filename, List<String> text,
                                              LocalDate date, boolean paragraphs, List<String> warnings) {
        if (!LANQIAO.equals(family) && !GPLT.equals(family)) {
            throw new IllegalArgumentException("官方名单仅支持蓝桥杯和天梯赛");
        }
        if (text == null || text.isEmpty() || (!paragraphs && text.size() > OfficialFileText.MAX_PAGES)) {
            throw new IllegalArgumentException("未能读取名单或页数过多");
        }
        StringBuilder heading = new StringBuilder();
        for (String page : text) {
            if (page == null) continue;
            page.lines().limit(6).filter(line -> !line.contains("入围国赛") && !line.contains(SCHOOL))
                    .forEach(line -> heading.append(line, 0, Math.min(line.length(), 250)).append('\n'));
            if (!paragraphs || heading.length() >= 800) break;
        }
        var rows = new Rows(Event.from(family, heading.toString(), filename, date), warnings);
        long length = 0;
        int total = 0;
        for (int i = 0; i < text.size(); i++) {
            String page = text.get(i);
            if (page == null) continue;
            length += page.length();
            OfficialFileText.checkSize(length);
            String row = "第 " + (i + 1) + (paragraphs ? " 段" : " 页");
            int lineNumber = 0;
            var lines = page.lines().iterator();
            while (lines.hasNext()) {
                String line = lines.next();
                lineNumber++;
                if (++total > OfficialFileText.MAX_LINES) {
                    throw new IllegalArgumentException("名单行数过多，请分批上传");
                }
                if (line.isBlank()) continue;
                if (line.length() > 4096) {
                    // Long introductory paragraphs are not result rows.
                    if (!compact(line).contains(SCHOOL)) continue;
                    throw new IllegalArgumentException(row + "名单行过长，请检查文件格式");
                }
                rows.accept(line, row, lineNumber);
            }
        }
        if (!rows.foundList) {
            throw new IllegalArgumentException("未识别到" + family + "获奖名单，请检查赛事类型及文件内容");
        }
        return rows.results;
    }

    // Table headings and individual prize sections may run across several pages.
    private static final class Rows {
        private final Event event;
        private final List<String> warnings;
        private final List<IncomingResult> results = new ArrayList<>();
        private Columns columns;
        private String personalAward;
        private boolean foundList;

        Rows(Event event, List<String> warnings) {
            this.event = event;
            this.warnings = warnings;
        }

        void accept(String line, String row, int lineNumber) {
            if (GPLT.equals(event.family) && readPersonal(line, row, lineNumber)) return;
            String[] cells = cells(line);
            Columns header = Columns.header(cells);
            if (header != null) {
                columns = header;
                foundList = true;
                return;
            }
            Columns layout = columns;
            if (layout == null && LANQIAO.equals(event.family) && cells.length >= 8) {
                layout = Columns.SOFTWARE;
            }
            if (layout == null) return;
            String school = cell(cells, layout.school);
            if (!SCHOOL.equals(school)) {
                if (school.isEmpty() && cells.length >= 8 && LANQIAO.equals(event.family)) {
                    problem(row, lineNumber, "学校名称无法识别");
                }
                if (layout == Columns.SOFTWARE && validGrade(cell(cells, layout.grade))) foundList = true;
                return;
            }
            foundList = true;
            String member = cell(cells, layout.name);
            String grade = cell(cells, layout.grade);
            if (!validName(member)) {
                problem(row, lineNumber, "姓名无法识别");
            } else if (GPLT.equals(event.family)) {
                if (grade.isBlank()) grade = personalAward;
                else grade = grade.replaceFirst("^(?:全国)?个人", "");
                String score = cell(cells, layout.score).replaceFirst("分$", "");
                if (validGrade(grade) && score.matches("\\d{1,4}")) {
                    results.add(event.individual(member, cell(cells, layout.team), grade, Integer.parseInt(score), row));
                } else {
                    problem(row, lineNumber, "个人奖成绩或奖项无法识别");
                }
            } else {
                String subject = cell(cells, layout.subject);
                String group = cell(cells, layout.division);
                if (layout.division < 0 && layout.subject == layout.name + 1
                        && layout.grade == layout.subject + 1 && layout.subject < cells.length) {
                    var joined = SOFTWARE_RESULT.matcher(String.join("", Arrays.copyOfRange(cells, layout.subject, cells.length)));
                    if (joined.matches()) {
                        subject = joined.group(1);
                        group = joined.group(2);
                        grade = joined.group(3);
                    }
                }
                if (subject.isEmpty() || subject.length() > 32) {
                    problem(row, lineNumber, "科目无法识别");
                } else if (!group.endsWith("组") || group.length() > 20) {
                    problem(row, lineNumber, "组别无法识别");
                } else if (!validGrade(grade)) {
                    problem(row, lineNumber, "奖项无法识别");
                } else {
                    results.add(event.software(member, subject, group, grade, row));
                }
            }
        }

        private boolean readPersonal(String line, String row, int lineNumber) {
            String compact = compact(line);
            Matcher award = PERSONAL_AWARD.matcher(compact);
            if (award.matches()) {
                personalAward = award.group(1);
                foundList = true;
                return true;
            }
            if (compact.startsWith("全国团队") || compact.startsWith("全国高校")) {
                personalAward = null;
                columns = null;
                return true;
            }
            if (personalAward == null) return false;
            Matcher person = PERSONAL_ROW.matcher(Normalizer.normalize(line.strip(), Normalizer.Form.NFKC));
            if (!person.matches()) {
                if (compact.contains("来自" + SCHOOL) && compact.contains("成绩")) {
                    problem(row, lineNumber, "个人奖记录格式无法识别");
                    return true;
                }
                return false;
            }
            if (isSchool(person.group(3))) {
                String member = compact(person.group(1));
                if (validName(member)) {
                    String team = person.group(4) == null ? "" : person.group(4).strip();
                    results.add(event.individual(member, team, personalAward, Integer.parseInt(person.group(2)), row));
                } else {
                    problem(row, lineNumber, "姓名无法识别");
                }
            }
            return true;
        }

        private void problem(String row, int line, String reason) {
            String message = row + (row.endsWith("页") ? "第 " + line + " 行" : "") + "，" + reason;
            if (warnings == null) throw new IllegalArgumentException(message);
            warnings.add(message);
        }
    }

    private static boolean validName(String value) {
        return value.length() <= 40 && value.matches("[\\p{L}][\\p{L}·•.]+");
    }

    private static boolean isSchool(String school) {
        String value = compact(school);
        return SCHOOL.equals(value) || ("来自" + SCHOOL).equals(value);
    }

    private static String[] cells(String line) {
        String[] cells = line.contains("\t") ? line.split("\t", -1) : SPACE.split(line.strip());
        Arrays.setAll(cells, i -> compact(cells[i]));
        return cells;
    }

    private static String compact(String value) {
        // Subsetted CJK fonts can expose Kangxi radicals instead of the corresponding Han characters.
        return Normalizer.normalize(SPACE.matcher(value).replaceAll(""), Normalizer.Form.NFKC);
    }

    private static String cell(String[] cells, int index) {
        return index < 0 || index >= cells.length ? "" : cells[index];
    }

    private static boolean validGrade(String award) {
        return award != null && GRADE.matcher(award).matches();
    }

    static boolean hasResultText(String page) {
        String text = compact(page);
        return GRADE.matcher(text).find() || text.contains("成绩:") || text.contains("得分:");
    }

    private record Columns(int school, int name, int grade, int subject, int division, int team, int score) {
        static final Columns SOFTWARE = new Columns(1, 3, 7, 5, 6, -1, -1);

        static Columns header(String[] cells) {
            int school = index(cells, "学校名称", "学校", "院校名称", "院校", "所在学校", "高校名称");
            if (school < 0) return null;
            int name = index(cells, "姓名", "考生姓名", "选手姓名", "学生姓名");
            if (name < 0) return null;
            return new Columns(school, name, index(cells, "奖项", "奖等", "获奖等级", "奖项等级", "获奖奖项"),
                    index(cells, "科目名称", "科目", "竞赛科目", "赛项", "比赛科目"),
                    index(cells, "组别名称", "组别", "参赛组别"),
                    index(cells, "队名", "队伍名称", "团队名称"), index(cells, "成绩", "得分", "分数"));
        }

        private static int index(String[] cells, String... aliases) {
            for (int i = 0; i < cells.length; i++) {
                for (String alias : aliases) if (alias.equals(cells[i])) return i;
            }
            return -1;
        }
    }

    private record Event(String family, String title, LocalDate date, String stage, String category) {
        static Event from(String family, String heading, String filename, LocalDate fallback) {
            String content = compact(heading);
            String name = filename == null ? "" : compact(filename);
            String label = content + " " + name;
            Matcher edition = EDITION.matcher(label);
            String prefix = edition.find() ? "第" + chineseNumber(edition.group(1)) + "届" : "";
            LocalDate date = extractDate(content);
            if (GPLT.equals(family)) {
                if (label.contains("省赛") || label.contains("省奖") || label.contains("省级奖")
                        || label.contains("省级个人") || label.contains("省级获奖")) {
                    throw new IllegalArgumentException("天梯赛官方名单仅支持全国总决赛个人奖，请上传全国获奖名单");
                }
                String title = prefix + "“中国高校计算机大赛-团体程序设计天梯赛”全国总决赛（个人奖）";
                if (date == null) date = knownDate(family, prefix, "national", "");
                return new Event(family, title, date != null ? date : fallback, "national", "");
            }
            boolean provincial = label.contains("省赛") || label.contains("省级") || label.contains("省选拔赛");
            if (provincial && (label.contains("总决赛") || label.contains("全国决赛") || label.contains("国赛"))) {
                throw new IllegalArgumentException("名单标题与文件名的省赛、国赛信息冲突，请核对原件");
            }
            if (!provincial && !label.contains("国赛") && !label.contains("总决赛") && !label.contains("全国决赛")) {
                throw new IllegalArgumentException("请在蓝桥杯名单标题或文件名中注明省赛或国赛");
            }
            boolean jingJinJi = provincial && (label.contains("京津冀")
                    || "第十六届".equals(prefix) && label.contains("北京赛区"));
            String category = "";
            // Roman numerals in the scanned heading can lose a stroke during recognition.
            Matcher candidate = CATEGORY.matcher(name + " " + content);
            if (provincial && candidate.find()) {
                String value = candidate.group(1);
                category = value.equalsIgnoreCase("II") || value.equals("2") ? "类别Ⅱ" : "类别Ⅰ";
            }
            boolean oldTitle = prefix.matches("第(?:[一二三四五六七八九]|十[一二三四五六]?)届")
                    || label.contains("全国软件和信息技术专业人才大赛");
            String title = prefix + (oldTitle ? "蓝桥杯全国软件和信息技术专业人才大赛" : "蓝桥杯全国大学生软件和信息技术大赛");
            title += provincial ? (jingJinJi ? "京津冀省赛" : "省赛") : "全国总决赛";
            if (date == null) date = knownDate(family, prefix, provincial ? "provincial" : "national",
                    jingJinJi ? "京津冀" : category);
            return new Event(family, title, date != null ? date : fallback,
                    provincial ? "provincial" : "national", category);
        }

        IncomingResult individual(String name, String team, String grade, int score, String row) {
            return new IncomingResult(family, title, date, stage, "个人奖", team, List.of(name), grade,
                    false, null, null, null, null, score, "", row);
        }

        IncomingResult software(String name, String subject, String group, String grade, String row) {
            subject = switch (subject.toLowerCase(Locale.ROOT)) {
                case "c/c++", "c/c++程序设计", "c++程序设计" -> "C/C++程序设计";
                case "java", "java软件开发" -> "Java软件开发";
                case "python", "python程序设计" -> "Python程序设计";
                default -> subject;
            };
            String division = group.toUpperCase(Locale.ROOT);
            if (division.matches("大学[A-Z]组")) division = division.substring(2);
            String displayGroup = division.matches("[A-Z]组") ? "大学" + division : division;
            String kind = category;
            LocalDate day = date;
            // The combined Beijing software list omits the two different days.
            // Restrict this mapping to the verified subjects of this edition.
            if (kind.isEmpty() && title.startsWith("第十七届") && stage.equals("provincial")) {
                kind = category17(subject);
                if (day == null) day = knownDate(family, "第十七届", stage, kind);
            }
            String detail = (kind.isEmpty() ? "" : kind + "，") + subject + "，" + displayGroup;
            return new IncomingResult(family, title + "（" + detail + "）", day, stage, division,
                    "", List.of(name), grade, false, null, null, null, null, null, "", row);
        }
    }

    private static String category17(String subject) {
        String value = compact(subject).toUpperCase(Locale.ROOT);
        if (value.contains("C++")) return "类别Ⅰ";
        if (value.contains("JAVA") || value.contains("PYTHON")) return "类别Ⅱ";
        return "";
    }

    // Use the same verified schedule for pasted tables, spreadsheets and official lists.
    static LocalDate dateForTable(String family, String title, String stage) {
        String label = compact(title);
        LocalDate explicit = extractDate(label);
        if (explicit != null) return explicit;
        Matcher edition = EDITION.matcher(label);
        if (!edition.find()) return null;
        String prefix = "第" + chineseNumber(edition.group(1)) + "届";
        if (edition.find()) return null;
        Matcher group = CATEGORY.matcher(label);
        String category = label.contains("京津冀") || label.contains("北京赛区") ? "京津冀" : "";
        if (group.find()) {
            String value = group.group(1);
            category = value.equalsIgnoreCase("II") || value.equals("2") ? "类别Ⅱ" : "类别Ⅰ";
            if (group.find()) return null;
        }
        if (LANQIAO.equals(family) && "第十七届".equals(prefix) && stage.equals("provincial")
                && (category.isEmpty() || category.equals("京津冀"))) category = category17(label);
        return knownDate(family, prefix, stage, category);
    }

    private static LocalDate knownDate(String family, String edition, String stage, String category) {
        if (GPLT.equals(family) && "第十一届".equals(edition)) return LocalDate.of(2026, 4, 18);
        if (!LANQIAO.equals(family)) return null;
        if ("第十六届".equals(edition)) {
            if ("national".equals(stage)) return LocalDate.of(2025, 6, 15);
            if ("京津冀".equals(category)) return LocalDate.of(2025, 4, 26);
        } else if ("第十七届".equals(edition)) {
            if ("national".equals(stage)) return LocalDate.of(2026, 6, 6);
            if ("类别Ⅰ".equals(category)) return LocalDate.of(2026, 4, 11);
            if ("类别Ⅱ".equals(category)) return LocalDate.of(2026, 4, 12);
        }
        return null;
    }

    private static LocalDate extractDate(String text) {
        Matcher match = DATE.matcher(text);
        if (!match.find()) return null;
        try {
            return LocalDate.of(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                    Integer.parseInt(match.group(3)));
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("名单中的比赛日期不正确");
        }
    }

    private static String chineseNumber(String value) {
        if (!value.matches("\\d{1,2}")) return value;
        int n = Integer.parseInt(value);
        String digits = "零一二三四五六七八九";
        if (n < 10) return String.valueOf(digits.charAt(n));
        return (n >= 20 ? String.valueOf(digits.charAt(n / 10)) : "") + "十"
                + (n % 10 == 0 ? "" : String.valueOf(digits.charAt(n % 10)));
    }
}
