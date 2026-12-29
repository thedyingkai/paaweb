package com.cwnupaa.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.cwnupaa.backend.service.HistoricalResultBoards;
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
    void individualResultsAreVerifiedDistinctBySubjectAndSharedWithTheSchool() {
        var ds = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" +
                System.getenv("PLANNER_TEST_PORT") + "/postgres", "postgres", "");
        var db = new JdbcTemplate(ds);
        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            db.execute("""
                    CREATE TEMP TABLE users (user_id bigint, real_name text, account_status text, major_id int, number_id text);
                    CREATE TEMP TABLE major (major_id int,school_id int);
                    CREATE TEMP TABLE school (school_id int,university_id int);
                    CREATE TEMP TABLE university (university_id int,university_name text);
                    INSERT INTO users VALUES (1,'甲','normal',1,'1'),(2,'乙','normal',1,'2'),(3,'丙','banned',1,'3'),(4,'丁','normal',2,'4');
                    INSERT INTO major VALUES (1,1),(2,2);
                    INSERT INTO school VALUES (1,1),(2,2);
                    INSERT INTO university VALUES (1,'北京电子科技学院'),(2,'其他学校');
                    CREATE TEMP TABLE besti_member_record(id bigserial, user_id bigint, family text, title text,
                      start_date date DEFAULT '2026-04-12', contest_stage text, award_division text DEFAULT 'B组',
                      award_level text DEFAULT '校级', award_grade text DEFAULT '一等奖', status text DEFAULT 'verified',
                      kind text DEFAULT 'award',history_link_id bigint,is_starred boolean DEFAULT false,contest_award text,import_batch_id bigint);
                    CREATE TEMP TABLE besti_result_identity(batch_id bigint,user_id bigint,real_name text,student_number text);
                    CREATE TEMP TABLE sys_intro(category text,content text);
                    CREATE TEMP TABLE besti_honor_link (id bigint, user_id bigint,honor_uid text,member_index int,real_name text,
                      student_number text, school_name text,status text);
                    CREATE TEMP TABLE besti_result_board (slug text,summary jsonb);
                    CREATE TEMP TABLE besti_result_entry (board_slug text,entry_key text,detail jsonb,sort_order int);
                    CREATE TEMP TABLE besti_result_participant (board_slug text,entry_key text,member_index int,school text,real_name text,student_number text);
                    INSERT INTO besti_member_record(user_id,family,title,contest_stage,status) VALUES
                      (1,'蓝桥杯','C++','provincial','verified'),(1,'蓝桥杯','C++','provincial','verified'),
                      (1,'蓝桥杯','Python','provincial','verified'),(2,'蓝桥杯','Java','national','verified'),
                      (1,'蓝桥杯','未核验','national','pending'),(3,'蓝桥杯','禁用','national','verified'),
                      (4,'蓝桥杯','外校','national','verified'),(1,'ICPC','区域赛','regional','verified');
                    """);
            db.execute("ALTER TABLE besti_member_record ADD COLUMN contest_score integer");
            db.execute("""
                    INSERT INTO besti_member_record(user_id,family,title,start_date,award_division,award_level,contest_score) VALUES
                      (1,'天梯赛','天梯赛','2026-04-18','个人奖','国家级',252),
                      (1,'天梯赛','团队','2026-04-18','团体奖','国家级',NULL),
                      (2,'天梯赛','省级','2026-04-18','个人奖','省部级',NULL);
                    """);
            var json = new ObjectMapper();
            var app = new ArchivedResultController(db, json, new HistoricalResultBoards(db,json));
            assertEquals(4, app.individualAwards().getData().size());
            var rows = app.personal(1).getData();
            assertEquals(3, rows.size());
            assertEquals("全国个人一等奖", rows.getFirst().at("/result/awards/0").asText());
            assertEquals(252, rows.getFirst().at("/result/points").asInt());
            assertTrue(rows.get(1).at("/result/points").isMissingNode());
            assertEquals("省赛一等奖", rows.get(1).at("/result/awards/0").asText());
            assertEquals("全国总决赛一等奖", app.personal(2).getData().getFirst().at("/result/awards/0").asText());
            assertTrue(app.personal(3).getData().isEmpty());
        });
    }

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
