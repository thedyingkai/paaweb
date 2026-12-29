package com.cwnupaa.backend.service;

import com.cwnupaa.backend.service.competitionimport.CompetitionSources;
import com.cwnupaa.backend.service.competitionimport.IncomingResult;
import com.cwnupaa.backend.utils.BestiRecordPolicy;
import com.cwnupaa.backend.utils.SecurityUtils;
import com.cwnupaa.backend.vo.UserProfileVO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.IntStream;

import static com.cwnupaa.backend.service.HistoricalAwardService.SCHOOL;
import static com.cwnupaa.backend.service.ResultImportPlan.*;

@Service
public class ResultImportService {
    private final JdbcTemplate db;
    private final HistoricalAwardService history;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json = new ObjectMapper();
    private final Cache<UUID,Pending> previews = Caffeine.newBuilder().maximumSize(12)
            .expireAfterWrite(Duration.ofMinutes(15)).build();

    private record Pending(long actor, CompetitionSources.Batch batch, List<Decision> decisions,
                           Map<Integer,List<Integer>> missing) {}
    public record Confirm(UUID token, List<Integer> ids) {}
    public record SetDate(UUID token, int group, LocalDate date) {}
    public record DateGroup(int id, String event, String family, String stage, String date, int count) {}
    public record Preview(UUID token, List<Map<String,Object>> items, List<String> warnings, boolean scanned,
                          List<DateGroup> dateGroups) {}
    public record Summary(long batchId, int imported, int linked) {}
    public record History(long batchId, String family, int imported, int linked, String createdAt, String operator) {}

    public ResultImportService(JdbcTemplate db, HistoricalAwardService history, ApplicationEventPublisher events) {
        this.db = db;
        this.history = history;
        this.events = events;
    }

    public static UserProfileVO check(UserProfileVO user) {
        if (user==null || user.getUserId()==null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录");
        if ("school_admin".equals(user.getRole()) || !SecurityUtils.hasPermission(user,"manage_sys"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"仅系统管理员可导入比赛成绩");
        return user;
    }

    @Transactional(readOnly=true)
    public Preview preview(UserProfileVO actor, CompetitionSources.Batch batch) {
        check(actor);
        // Only rows that arrived without a date are editable. The first row identifies each event.
        record Contest(String family, String stage, String title) {}
        Map<Contest,List<Integer>> groups = new LinkedHashMap<>();
        for (int i=0; i<batch.entries().size(); i++) {
            var r = batch.entries().get(i).result();
            if (r.date()==null && !r.event().isBlank()) {
                var key = new Contest(r.family(), r.stage(), r.event());
                groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(i);
            }
        }
        Map<Integer,List<Integer>> missing = new LinkedHashMap<>();
        for (var rows:groups.values()) missing.put(rows.getFirst()+1, List.copyOf(rows));
        return prepare(actor, batch, missing);
    }

    private Preview prepare(UserProfileVO actor, CompetitionSources.Batch batch, Map<Integer,List<Integer>> missing) {
        var decisions = review(batch, catalog(false), false);
        var token=UUID.randomUUID();
        previews.put(token,new Pending(actor.getUserId(),batch,decisions,missing));
        var items=IntStream.range(0,decisions.size()).mapToObj(i->decisions.get(i).publicRow(i+1)).toList();
        var dates=missing.entrySet().stream().map(g -> {
            var r = batch.entries().get(g.getValue().getFirst()).result();
            return new DateGroup(g.getKey(),r.event(),r.family(),r.stage(),Objects.toString(r.date(),""),g.getValue().size());
        }).toList();
        return new Preview(token,items,batch.warnings(),batch.scanned(),dates);
    }

    @Transactional(readOnly=true)
    public Preview setDate(UserProfileVO actor, SetDate input) {
        check(actor);
        if (input==null || input.token()==null) throw changed();
        var pending = previews.getIfPresent(input.token());
        if (pending==null || pending.actor()!=actor.getUserId()) throw changed();
        var rows = pending.missing().get(input.group());
        if (rows==null) throw new IllegalArgumentException("只能补充预览中缺失的比赛日期");
        if (input.date()!=null && (input.date().getYear()<1970 || input.date().isAfter(BestiRecordPolicy.today())))
            throw new IllegalArgumentException("请填写已经举行的比赛日期");
        var batch = pending.batch();
        var entries = new ArrayList<>(batch.entries());
        for (int index:rows) {
            var entry = entries.get(index);
            entries.set(index, new CompetitionSources.Entry(entry.origin(), entry.result().withDate(input.date())));
        }
        var updated = new CompetitionSources.Batch(batch.family(), List.copyOf(entries), batch.warnings(), batch.scanned());
        var preview = prepare(actor, updated, pending.missing());
        previews.invalidate(input.token());
        return preview;
    }

    private static ResponseStatusException changed() {
        return new ResponseStatusException(HttpStatus.CONFLICT,"预览已失效或成绩、实名信息已变化，请重新读取");
    }

    @Transactional
    public Summary confirm(UserProfileVO actor, Confirm input) {
        check(actor);
        if (input==null || input.token()==null || input.ids()==null || input.ids().isEmpty() ||
                input.ids().size()>CompetitionSources.MAX_ITEMS || new HashSet<>(input.ids()).size()!=input.ids().size())
            throw new IllegalArgumentException("请选择要导入的记录，不能重复勾选");
        var pending = previews.getIfPresent(input.token());
        if (pending==null || pending.actor()!=actor.getUserId()) throw changed();
        for (Integer id:input.ids()) if (id==null || id<1 || id>pending.decisions().size() ||
                !pending.decisions().get(id-1).ready()) throw new IllegalArgumentException("所选记录中包含不可导入的成绩");

        // Same lock order as claims and photo editing. Double submissions re-read the committed catalog.
        var archive=catalog(true);
        if (previews.getIfPresent(input.token())!=pending) throw changed();
        var fresh=review(pending.batch(),archive,true);
        var selected = new ArrayList<Decision>();
        for (var id:input.ids()) {
            var decision=fresh.get(id-1);
            if (!pending.decisions().get(id-1).equals(decision)) throw changed();
            selected.add(decision);
        }
        int linked=selected.stream().mapToInt(d->d.owners().size()).sum();
        String family=String.join("、",selected.stream().map(d->d.entry().result().family())
                .map(f->BestiRecordPolicy.isXcpc(f)?"XCPC":f).distinct().toList());
        long batchId=Objects.requireNonNull(db.queryForObject(
                "INSERT INTO besti_result_import(actor_id,family,imported,linked) VALUES(?,?,?,?) RETURNING id",
                Long.class,actor.getUserId(),family,selected.size(),linked));

        var teams=new LinkedHashMap<String,List<Owner>>();
        int sortOrder=archive.stream().map(h->h.get("sortOrder")).filter(Number.class::isInstance)
                .mapToInt(v->((Number)v).intValue()).max().orElse(-1);
        var confirmedUsers=new HashSet<Long>();
        for (var d:selected) {
            var result=d.entry().result();
            if (BestiRecordPolicy.isXcpc(result.family())) {
                var item=honor(result,++sortOrder);
                String uid=item.get("uid").toString();
                if (teams.put(uid,d.owners())!=null) throw changed();
                archive.add(item);
            } else {
                var user=d.owners().getFirst().account();
                if (confirmedUsers.add(user.id())) db.update("""
                        INSERT INTO besti_result_identity(batch_id,user_id,real_name,student_number)
                        VALUES (?,?,?,?)
                        """,batchId,user.id(),result.members().getFirst(),user.number());
                writeIndividual(result,user.id(),actor.getUserId(),batchId);
            }
        }
        if (!teams.isEmpty()) {
            String content;
            try { content=json.writeValueAsString(archive); }
            catch (Exception e) { throw new IllegalStateException("无法保存校队战绩",e); }
            if (db.update("UPDATE sys_intro SET content=?,update_time=now(),operator_id=? WHERE category='honors'",
                    content,actor.getUserId())!=1) throw changed();
            history.linkImported(actor,teams,batchId);
        }
        if (linked>0) RatingRefreshRequested.publish(events);
        previews.invalidate(input.token());
        return new Summary(batchId,selected.size(),linked);
    }

    public List<History> recent(UserProfileVO actor) {
        check(actor);
        return db.query("""
                SELECT b.id,b.family,b.imported,b.linked,
                       to_char(b.created_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI'),u.user_name
                  FROM besti_result_import b JOIN users u ON b.actor_id=u.user_id
                 ORDER BY b.id DESC LIMIT 20
                """,(rs,i)->new History(rs.getLong(1),rs.getString(2),rs.getInt(3),rs.getInt(4),
                rs.getString(5),rs.getString(6)));
    }

    private List<Map<String,Object>> catalog(boolean lock) {
        var values=db.queryForList("SELECT content FROM sys_intro WHERE category='honors'"+(lock?" FOR UPDATE":""),String.class);
        if (values.size()!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"请检查荣誉墙档案配置");
        if (values.getFirst()==null || values.getFirst().isBlank()) return new ArrayList<>();
        try {
            List<Map<String,Object>> rows=json.readValue(values.getFirst(),new TypeReference<>(){});
            if (rows!=null && !rows.contains(null)) return rows;
        } catch (Exception ignored) { /* Never replace an invalid catalog with an empty one. */ }
        throw new ResponseStatusException(HttpStatus.CONFLICT,"荣誉墙原有数据格式异常，已停止导入");
    }

    private List<Decision> review(CompetitionSources.Batch batch,List<Map<String,Object>> archive,boolean lock) {
        Map<String,List<Account>> accounts=new HashMap<>();
        for (var row:db.queryForList(HistoricalAwardService.IDENTITY_SQL+"AND v.university_name=? ORDER BY u.user_id"+
                (lock?" FOR SHARE OF u":""),SCHOOL)) {
            String name=Objects.toString(row.get("real_name"),"").strip();
            if (!name.isEmpty()) accounts.computeIfAbsent(name,k->new ArrayList<>()).add(
                    new Account(((Number)row.get("user_id")).longValue(),Objects.toString(row.get("number_id"),"").strip()));
        }
        var prior=db.query("""
                SELECT user_id,family,title,start_date,contest_stage,award_division,award_grade,contest_score,status
                  FROM besti_member_record
                 WHERE family IN ('蓝桥杯','天梯赛','ICPC','CCPC')
                   AND (family<>'天梯赛' OR (award_division='个人奖' AND award_level='国家级'))
                   AND (kind='award' OR history_link_id IS NOT NULL) AND status IN ('verified','pending')
                """+(lock?" FOR SHARE":""),
                (rs,i)->new Prior(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getObject(4,LocalDate.class),
                        rs.getString(5),rs.getString(6),rs.getString(7),rs.getObject(8,Integer.class),rs.getString(9)));
        return new ResultImportPlan(accounts,prior,archive).review(batch.entries());
    }

    private void writeIndividual(IncomingResult r,long user,long actor,long batchId) {
        String level="天梯赛".equals(r.family()) ? "国家级" : BestiRecordPolicy.recognizedLevel(r.family(),r.stage());
        db.update("""
                INSERT INTO besti_member_record(user_id,kind,family,title,organization,result,team_name,start_date,
                  status,reviewed_by,created_by,award_level,award_grade,contest_stage,award_division,contest_score,import_batch_id)
                VALUES (?,'award',?,?,?,?,?,?,'verified',?,?,?,?,?,?,?,?)
                """,user,r.family(),r.event(),SCHOOL,label(r),r.team(),r.date(),actor,actor,level,
                r.award(),r.stage(),r.division(),r.score(),batchId);
    }

    static Map<String,Object> honor(IncomingResult r,int order) {
        var h=new LinkedHashMap<String,Object>();
        String identity=String.join("\n",r.family(),r.stage(),r.date().toString(),r.team());
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            h.put("uid",HexFormat.of().formatHex(digest,0,10));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        var evidence=r.evidence();
        if (!evidence.uid().isEmpty()) h.put("uid",evidence.uid());
        if (!evidence.basis().isBlank()) h.put(r.starred()?"equivalentAwardBasis":"awardBasis",evidence.basis());
        if (r.starred() && (evidence.checked() || !r.award().isBlank())) h.put("equivalentAwardChecked",true);
        h.put("event",r.event());
        h.put("title",r.event()+" · "+label(r));
        h.put("family",r.family());
        h.put("tier",r.stage());
        h.put("date",r.date().toString());
        h.put("academicYear",r.academicYear().isBlank()?Integer.toString(r.date().getYear()):r.academicYear());
        h.put("location",r.location());
        h.put("team",r.team());
        h.put("members",r.members());
        h.put("official",!r.starred());
        String medal="优胜奖".equals(r.award())?"":r.award();
        h.put("award",r.starred()?"":medal);
        h.put("contestAward",r.starred()?"":r.award());
        h.put("equivalentAward",r.starred()?medal:"");
        h.put("equivalentContestAward",r.starred()?r.award():"");
        if (!r.award().isBlank()) {
            h.put(r.starred()?"equivalentAwardGrade":"awardGrade",BestiRecordPolicy.XCPC_AWARD_GRADES.get(r.award()));
            h.put(r.starred()?"equivalentAwardLevel":"awardLevel",BestiRecordPolicy.recognizedLevel(r.family(),r.stage()));
        }
        h.put("rank",r.rank());
        h.put("officialRank",r.officialRank());
        h.put("equivalentRank",r.equivalentRank());
        h.put("solved",r.solved());
        h.put("penalty",r.penalty());
        if(r.score()!=null) h.put("score",r.score());
        h.put("totalTeams",r.totalTeams());
        h.put("totalOfficialTeams",r.totalOfficialTeams());
        var sources=new ArrayList<Map<String,String>>();
        if (!r.source().isBlank()) sources.add(Map.of("name","XCPCIO","url",r.source()));
        for (String source:List.of("XCPCRating","CPCFinder","RankLand")) {
            if (evidence.sources().containsKey(source)) sources.add(Map.of("name",source,"url",evidence.sources().get(source)));
        }
        h.put("sources",sources);
        h.put("sourceRefs",r.source().isBlank()?Map.of():Map.of("xcpcio",r.source().substring("https://board.xcpcio.com/".length())));
        h.put("imageUrl","");
        h.put("notes","");
        h.put("sortOrder",order);
        return h;
    }
}
