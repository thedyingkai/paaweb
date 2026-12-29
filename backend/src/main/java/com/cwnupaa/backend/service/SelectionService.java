package com.cwnupaa.backend.service;

import com.cwnupaa.backend.entity.RatingComposition;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Stream;

/** Read from the same personal ledger as /rank. Training and protection belong only to the team. */
@Service
public class SelectionService {
    private final JdbcTemplate db;
    private final RatingService ratings;
    private final ObjectMapper json;
    public SelectionService(JdbcTemplate db, RatingService ratings, ObjectMapper json) {
        this.db=db;
        this.ratings=ratings;
        this.json=json;
    }
    public static LocalDateTime now() { return LocalDateTime.now(ZoneId.of("Asia/Shanghai")); }
    public static String lineup(Map<String,Object> row) {
        var ids=Stream.of("captain","first_id","second_id").map(row::get)
            .filter(Objects::nonNull).map(Object::toString).distinct().sorted().toList();
        return ids.size()==3 ? String.join(",",ids) : "";
    }
    public record Member(Long id,String name,int practice,int award,int contest,int winter,int makeup,boolean pending) {}
    public record Score(long id,String name,List<Member> members,int practice,int award,int contest,
                        int winter,int vp,int protection,int base,int total,int sessions,int pendingVp,
                        int played,int offsets,boolean eligible,List<Long> requests) {}
    public static final Comparator<Score> ORDER = Comparator.comparing(Score::eligible)
        .thenComparingInt(Score::total).thenComparingInt(Score::base)
        .thenComparingInt(Score::award).thenComparingInt(Score::practice).reversed();
    static Score calculate(long id,String name,List<Member> members,int sessions,int pendingVp,
                           boolean firstPlayed,Set<Long> experienced,int played,int offsets,List<Long> requests) {
        int practice=0,award=0,contest=0,winter=0;
        boolean complete=members.size()==3 && members.stream().map(Member::id).filter(Objects::nonNull).distinct().count()==3;
        boolean eligible=complete;
        for (var m:members) {
            practice+=m.practice();
            award+=m.award();
            contest+=m.contest();
            winter+=Math.min(6,m.winter())*50;
            if (m.winter()+m.makeup()<4) eligible=false;
        }
        winter=Math.min(900,winter);
        int vp=Math.min(6,sessions)*100;
        int protection=complete && !firstPlayed
                ? members.stream().mapToInt(m -> experienced.contains(m.id()) ? 500 : 1000).sum() : 0;
        int base=practice+award+contest+winter+vp;
        return new Score(id,name,members,practice,award,contest,winter,vp,protection,base,base+protection,
            sessions,pendingVp,played,offsets,eligible,requests);
    }

    // A manager correction overrides a series result. Never derive attendance from a signup.
    private Map<Long,Integer> winter(int season,LocalDateTime cutoff) {
        var result=new HashMap<Long,Integer>();
        db.query("""
            WITH attendance AS (
              SELECT r.id,p.personal_id AS uid,p.state='attended' AS present
              FROM besti_plan_round r JOIN besti_plan_entry p ON p.round_id=r.id
              WHERE r.kind='winter' AND r.season=? AND p.personal_id IS NOT NULL
              UNION ALL
              SELECT r.id,u.user_id,w.attended FROM besti_plan_round r
              JOIN besti_plan_winter_result w ON w.round_id=r.id
              JOIN besti_plan_winter_users u ON u.event_id=r.event_id AND u.uid=w.uid::text
              WHERE r.kind='winter' AND r.season=? AND NOT EXISTS (
                SELECT 1 FROM besti_plan_entry p WHERE p.round_id=r.id AND p.personal_id=u.user_id)
            )
            SELECT a.uid,least(6,count(DISTINCT a.id)) FROM attendance a
            JOIN besti_plan_round r ON r.id=a.id LEFT JOIN besti_plan_winter_feed f ON f.round_id=a.id
            WHERE a.present AND coalesce(f.ends_at,coalesce(r.ends,r.starts)::timestamp)<=?
            GROUP BY a.uid
            """,rs->{result.put(rs.getLong(1),rs.getInt(2));},season,season,cutoff);
        return result;
    }

    // A played round keeps its actual lineup even if the team is later edited.
    // Older seasons may predate lineup snapshots or the planner itself.
    private Set<Long> invitationParticipants(int season, LocalDate cutoff) {
        var through = cutoff.isBefore(LocalDate.of(season,12,31)) ? cutoff : LocalDate.of(season,12,31);
        return new HashSet<>(db.queryForList("""
            SELECT unnest(CASE WHEN coalesce(p.lineup,'') ~ '^[0-9]+,[0-9]+,[0-9]+$'
                     THEN string_to_array(p.lineup, ',')::bigint[]
                     ELSE ARRAY[t.captain,t.first_id,t.second_id] END)
            FROM besti_plan_entry p JOIN besti_plan_team t ON t.id=p.team_id
            JOIN besti_plan_round r ON r.id=p.round_id
            WHERE p.played AND r.kind='invite' AND r.invitational AND NOT r.practice
              AND r.season<=? AND r.starts<=?
            UNION
            SELECT r.user_id FROM besti_member_record r
            WHERE r.family IN ('ICPC','CCPC') AND r.contest_stage='invitational' AND r.status='verified'
              AND (r.kind='award' OR r.history_link_id IS NOT NULL)
              AND r.start_date<=? AND
            """ + HistoricalAwardService.visibleRecordSql("r"), Long.class,season,through,through));
    }

    public List<Score> standings(int season,LocalDateTime cutoff) {
        var teams=db.queryForList("SELECT * FROM besti_plan_team WHERE season=? AND kind='invite' ORDER BY id",season);
        if (teams.isEmpty()) return List.of();
        var scores=ratings.scoresAt(cutoff);
        var experienced=invitationParticipants(season,cutoff.toLocalDate());
        var winter=winter(season,cutoff);
        Map<Long,Integer> makeup=new HashMap<>();
        db.query("SELECT user_id,sessions FROM besti_winter_makeup WHERE season=?",
            rs->{makeup.put(rs.getLong(1),rs.getInt(2));},season);
        Set<Long> pending=new HashSet<>(db.queryForList("""
            SELECT u.user_id FROM users u LEFT JOIN oj_user_account a ON u.user_id=a.user_id
            WHERE nullif(trim(concat(a.codeforces_id,a.atcoder_id,a.newcoder_id,a.luogu_id,
                a.cwnuoj_id,a.qoj_id,a.ucup_id)),'') IS NULL
            UNION SELECT claimant_id FROM besti_honor_claim WHERE status='pending'
            UNION SELECT user_id FROM besti_member_record WHERE kind='award' AND status='pending'
            UNION SELECT user_id FROM certificate_verify WHERE status='pending'
            """,Long.class));
        var rows=new ArrayList<Score>();
        for (var t:teams) {
            long teamId=((Number)t.get("id")).longValue();
            var members=new ArrayList<Member>();
            for (String prefix:List.of("captain","first","second")) {
                Long id=(Long)t.get(prefix.equals("captain")?prefix:prefix+"_id");
                RatingComposition points=id==null?null:scores.get(id);
                members.add(new Member(id,Objects.toString(t.get(prefix+"_name"),""),
                    points==null?0:points.getRatingPractice(),points==null?0:points.getRatingCertificate(),
                    points==null?0:points.getRatingContest(),winter.getOrDefault(id,0),makeup.getOrDefault(id,0),
                    points==null || pending.contains(id)));
            }
            var stats=training(teamId,lineup(t),cutoff);
            var date=(java.sql.Date)t.get("first_invite");
            boolean played=date!=null && !date.toLocalDate().isAfter(cutoff.toLocalDate());
            var requests=db.queryForList("""
                SELECT p.round_id FROM besti_plan_entry p JOIN besti_plan_round r ON r.id=p.round_id
                WHERE p.team_id=? AND r.kind='invite' AND r.invitational AND NOT r.practice
                  AND p.state IN ('applied','quota','signed','wildcard','star','attended') ORDER BY p.round_id
                """,Long.class,teamId);
            rows.add(calculate(teamId,(String)t.get("name"),members,stats.sessions(),stats.pending(),
                played,experienced,stats.played(),stats.offsets(),requests));
        }
        rows.sort(ORDER);
        return rows;
    }

    public record Training(int sessions,int pending,int played,int offsets) {}
    public Training training(long teamId,String lineup,LocalDateTime cutoff) {
        return db.queryForObject("""
            SELECT count(DISTINCT lower(regexp_replace(p.practice_name,'[[:space:]　]+','','g')))
                FILTER (WHERE r.practice AND p.state='attended' AND p.verified_by IS NOT NULL
                  AND p.image_id IS NOT NULL AND p.trained_at<=? AND p.lineup=? AND p.lineup<>''
                  AND trim(p.practice_name)<>'') AS sessions,
              count(*) FILTER (WHERE r.practice AND p.state='attended' AND p.verified_by IS NULL
                AND p.trained_at<=? AND p.lineup=? AND p.lineup<>'') AS pending,
              count(*) FILTER (WHERE NOT r.practice AND p.played AND r.starts<=?::date) AS played,
              count(*) FILTER (WHERE NOT r.practice AND p.played AND p.substitute
                AND p.lineup=? AND p.lineup<>'' AND coalesce(r.ends,r.starts)<=?::date) AS offsets
            FROM besti_plan_round r JOIN besti_plan_entry p ON p.round_id=r.id WHERE p.team_id=?
              AND (r.practice OR r.kind='regional' OR r.invitational)
            """,(rs,n)->new Training(rs.getInt(1),rs.getInt(2),rs.getInt(3),rs.getInt(4)),
            cutoff,lineup,cutoff,lineup,cutoff,lineup,cutoff,teamId);
    }

    public record Batch(long id,String label,LocalDateTime cutoff,LocalDateTime reviewEnd,boolean frozen) {}
    public record Board(List<Batch> batches, List<Score> rows, List<Map<String,Object>> stations) {}
    @Transactional(readOnly=true)
    public Board board(int season,Long batchId) {
        var batches=db.query("""
            SELECT id,label,cutoff,review_end,confirmed_at IS NOT NULL
            FROM besti_selection_batch WHERE season=? ORDER BY id DESC
            """,(rs,n)->new Batch(rs.getLong(1),rs.getString(2),
            rs.getObject(3,LocalDateTime.class),rs.getObject(4,LocalDateTime.class),rs.getBoolean(5)),season);
        var cutoff=now();
        if (batchId!=null) {
            Batch batch=batches.stream().filter(b->b.id()==batchId).findFirst()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"未找到该赛季批次"));
            if (batch.frozen()) {
                var data=db.queryForObject("SELECT standings::text FROM besti_selection_batch WHERE id=?",String.class,batchId);
                try {
                    var snapshot=json.readValue(data,Board.class);
                    return new Board(batches,snapshot.rows(),snapshot.stations());
                } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
            }
            if (batch.cutoff().isBefore(cutoff)) cutoff=batch.cutoff();
        }
        var stations=db.queryForList("""
            SELECT id,label,seats FROM besti_plan_round
            WHERE season=? AND kind='invite' AND invitational AND NOT practice ORDER BY starts NULLS LAST,id
            """,season);
        return new Board(batches,standings(season,cutoff),stations);
    }

    // Seal the review window once, without holding the planner open in a browser.
    @Scheduled(fixedDelay=60000)
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public void closeExpired() {
        var due=db.queryForList("""
            SELECT id,season FROM besti_selection_batch WHERE confirmed_at IS NULL AND review_end<=?
            ORDER BY id FOR UPDATE SKIP LOCKED
            """,now());
        for (var batch:due) {
            long id=((Number)batch.get("id")).longValue();
            var board=board(((Number)batch.get("season")).intValue(),id);
            try {
                String snapshot=json.writeValueAsString(new Board(List.of(),board.rows(),board.stations()));
                db.update("UPDATE besti_selection_batch SET confirmed_at=now(),standings=?::jsonb WHERE id=?",snapshot,id);
            } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
        }
    }
}
