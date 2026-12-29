package com.cwnupaa.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.cwnupaa.backend.utils.BestiRecordPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Present verified historical results from the same catalog used to award personal credit. */
@Service
public class HistoricalResultBoards {
    public static final String PREFIX = "history-";
    private static final String CATALOG = """
            SELECT item FROM jsonb_array_elements(
                (SELECT COALESCE(NULLIF(btrim(content),''),'[]')::jsonb FROM sys_intro WHERE category='honors')
            ) AS item
            """;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public HistoricalResultBoards(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public record IndividualAward(String uid, String title, String date, String family, String stage,
                                  String participant, String grade, String award, Integer score) {}

    /** Same verified entries for the school and profile. Never publish evidence or review notes. */
    public List<IndividualAward> individualAwards(Long userId) {
        String sql = """
                SELECT DISTINCT ON (r.user_id, r.family, r.title, r.start_date, r.contest_stage, r.award_division)
                    r.id, r.family, r.title, r.start_date, u.real_name, r.contest_stage, r.award_grade,
                    r.award_division, r.award_level, r.contest_score
                FROM besti_member_record r JOIN users u ON u.user_id=r.user_id
                JOIN major m ON m.major_id=u.major_id JOIN school s ON s.school_id=m.school_id
                JOIN university v ON v.university_id=s.university_id
                WHERE v.university_name=? AND u.account_status='normal' AND nullif(btrim(u.real_name),'') IS NOT NULL
                  AND r.status='verified' AND r.kind='award' AND r.history_link_id IS NULL AND NOT r.is_starred
                  AND r.award_grade IS NOT NULL AND r.award_grade<>'优胜奖'
                  AND coalesce(r.contest_award,'')<>'优胜奖'
                  AND ((r.family='蓝桥杯' AND r.contest_stage IN ('national','provincial'))
                    OR (r.family='天梯赛' AND r.award_division='个人奖' AND r.award_level='国家级'))
                """ + " AND " + HistoricalAwardService.visibleRecordSql("r") + (userId == null ? "" : " AND r.user_id=? ") + """
                ORDER BY r.user_id, r.family, r.title, r.start_date, r.contest_stage, r.award_division, r.id DESC
                """;
        return db.query(sql, (rs, index) -> {
            String family = rs.getString("family");
            String stage = rs.getString("contest_stage");
            String grade = rs.getString("award_grade");
            String label = BestiRecordPolicy.competitionAward(family, stage, rs.getString("award_division"),
                    rs.getString("award_level"), grade);
            return new IndividualAward("member-" + rs.getLong("id"), rs.getString("title"),
                    java.util.Objects.toString(rs.getDate("start_date"), ""), family,
                    "天梯赛".equals(family) ? "individual" : stage, rs.getString("real_name"),
                    grade, label, rs.getObject("contest_score", Integer.class));
        }, userId == null ? new Object[]{HistoricalAwardService.SCHOOL} : new Object[]{HistoricalAwardService.SCHOOL, userId});
    }

    private JsonNode personalResult(IndividualAward award) {
        ObjectNode item = json.createObjectNode();
        item.putObject("board").put("slug", award.uid()).put("title", award.title())
                .put("date", award.date()).put("format", "award");
        var row = item.putObject("result").put("key", award.uid()).put("official", true)
                .put("name", award.participant()).put("school", HistoricalAwardService.SCHOOL);
        row.putNull("rank");
        if (award.score() != null) row.put("points", award.score());
        row.putArray("awards").add(award.award());
        return item;
    }

    public List<JsonNode> personal(long userId) {
        String query = "WITH catalog AS (" + CATALOG + ") " + """
                SELECT c.item::text FROM catalog c
                JOIN besti_honor_link h ON h.honor_uid=c.item->>'uid'
                JOIN besti_member_record r ON r.history_link_id=h.id AND r.user_id=h.user_id
                WHERE r.user_id=? AND r.status='verified' AND h.status='linked'
                  AND (jsonb_array_length(c.item->'members')=0
                       OR (c.item->'members'->>(h.member_index-1))=h.real_name)
                  AND
                """ + HistoricalAwardService.visibleRecordSql("r");
        var rows = db.queryForList(query, String.class, userId).stream().map(value -> {
            JsonNode team = parse(value);
            ObjectNode item = json.createObjectNode();
            item.set("board", summary(team));
            item.set("result", standing(team));
            return (JsonNode) item;
        });
        return java.util.stream.Stream.concat(rows, individualAwards(userId).stream().map(this::personalResult)).toList();
    }

    public Optional<JsonNode> board(String uid) {
        String query = "WITH catalog AS (" + CATALOG + ") " + """
                SELECT other.item::text FROM catalog selected JOIN catalog other
                  ON (selected.item->>'date', selected.item->>'family', selected.item->>'event')
                   = (other.item->>'date', other.item->>'family', other.item->>'event')
                WHERE selected.item->>'uid'=?
                """;
        List<JsonNode> teams = db.queryForList(query, String.class, uid).stream().map(this::parse)
                .sorted(Comparator.comparingInt(team -> team.path("rank").asInt(Integer.MAX_VALUE))).toList();
        return teams.stream().filter(team -> uid.equals(team.path("uid").asText())).findFirst().map(selected -> {
            ObjectNode board = json.createObjectNode();
            board.set("board", summary(selected));
            var rows = board.putArray("rows");
            teams.forEach(team -> rows.add(standing(team)));
            return board;
        });
    }

    private ObjectNode summary(JsonNode team) {
        ObjectNode board = json.createObjectNode();
        board.put("slug", PREFIX + team.path("uid").asText());
        board.put("title", team.path("event").asText(team.path("title").asText()));
        board.set("date", team.get("date"));
        board.put("format", "xcpc");
        board.set("total", team.get("totalTeams"));
        board.set("officialTotal", team.get("totalOfficialTeams"));
        board.put("note", "本表展示北京电子科技学院参赛队的成绩，队伍总数取自赛事榜单。");
        for (JsonNode source : team.path("sources")) {
            String url = source.path("url").asText();
            if (url.startsWith("https://") || url.startsWith("http://")) {
                board.put("sourceUrl", url);
                break;
            }
        }
        return board;
    }

    private ObjectNode standing(JsonNode team) {
        ObjectNode row = json.createObjectNode();
        row.set("key", team.get("uid"));
        row.set("name", team.get("team"));
        row.put("school", HistoricalAwardService.SCHOOL);
        row.set("members", team.get("members"));
        row.set("official", team.get("official"));
        row.set("rank", team.get("officialRank"));
        row.set("allRank", team.get("rank"));
        row.set("solved", team.get("solved"));
        row.set("penalty", team.get("penalty"));
        boolean official = team.path("official").asBoolean();
        String award = team.path(official ? "contestAward" : "equivalentContestAward").asText("");
        var awards = row.putArray("awards");
        if (!award.isBlank()) awards.add(official ? award : "等效" + award);
        return row;
    }

    private JsonNode parse(String value) {
        try { return json.readTree(value); }
        catch (JsonProcessingException error) { throw new IllegalStateException("历史成绩数据格式错误", error); }
    }
}
