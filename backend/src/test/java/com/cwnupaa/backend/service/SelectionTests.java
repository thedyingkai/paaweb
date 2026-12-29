package com.cwnupaa.backend.service;

import com.cwnupaa.backend.entity.RatingComposition;
import com.cwnupaa.backend.mapper.OjPracticeRecordMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import static com.cwnupaa.backend.service.SelectionService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SelectionTests {
    private Member member(long id, int winter,int makeup) {
        return new Member(id,"成员",20,100,10,winter,makeup,false);
    }
    @Test void cappedAndSeparatePoints() {
        var members=List.of(member(1,7,0),member(2,6,0),member(3,6,0));
        var full=calculate(1,"A",members,10,0,false,Set.of(1L,2L,3L),0,0,List.of());
        assertEquals(900,full.winter());
        assertEquals(600,full.vp());
        assertEquals(1890,full.base());
        assertEquals(3390,full.total());
        var played=calculate(1,"B",members,10,0,true,Set.of(1L,2L,3L),1,1,List.of());
        assertEquals(full.base(),played.total());
        assertEquals(0,played.protection());
        assertTrue(ORDER.compare(full,played)<0);
        var mixed=calculate(2,"C",List.of(member(1,7,0),member(2,4,0),member(3,3,1)),1,2,false,Set.of(1L,2L,3L),0,0,List.of());
        assertTrue(mixed.eligible());
        assertEquals(13*50,mixed.winter());
        assertEquals(100,mixed.vp());
        var missing=calculate(3,"D",List.of(member(1,6,0),member(2,6,0)),2,0,false,Set.of(1L,2L,3L),0,0,List.of());
        assertFalse(missing.eligible());
        assertEquals(0,missing.protection());
        assertEquals("1,2,3",lineup(Map.of("captain",3L,"first_id",1L,"second_id",2L)));
    }

    @Test void awardsThenPracticeThenPublicDraw() {
        var two=member(2,4,0);
        var three=member(3,4,0);
        var a=calculate(1,"a",List.of(new Member(1L,"a",10,20,70,4,0,false),two,three),0,0,false,Set.of(1L,2L,3L),0,0,List.of());
        var b=calculate(2,"b",List.of(new Member(1L,"b",11,20,69,4,0,false),two,three),0,0,false,Set.of(1L,2L,3L),0,0,List.of());
        var c=calculate(3,"c",List.of(new Member(1L,"c",1,21,78,4,0,false),two,three),0,0,false,Set.of(1L,2L,3L),0,0,List.of());
        var d=calculate(4,"d",c.members(),0,0,false,Set.of(1L,2L,3L),0,0,List.of());
        assertTrue(ORDER.compare(b,a)<0);
        assertTrue(ORDER.compare(c,b)<0);
        assertEquals(0,ORDER.compare(c,d));
    }

    @Test @EnabledIfEnvironmentVariable(named="PLANNER_TEST_PORT",matches="[0-9]+")
    void cumulativeBoundPracticeAndSeasonReview() throws Exception {
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:"+System.getenv("PLANNER_TEST_PORT")+"/postgres","postgres","");
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var db=new JdbcTemplate(ds);
        var service=mock(RatingService.class);
        var app=new SelectionService(db,service,new ObjectMapper().findAndRegisterModules());
        var when=LocalDateTime.of(2027,3,20,12,0);
        var ledger=new HashMap<Long,RatingComposition>();
        for(long id=1;id<=3;id++) {
            var rc=new RatingComposition();
            rc.setRatingPractice(20);rc.setRatingCertificate(100);rc.setRatingContest(30);ledger.put(id,rc);
        }
        when(service.scoresAt(any())).thenReturn(ledger);
        var migration=Files.readString(Path.of("../SQL/migration_besti_team_planner.sql")).replace("BEGIN;","").replace("COMMIT;","");
        var selection=Files.readString(Path.of("../SQL/migration_besti_selection.sql")).replace("BEGIN;","").replace("COMMIT;","");
        var practice=OjPracticeRecordMapper.class.getMethod("selectPersonalSolves",LocalDateTime.class)
            .getAnnotation(Select.class).value()[0].replace("#{cutoff}","?");
        tx.executeWithoutResult(status->{
            status.setRollbackOnly();
            String schema="selection_test_"+UUID.randomUUID().toString().replace("-","");
            db.execute("CREATE SCHEMA "+schema);
            db.execute("SET LOCAL search_path TO "+schema);
            db.execute("""
                CREATE TABLE users(user_id bigint PRIMARY KEY);
                INSERT INTO users SELECT generate_series(1,4);
                CREATE TABLE oj_user_account(user_id bigint,codeforces_id text,atcoder_id text,newcoder_id text,
                  luogu_id text,cwnuoj_id text,qoj_id text,ucup_id text);
                INSERT INTO oj_user_account VALUES(1,'cf','at',NULL,'lg',NULL,'qoj','ucup'),(2,'cf2',NULL,NULL,NULL,NULL,NULL,NULL);
                CREATE TABLE oj_practice_record(user_id bigint,source_id bigint,problem_id text,problem_name text,problem_tag text,
                   problem_difficulty text,ac_time timestamp DEFAULT '2027-03-01');
                INSERT INTO oj_practice_record(user_id,source_id,problem_id,problem_name,problem_tag,problem_difficulty) VALUES
                  (1,1,'CF1A','example','','N/A'),(1,1,'CF1A','example','','N/A'),(1,4,'CF1A','example','','1500'),
                  (1,2,'abc_a','abc','','N/A'),(1,4,'AT_abc_a','abc','','800'),
                  (1,6,'QOJ91','abc','','N/A'),(1,7,'QOJ91','abc','','N/A'),
                  (1,3,'NC1','unbound','','2000'),(1,4,'P1','A + B Problem','','N/A'),
                  (1,4,'P2','A + B Strikes Back','','N/A'),(1,4,'P3','sample','基础语法','N/A'),
                  (1,4,'P4','【入门】练习','','N/A'),(2,1,'CF2A','different user','','1700');
                INSERT INTO oj_practice_record VALUES(1,1,'CF3A','after','','1600','2027-03-20 12:01');
                CREATE TABLE besti_honor_claim(claimant_id bigint,status text);
                ALTER TABLE users ADD COLUMN account_status text DEFAULT 'normal', ADD COLUMN real_name text,
                  ADD COLUMN number_id text, ADD COLUMN major_id int;
                CREATE TABLE major(major_id int, school_id int);
                CREATE TABLE school(school_id int, university_id int);
                CREATE TABLE university(university_id int, university_name text);
                CREATE TABLE besti_honor_link(id bigint,user_id bigint,status text,real_name text,student_number text,school_name text);
                CREATE TABLE besti_member_record(user_id bigint,kind text,status text,family text,contest_stage text,
                  history_link_id bigint,start_date date,import_batch_id bigint);
                CREATE TABLE besti_result_identity(batch_id bigint,user_id bigint,real_name text,student_number text);
                CREATE TABLE certificate_verify(user_id bigint,status text);
                CREATE TABLE event(event_id bigint PRIMARY KEY,name text,type text,signup_mode text,is_team smallint,
                  status smallint,event_start timestamp);
                INSERT INTO event VALUES (3,'2027 牛客寒假算法基础集训营','NOWCODER','squad',0,1,'2027-01-27');
                CREATE TABLE signup_personal(event_id bigint,user_id bigint,status text,contest_account text);
                INSERT INTO signup_personal VALUES(3,1,'approved','101');
                """);
            var solved=db.queryForList(practice,when);
            assertEquals(2,solved.size());
            assertEquals(3L,solved.stream().filter(r->r.get("user_id").equals(1L)).findFirst().orElseThrow().get("solved_count"));
            db.execute(migration);
            db.execute(selection);
            db.execute("""
                INSERT INTO besti_plan_team(season,kind,name,captain,captain_name,first_id,second_id)
                  VALUES(2027,'invite','A',1,'a',2,3);
                INSERT INTO besti_plan_winter_feed(round_id,contest_id,starts_at,ends_at,published)
                  SELECT id,100+id,starts,starts+interval '4 hours',true FROM besti_plan_round WHERE kind='winter';
                INSERT INTO besti_plan_winter_result SELECT round_id,101,true FROM besti_plan_winter_feed;
                INSERT INTO besti_plan_entry(round_id,personal_id,state)
                  SELECT id,1,'absent' FROM besti_plan_round WHERE kind='winter' AND sort_order=1;
                INSERT INTO besti_plan_entry(round_id,personal_id,state)
                  SELECT id,uid,'attended' FROM besti_plan_round CROSS JOIN generate_series(2,3) uid WHERE kind='winter' AND sort_order<=3;
                INSERT INTO besti_winter_makeup(season,user_id,sessions) VALUES (2027,2,1),(2027,3,1);
                INSERT INTO besti_plan_entry(round_id,team_id,state,practice_name,lineup,trained_at,image_id,verified_by)
                  SELECT id,1,'attended',CASE WHEN sort_order=1 THEN 'ABC Test' ELSE 'abctest' END,
                  '1,2,3',starts,gen_random_uuid(),1 FROM besti_plan_round WHERE kind='invite' AND practice;
                INSERT INTO besti_plan_round(season,kind,label,starts) VALUES (2027,'invite','A站','2027-03-17');
                INSERT INTO besti_plan_entry(round_id,team_id,state) SELECT id,1,'signed' FROM besti_plan_round WHERE label='A站';
                """);
            var row=app.standings(2027,when).getFirst();
            assertTrue(row.eligible());
            assertEquals(550,row.winter());
            assertEquals(100,row.vp());
            assertEquals(3000,row.protection());
            assertEquals(4100,row.total());
            db.execute("""
                INSERT INTO besti_member_record(user_id,kind,status,family,contest_stage,start_date) VALUES
                    (1,'award','verified','ICPC','invitational','2026-05-01'),
                    (2,'award','verified','ICPC','regional','2026-12-01'),
                    (2,'award','pending','ICPC','invitational','2026-05-01'),
                    (2,'registration','verified','CCPC','invitational','2026-05-01'),
                    (2,'award','verified','CCPC','invitational','2027-05-01'),
                    (3,'award','verified','蓝桥杯','national','2026-06-01');
                """);
            assertEquals(2500,app.standings(2027,when).getFirst().protection());
            db.execute("""
                INSERT INTO besti_plan_team(season,kind,name,captain,captain_name,first_id,second_id)
                  VALUES(2026,'invite','旧队伍',1,'a',2,3);
                INSERT INTO besti_plan_round(season,kind,label,starts) VALUES (2026,'invite','旧赛站','2026-05-17');
                INSERT INTO besti_plan_entry(round_id,team_id,state,played,lineup)
                    SELECT id,2,'attended',true,'1,2,4' FROM besti_plan_round WHERE label='旧赛站';
                """);
            assertEquals(2000,app.standings(2027,when).getFirst().protection());
            db.execute("UPDATE besti_plan_entry SET lineup=NULL WHERE team_id=2");
            assertEquals(1500,app.standings(2027,when).getFirst().protection());
            assertTrue(row.members().getLast().pending());
            assertEquals(1,row.requests().size());
            assertTrue(app.standings(2025,when).isEmpty());
            db.execute("""
                UPDATE besti_plan_entry SET verified_by=NULL,trained_at='2027-03-22'
                  WHERE practice_name='ABC Test';
                """);
            assertEquals(0,app.standings(2027,when).getFirst().pendingVp());
            db.execute("UPDATE besti_plan_entry SET trained_at='2027-03-19',lineup='1,2,4' WHERE practice_name='ABC Test'");
            assertEquals(0,app.standings(2027,when).getFirst().pendingVp());
            db.execute("UPDATE besti_plan_entry SET lineup='1,2,3' WHERE practice_name='ABC Test'");
            assertEquals(1,app.standings(2027,when).getFirst().pendingVp());
            db.execute("UPDATE besti_plan_entry SET verified_by=1 WHERE practice_name='ABC Test'");
            db.execute("UPDATE besti_plan_entry SET practice_name='NEXT' WHERE trained_at>='2027-03-21'");
            assertEquals(100,app.standings(2027,when).getFirst().vp());
            db.execute("UPDATE besti_plan_team SET name='changed',first_invite='2027-03-17',captain=2,first_id=1");
            var changed=app.standings(2027,when).getFirst();
            assertEquals(0,changed.protection());
            assertEquals(100,changed.vp());
            db.execute("UPDATE besti_plan_team SET second_id=4");
            assertEquals(0,app.standings(2027,when).getFirst().vp());
            db.execute("UPDATE besti_plan_team SET second_id=3");
            db.execute("INSERT INTO besti_selection_batch(season,label,cutoff,review_end) VALUES(2027,'B','2020-01-01','2020-01-02')");
            app.closeExpired();
            assertTrue(app.board(2027,1L).batches().getFirst().frozen());
            int saved=app.board(2027,1L).rows().getFirst().total();
            ledger.get(1L).setRatingPractice(9999);
            app.closeExpired();
            assertEquals(saved,app.board(2027,1L).rows().getFirst().total());
        });
    }
}
