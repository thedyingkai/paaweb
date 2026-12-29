package com.cwnupaa.backend.controller;

import com.cwnupaa.backend.common.Result;
import com.cwnupaa.backend.service.ForumImageService;
import com.cwnupaa.backend.service.SelectionService;
import com.cwnupaa.backend.utils.BestiRecordPolicy;
import com.cwnupaa.backend.utils.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

/** Internal season worksheets. No write path into official event signups, awards or user roles. */
@RestController
@RequestMapping("/team-space/planner")
public class TeamPlannerController {
    private final JdbcTemplate db;
    private final SelectionService selection;

    public TeamPlannerController(JdbcTemplate db,SelectionService selection) {
        this.db = db;
        this.selection = selection;
    }

    static final Set<String> KINDS = Set.of("winter", "summer", "invite", "online", "regional");
    static final Set<String> STATES = Set.of("applied", "quota", "signed", "wildcard", "star", "skip", "attended", "absent", "official");
    static final Set<String> AWARDS = Set.of("", "Au", "Ag", "Cu", "Fe");
    record Person(long id, String name, boolean captain) {}
    record Access(long id, boolean manager, Map<Long, Person> members) {}
    public record Team(Long id, int version, int season, String kind, String name, String english,
                       Long captain, Long first, Long second, boolean recruiting, String note) {}
    public record Round(Long id, int version, int season, String kind, String label,
                        LocalDate starts, LocalDate ends, boolean practice, Long eventId, Boolean invitational,Integer seats) {
        public Round(Long id,int version,int season,String kind,String label,LocalDate starts,LocalDate ends,boolean practice,Long eventId) {
            this(id,version,season,kind,label,starts,ends,practice,eventId,null,null);
        }
    }
    public record Mark(long roundId, Long teamId, Long personalId, int version, String state,
                       Integer ranking, String award, String note, String practiceName, boolean removeImage,
                       LocalDateTime trainedAt, boolean verified, boolean substitute, boolean played,
                       String quotaSource, String quotaConditions, String quotaOwner) {
        public Mark(long roundId,Long teamId,Long personalId,int version,String state,Integer ranking,String award,
                    String note,String practiceName,boolean removeImage) {
            this(roundId,teamId,personalId,version,state,ranking,award,note,practiceName,removeImage,null,false,false,false,null,null,null);
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Result<String>> error(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).cacheControl(CacheControl.noStore())
            .body(Result.error(e.getStatusCode().value(), e.getReason()));
    }
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Result<String>> duplicate() {
        return error(new ResponseStatusException(CONFLICT, "队名或场次重复，请刷新后检查"));
    }
    static void check(boolean pass, HttpStatus status, String message) {
        if (!pass) throw new ResponseStatusException(status, message);
    }
    static String text(String value, int limit, boolean required) {
        String v = Objects.toString(value, "").strip();
        check(!required || !v.isBlank(), BAD_REQUEST, "请填写必填信息");
        check(v.length() <= limit && v.indexOf('\0') < 0, BAD_REQUEST, "文字过长或含有无效字符");
        return v;
    }
    static void scope(int year, String kind) {
        check(year >= 2000 && year <= 2100 && kind != null && KINDS.contains(kind), BAD_REQUEST, "赛季或比赛类别有误");
    }
    private Access access(HttpServletRequest request) {
        var u = SecurityUtils.currentUser(request);
        check(u != null && u.getUserId() != null, UNAUTHORIZED, "请先登录");
        check("normal".equals(u.getAccountStatus()), FORBIDDEN, "账号尚未通过认证或已停用");
        boolean admin = SecurityUtils.hasPermission(u,"manage_user") || SecurityUtils.hasPermission(u,"manage_sys");
        LocalDate today = BestiRecordPolicy.today();
        Map<Long,Person> members = new LinkedHashMap<>();
        db.query("""
            SELECT u.user_id, COALESCE(NULLIF(u.real_name,''),NULLIF(m.real_name,''),u.user_name) AS name,
                   m.term,m.start_date,m.end_date,m.position
            FROM association_member m JOIN users u ON u.user_id=m.user_id
            WHERE m.department='ACM 校队' AND m.position IN ('校队队长','队员') AND u.account_status='normal'
            ORDER BY m.sort_order, u.user_id
            """, rs -> {
                var term=BestiRecordPolicy.termDates(rs.getString("term"));
                var start=rs.getObject("start_date",LocalDate.class);
                var end=rs.getObject("end_date",LocalDate.class);
                if (!"current".equals(BestiRecordPolicy.positionStatus(start==null?term[0]:start,end==null?term[1]:end,today))) return;
                long id=rs.getLong("user_id");
                boolean captain="校队队长".equals(rs.getString("position"));
                if (captain || !members.containsKey(id)) members.put(id,new Person(id,rs.getString("name"),captain));
            });
        Person me=members.get(u.getUserId());
        check(me!=null || admin, FORBIDDEN, "仅限现役校队成员和校队管理员访问");
        return new Access(u.getUserId(),admin || me.captain(), members);
    }
    static void manager(Access a) { check(a.manager(),FORBIDDEN,"仅校队队长和管理员可核验或管理比赛场次"); }
    static void editable(Access a, Map<String,Object> t) {
        check(a.manager() || Objects.equals(t.get("captain"), a.id()), FORBIDDEN, "仅本队队长、校队队长或管理员可修改");
    }
    private Map<String,Object> lock(String type,long id) {
        var rows=db.queryForList("SELECT * FROM besti_plan_"+type+" WHERE id=? FOR UPDATE",id);
        check(!rows.isEmpty(), NOT_FOUND, "记录已移除，请刷新");
        return rows.getFirst();
    }
    static void revision(Map<String,Object> row,int version) {
        check((row==null?0:((Number)row.get("version")).intValue())==version,CONFLICT,"记录已更新，请刷新后重试");
    }

    // The owner sees the same season rosters as the planner, without private notes or entries.
    @GetMapping("/mine")
    public ResponseEntity<Result<?>> mine(HttpServletRequest request) {
        Access a=access(request);
        var teams=db.queryForList("""
            SELECT id,season,kind,name,captain_name,first_name,second_name,
                   coalesce(captain=?,false) AS leader
            FROM besti_plan_team
            WHERE ? IN (captain,first_id,second_id)
            ORDER BY season DESC, CASE kind WHEN 'invite' THEN 1 WHEN 'summer' THEN 2
                                          WHEN 'online' THEN 3 WHEN 'regional' THEN 4 END,id
            """,a.id(),a.id());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).varyBy("Cookie")
            .body(Result.success(Map.of("me",a.id(),"teams",teams)));
    }

    @GetMapping
    public ResponseEntity<Result<?>> view(HttpServletRequest request,@RequestParam int season) {
        Access a=access(request);
        scope(season,"winter");
        var rounds=db.queryForList("""
            SELECT r.id,r.kind,r.label,r.practice,r.event_id,r.version,r.invitational,r.seats,
                   to_char(r.starts,'YYYY-MM-DD') AS starts,to_char(r.ends,'YYYY-MM-DD') AS ends,
                   to_char(e.signup_end,'YYYY-MM-DD HH24:MI') AS deadline,
                   f.contest_id, f.published,
                   to_char(f.starts_at,'HH24:MI')||'–'||to_char(f.ends_at,'HH24:MI') AS contest_time,
                   to_char(f.checked_at AT TIME ZONE 'Asia/Shanghai','MM-DD HH24:MI') AS synced_at
            FROM besti_plan_round r LEFT JOIN event e ON r.event_id=e.event_id
            LEFT JOIN besti_plan_winter_feed f ON f.round_id=r.id
            WHERE r.season=? ORDER BY r.starts NULLS LAST,r.sort_order,r.id
            """,season);
        var teams=db.queryForList("SELECT * FROM besti_plan_team WHERE season=? ORDER BY id",season);
        LocalDateTime asOf=SelectionService.now();
        for (var team:teams) {
            if (Set.of("regional","invite").contains(team.get("kind"))) {
                team.put("training",selection.training(((Number)team.get("id")).longValue(),SelectionService.lineup(team),asOf));
            }
        }
        var marks=db.queryForList("""
            WITH rounds AS (SELECT * FROM besti_plan_round WHERE season=?)
            SELECT p.round_id,p.team_id,p.personal_id,p.state,p.ranking,p.award,p.note,p.practice_name,
                   p.image_id,p.version,false AS automatic,
                   to_char(p.trained_at,'YYYY-MM-DD"T"HH24:MI') AS trained_at,
                   p.verified_by IS NOT NULL AS verified,p.substitute,p.played,p.lineup,p.quota_source,p.quota_conditions,p.quota_owner
            FROM besti_plan_entry p JOIN rounds r ON r.id=p.round_id WHERE NOT p.auto_conflict
            UNION ALL
            SELECT c.round_id,c.team_id,NULL,'official',NULL,'',COALESCE(p.note,c.contests),'',NULL,0,true,NULL,false,false,false,NULL,NULL,NULL,NULL
            FROM besti_plan_vp_conflict c JOIN rounds r ON r.id=c.round_id
            LEFT JOIN besti_plan_entry p ON p.round_id=c.round_id AND p.team_id=c.team_id
            WHERE p.id IS NULL OR p.auto_conflict
            UNION ALL
            SELECT w.round_id,NULL,u.user_id,CASE WHEN w.attended THEN 'attended' ELSE 'absent' END,
                   NULL,'','','',NULL,0,true,NULL,false,false,false,NULL,NULL,NULL,NULL
            FROM rounds r JOIN besti_plan_winter_result w ON w.round_id=r.id
            JOIN besti_plan_winter_users u ON u.event_id=r.event_id AND u.uid=w.uid::text
            WHERE r.kind='winter' AND NOT EXISTS
              (SELECT 1 FROM besti_plan_entry p WHERE p.round_id=r.id AND p.personal_id=u.user_id)
            """,season);
        var signups=db.queryForList("""
            SELECT DISTINCT p.event_id,p.user_id,p.status
            FROM signup_personal p JOIN event e ON e.event_id=p.event_id
            JOIN besti_plan_round r ON r.event_id=e.event_id
            WHERE r.season=? AND r.kind='winter' AND p.status IN ('approved','pending')
              AND e.signup_mode='squad' AND e.type='NOWCODER' AND e.is_team=0
            """,season);
        var events=db.queryForList("""
            SELECT event_id,name,to_char(signup_start,'YYYY-MM-DD HH24:MI:SS') AS signup_start,
                   to_char(signup_end,'YYYY-MM-DD HH24:MI:SS') AS signup_end,max_signup
            FROM event WHERE signup_mode='squad' AND type='NOWCODER' AND is_team=0
            AND status=1 AND EXTRACT(YEAR FROM event_start)=? ORDER BY event_start DESC
            """,season);
        var roster=db.queryForList("""
            SELECT kind,subject_id,team_name,lineup,seat,member_uid,member_name,source_contest,
                   COALESCE(user_id=?,false) AS mine
            FROM besti_plan_roster WHERE season=?
            ORDER BY kind,team_name,subject_id,lineup,seat
            """,a.id(),season);
        // Keep both Finals together even if only one has announced dates.
        var upcoming=db.queryForList("""
            SELECT season,kind,id FROM besti_plan_round
            WHERE NOT practice AND COALESCE(ends,starts,
                CASE WHEN kind='regional' THEN make_date(season+1,8,31) END)>=?
            ORDER BY season,starts NULLS LAST,id
            """,BestiRecordPolicy.today());
        var schedule=Map.of("roster",roster,"upcoming",upcoming,
            "archiveYears",db.queryForList("SELECT DISTINCT season FROM besti_plan_roster ORDER BY season DESC",Integer.class));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).varyBy("Cookie")
            .body(Result.success(Map.of("me",a.id(),"manager",a.manager(),"people",a.members().values(),
                "teams",teams,"rounds",rounds,"entries",marks,"signups",signups,"events",events,"schedule",schedule,
                "seasons",db.queryForList("""
                    SELECT season FROM besti_plan_team UNION SELECT season FROM besti_plan_round
                    UNION SELECT EXTRACT(YEAR FROM event_start)::int FROM event WHERE type='NOWCODER'
                      AND is_team=0 AND signup_mode='squad' AND status=1 AND name LIKE '%牛客寒假%'
                      AND event_start IS NOT NULL ORDER BY season DESC
                    """,Integer.class))));
    }

    @GetMapping("/selection")
    public ResponseEntity<Result<?>> selection(HttpServletRequest request,@RequestParam int season,
                                               @RequestParam(required=false) Long batch) {
        access(request);
        scope(season,"invite");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).varyBy("Cookie")
            .body(Result.success(selection.board(season,batch)));
    }
    public record Batch(int season,String label,LocalDateTime cutoff,LocalDateTime reviewEnd) {}
    @PostMapping("/selection")
    @Transactional
    public Result<?> batch(HttpServletRequest request,@RequestBody Batch b) {
        Access a=access(request);
        manager(a);
        scope(b.season(),"invite");
        check(b.cutoff()!=null && b.reviewEnd()!=null && b.reviewEnd().isAfter(b.cutoff())
            && b.reviewEnd().isAfter(SelectionService.now()),BAD_REQUEST,"请填写计分截止时间和之后的复核截止时间");
        return Result.success(db.queryForObject("""
            INSERT INTO besti_selection_batch(season,label,cutoff,review_end,created_by) VALUES(?,?,?,?,?) RETURNING id
            """,Long.class,b.season(),text(b.label(),60,true),b.cutoff(),b.reviewEnd(),a.id()));
    }

    public record Makeup(int season,long userId,int sessions) {}
    @PostMapping("/makeup")
    @Transactional
    public Result<?> makeup(HttpServletRequest request,@RequestBody Makeup m) {
        Access a=access(request);
        manager(a);
        scope(m.season(),"invite");
        check(a.members().containsKey(m.userId()) && m.sessions()>=0 && m.sessions()<=4,BAD_REQUEST,"请检查队员及已核验的补训场数");
        if(m.sessions()==0) db.update("DELETE FROM besti_winter_makeup WHERE season=? AND user_id=?",m.season(),m.userId());
        else db.update("""
            INSERT INTO besti_winter_makeup(season,user_id,sessions,approved_by) VALUES(?,?,?,?)
            ON CONFLICT(season,user_id) DO UPDATE SET sessions=excluded.sessions,approved_by=excluded.approved_by,
            approved_at=excluded.approved_at
            """,m.season(),m.userId(),m.sessions(),a.id());
        return Result.success(m.sessions());
    }
    private void lockSeason(int year,String kind) {
        db.queryForList("SELECT pg_advisory_xact_lock(?,?)", 761000+year,kind.hashCode());
    }
    static String memberName(Access a,Long id,Map<String,Object> old,String field) {
        if (id!=null && a.members().containsKey(id)) return a.members().get(id).name();
        String key=field.equals("captain")?field:field+"_id";
        if (old!=null && Objects.equals(old.get(key),id)) return Objects.toString(old.get(field+"_name"),"");
        check(id==null,BAD_REQUEST,"仅可选择当前在队成员");
        return "";
    }
    @PostMapping("/teams")
    @Transactional
    public Result<?> team(HttpServletRequest request,@RequestBody Team t) {
        Access a=access(request);
        scope(t.season(),t.kind());
        check(!"winter".equals(t.kind()),BAD_REQUEST,"寒假赛按个人登记");
        lockSeason(t.season(),t.kind());
        var old=t.id()==null?null:lock("team",t.id());
        if (old!=null) {
            editable(a,old);
            check(t.kind().equals(old.get("kind")) && t.season()==((Number)old.get("season")).intValue(),BAD_REQUEST,"不能更改赛季或类别");
        } else check(a.manager() || Objects.equals(t.captain(),a.id()),FORBIDDEN,"请以本人身份创建队伍");
        revision(old,t.version());
        check(t.captain()!=null || old!=null && old.get("captain")==null && a.manager(),BAD_REQUEST,"请选择队长");
        String captain=memberName(a,t.captain(),old,"captain"), first=memberName(a,t.first(),old,"first"), second=memberName(a,t.second(),old,"second");
        Set<Long> ids=new HashSet<>();
        for (Long id:Arrays.asList(t.captain(),t.first(),t.second())) {
            if (id==null) continue;
            check(ids.add(id),BAD_REQUEST,"同一人不能重复占用席位");
            check(db.queryForList("""
                SELECT id FROM besti_plan_team WHERE season=? AND kind=? AND id<>?
                AND ? IN (captain,first_id,second_id)
                """,t.season(),t.kind(),t.id()==null?0:t.id(),id).isEmpty(),CONFLICT,"队员已在本赛季该类别的其他队伍，请先调整阵容");
        }
        if (old!=null && "invite".equals(t.kind()) && !SelectionService.lineup(old).isEmpty()
                && !a.manager()) {
            check(ids.size()==3 && ids.containsAll(List.of(old.get("captain"),old.get("first_id"),old.get("second_id"))),
                FORBIDDEN,"固定阵容调整请报校队确认");
        }
        String name=text(t.name(),90,true),english=text(t.english(),120,false),note=text(t.note(),240,false);
        boolean open=t.recruiting() && (first.isEmpty() || second.isEmpty());
        if(old==null) return Result.success(db.queryForObject("""
            INSERT INTO besti_plan_team(season,kind,name,english,captain,captain_name,first_id,first_name,second_id,second_name,note,recruiting)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id
            """,Long.class,t.season(),t.kind(),name,english,t.captain(),captain,t.first(),first,t.second(),second,note,open));
        db.update("""
            UPDATE besti_plan_team SET name=?,english=?,captain=?,captain_name=?,first_id=?,first_name=?,second_id=?,second_name=?,
                note=?,recruiting=?,version=version+1 WHERE id=?
            """,name,english,t.captain(),captain,t.first(),first,t.second(),second,note,open,t.id());
        return Result.success(t.id());
    }
    @PostMapping("/teams/{id}/{action:enter|leave}")
    @Transactional
    public Result<?> change(HttpServletRequest request,@PathVariable long id,@PathVariable String action,@RequestParam int version) {
        Access a=access(request);
        Person me=a.members().get(a.id());
        check(me!=null,FORBIDDEN,"仅现役成员可加入队伍");
        var hint=db.queryForList("SELECT season,kind FROM besti_plan_team WHERE id=?",id);
        check(!hint.isEmpty(),NOT_FOUND,"队伍不存在");
        int year=((Number)hint.getFirst().get("season")).intValue();
        String kind=(String)hint.getFirst().get("kind");
        lockSeason(year,kind);
        var team=lock("team",id);
        revision(team,version);
        check(!"invite".equals(kind) || SelectionService.lineup(team).isEmpty() || a.manager(),
            FORBIDDEN,"固定阵容调整请报校队确认");
        boolean enter="enter".equals(action);
        boolean one;
        if (enter) {
            check(Boolean.TRUE.equals(team.get("recruiting")),CONFLICT,"该队暂未招募");
            check(db.queryForList("SELECT id FROM besti_plan_team WHERE season=? AND kind=? AND ? IN (captain,first_id,second_id)",year,kind,a.id()).isEmpty(),CONFLICT,"你已加入同组其他队伍");
            one="".equals(team.get("first_name"));
            check(one || "".equals(team.get("second_name")),CONFLICT,"队伍已满");
        } else {
            one=Objects.equals(a.id(),team.get("first_id"));
            check(one || Objects.equals(a.id(),team.get("second_id")),FORBIDDEN,"队长请先移交队伍，其他人仅可退出自己的席位");
        }
        String field=one?"first":"second";
        boolean open=enter && "".equals(team.get(one?"second_name":"first_name"));
        db.update("UPDATE besti_plan_team SET "+field+"_id=?,"+field+"_name=?,recruiting=?,version=version+1 WHERE id=?",
            enter?a.id():null,enter?me.name():"",open,id);
        return Result.success(id);
    }

    @PostMapping("/rounds")
    @Transactional
    public Result<?> round(HttpServletRequest request,@RequestBody Round r) {
        manager(access(request));
        scope(r.season(),r.kind());
        check(r.seats()==null || ("invite".equals(r.kind()) && !r.practice()
                && !Boolean.FALSE.equals(r.invitational()) && r.seats()>=0),BAD_REQUEST,"请检查邀请赛可用名额");
        if (r.practice() && r.starts()!=null) {
            LocalDate monday=r.starts().with(java.time.DayOfWeek.MONDAY);
            r=new Round(r.id(),r.version(),r.season(),r.kind(),r.label(),monday,monday.plusDays(6),true,r.eventId());
        }
        check(r.ends()==null || r.starts()!=null && !r.ends().isBefore(r.starts()),BAD_REQUEST,"请检查比赛日期");
        check(!r.practice() || Set.of("invite","regional").contains(r.kind()),BAD_REQUEST,"此类别不支持 VP 场次");
        String label=text(r.label(),60,true);
        if ("winter".equals(r.kind())) {
            check((r.starts()==null || r.starts().getYear()==r.season()) &&
                  (r.ends()==null || r.ends().getYear()==r.season()),BAD_REQUEST,"牛客寒假场次应归入开赛年份对应的赛季");
            check(r.eventId()!=null && !db.queryForList("""
                SELECT 1 FROM event WHERE event_id=? AND type='NOWCODER' AND is_team=0
                AND signup_mode='squad' AND status=1 AND EXTRACT(YEAR FROM event_start)=?
                """,r.eventId(),r.season()).isEmpty(),BAD_REQUEST,"请选择该赛季对应年份的牛客寒假赛事");
        } else check(r.eventId()==null,BAD_REQUEST,"多人比赛请按队伍登记");
        lockSeason(r.season(),r.kind());
        var old=r.id()==null?null:lock("round",r.id());
        revision(old,r.version());
        boolean invite=!"invite".equals(r.kind()) || r.practice() || !Boolean.FALSE.equals(r.invitational());
        if(old==null) return Result.success(db.queryForObject("""
            INSERT INTO besti_plan_round(season,kind,label,starts,ends,practice,event_id,invitational,seats)
            VALUES(?,?,?,?,?,?,?,?,?) RETURNING id
            """,Long.class,r.season(),r.kind(),label,r.starts(),r.ends(),r.practice(),r.eventId(),invite,r.seats()));
        check(r.kind().equals(old.get("kind")) && r.season()==((Number)old.get("season")).intValue(),BAD_REQUEST,"不能更改赛季或类别");
        if ("winter".equals(r.kind()) && Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM besti_plan_winter_feed WHERE round_id=?)",Boolean.class,r.id()))) {
            check(Objects.equals(old.get("event_id"),r.eventId()) && r.ends()==null &&
                r.starts()!=null && java.sql.Date.valueOf(r.starts()).equals(old.get("starts")),
                BAD_REQUEST,"该场日期与报名赛事由牛客同步");
        }
        if (!Objects.equals(old.get("event_id"),r.eventId()) || !Objects.equals(old.get("practice"),r.practice()))
            empty("round",r.id());
        if (!Objects.equals(invite,old.get("invitational")) || !Objects.equals(r.starts(),
                old.get("starts")==null?null:((java.sql.Date)old.get("starts")).toLocalDate()))
            check(db.queryForList("SELECT 1 FROM besti_plan_entry WHERE round_id=? AND (played OR verified_by IS NOT NULL) LIMIT 1",
                r.id()).isEmpty(),CONFLICT,"已有出赛或核验记录，不能更改比赛日期或性质");
        db.update("UPDATE besti_plan_round SET label=?,starts=?,ends=?,practice=?,event_id=?,invitational=?,seats=?,version=version+1 WHERE id=?",
            label,r.starts(),r.ends(),r.practice(),r.eventId(),invite,r.seats(),r.id());
        return Result.success(r.id());
    }
    private void empty(String type,long id) {
        db.update("DELETE FROM besti_plan_entry WHERE auto_conflict AND "+type+"_id=?",id);
        check(db.queryForList("SELECT 1 FROM besti_plan_entry WHERE "+type+"_id=? LIMIT 1",id).isEmpty(),CONFLICT,"已有登记，请先清空对应的记录");
    }
    @DeleteMapping("/{table:teams|rounds}/{id}")
    @Transactional
    public Result<?> delete(HttpServletRequest request,@PathVariable String table,@PathVariable long id,@RequestParam int version) {
        Access a=access(request);
        String type="teams".equals(table)?"team":"round";
        var row=lock(type,id);
        if ("team".equals(type)) {
            editable(a,row);
            check(row.get("first_invite")==null,CONFLICT,"已实际出赛的队伍保留原队号");
            check(!"invite".equals(row.get("kind")) || SelectionService.lineup(row).isEmpty() || a.manager(),
                FORBIDDEN,"固定阵容调整请报校队确认");
        } else manager(a);
        revision(row,version);
        empty(type,id);
        db.update("DELETE FROM besti_plan_"+type+" WHERE id=?",id);
        return Result.success(id);
    }

    @PostMapping(value="/entries",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public Result<?> mark(HttpServletRequest request,@RequestPart("payload") Mark m,
                          @RequestPart(value="image",required=false) MultipartFile file) {
        Access a=access(request);
        var r=lock("round",m.roundId());
        boolean winter="winter".equals(r.get("kind"));
        String state=text(m.state(),12,false), award=text(m.award(),12,false);
        String note=text(m.note(),240,false), practice=text(m.practiceName(),100,false);
        boolean clear=state.isEmpty(), vp=Boolean.TRUE.equals(r.get("practice"));
        check(clear || STATES.contains(state),BAD_REQUEST,"登记状态无效");
        check(AWARDS.contains(award) && (m.ranking()==null || m.ranking()>0),BAD_REQUEST,"请检查名次和奖牌");
        check(vp || practice.isEmpty(),BAD_REQUEST,"仅 VP 可填写训练赛名称");
        Map<String,Object> team=null;
        boolean stage=Set.of("invite","regional").contains(r.get("kind"));
        boolean played=stage && !vp && ("attended".equals(state) ||
            ("star".equals(state) && (m.played() || m.ranking()!=null)));
        LocalDate starts=r.get("starts")==null?null:((java.sql.Date)r.get("starts")).toLocalDate();
        LocalDate ends=r.get("ends")==null?starts:((java.sql.Date)r.get("ends")).toLocalDate();
        if (played) check(starts!=null && !starts.isAfter(BestiRecordPolicy.today()),BAD_REQUEST,"实际出赛需要已开始的正式比赛");
        boolean editQuota=m.quotaSource()!=null || m.quotaOwner()!=null || m.quotaConditions()!=null;
        if (m.verified() || m.substitute() || editQuota) manager(a);
        if (editQuota) check(!vp && "regional".equals(r.get("kind")),BAD_REQUEST,"仅区域赛可填写名额信息");
        if(winter) {
            manager(a);
            check(m.teamId()==null && m.personalId()!=null,BAD_REQUEST,"请选择个人");
            check(clear || a.members().containsKey(m.personalId()) && r.get("event_id")!=null && !db.queryForList("""
                SELECT 1 FROM signup_personal WHERE event_id=? AND user_id=? AND status='approved' FOR SHARE
                """,r.get("event_id"),m.personalId()).isEmpty(),CONFLICT,"仅可为已确认报名的队员记录出勤");
            check(clear || ("attended".equals(state) || "absent".equals(state)) && m.ranking()==null && award.isEmpty(),
                BAD_REQUEST,"寒假赛只记录出勤");
        } else {
            check(m.teamId()!=null && m.personalId()==null,BAD_REQUEST,"请选择队伍");
            var t=lock("team",m.teamId());
            team=t;
            editable(a,t);
            check(r.get("season").equals(t.get("season")) && r.get("kind").equals(t.get("kind")),BAD_REQUEST,"队伍与场次不匹配");
            if (vp) {
                check(clear || Set.of("attended","skip","official").contains(state),
                    BAD_REQUEST,"VP 训练只可选择已参加、未参加或有正式比赛");
            } else {
                check(!Set.of("absent","official").contains(state),BAD_REQUEST,"请选择队伍参赛状态");
                check(!"quota".equals(state) || stage,BAD_REQUEST,"仅邀请赛、区域赛和总决赛可登记已有名额");
            }
            check(clear || Set.of("signed","star","attended").contains(state) || m.ranking()==null && award.isEmpty(),
                BAD_REQUEST,"未参赛时不能登记名次和奖牌");
        }
        var rows=db.queryForList("""
            SELECT id,version,auto_conflict,verified_by,played,substitute,image_id,lineup,quota_source FROM besti_plan_entry WHERE round_id=? AND (team_id=? OR personal_id=?) FOR UPDATE
            """,m.roundId(),m.teamId(),m.personalId());
        var old=rows.isEmpty()?null:rows.getFirst();
        boolean linked=old!=null && Boolean.TRUE.equals(old.get("auto_conflict"));
        revision(linked?null:old,m.version());
        if (old!=null && (old.get("verified_by")!=null || Boolean.TRUE.equals(old.get("substitute")) || old.get("quota_source")!=null))
            manager(a);
        if (old!=null && Boolean.TRUE.equals(old.get("played")) && !played) manager(a);
        String lineup=team==null?"":SelectionService.lineup(team);
        boolean attended=vp && "attended".equals(state);
        if (attended && m.trainedAt()!=null) {
            var date=m.trainedAt().toLocalDate();
            check(!m.trainedAt().isAfter(SelectionService.now()) && (starts==null ||
                !date.isBefore(starts) && !date.isAfter(ends)),BAD_REQUEST,"请填写本训练周内已完成的时间");
        }
        if (m.verified()) {
            check(attended && !lineup.isEmpty() && !practice.isBlank() && m.trainedAt()!=null,
                BAD_REQUEST,"有效 VP 需要完整三人阵容、训练时间和赛题来源");
            check((file!=null && !file.isEmpty()) || (old!=null && old.get("image_id")!=null && !m.removeImage()),
                BAD_REQUEST,"请先上传完赛凭证");
            check(old==null || old.get("lineup")==null || lineup.equals(old.get("lineup")),
                CONFLICT,"参训阵容已变化，请重新登记核验");
        }
        if (m.substitute()) {
            check(played && !lineup.isEmpty() && !ends.isAfter(BestiRecordPolicy.today())
                && Boolean.TRUE.equals(r.get("invitational")),BAD_REQUEST,"仅可审批本阶段相同阵容已完赛的正式比赛");
            check(old==null || old.get("lineup")==null || lineup.equals(old.get("lineup")),CONFLICT,"出赛阵容不一致");
        }
        if (clear) {
            if (old!=null && !linked) db.update("DELETE FROM besti_plan_entry WHERE id=?",old.get("id"));
            return Result.success(0);
        }
        Object id;
        if(old==null) {
            id=db.queryForObject("""
                INSERT INTO besti_plan_entry(round_id,team_id,personal_id,state,ranking,award,note,practice_name,updated_by)
                VALUES (?,?,?,?,?,?,?,?,?) RETURNING id
                """,Long.class,m.roundId(),m.teamId(),m.personalId(),state,m.ranking(),award,note,practice,a.id());
        } else {
            id=old.get("id");
            db.update("""
                UPDATE besti_plan_entry SET auto_conflict=false,state=?,ranking=?,award=?,note=?,practice_name=?,updated_by=?,updated_at=now(),version=version+1 WHERE id=?
                """,state,m.ranking(),award,note,practice,a.id(),id);
        }
        if(file!=null && !file.isEmpty()) {
            var image=ForumImageService.normalize(file);
            db.update("UPDATE besti_plan_entry SET image_id=?,media_type=?,image_data=? WHERE id=?",
                UUID.randomUUID(),image.mediaType(),image.bytes(),id);
        } else if(m.removeImage()) {
            db.update("UPDATE besti_plan_entry SET image_id=NULL,media_type=NULL,image_data=NULL WHERE id=?",id);
        }
        if (editQuota) {
            String source=text(m.quotaSource(),90,false);
            String owner=text(m.quotaOwner(),90,false);
            String conditions=text(m.quotaConditions(),240,false);
            check(source.isEmpty() && owner.isEmpty() && conditions.isEmpty()
                || !source.isEmpty() && !owner.isEmpty() && Set.of("quota","signed","attended","star").contains(state),
                BAD_REQUEST,"请核对名额来源、分配权归属和参赛状态");
            db.update("""
                UPDATE besti_plan_entry SET quota_source=nullif(?,''),quota_owner=nullif(?,''),quota_conditions=nullif(?,'')
                WHERE id=?
                """,source,owner,conditions,id);
        }
        if (stage) {
            db.update("""
                UPDATE besti_plan_entry SET trained_at=?,lineup=?,verified_by=?,
                    verified_at=CASE WHEN ? THEN now() END,played=?,substitute=? WHERE id=?
                """,attended?m.trainedAt():null,(attended||played)?lineup:null,
                m.verified()?a.id():null,m.verified(),played,m.substitute(),id);
            if (played && "invite".equals(r.get("kind")) && Boolean.TRUE.equals(r.get("invitational")))
                db.update("UPDATE besti_plan_team SET first_invite=least(first_invite,?) WHERE id=?",starts,m.teamId());
        }
        return Result.success(id);
    }

    @GetMapping("/images/{id}")
    public ResponseEntity<byte[]> image(HttpServletRequest request,@PathVariable UUID id) {
        access(request);
        var images=db.query("SELECT media_type,image_data FROM besti_plan_entry WHERE image_id=?",
            (rs,n)->new ForumImageService.Image(rs.getString(1),rs.getBytes(2)),id);
        check(!images.isEmpty(),NOT_FOUND,"截图不存在");
        var image=images.getFirst();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate()).varyBy("Cookie")
            .header("X-Content-Type-Options","nosniff").contentType(MediaType.parseMediaType(image.mediaType())).body(image.bytes());
    }
}
