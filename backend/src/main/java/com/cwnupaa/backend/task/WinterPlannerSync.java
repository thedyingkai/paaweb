package com.cwnupaa.backend.task;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Public Nowcoder winter standings. No site cookies, names, ranks or scores are copied. */
@Component
public class WinterPlannerSync {
    private static final Logger log = LoggerFactory.getLogger(WinterPlannerSync.class);
    private static final String BASE = "https://ac.nowcoder.com/acm/contest/";
    private static final String SERIES = "27winter";
    private static final String RANK = "series-rank/data?seriesKey="+SERIES+"&page=1&pageSize=100&filter=all&search=";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int FIRST = 143814, COUNT = 6;
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
    private final AtomicBoolean running = new AtomicBoolean();
    private final JdbcTemplate db;
    private final TransactionTemplate tx;

    public WinterPlannerSync(JdbcTemplate db, PlatformTransactionManager manager) {
        this.db = db;
        this.tx = new TransactionTemplate(manager);
    }

    private String get(String path) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(BASE+path))
            .header("User-Agent","BESTI-ACM/1.0 (+https://bestiacm.thedyingkai.cn)")
            .header("Referer",BASE+FIRST)
            .timeout(Duration.ofSeconds(15)).GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode()!=200) throw new IOException("HTTP "+response.statusCode());
        return response.body();
    }

    record Slot(long id, int number, long event) {}
    record Schedule(int contest, LocalDateTime start, LocalDateTime end, boolean published) {}

    static JsonNode standings(String body) throws IOException {
        var root=JSON.readTree(body);
        var data=root.path("data");
        if (root.path("code").asInt(-1)!=0 || !SERIES.equals(data.path("seriesKey").asText())
                || data.path("totalRoundCount").asInt()!=COUNT || data.path("roundInfos").size()!=COUNT
                || !data.path("rows").isArray()) throw new IOException("Unexpected winter standings");
        return data;
    }

    static Schedule schedule(JsonNode data, int number, String html, LocalDateTime now) throws IOException {
        int contest=FIRST+number-1;
        JsonNode round=null;
        for (var info:data.path("roundInfos")) {
            if (info.path("round").asInt()==number && info.path("contestId").asInt()==contest) round=info;
        }
        String marker="window.pageInfo =";
        int pos=html.indexOf(marker);
        if (round==null || pos<0) throw new IOException("Round missing");
        var info=JSON.readTree(html.substring(pos+marker.length()));
        var start=LocalDateTime.ofInstant(Instant.ofEpochMilli(info.path("startTime").asLong()),ZONE);
        var end=LocalDateTime.ofInstant(Instant.ofEpochMilli(info.path("endTime").asLong()),ZONE);
        if (info.path("contestId").asInt()!=contest || info.path("isTeamSignUp").asBoolean(true)
                || !info.path("name").asText().contains("2027牛客寒假")
                || start.getYear()!=2027 || !end.toLocalDate().equals(start.toLocalDate()) || !end.isAfter(start))
            throw new IOException("Unexpected contest details");
        return new Schedule(contest,start,end,!now.isBefore(end) && "CALCULATED".equals(round.path("status").asText())
            && round.path("rankRowCount").asInt()>0);
    }

    // A missing row is unknown. A published score may count as a participation
    // even with zero solves or when dropped from the best-of series score.
    static Map<Integer,Boolean> attendance(JsonNode data, long uid) {
        var result=new HashMap<Integer,Boolean>();
        for (var row:data.path("rows")) {
            if (row.path("team").asBoolean(true) || row.path("subjectId").asLong()!=uid) continue;
            for (var score:row.path("roundScores")) {
                int number=score.path("round").asInt();
                int id=score.path("contestId").asInt();
                if (number>=1 && number<=COUNT && id==FIRST+number-1 && score.path("attended").isBoolean()
                        && !score.path("pending").asBoolean(true))
                    result.put(id,score.path("attended").booleanValue());
            }
        }
        return result;
    }

    @FunctionalInterface interface Source {
        String read(String path) throws IOException, InterruptedException;
    }

    @Async
    @Scheduled(initialDelay=10000, fixedDelay=3600000)
    public void refresh() {
        if (!running.compareAndSet(false,true)) return;
        try {
            sync(this::get,LocalDateTime.now(ZONE));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            log.warn("Nowcoder winter sync unavailable ({}). Retaining previous records.",ex.getClass().getSimpleName());
        } finally {
            running.set(false);
        }
    }

    void sync(Source source, LocalDateTime now) throws IOException, InterruptedException {
        if (now.isAfter(LocalDateTime.of(2027,4,1,0,0))) return;
        var slots=db.query("""
            SELECT r.id, r.sort_order, r.event_id
            FROM besti_plan_round r JOIN event e ON e.event_id=r.event_id
            WHERE r.season=2027 AND r.kind='winter' AND r.sort_order BETWEEN 1 AND 6
              AND e.signup_mode='squad' AND e.type='NOWCODER' AND e.is_team=0
              AND e.name LIKE '2027%牛客寒假%' AND e.status=1
            ORDER BY r.sort_order
            """,(rs,n)->new Slot(rs.getLong(1),rs.getInt(2),rs.getLong(3)));
        if (slots.isEmpty()) return;
        var data=standings(source.read(RANK));
        var ready=new LinkedHashMap<Slot,Schedule>();
        for (var slot:slots) {
            try {
                var schedule=schedule(data,slot.number(),source.read(String.valueOf(FIRST+slot.number()-1)),now);
                tx.executeWithoutResult(status->storeSchedule(slot,schedule));
                if (schedule.published()) ready.put(slot,schedule);
            } catch (IOException ex) {
                log.warn("Nowcoder winter round {} unavailable. Keeping previous schedule.",slot.number());
            }
        }
        if (ready.isEmpty()) return;
        var accounts=db.queryForList("SELECT uid FROM besti_plan_winter_users WHERE event_id=?",Long.class,slots.getFirst().event());
        int failed=0;
        for (long uid:accounts) {
            try {
                var rows=attendance(data,uid);
                if (rows.isEmpty()) rows=attendance(standings(source.read(RANK+uid)),uid);
                for (var item:ready.entrySet()) {
                    Boolean value=rows.get(item.getValue().contest());
                    if (value==null) continue;
                    var slot=item.getKey();
                    db.update("""
                        INSERT INTO besti_plan_winter_result(round_id,uid,attended)
                        SELECT ?,?,? WHERE EXISTS(SELECT 1 FROM besti_plan_winter_users WHERE event_id=? AND uid=?)
                        ON CONFLICT(round_id,uid) DO UPDATE SET attended=EXCLUDED.attended
                        WHERE besti_plan_winter_result.attended<>EXCLUDED.attended
                        """,slot.id(),uid,value,slot.event(),Long.toString(uid));
                }
            } catch (IOException ex) {
                failed++;
            }
        }
        if (failed>0) log.warn("Nowcoder winter sync retained previous values for {} failed requests",failed);
    }

    private void storeSchedule(Slot slot, Schedule s) {
        var found=db.queryForList("""
            SELECT id FROM besti_plan_round WHERE id=? AND event_id=? AND kind='winter'
              AND season=2027 AND sort_order=? FOR UPDATE
            """,slot.id(),slot.event(),slot.number());
        if (found.isEmpty()) return;
        db.update("""
            INSERT INTO besti_plan_winter_feed(round_id,contest_id,starts_at,ends_at,published) VALUES (?,?,?,?,?)
            ON CONFLICT(round_id) DO UPDATE SET starts_at=EXCLUDED.starts_at,ends_at=EXCLUDED.ends_at,
                published=EXCLUDED.published,checked_at=now()
            """,slot.id(),s.contest(),s.start(),s.end(),s.published());
        db.update("""
            UPDATE besti_plan_round SET starts=?, ends=NULL,version=version+1
            WHERE id=? AND (starts IS DISTINCT FROM ? OR ends IS NOT NULL)
            """,s.start().toLocalDate(),slot.id(),s.start().toLocalDate());
    }
}
