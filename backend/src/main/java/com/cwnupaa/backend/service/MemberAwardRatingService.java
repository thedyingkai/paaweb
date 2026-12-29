package com.cwnupaa.backend.service;

import com.cwnupaa.backend.utils.BestiRecordPolicy;
import com.cwnupaa.backend.vo.CompetitionPoint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Score only verified awards whose owner still matches the linked record. */
@Service
public class MemberAwardRatingService {
    private final JdbcTemplate db;
    public MemberAwardRatingService(JdbcTemplate db) { this.db = db; }
    public record Award(long userId, LocalDate date, CompetitionPoint detail, String key) {
        public int points() { return detail.points(); }
    }
    private static final Pattern TRAINING = Pattern.compile(
        "牛客.*(寒假|寒冬|暑假|暑期|多校)|多校.*(训练|联赛)|校队集训|线上训练|网络训练|训练赛|集训营|模拟训练|虚拟参赛|(?:^|[^a-z])vp(?:$|[^a-z])|virtualcontest|onlinepractice",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern STARRED_IRON = Pattern.compile("打星[·•、,/-]*打铁");
    // Imported software results carry the project in the title. Paper certificates
    // can place the very same text in the separate subproject field.
    private static final Pattern LANQIAO_PROJECT = Pattern.compile(
            "\\((?:类别(?:II?|[12]),?)?(C/C\\+\\+|C\\+\\+|JAVA|PYTHON)(?:程序设计|软件开发)?,?(?:大学|本科)?([ABC]组|研究生组)\\)$");
    private static final String PROJECT_SEPARATOR = "\u001f";
    static String lanqiaoProject(String title) {
        var match=LANQIAO_PROJECT.matcher(CompetitionPoints.normalize(title));
        return match.find()?projectName(match.group(1),match.group(2)):"";
    }
    private static String projectName(String language,String division) {
        return ("C++".equals(language)?"C/C++":language)+"/"+division;
    }
    static boolean isTraining(String name) {
        return name != null && TRAINING.matcher(name.replaceAll("\\s+", "")).find();
    }
    static boolean excluded(String name) {
        if (name==null || name.isBlank()) return false;
        String label=CompetitionPoints.normalize(name);
        return isTraining(label) || label.contains("优胜奖") || STARRED_IRON.matcher(label).find();
    }
    public List<Award> approvedAwards() {
        return db.query("""
            SELECT r.user_id,r.title,r.result,COALESCE(r.start_date,CAST(r.created_at AS DATE)) AS award_date,
                   r.family,r.contest_stage,r.contest_award,r.award_division,r.is_starred,
                   r.award_level,r.award_grade,l.base_rating
            FROM besti_member_record r
            JOIN users u ON u.user_id=r.user_id
            LEFT JOIN certificate_level l ON l.level_type=r.award_level AND l.rank_type=r.award_grade
            WHERE r.status='verified'
              AND u.account_status='normal'
            """ + " AND " + BestiRecordPolicy.COUNTED_AWARD_SQL + " AND " + HistoricalAwardService.visibleRecordSql("r")
                + " ORDER BY r.start_date DESC NULLS LAST, LENGTH(r.title) DESC, r.id DESC", (rs,index) -> {
                if (excluded(rs.getString("result"))) return null;
                long user=rs.getLong("user_id");LocalDate date=rs.getObject("award_date",LocalDate.class);
                String title=rs.getString("title"),level=rs.getString("award_level"),grade=rs.getString("award_grade");
                var detail=CompetitionPoints.award(rs.getString("family"),title,date,rs.getString("contest_stage"),
                        rs.getString("award_division"),level,grade,rs.getString("contest_award"),
                        rs.getBoolean("is_starred"),null,rs.getInt("base_rating"));
                return detail.points()==0?null:new Award(user,date,detail,
                        key(user,title,date,level,grade,rs.getString("award_division")));
            }).stream().filter(java.util.Objects::nonNull).toList();
    }
    public static String key(long user,String event,LocalDate date,String level,String grade) {
        return key(user,event,date,level,grade,null);
    }
    static String key(long user,String event,LocalDate date,String level,String grade,String division) {
        return key(user,event,date,level,grade,division,null);
    }
    static String key(long user,String event,LocalDate date,String level,String grade,String division,String project) {
        if(event==null || event.isBlank() || date==null || level==null || grade==null) return null;
        String name=CompetitionPoints.normalize(event).replace(PROJECT_SEPARATOR,"");
        String family=CompetitionPoints.family(null,name);
        if (CompetitionPoints.GPLT.equals(family) && (division==null || division.isBlank())
                && name.contains("个人") && !name.contains("团体奖")) division="个人奖";
        // The same award on paper may be listed at its original competition level
        // while the verified record uses the school's separate recognition level.
        String scope=switch (family) {
            case CompetitionPoints.XCPC, CompetitionPoints.LANQIAO -> family;
            case CompetitionPoints.GPLT -> level+"|"+CompetitionPoints.normalize(division);
            default -> level;
        };
        String subject="";
        if (CompetitionPoints.XCPC.equals(family)) {
            name=name.replaceAll("[-—–]?正式赛$","")
                    .replace("国际大学生程序设计竞赛","ICPC").replace("中国大学生程序设计竞赛","CCPC")
                    .replace("(ICPC)","ICPC").replace("(CCPC)","CCPC")
                    .replace("ICPCICPC","ICPC").replace("CCPCCCPC","CCPC");
            grade=BestiRecordPolicy.XCPC_AWARD_GRADES.getOrDefault(grade,grade);
        } else if (CompetitionPoints.LANQIAO.equals(family)) {
            var suffix=LANQIAO_PROJECT.matcher(name);
            if (suffix.find() || suffix.reset(name+"("+CompetitionPoints.normalize(project)+")").find()) {
                name=name.substring(0,suffix.start());
                subject=PROJECT_SEPARATOR+projectName(suffix.group(1),suffix.group(2));
            }
        }
        return user+"|"+name+"|"+date+"|"+scope+"|"+grade+subject;
    }
    static final class CreditedAwards {
        private final Set<String> exact=new HashSet<>();
        private final Set<String> withProjects=new HashSet<>();
        boolean add(String key) {
            if (key==null) return true;
            int at=key.lastIndexOf(PROJECT_SEPARATOR);
            // A title-only certificate cannot add a second score for this event.
            // Explicitly different projects on the same day keep their own keys.
            if (at<0) return !withProjects.contains(key) && exact.add(key);
            String title=key.substring(0,at);
            if (exact.contains(title)) return false;
            withProjects.add(title);
            return exact.add(key);
        }
    }
}
