package com.cwnupaa.backend.service;

import com.cwnupaa.backend.controller.ResultImportController;
import com.cwnupaa.backend.service.ResultImportService.*;
import com.cwnupaa.backend.service.competitionimport.CompetitionSources;
import com.cwnupaa.backend.vo.UserProfileVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class ResultImportServiceTests {
    private final CompetitionSources sources=new CompetitionSources("");
    private static final String BLUE="赛事,日期,阶段,组别,姓名,奖项\n蓝桥杯省赛,2025-04-26,省赛,大学B组,样例甲,一等奖";
    private static final String GPLT="赛事,日期,姓名,奖项,成绩\n团体程序设计天梯赛,2025-04-19,样例甲,全国个人一等奖,252";
    private static final String XCPC="赛事,日期,队名,队员,奖项,排名,解题数,罚时,打星\nICPC区域赛,2025-10-12,甲队,样例甲/样例乙/新队员,铜牌,72,6,849,否";
    private static final String STAR="赛事,日期,队名,队员,奖项,打星\nCCPC邀请赛,2025-06-12,乙队,样例甲,优胜奖,是";
    private static MultipartFile file(String csv) {
        return new MockMultipartFile("files","成绩.csv","text/csv",csv.getBytes(StandardCharsets.UTF_8));
    }
    private static UserProfileVO admin(long id) {
        var a=new UserProfileVO();
        a.setRole("super_admin");
        a.setUserId(id);
        a.setAccountStatus("normal");
        a.setPermissions(List.of("manage_sys"));
        return a;
    }
    private CompetitionSources.Batch batch(String... csv) {
        return sources.read("自动",Arrays.stream(csv).map(ResultImportServiceTests::file).toList(),"",null);
    }

    @Test void templatesAndEndpointsAreRestricted() throws Exception {
        var actor=admin(1);
        var controller=new ResultImportController(new ResultImportService(null,null,null),sources);
        var mvc=standaloneSetup(controller).build();
        String path="/admin/results-import";
        mvc.perform(get(path+"/history")).andExpect(status().isUnauthorized());
        for(String family:List.of("蓝桥杯","天梯赛","XCPC")) {
            mvc.perform(get(path+"/template").param("family",family).requestAttr("user",actor))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control","private, no-store"))
                    .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        }
        actor.setPermissions(List.of("manage_user"));
        mvc.perform(get(path+"/template").param("family","蓝桥杯").requestAttr("user",actor)).andExpect(status().isForbidden());
        mvc.perform(multipart(path+"/preview").file((MockMultipartFile)file(BLUE)).requestAttr("user",actor))
                .andExpect(status().isForbidden());
        mvc.perform(post(path+"/confirm").contentType("application/json").content("{}").requestAttr("user",actor))
                .andExpect(status().isForbidden());
        for (String role:List.of("school_admin","student")) {
            actor.setPermissions(List.of("manage_sys"));
            actor.setRole(role);
            mvc.perform(get(path+"/history").requestAttr("user",actor)).andExpect(status().isForbidden());
        }
        actor.setRole("super_admin");
        actor.setAccountStatus("banned");
        mvc.perform(get(path+"/history").requestAttr("user",actor)).andExpect(status().isForbidden());
    }

    @Test void archiveKeepsStableLinksAndStarEvidenceButRejectsNonPublicSources() {
        String json="""
                [{"uid":"1234567890abcedf0123","event":"CCPC邀请赛","date":"2025-06-21",
                  "family":"CCPC","tier":"invitational","team":"甲队","members":["甲","乙","丙"],
                  "official":false,"equivalentContestAward":"铜牌","equivalentAwardChecked":true,
                  "equivalentAwardBasis":"按正式队奖牌线计算","sourceRefs":{},
                  "sources":[{"url":"https://heimaom.cn/#/contest/example"},{"url":"https://other.invalid"},
                    {"url":"/private/abc"},{"url":"https://test@cpcfinder.com/"}]}]
                """;
        var archive=new MockMultipartFile("files","records.json","application/json",json.getBytes(StandardCharsets.UTF_8));
        var batch=sources.read("自动",List.of(archive),"",null);
        assertThat(batch.entries()).hasSize(1);
        var item=ResultImportService.honor(batch.entries().getFirst().result(),1);
        assertThat(item).containsEntry("uid","1234567890abcedf0123").containsEntry("official",false)
                .containsEntry("equivalentContestAward","铜牌").containsEntry("contestAward","")
                .containsEntry("equivalentAwardBasis","按正式队奖牌线计算").containsEntry("equivalentAwardChecked",true)
                .containsEntry("sources",List.of(Map.of("name","XCPCRating","url","https://heimaom.cn/#/contest/example")));
    }

    @Test void onlyOneSourceAndLimitsApplyBeforeReading() {
        assertThatThrownBy(()->sources.read("自动",List.of(file(BLUE)),"https://board.xcpcio.com/icpc/50th/example",null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->sources.read("蓝桥杯",List.of(),"",null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->sources.read("自动",Collections.nCopies(9,file(BLUE)),"",null)).hasMessageContaining("8");
        var oversized=new MockMultipartFile("files","a.csv","text/csv",new byte[10485761]);
        assertThatThrownBy(()->sources.read("自动",List.of(oversized),"",null)).hasMessageContaining("10 MiB");
        var large=new MockMultipartFile("files","a.csv","text/csv",new byte[5*1024*1024]);
        assertThatThrownBy(()->sources.read("自动",Collections.nCopies(7,large),"",null)).hasMessageContaining("32 MiB");
        assertThatThrownBy(()->sources.read("其他",List.of(file(BLUE)),"",null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->sources.read("自动",List.of(new MockMultipartFile("files","x.exe",null,new byte[]{1})),"",null))
                .hasMessageContaining("模板");
    }

    @Test void realNameAndWithinBatchChecksAreConservative() {
        var a=new ResultImportPlan.Account(1L,"A");
        var b=new ResultImportPlan.Account(2L,"B");
        var plan=new ResultImportPlan(Map.of("样例甲",List.of(a),"重名",List.of(a,b)),List.of(),List.of());
        var mixed=batch(BLUE,GPLT,XCPC,STAR,BLUE,BLUE.replace("样例甲","重名"),BLUE.replace("样例甲","外校"),
                BLUE.replace("2025-04-26",""));
        var d=plan.review(mixed.entries());
        assertThat(d).extracting(ResultImportPlan.Decision::status)
                .containsExactly("ready","ready","ready","ready","duplicate","conflict","unmatched","invalid");
        assertThat(plan.review(batch(XCPC.replace("ICPC区域赛","ICPC预选赛")).entries()).getFirst().status()).isEqualTo("invalid");
        assertThat(d.get(2).owners()).hasSize(1);
        assertThat(d.get(3).publicRow(4)).containsEntry("result","打星打铁").doesNotContainKeys("userId","number");
        assertThat(plan.review(batch(BLUE,BLUE,BLUE.replace("一等奖","二等奖")).entries()))
                .extracting(ResultImportPlan.Decision::status).containsOnly("conflict");
        assertThat(plan.review(batch(XCPC,XCPC.replace("甲队","A team").replace("ICPC","2025 ICPC")).entries()))
                .extracting(ResultImportPlan.Decision::status).containsOnly("conflict");
    }

    @Test void fallbackOnlyFillsMissingDates() {
        var date=LocalDate.of(2024,5,3);
        var data=sources.read("自动",List.of(file(BLUE),file(GPLT.replace("2025-04-19",""))),"",date);
        assertThat(data.entries()).extracting(e->e.result().date()).containsExactly(LocalDate.of(2025,4,26),date);
    }

    @Test void excludesTeamAndLocalGpltAwardsEvenWhenStageIsOmitted() {
        var results=batch(GPLT+"\n天梯赛全国团体奖,2025-04-19,样例乙,一等奖,880\n天梯赛省赛,2025-04-19,样例丙,一等奖,220");
        assertThat(results.entries()).hasSize(1);
    }

    @Test void rejectsContradictoryStages() {
        assertThatThrownBy(()->batch(BLUE.replace(",省赛,",",国赛,"))).hasMessageContaining("不一致");
        assertThatThrownBy(()->batch(XCPC.replace("赛事,日期","赛事,阶段,日期").replace("区域赛,","区域赛,邀请赛,")))
                .hasMessageContaining("不一致");
    }

    @Nested
    @EnabledIfEnvironmentVariable(named="PLANNER_TEST_PORT",matches="[0-9]+")
    class Database {
        private final String schema="result_import_"+UUID.randomUUID().toString().replace("-","");
        private JdbcTemplate db;
        private JdbcTemplate owner;
        private HistoricalAwardService history;
        private ResultImportService service;
        private TransactionTemplate tx;
        private final UserProfileVO actor=admin(1);
        private final AtomicInteger events=new AtomicInteger();

        @BeforeEach void setup() throws Exception {
            String url="jdbc:postgresql://127.0.0.1:"+System.getenv("PLANNER_TEST_PORT")+"/postgres";
            owner=new JdbcTemplate(new DriverManagerDataSource(url,"postgres",""));
            owner.execute("CREATE SCHEMA "+schema);
            var ds=new DriverManagerDataSource(url+"?currentSchema="+schema,"postgres","");
            db=new JdbcTemplate(ds);
            tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
            history=new HistoricalAwardService(db);
            service=new ResultImportService(db,history,event->events.incrementAndGet());
            db.execute("""
                    CREATE TABLE users(user_id bigint PRIMARY KEY, user_name text, real_name text, number_id text,
                        account_status text DEFAULT 'normal', major_id bigint DEFAULT 1);
                    CREATE TABLE major(major_id bigint PRIMARY KEY,school_id bigint);
                    CREATE TABLE school(school_id bigint PRIMARY KEY,university_id bigint);
                    CREATE TABLE university(university_id bigint PRIMARY KEY,university_name text);
                    INSERT INTO major VALUES(1,1),(2,2);
                    INSERT INTO school VALUES(1,1),(2,2);
                    INSERT INTO university VALUES(1,'北京电子科技学院'),(2,'其他学校');
                    INSERT INTO users(user_id,user_name,real_name,number_id) VALUES(1,'operator','管理员',''),
                        (2,'studentA','样例甲','001'),(3,'studentB','样例乙','002');
                    INSERT INTO users VALUES(4,'other','样例甲','003','normal',2),(5,'disabled','样例甲','004','banned',1);
                    CREATE TABLE sys_intro(category text,content text,operator_id bigint,update_time timestamp);
                    INSERT INTO sys_intro(category,content) VALUES('honors','');
                    CREATE TABLE association_member(id bigint);
                    CREATE TABLE rating_term_record(id bigint);
                    CREATE TABLE rating_composition(id bigint);
                    """);
            for (String migration:List.of("team_space","roles_awards","xcpc_awards","history_claims",
                    "competition_points","contest_score","result_import","result_import")) {
                db.execute(Files.readString(Path.of("../SQL/migration_besti_"+migration+".sql")));
            }
        }

        @AfterEach void cleanup() {
            if (owner!=null) owner.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
        }

        private Summary apply(Preview preview,Integer... ids) {
            return tx.execute(status->service.confirm(actor,new Confirm(preview.token(),List.of(ids))));
        }

        @Test void missingDatesArePatchedByEventWithoutReuploadOrLosingOtherDates() {
            var source=batch(BLUE,GPLT.replace("2025-04-19",""),XCPC.replace("2025-10-12",""),
                    GPLT.replace("2025-04-19","").replace("样例甲","样例乙"));
            var before=service.preview(actor,source);
            assertThat(before.dateGroups()).extracting(DateGroup::id).containsExactly(2,3);
            assertThat(before.dateGroups().getFirst().count()).isEqualTo(2);
            LocalDate date=LocalDate.of(2025,4,19);
            assertThatThrownBy(()->service.setDate(admin(3),new SetDate(before.token(),2,date)))
                    .isInstanceOf(ResponseStatusException.class);
            assertThatThrownBy(()->service.setDate(actor,new SetDate(before.token(),1,date)))
                    .hasMessageContaining("缺失");
            var first=service.setDate(actor,new SetDate(before.token(),2,date));
            assertThat(first.items()).extracting(r->r.get("date")).containsExactly("2025-04-26","2025-04-19","","2025-04-19");
            assertThatThrownBy(()->apply(before,1)).isInstanceOf(ResponseStatusException.class);
            assertThat(service.recent(actor)).isEmpty();
            var next=service.setDate(actor,new SetDate(first.token(),3,LocalDate.of(2025,10,12)));
            assertThat(next.items()).extracting(r->r.get("status")).containsOnly("ready");
            var cleared=service.setDate(actor,new SetDate(next.token(),2,null));
            assertThat(cleared.items()).extracting(r->r.get("date")).containsExactly("2025-04-26","","2025-10-12","");
            assertThat(apply(cleared,1,3).imported()).isEqualTo(2);
        }

        @Test void importsAllFamiliesAndPreservesOldRecordsAndPhotos() throws Exception {
            var boards=new HistoricalResultBoards(db,new ObjectMapper());
            var preview=service.preview(actor,batch(BLUE,GPLT,XCPC,STAR,BLUE,BLUE.replace("样例甲","未知")));
            assertThat(service.recent(actor)).isEmpty();
            assertThat(preview.items()).extracting(r->r.get("status")).containsExactly("ready","ready","ready","ready","duplicate","unmatched");
            assertThatThrownBy(()->apply(preview,5)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(()->apply(preview,6)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(()->apply(preview,1,1)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(()->apply(preview,0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(()->service.confirm(admin(3),new Confirm(preview.token(),List.of(1)))).isInstanceOf(ResponseStatusException.class);
            var receipt=apply(preview,1,2);
            assertThat(receipt.imported()).isEqualTo(2);
            assertThat(receipt.linked()).isEqualTo(2);
            assertThatThrownBy(()->apply(preview,1)).isInstanceOf(ResponseStatusException.class);
            assertThat(boards.personal(2L)).hasSize(2);
            assertThat(boards.individualAwards(2L)).extracting(HistoricalResultBoards.IndividualAward::award)
                    .containsExactlyInAnyOrder("省赛一等奖","全国个人一等奖");
            assertThat(boards.individualAwards(null)).extracting(HistoricalResultBoards.IndividualAward::score).contains(252);
            db.update("UPDATE besti_member_record SET contest_stage=NULL WHERE family='天梯赛'");
            db.update("UPDATE sys_intro SET content=?","[{\"title\":\"原有照片\",\"imageUrl\":\"/original.png\"}]");
            var next=service.preview(actor,batch(BLUE,GPLT,XCPC,STAR));
            assertThat(next.items()).extracting(r->r.get("status")).containsExactly("duplicate","duplicate","ready","ready");
            var done=apply(next,3,4);
            assertThat(done.linked()).isEqualTo(3);
            assertThat(events.get()).isEqualTo(2);
            assertThat(boards.personal(2L)).hasSize(4);
            assertThat(boards.personal(3L)).hasSize(1);
            assertThat(boards.personal(4L)).isEmpty();
            assertThat(db.queryForObject("SELECT content FROM sys_intro",String.class)).contains("original.png","优胜奖")
                    .doesNotContain("operator","studentA","number_id","成绩.csv");
            assertThat(db.queryForObject("SELECT count(*) FROM besti_honor_link WHERE status='waiting'",Integer.class)).isOne();
            assertThat(db.queryForObject("SELECT count(*) FROM besti_member_record WHERE import_batch_id IS NOT NULL",Integer.class)).isEqualTo(5);
            assertThat(db.queryForObject("SELECT count(*) FROM besti_member_record r WHERE "+
                    com.cwnupaa.backend.utils.BestiRecordPolicy.COUNTED_AWARD_SQL,Integer.class)).isEqualTo(4);
            var same=service.preview(actor,batch(BLUE,GPLT,XCPC,STAR,XCPC.replace("甲队","A team"),BLUE.replace("一等奖","二等奖")));
            assertThat(same.items()).extracting(r->r.get("status")).containsExactly(
                    "duplicate","duplicate","duplicate","duplicate","conflict","conflict");
            assertThat(service.recent(actor)).extracting(History::family).containsExactly("XCPC","蓝桥杯、天梯赛");
            var admin=admin(2);
            assertThat(history.list(admin,"","",true)).containsEntry("total",2);
            db.execute("CREATE TABLE certificate_level(level_type text,rank_type text,base_rating int)");
            var points=new MemberAwardRatingService(db);
            assertThat(points.approvedAwards().stream().filter(a->a.userId()==2).mapToInt(MemberAwardRatingService.Award::points).sum()).isEqualTo(1350);
            db.update("UPDATE users SET number_id='999' WHERE user_id=2");
            assertThat(boards.personal(2L)).isEmpty();
            assertThat(boards.individualAwards(null)).isEmpty();
            assertThat(points.approvedAwards().stream().filter(a->a.userId()==2)).isEmpty();
            assertThat(boards.personal(3L)).hasSize(1);
        }

        @Test void differentSoftwareProjectsCanShareAnEventDate() {
            var cpp=BLUE.replace("蓝桥杯省赛","蓝桥杯省赛（类别Ⅰ，C/C++程序设计，大学B组）");
            var python=cpp.replace("C/C++","Python");
            var preview=service.preview(actor,batch(cpp,python));
            assertThat(preview.items()).extracting(r->r.get("status")).containsOnly("ready");
            apply(preview,1);
            var next=service.preview(actor,batch(cpp.replace("C/C++","C++"),python));
            assertThat(next.items()).extracting(r->r.get("status")).containsExactly("duplicate","ready");
            apply(next,2);
            assertThat(new HistoricalResultBoards(db,new ObjectMapper()).individualAwards(null)).hasSize(2);
        }

        @Test void twoConcurrentConfirmationsCannotDoubleCount() throws Exception {
            var first=service.preview(actor,batch(XCPC,BLUE));
            var second=service.preview(actor,batch(XCPC,BLUE));
            try (var pool=Executors.newFixedThreadPool(2)) {
                var attempts=List.of(first,second).stream().map(p->pool.submit(()->{
                    try {apply(p,1,2);return true;}
                    catch (ResponseStatusException ex) {assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);return false;}
                })).toList();
                assertThat(List.of(attempts.getFirst().get(),attempts.getLast().get())).containsExactlyInAnyOrder(true,false);
            }
            assertThat(service.recent(actor)).hasSize(1);
            assertThat(db.queryForObject("SELECT count(*) FROM besti_member_record",Integer.class)).isEqualTo(3);
            assertThat(events.get()).isOne();
        }

        @Test void ownerChangesAndFailureToLinkRollBackEverything() {
            var preview=service.preview(actor,batch(XCPC,BLUE));
            db.update("UPDATE users SET number_id='999' WHERE user_id=2");
            assertThat(assertThrows(ResponseStatusException.class,()->apply(preview,1,2)).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            db.update("UPDATE users SET number_id='001' WHERE user_id=2");
            db.execute("ALTER TABLE besti_honor_audit ADD CONSTRAINT simulate_outage CHECK(false)");
            assertThatThrownBy(()->apply(preview,1,2)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(service.recent(actor)).isEmpty();
            assertThat(db.queryForObject("SELECT count(*) FROM besti_member_record",Integer.class)).isZero();
            assertThat(db.queryForObject("SELECT content FROM sys_intro",String.class)).isEmpty();
            assertThat(events.get()).isZero();
        }
    }
}
