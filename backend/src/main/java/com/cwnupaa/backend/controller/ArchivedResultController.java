package com.cwnupaa.backend.controller;

import com.cwnupaa.backend.common.Result;
import com.cwnupaa.backend.service.HistoricalResultBoards;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

@RestController
@RequestMapping("/leaderboard/archive")
public class ArchivedResultController {
    // External results are evidence for profiles. Only hosted events and explicitly
    // marked older school contests have a standings page on this site.
    private static final String LOCAL_BOARD =
            "(b.summary->'local' = 'true'::jsonb OR jsonb_typeof(b.summary->'eventId') = 'number')";
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final HistoricalResultBoards history;

    public ArchivedResultController(JdbcTemplate db, ObjectMapper json, HistoricalResultBoards history) {
        this.db = db;
        this.json = json;
        this.history = history;
    }

    private JsonNode read(String value) {
        try { return json.readTree(value); }
        catch (JsonProcessingException error) { throw new IllegalStateException("成绩档案格式错误", error); }
    }

    @GetMapping("/individual-awards")
    public Result<List<HistoricalResultBoards.IndividualAward>> individualAwards() {
        return Result.success(history.individualAwards(null));
    }

    @GetMapping
    public Result<List<JsonNode>> list() {
        return Result.success(db.queryForList("""
                SELECT b.summary::text FROM besti_result_board b WHERE %s
                ORDER BY b.summary->>'date' DESC, b.slug
                """.formatted(LOCAL_BOARD), String.class).stream().map(this::read).toList());
    }

    @GetMapping("/{slug}/xcpc")
    public Result<JsonNode> xcpc(@PathVariable String slug) {
        var feeds = db.queryForList("""
                SELECT jsonb_set(f.payload, '{contest,contest_name}', b.summary->'title')::text
                FROM besti_result_feed f JOIN besti_result_board b ON b.slug=f.board_slug
                WHERE f.board_slug=? AND b.summary->>'format'='xcpc' AND %s
                """.formatted(LOCAL_BOARD), String.class, slug);
        if (feeds.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该场比赛没有提交记录");
        return Result.success(read(feeds.getFirst()));
    }

    @GetMapping("/{slug}")
    public Result<JsonNode> board(@PathVariable String slug) {
        if (slug.startsWith(HistoricalResultBoards.PREFIX)) {
            return Result.success(history.board(slug.substring(HistoricalResultBoards.PREFIX.length()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到该场成绩")));
        }
        var result = db.queryForList("""
                SELECT jsonb_build_object('board', b.summary, 'rows', COALESCE((
                    SELECT jsonb_agg(e.detail ORDER BY e.sort_order, e.entry_key)
                    FROM besti_result_entry e WHERE e.board_slug=b.slug), '[]'::jsonb))::text
                FROM besti_result_board b WHERE b.slug=? AND %s
                """.formatted(LOCAL_BOARD), String.class, slug);
        if (result.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到该场成绩");
        return Result.success(read(result.get(0)));
    }

    @GetMapping("/member/{userId}")
    public Result<List<JsonNode>> personal(@PathVariable long userId) {
        // Match a unique verified name within the school. Use the roster number
        // when the account list or the contest has more than one person by that name.
        var rows = db.queryForList("""
                WITH accounts AS (
                  SELECT u.user_id, btrim(u.number_id) AS number, btrim(u.real_name) AS name,
                         v.university_name AS school,
                         count(*) OVER (PARTITION BY v.university_name, btrim(u.real_name)) AS namesakes
                  FROM users u JOIN major m ON m.major_id=u.major_id
                  JOIN school s ON s.school_id=m.school_id JOIN university v ON v.university_id=s.university_id
                  WHERE u.account_status='normal' AND nullif(btrim(u.real_name),'') IS NOT NULL
                )
                SELECT jsonb_build_object('board', b.summary, 'result', e.detail)::text
                FROM accounts u JOIN besti_result_participant p ON p.school=u.school AND p.real_name=u.name
                JOIN besti_result_entry e USING (board_slug, entry_key)
                JOIN besti_result_board b ON b.slug=e.board_slug
                WHERE u.user_id=? AND (
                  (p.student_number IS NOT NULL AND p.student_number=u.number)
                  OR (u.namesakes=1 AND NOT EXISTS (
                    SELECT 1 FROM besti_result_participant other WHERE other.board_slug=p.board_slug
                    AND other.school=p.school AND other.real_name=p.real_name
                    AND (other.entry_key, other.member_index)<>(p.entry_key, p.member_index)
                  )))
                ORDER BY b.summary->>'date' DESC, b.slug, e.sort_order
                """, String.class, userId);
        var results = new ArrayList<>(rows.stream().map(this::read).toList());
        var keys = new HashSet<String>();
        results.forEach(row -> keys.add(row.path("result").path("key").asText()));
        for (JsonNode row : history.personal(userId)) {
            if (keys.add(row.path("result").path("key").asText())) results.add(row);
        }
        results.sort(Comparator.comparing((JsonNode row) -> row.path("board").path("date").asText()).reversed()
                .thenComparing(row -> row.path("board").path("slug").asText()));
        return Result.success(results);
    }
}
