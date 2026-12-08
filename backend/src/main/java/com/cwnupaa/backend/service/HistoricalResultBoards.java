package com.cwnupaa.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
                (SELECT content::jsonb FROM sys_intro WHERE category='honors')
            ) AS item
            """;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public HistoricalResultBoards(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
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
        return db.queryForList(query, String.class, userId).stream().map(value -> {
            JsonNode team = parse(value);
            ObjectNode item = json.createObjectNode();
            item.set("board", summary(team));
            item.set("result", standing(team));
            return (JsonNode) item;
        }).toList();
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
