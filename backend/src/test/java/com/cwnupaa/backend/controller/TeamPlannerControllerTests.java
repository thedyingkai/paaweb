package com.cwnupaa.backend.controller;

import com.cwnupaa.backend.vo.UserProfileVO;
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
        TeamPlannerController app=new TeamPlannerController(db);
        assertEquals(401, assertThrows(ResponseStatusException.class,
            ()->app.view(new MockHttpServletRequest(),2026)).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class,()->app.view(as(12),2026)).getStatusCode().value());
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
        var app=new TeamPlannerController(db);
        var bytes=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(32,32,BufferedImage.TYPE_INT_RGB),"png",bytes);
        var file=new MockMultipartFile("image","sample.png","image/png",bytes.toByteArray());
        var migration=Files.readString(Path.of("../SQL/migration_besti_team_planner.sql")).replace("BEGIN;","").replace("COMMIT;","");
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
                  status smallint,event_start timestamp,signup_end timestamp);
                INSERT INTO event VALUES (3,'2027 牛客寒假算法基础集训营','NOWCODER','squad',0,1,'2027-01-27','2027-01-04');
                CREATE TABLE signup_personal(event_id bigint,user_id bigint,status text);
                INSERT INTO signup_personal VALUES (3,2,'approved'),(3,3,'pending');
                """);
            db.execute(migration);
            db.execute(migration);
            assertEquals(16,db.queryForObject("SELECT count(*) FROM besti_plan_round",Integer.class));
            assertEquals(10,db.queryForObject("SELECT count(DISTINCT starts) FROM besti_plan_round WHERE kind='summer' AND season=2026",Integer.class));
            assertEquals("2026-07-17",db.queryForObject("SELECT min(starts)::text FROM besti_plan_round WHERE kind='summer'",String.class));
            assertEquals("2026-08-19",db.queryForObject("SELECT max(starts)::text FROM besti_plan_round WHERE kind='summer'",String.class));
            assertThrows(ResponseStatusException.class,()->app.view(as(5),2026));
            assertEquals(200,app.view(as(2),2026).getStatusCode().value());
            var team=new Team(null,0,2026,"summer","测试队","Test",2L,3L,null,true,"");
            assertThrows(ResponseStatusException.class,()->app.team(as(4),team));
            long id=(Long)app.team(as(2),team).getData();
            db.update("UPDATE besti_plan_team SET series_rank=123 WHERE id=?",id);
            var summer=(Map<?,?>)app.view(as(2),2026).getBody().getData();
            var earlier=(Map<?,?>)app.view(as(2),2025).getBody().getData();
            assertEquals(123,((Map<?,?>)((List<?>)summer.get("teams")).getFirst()).get("series_rank"));
            assertTrue(((List<?>)earlier.get("teams")).isEmpty());
            assertTrue(((List<?>)earlier.get("rounds")).isEmpty());
            assertTrue(((List<?>)earlier.get("signups")).isEmpty());
            assertThrows(ResponseStatusException.class,()->app.team(as(2),team));
            app.change(as(4),id,"enter",1);
            assertThrows(ResponseStatusException.class,()->app.change(as(4),id,"leave",1));
            app.change(as(4),id,"leave",2);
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
            long w=db.queryForObject("SELECT min(id) FROM besti_plan_round WHERE kind='winter'",Long.class);
            var yes=new Mark(w,null,2L,0,"attended",null,"","","",false);
            assertThrows(ResponseStatusException.class,()->app.mark(as(2),yes,null));
            assertThrows(ResponseStatusException.class,()->app.mark(as(1),new Mark(w,null,3L,0,"attended",null,"","","",false),null));
            app.mark(as(1),yes,null);
            assertEquals(1,db.queryForObject("SELECT count(*) FROM besti_plan_entry WHERE state='attended'",Integer.class));
            assertEquals(1,db.queryForObject("SELECT count(*) FROM signup_personal WHERE status='approved'",Integer.class));
        });
    }
}
