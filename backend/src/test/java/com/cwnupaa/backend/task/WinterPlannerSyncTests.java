package com.cwnupaa.backend.task;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class WinterPlannerSyncTests {
    static final String DETAILS="""
        <script>window.pageInfo = {"startTime":1801029600000,"endTime":1801044000000,
        "isTeamSignUp":false,"name":"2027牛客寒假算法基础集训营1","contestId":143814};</script>
        """;
    static final String BOARD="""
        {"code":0,"data":{"seriesKey":"27winter","totalRoundCount":6,
          "roundInfos":[{"contestId":143814,"round":1,"status":"CALCULATED","rankRowCount":44},{},{},{},{},{}],
          "rows":[{"subjectId":12345,"team":false,"roundScores":[
            {"round":1,"contestId":143814,"attended":true,"pending":false,"acceptedCount":0,"counted":false},
            {"round":2,"contestId":143815,"attended":false,"pending":false},
            {"round":3,"contestId":143816,"attended":false,"pending":true},
            {"round":4,"contestId":143817,"pending":false},
            {"round":5,"contestId":143819,"attended":true,"pending":false}]}]}}
        """;
    static final LocalDateTime NOW=LocalDateTime.of(2027,1,27,18,5);

    @Test void onlySettledAndExplicit() throws Exception {
        var data=WinterPlannerSync.standings(BOARD);
        var round=WinterPlannerSync.schedule(data,1,DETAILS,NOW);
        assertEquals(14,round.start().getHour());
        assertEquals(18,round.end().getHour());
        assertTrue(round.published());
        assertFalse(WinterPlannerSync.schedule(data,1,DETAILS,NOW.minusHours(1)).published());
        assertFalse(WinterPlannerSync.schedule(WinterPlannerSync.standings(BOARD.replace("CALCULATED","PENDING")),1,DETAILS,NOW).published());
        assertEquals(Map.of(143814,true,143815,false),WinterPlannerSync.attendance(data,12345L));
        assertTrue(WinterPlannerSync.attendance(data,54321L).isEmpty());
        assertThrows(IOException.class,()->WinterPlannerSync.standings(BOARD.replace("27winter","26winter")));
        assertThrows(IOException.class,()->WinterPlannerSync.schedule(data,1,"unavailable",NOW));
        assertThrows(IOException.class,()->WinterPlannerSync.schedule(data,1,DETAILS.replace("143814","143815"),NOW));
    }

    @Test @EnabledIfEnvironmentVariable(named="PLANNER_REPLAY_PATH",matches=".+")
    void priorSeriesReplay() throws Exception {
        // Map last winter's public contest numbers to the current six rounds.
        var input=Files.readString(Path.of(System.getenv("PLANNER_REPLAY_PATH")));
        for (int i=0;i<6;i++) input=input.replace(String.valueOf(120561+i),String.valueOf(143814+i));
        var data=new ObjectMapper().readTree(input);
        int count=0;
        for (var row:data.path("rows")) {
            var values=WinterPlannerSync.attendance(data,row.path("subjectId").asLong());
            assertEquals(6,values.size());
            count+=Collections.frequency(values.values(),true);
        }
        assertEquals(84,count);
    }

    @Test @EnabledIfEnvironmentVariable(named="PLANNER_TEST_PORT",matches="[0-9]+")
    void syncAndRetry() throws Exception {
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:"+System.getenv("PLANNER_TEST_PORT")+"/postgres","postgres","");
        var manager=new DataSourceTransactionManager(ds);
        var db=new JdbcTemplate(ds);
        var task=new WinterPlannerSync(db,manager);
        var migration=Files.readString(Path.of("../SQL/migration_besti_team_planner.sql")).replace("BEGIN;","").replace("COMMIT;","");
        new TransactionTemplate(manager).executeWithoutResult(tx->{
            tx.setRollbackOnly();
            String schema="sync_test_"+UUID.randomUUID().toString().replace("-","");
            db.execute("CREATE SCHEMA "+schema);
            db.execute("SET LOCAL search_path TO "+schema);
            db.execute("""
                CREATE TABLE users(user_id bigint PRIMARY KEY);
                CREATE TABLE event(event_id bigint PRIMARY KEY,name text,type text,signup_mode text,is_team smallint,status smallint,event_start timestamp);
                INSERT INTO event VALUES (3,'2027 牛客寒假','NOWCODER','squad',0,1,'2027-01-27');
                CREATE TABLE signup_personal(event_id bigint,user_id bigint,status text,contest_account text);
                INSERT INTO signup_personal VALUES (3,2,'approved','12345'),(3,3,'pending','23456');
                """);
            db.execute(migration);
            db.update("DELETE FROM besti_plan_round WHERE kind='winter' AND sort_order>1");
            var result="SELECT count(*) FROM besti_plan_winter_result WHERE attended";
            try {
                task.sync(path->path.equals("143814")?DETAILS:BOARD,NOW.minusDays(1));
                assertEquals(0,db.queryForObject(result,Integer.class));
                task.sync(path->path.equals("143814")?DETAILS:BOARD,NOW);
                task.sync(path->path.equals("143814")?DETAILS:BOARD,NOW);
                assertEquals(1,db.queryForObject(result,Integer.class));
                task.sync(path->path.equals("143814")?DETAILS:BOARD.replace("12345","77777"),NOW);
                assertThrows(IOException.class,()->task.sync(path->"unavailable",NOW));
                assertEquals(1,db.queryForObject(result,Integer.class));
            } catch(Exception e) {throw new AssertionError(e);}
        });
    }
}
