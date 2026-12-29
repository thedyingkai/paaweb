package com.cwnupaa.backend.controller;

import com.cwnupaa.backend.vo.UserProfileVO;
import com.cwnupaa.backend.service.SelectionService;
import com.cwnupaa.backend.service.RatingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.mockito.Mockito.*;
import static com.cwnupaa.backend.controller.TeamPlannerController.*;

class TeamPlannerControllerTests {
    private MockHttpServletRequest as(long id) {
        UserProfileVO user=new UserProfileVO();
        user.setUserId(id);
        user.setAccountStatus("normal");
        user.setRole("student");
        var request=new MockHttpServletRequest();
        request.setAttribute("user",user);
        return request;
    }

    @Test void guarded() {
        JdbcTemplate db=mock(JdbcTemplate.class);
        TeamPlannerController app=new TeamPlannerController(db,new SelectionService(db,mock(RatingService.class),new ObjectMapper()));
        assertEquals(401, assertThrows(ResponseStatusException.class,
            ()->app.view(new MockHttpServletRequest(),2026)).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class,()->app.view(as(12),2026)).getStatusCode().value());
        assertEquals(401, assertThrows(ResponseStatusException.class,()->app.mine(new MockHttpServletRequest())).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class,()->app.mine(as(12))).getStatusCode().value());
        assertThrows(ResponseStatusException.class,()->app.image(as(12),UUID.randomUUID()));
        assertThrows(ResponseStatusException.class,()->app.team(as(12),null));
        assertThrows(ResponseStatusException.class,()->app.mark(as(12),null,null));
        assertThrows(ResponseStatusException.class,()->app.delete(as(12),"rounds",1,1));
        assertThrows(ResponseStatusException.class,()->scope(2026,"unknown"));
        assertThrows(ResponseStatusException.class,()->revision(Map.of("version",2),1));
        assertThrows(ResponseStatusException.class,()->editable(new Access(1,false,Map.of()),Map.of("captain",2L)));
    }

    // Optional PostgreSQL integration fixture. All schema objects are transaction-local.
    @Test @EnabledIfEnvironmentVariable(named="PLANNER_TEST_PORT",matches="[0-9]+")
    void postgres() throws Exception {
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:"+System.getenv("PLANNER_TEST_PORT")+"/postgres","postgres","");
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var db=new JdbcTemplate(ds);
        var app=new TeamPlannerController(db,new SelectionService(db,mock(RatingService.class),new ObjectMapper()));
        var bytes=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(32,32,BufferedImage.TYPE_INT_RGB),"png",bytes);
        var file=new MockMultipartFile("image","sample.png","image/png",bytes.toByteArray());
        var migration=Files.readString(Path.of("../SQL/migration_besti_team_planner.sql")).replace("BEGIN;","").replace("COMMIT;","");
        String selection=java.nio.file.Files.readString(java.nio.file.Path.of("../SQL/migration_besti_selection.sql")).replace("BEGIN;","").replace("COMMIT;","");
        tx.executeWithoutResult(transaction->{
            transaction.setRollbackOnly();
            String schema="planner_test_"+UUID.randomUUID().toString().replace("-","");
            db.execute("CREATE SCHEMA "+schema);
            db.execute("SET LOCAL search_path TO "+schema);
            db.execute("""
                CREATE TABLE users(user_id bigint PRIMARY KEY,account_status text,real_name text,user_name text);
                INSERT INTO users SELECT i,'normal','成员'||i,'user'||i FROM generate_series(1,5) i;
                CREATE TABLE association_member AS SELECT user_id, 'ACM 校队' AS department, real_name,
                CASE WHEN user_id=1 THEN '校队队长' ELSE '队员' END AS position, '' AS term, user_id AS sort_order,
                DATE '2020-01-01' AS start_date, DATE '2099-12-31' AS end_date FROM users WHERE user_id<5;
                CREATE TABLE event(event_id bigint PRIMARY KEY,name text,type text,signup_mode text,is_team smallint,
                  status smallint,event_start timestamp,signup_end timestamp,signup_start timestamp,max_signup integer);
                INSERT INTO event VALUES (3,'2027 牛客寒假算法基础集训营','NOWCODER','squad',0,1,'2027-01-27','2027-01-04','2026-12-20',50);
                CREATE TABLE signup_personal(event_id bigint,user_id bigint,status text,contest_account text);
                INSERT INTO signup_personal VALUES (3,2,'approved','12345'),(3,3,'pending','23456');
                """);
            db.execute(migration);
            db.execute(selection);
            db.execute(selection);
            long original=db.queryForObject("SELECT min(id) FROM besti_plan_round WHERE kind='winter'",Long.class);
            db.update("UPDATE besti_plan_round SET season=2026 WHERE kind='winter'");
            db.execute(migration);
            db.execute(migration);
            assertEquals(13,db.queryForObject("SELECT count(*) FROM besti_plan_round WHERE practice AND season=2027 AND extract(isodow FROM starts)=1 AND ends=starts+6 AND starts BETWEEN '2027-03-08' AND '2027-05-31'",Integer.class));
            assertEquals(31,db.queryForObject("SELECT count(*) FROM besti_plan_round",Integer.class));
            assertEquals(original,db.queryForObject("SELECT min(id) FROM besti_plan_round WHERE kind='winter' AND season=2027",Long.class));
            assertEquals(6,db.queryForObject("SELECT count(*) FROM besti_plan_round WHERE kind='winter' AND season=2027",Integer.class));
            assertEquals(1,db.queryForObject("SELECT count(*) FROM besti_plan_round WHERE season=2026 AND kind='regional' AND label LIKE '%EC-Final%' AND ends='2027-01-28'",Integer.class));
            long finalRound=db.queryForObject("SELECT id FROM besti_plan_round WHERE season=2026 AND kind='regional' AND label='CCPCF' AND starts IS NULL AND ends IS NULL",Long.class);
            assertThrows(ResponseStatusException.class,()->app.round(as(1),new Round(null,0,2026,"winter","错季",null,null,false,3L)));
            assertThrows(ResponseStatusException.class,()->app.round(as(1),new Round(null,0,2027,"winter","错年",java.time.LocalDate.of(2026,1,27),null,false,3L)));
            db.update("""
                INSERT INTO besti_plan_roster(season,kind,subject_id,seat,member_uid,member_name,source_contest,user_id)
                VALUES(2026,'winter',1234,1,1234,'选手',777,2)
                """);
            var current=(Map<?,?>)app.view(as(2),2026).getBody().getData();
            var next=(Map<?,?>)app.view(as(2),2027).getBody().getData();
            assertTrue(((List<?>)current.get("signups")).isEmpty());
            assertTrue(((List<?>)current.get("events")).isEmpty());
            assertEquals(2,((List<?>)next.get("signups")).size());
            assertEquals(1,((List<?>)next.get("events")).size());
            var registration=(Map<?,?>)((List<?>)next.get("events")).getFirst();
            assertEquals("2026-12-20 00:00:00",registration.get("signup_start"));
            assertEquals("2027-01-04 00:00:00",registration.get("signup_end"));
            assertEquals(50,registration.get("max_signup"));
            var history=(List<?>)((Map<?,?>)current.get("schedule")).get("roster");
            assertEquals(true,((Map<?,?>)history.getFirst()).get("mine"));
            assertTrue(((List<?>)((Map<?,?>)next.get("schedule")).get("roster")).isEmpty());
            assertEquals(10,db.queryForObject("SELECT count(DISTINCT starts) FROM besti_plan_round WHERE kind='summer' AND season=2026",Integer.class));
            assertEquals("2026-07-17",db.queryForObject("SELECT min(starts)::text FROM besti_plan_round WHERE kind='summer'",String.class));
            assertEquals("2026-08-19",db.queryForObject("SELECT max(starts)::text FROM besti_plan_round WHERE kind='summer'",String.class));
            assertThrows(ResponseStatusException.class,()->app.view(as(5),2026));
            assertEquals(200,app.view(as(2),2026).getStatusCode().value());
            var team=new Team(null,0,2026,"summer","测试队","Test",2L,3L,null,true,"");
            assertThrows(ResponseStatusException.class,()->app.team(as(4),team));
            long id=(Long)app.team(as(2),team).getData();
            java.util.function.LongFunction<List<?>> mine=userId->{
                var response=app.mine(as(userId));
                assertTrue(response.getHeaders().getCacheControl().contains("no-store"));
                Map<?,?> result=(Map<?,?>)response.getBody().getData();
                assertEquals(userId,result.get("me"));
                return (List<?>)result.get("teams");
            };
            assertTrue(mine.apply(1).isEmpty()); // even managers see only their own teams here
            var captain=(Map<?,?>)mine.apply(2).getFirst();
            assertEquals(id,captain.get("id"));
            assertEquals(true,captain.get("leader"));
            assertEquals("成员3",captain.get("first_name"));
            assertFalse(captain.containsKey("note"));
            var teammate=(Map<?,?>)mine.apply(3).getFirst();
            assertEquals(false,teammate.get("leader"));
            assertEquals("summer",teammate.get("kind"));
            assertEquals(2026,((Number)teammate.get("season")).intValue());
            assertTrue(mine.apply(4).isEmpty());
            db.update("UPDATE besti_plan_team SET series_rank=123 WHERE id=?",id);
            var summer=(Map<?,?>)app.view(as(2),2026).getBody().getData();
            var earlier=(Map<?,?>)app.view(as(2),2025).getBody().getData();
            assertEquals(123,((Map<?,?>)((List<?>)summer.get("teams")).getFirst()).get("series_rank"));
            assertTrue(((List<?>)earlier.get("teams")).isEmpty());
            assertTrue(((List<?>)earlier.get("rounds")).isEmpty());
            assertTrue(((List<?>)earlier.get("signups")).isEmpty());
            assertThrows(ResponseStatusException.class,()->app.team(as(2),team));
            app.change(as(4),id,"enter",1);
            assertEquals(id,((Map<?,?>)mine.apply(4).getFirst()).get("id"));
            assertThrows(ResponseStatusException.class,()->app.change(as(4),id,"leave",1));
            app.change(as(4),id,"leave",2);
            assertTrue(mine.apply(4).isEmpty());
            var round=new Round(null,0,2026,"summer","附加场",null,null,false,null);
            assertThrows(ResponseStatusException.class,()->app.round(as(2),round));
            long r=(Long)app.round(as(1),round).getData();
            var mark=new Mark(r,id,null,0,"attended",23,"","测试","",false);
            assertThrows(ResponseStatusException.class,()->app.mark(as(3),mark,null));
            try {
                var mvc=MockMvcBuilders.standaloneSetup(app).build();
                String json="""
                    {"roundId":%d,"teamId":%d,"state":"attended","ranking":23,"note":"测试","version":0}
                    """.formatted(r,id);
                var part=new MockMultipartFile("payload","blob","application/json",json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                mvc.perform(multipart("/team-space/planner/entries").file(part).file(file)
                    .requestAttr("user",as(3).getAttribute("user")))
                    .andExpect(status().isForbidden());
                mvc.perform(multipart("/team-space/planner/entries").file(part).file(file)
                    .requestAttr("user",as(2).getAttribute("user")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
            } catch (Exception e) { throw new AssertionError(e); }
            assertThrows(ResponseStatusException.class,()->app.mark(as(1),mark,null));
            assertThrows(ResponseStatusException.class,()->app.delete(as(1),"rounds",r,1));
            UUID image=db.queryForObject("SELECT image_id FROM besti_plan_entry",UUID.class);
            assertThrows(ResponseStatusException.class,()->app.image(as(5),image));
            assertNotNull(app.image(as(3),image).getBody());
            app.mark(as(2),new Mark(r,id,null,1,"",null,"","","",false),null);
            app.delete(as(1),"rounds",r,1);
            app.delete(as(2),"teams",id,3);
            assertTrue(mine.apply(2).isEmpty());
            assertTrue(mine.apply(3).isEmpty());
            long invite=(Long)app.team(as(2),new Team(null,0,2026,"invite","测试队","",2L,3L,null,false,"")).getData();
            long vp=(Long)app.round(as(1),new Round(null,0,2026,"invite","训练",java.time.LocalDate.of(2026,4,11),null,true,null)).getData();
            long contest=(Long)app.round(as(1),new Round(null,0,2026,"invite","比赛",null,null,false,null)).getData();
            assertEquals(1,db.queryForObject("SELECT count(*) FROM besti_plan_round WHERE id=? AND starts='2026-04-06' AND ends='2026-04-12'",Integer.class,vp));
            db.update("UPDATE besti_plan_round SET starts='2026-04-06',ends='2026-04-07' WHERE id=?",contest);
            var other=(Long)app.team(as(4),new Team(null,0,2026,"invite","另外一队","",4L,null,null,false,"")).getData();
            java.util.function.Supplier<List<?>> vpRows=()->((List<?>)((Map<?,?>)app.view(as(2),2026).getBody().getData())
                .get("entries")).stream().filter(o->Objects.equals(((Map<?,?>)o).get("round_id"),vp)).toList();
            assertThrows(ResponseStatusException.class,()->app.mark(as(2),new Mark(contest,invite,null,0,"official",null,"","","",false),null));
            int ver=0;
            for(String status:List.of("applied","signed","star","attended","skip","wildcard","signed")) {
                if ("skip".equals(status)) {
                    int currentVersion=ver;
                    assertThrows(ResponseStatusException.class,()->app.mark(as(2),
                        new Mark(contest,invite,null,currentVersion,"skip",null,"","","",false),null));
                }
                app.mark(as("skip".equals(status)?1:2),new Mark(contest,invite,null,ver++,status,null,"","","",false),null);
                var conflicts=vpRows.get();
                if (Set.of("signed","star","attended").contains(status)) {
                    assertEquals(1,conflicts.size());
                    var row=(Map<?,?>)conflicts.getFirst();
                    assertEquals(invite,row.get("team_id"));
                    assertEquals("official",row.get("state"));
                    assertEquals(true,row.get("automatic"));
                } else assertTrue(conflicts.isEmpty());
            }
            assertNotNull(db.queryForObject("SELECT first_invite FROM besti_plan_team WHERE id=?",java.sql.Date.class,invite));
            app.mark(as(2),new Mark(vp,invite,null,0,"skip",null,"","","",false),null);
            assertEquals("skip",((Map<?,?>)vpRows.get().getFirst()).get("state"));
            app.mark(as(2),new Mark(vp,invite,null,1,"attended",null,"","","训练赛",false),null);
            assertEquals("attended",((Map<?,?>)vpRows.get().getFirst()).get("state"));
            app.mark(as(2),new Mark(vp,invite,null,2,"",null,"","","",false),null);
            assertEquals("official",((Map<?,?>)vpRows.get().getFirst()).get("state"));
            db.update("UPDATE besti_plan_round SET starts='2026-04-12',ends=NULL WHERE id=?",contest);
            assertEquals("official",((Map<?,?>)vpRows.get().getFirst()).get("state"));
            app.round(as(1),new Round(vp,1,2026,"invite","训练",java.time.LocalDate.of(2026,4,15),null,true,null));
            assertTrue(vpRows.get().isEmpty());
            app.mark(as(2),new Mark(contest,invite,null,ver,"",null,"","","",false),null);
            app.mark(as(4),new Mark(vp,other,null,0,"official",null,"","校内比赛","",false),null);
            assertEquals(false,((Map<?,?>)vpRows.get().getFirst()).get("automatic"));
            app.mark(as(4),new Mark(vp,other,null,1,"",null,"","","",false),null);
            for(String state:List.of("applied","quota","signed","wildcard","star","absent")) {
                var ex=assertThrows(ResponseStatusException.class,()->app.mark(as(2),new Mark(vp,invite,null,0,state,null,"","","",false),null));
                assertEquals(400,ex.getStatusCode().value());
            }
            app.mark(as(2),new Mark(contest,invite,null,0,"quota",null,"","","",false),null);
            app.mark(as(2),new Mark(contest,invite,null,1,"",null,"","","",false),null);
            app.mark(as(2),new Mark(contest,invite,null,0,"wildcard",null,"","","",false),null);
            long regional=(Long)app.team(as(2),new Team(null,0,2026,"regional","测试一队","",2L,3L,null,false,"")).getData();
            assertThrows(ResponseStatusException.class,()->app.mark(as(2),new Mark(finalRound,regional,null,0,"quota",5,"Ag","","",false),null));
            app.mark(as(2),new Mark(finalRound,regional,null,0,"quota",null,"","","",false),null);
            db.execute(migration);
            assertEquals("quota",db.queryForObject("SELECT state FROM besti_plan_entry WHERE round_id=?",String.class,finalRound));
            assertThrows(ResponseStatusException.class,()->app.mark(as(2),new Mark(vp,invite,null,0,"skip",5,"Ag","","",false),null));
            app.mark(as(2),new Mark(vp,invite,null,0,"attended",23,"Ag","备注","练习赛",false),file);
            UUID proof=db.queryForObject("SELECT image_id FROM besti_plan_entry WHERE round_id=?",UUID.class,vp);
            app.mark(as(2),new Mark(vp,invite,null,1,"skip",null,"","撞赛","练习赛",false),null);
            assertEquals(proof,db.queryForObject("SELECT image_id FROM besti_plan_entry WHERE round_id=? AND state='skip' AND note='撞赛'",UUID.class,vp));
            app.mark(as(2),new Mark(vp,invite,null,2,"",null,"","","",false),null);
            assertEquals(0,db.queryForObject("SELECT count(*) FROM besti_plan_entry WHERE round_id=?",Integer.class,vp));
            long w=db.queryForObject("SELECT min(id) FROM besti_plan_round WHERE kind='winter'",Long.class);
            db.update("INSERT INTO besti_plan_winter_feed(round_id,contest_id,starts_at,ends_at,published) VALUES (?,143814,'2027-01-27 14:00','2027-01-27 18:00',true)",w);
            db.update("INSERT INTO besti_plan_winter_result VALUES (?,12345,false),(?,23456,true)",w,w);
            java.util.function.Supplier<List<?>> winterRows=()->(List<?>)((Map<?,?>)app.view(as(2),2027).getBody().getData()).get("entries");
            assertEquals(1,winterRows.get().size());
            assertEquals("absent",((Map<?,?>)winterRows.get().getFirst()).get("state"));
            db.update("INSERT INTO signup_personal VALUES(3,4,'approved','12345')");
            assertTrue(winterRows.get().isEmpty());
            db.update("DELETE FROM signup_personal WHERE user_id=4");
            var yes=new Mark(w,null,2L,0,"attended",null,"","","",false);
            assertThrows(ResponseStatusException.class,()->app.mark(as(2),yes,null));
            assertThrows(ResponseStatusException.class,()->app.mark(as(1),new Mark(w,null,3L,0,"attended",null,"","","",false),null));
            app.mark(as(1),yes,null);
            assertEquals(1,winterRows.get().size());
            assertEquals("attended",((Map<?,?>)winterRows.get().getFirst()).get("state"));
            assertEquals(false,((Map<?,?>)winterRows.get().getFirst()).get("automatic"));
            db.update("DELETE FROM besti_plan_round WHERE season=2027 AND practice AND sort_order=3");
            db.execute(migration);
            assertEquals(12,db.queryForObject("SELECT count(*) FROM besti_plan_round WHERE season=2027 AND practice",Integer.class));
            assertEquals(1,db.queryForObject("SELECT count(*) FROM besti_plan_entry WHERE state='attended'",Integer.class));
            assertEquals(1,db.queryForObject("SELECT count(*) FROM signup_personal WHERE status='approved'",Integer.class));

            var station=new Round(null,0,2027,"invite","测试邀请赛",null,null,false,null,true,2);
            assertThrows(ResponseStatusException.class,()->app.round(as(2),station));
            long added=(Long)app.round(as(1),station).getData();
            assertEquals(2,db.queryForObject("SELECT seats FROM besti_plan_round WHERE id=?",Integer.class,added));
            assertThrows(ResponseStatusException.class,()->app.round(as(1),
                new Round(null,0,2027,"invite","市赛",null,null,false,null,false,1)));
            var quota=new Mark(finalRound,regional,null,1,"quota",null,"","","",false,null,false,false,false,
                "赛事外卡","以组委会确认为准","校队队长");
            assertThrows(ResponseStatusException.class,()->app.mark(as(2),quota,null));
            app.mark(as(1),quota,null);
            assertEquals("校队队长",db.queryForObject("SELECT quota_owner FROM besti_plan_entry WHERE round_id=?",String.class,finalRound));
            long practice=(Long)app.round(as(1),new Round(null,0,2026,"regional","区域训练",java.time.LocalDate.of(2026,4,15),null,true,null)).getData();
            var formal=(Long)app.round(as(1),new Round(null,0,2026,"regional","线下赛",java.time.LocalDate.of(2026,4,15),null,false,null)).getData();
            app.mark(as(2),new Mark(formal,regional,null,0,"signed",null,"","","",false),null);
            assertEquals(regional,db.queryForObject("SELECT team_id FROM besti_plan_vp_conflict WHERE round_id=?",Long.class,practice));
            assertEquals(0,db.queryForObject("SELECT count(*) FROM besti_plan_vp_conflict WHERE round_id=? AND team_id=?",Integer.class,vp,regional));
            assertNotNull(app.view(as(2),2026).getBody().getData());
        });
    }
}
