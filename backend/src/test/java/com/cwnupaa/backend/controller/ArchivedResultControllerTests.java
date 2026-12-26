package com.cwnupaa.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ArchivedResultControllerTests {
    @Test
    @EnabledIfEnvironmentVariable(named="PLANNER_TEST_PORT", matches="[0-9]+")
    void separateLeagueRoundsAndKeepOffsiteFeedsOutOfTheArchive() {
        var ds = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" +
                System.getenv("PLANNER_TEST_PORT") + "/postgres", "postgres", "");
        var db = new JdbcTemplate(ds);
        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            db.execute("""
                    CREATE TEMP TABLE besti_result_board (slug text, summary jsonb);
                    CREATE TEMP TABLE besti_result_feed (board_slug text, payload jsonb);
                    CREATE TEMP TABLE besti_result_entry (board_slug text, entry_key text, sort_order int, detail jsonb);
                    INSERT INTO besti_result_board VALUES
                    ('old','{"slug":"old","local":true,"format":"xcpc","title":"Old","date":"2025-10-11"}'),
                    ('warmup','{"slug":"warmup","eventId":2,"format":"xcpc","title":"Warmup","date":"2026-11-27"}'),
                    ('final','{"slug":"final","eventId":2,"format":"xcpc","title":"Final","date":"2026-11-28"}'),
                    ('away','{"slug":"away","format":"xcpc","title":"Away","date":"2026-12-06"}');
                    INSERT INTO besti_result_feed SELECT slug,'{"contest":{}}'::jsonb FROM besti_result_board;
                    """);
            var app = new ArchivedResultController(db, new ObjectMapper(), null);
            assertEquals(List.of("final", "warmup", "old"),
                    app.list().getData().stream().map(b -> b.get("slug").asText()).toList());
            assertEquals("Warmup", app.xcpc("warmup").getData().at("/contest/contest_name").asText());
            assertEquals("Final", app.board("final").getData().at("/board/title").asText());
            assertEquals(404, assertThrows(ResponseStatusException.class, () -> app.xcpc("away")).getStatusCode().value());
            assertEquals(404, assertThrows(ResponseStatusException.class, () -> app.board("away")).getStatusCode().value());
        });
    }
}
