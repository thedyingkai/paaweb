package com.cwnupaa.backend.service.competitionimport;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Import the public BESTI archive or replay an XCPCIO contest package. */
public final class XcpcSource {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(40).maxNumberLength(32).maxStringLength(65536).build())
            .build()).enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final ZoneId CHINA = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter CONTEST_TIME = DateTimeFormatter.ISO_DATE_TIME.withZone(CHINA);
    private static final Pattern CLOCK = Pattern.compile("(\\d{1,3}):([0-5]\\d):([0-5]\\d(?:\\.\\d{1,9})?)");
    private static final Set<String> STAGES = Set.of("regional", "final", "invitational", "city", "preliminary");
    private static final Pattern LOCATION = Pattern.compile(
            "^.*(?:区域赛|邀请赛|程序设计竞赛|总决赛)\\s*[（(]?([\\p{IsHan}]{2,7})(?:站|[）)])");
    private static final String SCHOOL = "北京电子科技学院";
    private static final String SCHOOL_EN = "Beijing Electronic Science and Technology Institute";

    private XcpcSource() {}

    public static List<IncomingResult> fetch(String url, LocalDate date) throws IOException {
        XcpcDownload files = new XcpcDownload(url);
        JsonNode config = files.config();
        requireFinished(config);
        Contest contest = contest(config, files.source(), date);
        JsonNode teams = files.teams();
        JsonNode orgs = config.path("organizations");
        if (orgs.has("url") || (orgs.isMissingNode() && needsOrganizations(teams))) {
            orgs = files.organizations();
        }
        return XcpcReplay.results(contest, config, teams, orgs, files.submissions());
    }

    public static List<IncomingResult> parse(byte[] json, LocalDate date) throws IOException {
        JsonNode root = readJson(json);
        if (root.isArray() || root.has("records")) {
            return archive(root.isArray() ? root : root.path("records"), date);
        }
        JsonNode config = first(root, "contest", "config", "config.json");
        JsonNode teams = first(root, "teams", "team", "team.json");
        JsonNode runs = first(root, "submissions", "run", "runs", "run.json");
        JsonNode orgs = first(root, "organizations", "organizations.json");
        return parseContest(config, teams, runs, orgs, sourceOf(root), date);
    }

    static List<IncomingResult> parseParts(Map<String,JsonNode> parts, LocalDate date) {
        for (String file : List.of("config.json", "team.json", "run.json")) {
            if (!parts.containsKey(file)) throw new IllegalArgumentException("缺少 " + file + "，请一起选择同一赛站的原始文件");
        }
        return parseContest(parts.get("config.json"), parts.get("team.json"), parts.get("run.json"),
                parts.getOrDefault("organizations.json", MissingNode.getInstance()), "", date);
    }

    private static List<IncomingResult> parseContest(JsonNode config, JsonNode teams, JsonNode runs,
                                                     JsonNode orgs, String source, LocalDate date) {
        if (!config.isObject() || teams.isMissingNode() || runs.isMissingNode()) {
            throw new IllegalArgumentException("请提供完整的 XCPCIO 赛站 JSON（contest、teams、submissions）或校队 records.json");
        }
        requireFinished(config);
        if (orgs.isMissingNode()) orgs = config.path("organizations");
        if ((orgs.has("url") || orgs.isMissingNode()) && needsOrganizations(teams)) {
            throw new IllegalArgumentException("此赛站按 organization_id 关联学校，请同时选择 organizations.json 或在完整 JSON 中提供 organizations 字段");
        }
        if (source.isEmpty()) source = sourceOf(config);
        return XcpcReplay.results(contest(config, source, date), config, teams, orgs, runs);
    }

    private static boolean needsOrganizations(JsonNode teams) {
        for (JsonNode team : teams) {
            if (team.hasNonNull("organization_id") && !team.hasNonNull("organization") && !team.hasNonNull("school")) return true;
        }
        return false;
    }

    static JsonNode readJson(byte[] json) throws IOException {
        if (json == null || json.length == 0 || json.length > 16 * 1024 * 1024) {
            throw new IllegalArgumentException("XCPCIO 数据为空或超过 16 MiB");
        }
        try {
            JsonNode parsed = JSON.readTree(json);
            if (parsed != null && (parsed.isArray() || parsed.isObject())) return parsed;
        } catch (IOException e) {
            // Never surface Jackson's input excerpts, which may include unrelated participant data.
            throw new IOException("XCPCIO JSON 格式错误，请核对文件完整性及字段是否重复", e);
        }
        throw new IllegalArgumentException("XCPCIO 数据须为 JSON 对象或数组");
    }

    private static List<IncomingResult> archive(JsonNode rows, LocalDate defaultDate) {
        if (!rows.isArray() || rows.size() > 10000) throw new IllegalArgumentException("校队档案应为至多 10000 条记录的数组");
        List<IncomingResult> results = new ArrayList<>();
        int index = 0;
        for (JsonNode row : rows) {
            index++;
            JsonNode school = first(row, "school", "organization", "institution");
            if (!school.isMissingNode()) {
                if (!isBesti(school)) continue;
            } else if (!(row.hasNonNull("uid") && row.hasNonNull("event") && row.hasNonNull("family")
                    && row.hasNonNull("official") && row.has("sourceRefs") && row.has("sources"))) {
                throw new IllegalArgumentException("第 " + index + " 条记录缺少学校，请提供完整的校队 records.json 或含学校的成绩数据");
            }
            String source = sourceOf(row);
            Contest contest = contest(row, source, defaultDate);
            String team = name(first(row, "team", "name", "team_name"));
            if (team.isEmpty()) throw new IllegalArgumentException("第 " + index + " 条记录缺少队名");
            boolean starred = row.path("starred").asBoolean() || row.path("unofficial").asBoolean()
                    || (row.hasNonNull("official") && !row.get("official").asBoolean());
            String award = "preliminary".equals(contest.stage()) ? "" : declaredAward(row, starred);
            results.add(new IncomingResult(contest.family(), contest.event(), contest.date(), contest.stage(), "",
                    team, members(row), award, starred, number(row, "rank"), starred ? null : number(row, "officialRank"),
                    number(row, "solved"), number(row, "penalty"), number(row,"score"), source, "第 " + index + " 条档案",
                    starred ? number(row, "equivalentRank") : null, number(row, "totalTeams"),
                    number(row, "totalOfficialTeams"), contest.location(), contest.academicYear(),evidence(row, starred)));
        }
        return results;
    }

    /** Preserve stable public archive links, never accepting generic HTML or attachment paths. */
    private static IncomingResult.Evidence evidence(JsonNode row, boolean starred) {
        String uid=row.path("uid").asText("");
        if (!uid.matches("[0-9a-f]{20}") || !row.path("official").isBoolean()
                || !row.path("sourceRefs").isObject() || !row.path("sources").isArray()) {
            return IncomingResult.Evidence.EMPTY;
        }
        var names=Map.of("heimaom.cn","XCPCRating","cpcfinder.com","CPCFinder","rl.algoux.cn","RankLand");
        var sources=new LinkedHashMap<String,String>();
        for (var item:row.path("sources")) {
            String value=item.path("url").asText("");
            if (value.length()>1000) continue;
            try {
                var uri=URI.create(value);
                if ("https".equals(uri.getScheme()) && uri.getHost()!=null && names.containsKey(uri.getHost())
                        && uri.getUserInfo()==null && uri.getPort()==-1)
                    sources.putIfAbsent(names.get(uri.getHost()),value);
            } catch (IllegalArgumentException ignored) { /* Invalid optional source. */ }
        }
        String basis=row.path(starred?"equivalentAwardBasis":"awardBasis").asText("").strip();
        return new IncomingResult.Evidence(uid,sources,basis.length()<=500?basis:"",
                starred && row.path("equivalentAwardChecked").asBoolean());
    }

    private static Integer number(JsonNode row, String key) {
        JsonNode n = row.path(key);
        if (n.isMissingNode() || n.isNull() || n.asText().isBlank()) return null;
        if (n.asText().matches("[0-9]{1,9}")) return n.asInt();
        throw new IllegalArgumentException("档案的 " + key + " 字段必须为非负整数");
    }

    private static String sourceOf(JsonNode row) {
        String source = XcpcDownload.canonical(row.path("sourceRefs").path("xcpcio").asText(""));
        if (!source.isEmpty()) return source;
        for (JsonNode item : row.path("sources")) {
            source = XcpcDownload.canonical(XcpcDownload.stationOf(item.path("url").asText()));
            if (!source.isEmpty()) return source;
        }
        String url = first(row, "source", "sourceUrl", "url", "board_link").asText("");
        return XcpcDownload.canonical(XcpcDownload.stationOf(url));
    }

    record Contest(String family, String event, LocalDate date, String stage, String source,
                   String location, String academicYear) {}

    private static Contest contest(JsonNode config, String source, LocalDate fallback) {
        String event = name(first(config, "contest_name", "event", "name", "title"));
        if (event.isEmpty()) throw new IllegalArgumentException("缺少 XCPCIO 赛事名称");
        String key = (event + " " + source).toLowerCase(Locale.ROOT);
        String family = config.path("family").asText(config.path("logo").path("preset").asText("")).toUpperCase(Locale.ROOT);
        if (key.contains("ccpc") || event.contains("中国大学生程序设计竞赛")) family = "CCPC";
        else if (key.contains("icpc") || event.contains("国际大学生程序设计竞赛")) family = "ICPC";
        if (!family.equals("ICPC") && !family.equals("CCPC")) {
            throw new IllegalArgumentException("无法识别 ICPC / CCPC 赛事，请核对赛事名称");
        }
        if (key.contains("热身赛") || key.contains("warmup") || key.contains("warm-up") || key.contains("warm up")
                || key.contains("练习赛") || key.contains("practice-contest") || key.contains("practice contest")) {
            throw new IllegalArgumentException("这是热身或练习赛，请提供正式比赛的赛站数据");
        }
        String stage = first(config, "tier", "stage").asText("");
        if (!STAGES.contains(stage)) {
            if (key.contains("网络赛") || key.contains("预选") || key.contains("online") || key.contains("qualification")
                    || key.contains("preliminary")) stage = "preliminary";
            else if (key.contains("邀请赛") || key.contains("invitational")) stage = "invitational";
            else if (key.contains("总决赛") || key.contains("决赛") || key.contains("final")) stage = "final";
            else if (key.contains("城市赛") || key.contains("市赛") || key.contains("city contest")) stage = "city";
            else stage = "regional";
        }
        Instant start = contestTime(first(config, "start_time", "date"));
        LocalDate date = start == null ? fallback : start.atZone(CHINA).toLocalDate();
        String year = config.path("academicYear").asText("");
        if (!year.matches("[0-9]{4}")) year = date == null ? "" : String.valueOf(date.getYear());
        String location = name(config.path("location"));
        if (location.isEmpty() && !stage.equals("preliminary")) {
            var matcher = LOCATION.matcher(event);
            if (matcher.find()) location = matcher.group(1);
        }
        return new Contest(family, event, date, stage, source, location, year);
    }

    /** Live boards can have no pending submissions between verdicts. Check time before replaying. */
    private static void requireFinished(JsonNode config) {
        Instant start = contestTime(config.path("start_time"));
        Instant end = contestTime(config.path("end_time"));
        if (end == null && start != null && config.hasNonNull("duration")) {
            try {
                end = start.plus(contestDuration(config));
            } catch (DateTimeException | ArithmeticException ex) {
                throw new IllegalArgumentException("XCPCIO 比赛时长超出可解析范围");
            }
        }
        if (start != null && end != null && !end.isAfter(start)) {
            throw new IllegalArgumentException("XCPCIO 赛站结束时间必须晚于开始时间");
        }
        Instant now = Instant.now();
        if ((end != null && end.isAfter(now)) || (start != null && start.isAfter(now))) {
            throw new IllegalArgumentException("XCPCIO 比赛尚未结束，请在比赛结束且榜单解封后导入终榜");
        }
    }

    private static Instant contestTime(JsonNode node) {
        if (node.isContainerNode()) throw new IllegalArgumentException("XCPCIO 比赛时间必须是时间戳或日期字符串");
        String value = node.asText("").strip();
        if (value.isEmpty() || value.equals("0")) return null;
        try {
            if (value.matches("\\d{9,10}")) return Instant.ofEpochSecond(Long.parseLong(value));
            if (value.matches("\\d{12,13}")) return Instant.ofEpochMilli(Long.parseLong(value));
            if (value.length() == 10) return LocalDate.parse(value).atStartOfDay(CHINA).toInstant();
            String timestamp = value.replace(' ', 'T').replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2");
            return CONTEST_TIME.parse(timestamp, Instant::from);
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("无法解析 XCPCIO 比赛时间，请核对开始和结束时间");
        }
    }

    private static Duration contestDuration(JsonNode config) {
        String value = config.path("duration").asText("").strip();
        try {
            var clock = CLOCK.matcher(value);
            if (clock.matches()) return Duration.parse("PT" + clock.group(1) + "H" + clock.group(2) + "M" + clock.group(3) + "S");
            if (value.matches("\\d{1,12}")) {
                long n = Long.parseLong(value);
                // A bare duration uses seconds. Larger values exceed the replay window in seconds.
                return switch (config.path("duration_unit").asText("").toLowerCase(Locale.ROOT)) {
                    case "ms", "millisecond", "milliseconds" -> Duration.ofMillis(n);
                    case "s", "second", "seconds" -> Duration.ofSeconds(n);
                    case "" -> n > 7 * 86400 ? Duration.ofMillis(n) : Duration.ofSeconds(n);
                    default -> throw new IllegalArgumentException("无法识别 XCPCIO 比赛时长单位");
                };
            }
            return Duration.parse(value);
        } catch (DateTimeException | ArithmeticException ex) {
            throw new IllegalArgumentException("无法解析 XCPCIO 比赛时长");
        }
    }

    static JsonNode first(JsonNode node, String... keys) {
        for (String key : keys) if (node.hasNonNull(key)) return node.get(key);
        return MissingNode.getInstance();
    }

    static String name(JsonNode node) {
        if (node.isTextual()) return node.asText().strip();
        if (node.hasNonNull("name")) return name(node.get("name"));
        JsonNode texts = node.has("texts") ? node.path("texts") : node;
        for (String lang : List.of("zh-CN", "zh", node.path("fallback_lang").asText(""), "en", "en-US")) {
            String text = texts.path(lang).asText("").strip();
            if (!text.isEmpty()) return text;
        }
        return "";
    }

    static boolean isBesti(JsonNode node) {
        String school = name(node);
        return SCHOOL.equals(school) || SCHOOL_EN.equalsIgnoreCase(school.replaceAll("\\s+", " "));
    }

    static List<String> members(JsonNode team) {
        JsonNode raw = team.path("members");
        List<String> members = new ArrayList<>();
        if (raw.isArray()) {
            for (JsonNode member : raw) {
                String person = name(member);
                if (!person.isEmpty()) members.add(person);
            }
        } else {
            String text = name(raw);
            String delimiter = text.matches("[\\p{IsHan}\\s]+") ? "\\s+" : "[、,，|;；\\n]+";
            for (String person : text.split(delimiter)) if (!person.isBlank()) members.add(person.strip());
        }
        return members;
    }

    static String declaredAward(JsonNode row, boolean starred) {
        String raw = row.path(starred ? "equivalentAward" : "award").asText("");
        // The public archive stores recognized honorable mentions separately from raw medals.
        if (raw.isBlank()) raw = row.path(starred ? "equivalentContestAward" : "contestAward").asText("");
        return ResultTable.normalizeMedal(raw);
    }
}
