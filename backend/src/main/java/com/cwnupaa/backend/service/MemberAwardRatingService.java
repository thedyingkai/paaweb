package com.cwnupaa.backend.service;

import com.cwnupaa.backend.utils.BestiRecordPolicy;
import com.cwnupaa.backend.vo.CompetitionPoint;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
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
    static boolean isTraining(String name) {
        return name != null && TRAINING.matcher(name.replaceAll("\\s+", "")).find();
    }
    static boolean excluded(String name) {
        return name != null && (isTraining(name) || name.contains("优胜奖") || name.contains("打星打铁"));
    }
    public List<Award> approvedAwards() {
        return db.query("""
            SELECT r.user_id,r.title,COALESCE(r.start_date,CAST(r.created_at AS DATE)) AS award_date,
                   r.family,r.contest_stage,r.contest_award,r.award_division,r.is_starred,
                   r.award_level,r.award_grade,l.base_rating
            FROM besti_member_record r
            JOIN users u ON u.user_id=r.user_id
            JOIN certificate_level l ON l.level_type=r.award_level AND l.rank_type=r.award_grade
            WHERE r.status='verified'
              AND u.account_status='normal'
            """ + " AND " + BestiRecordPolicy.COUNTED_AWARD_SQL + " AND " + HistoricalAwardService.visibleRecordSql("r"), (rs,index) -> {
                if (excluded(rs.getString("title"))) return null;
                long user=rs.getLong("user_id");LocalDate date=rs.getObject("award_date",LocalDate.class);
                String title=rs.getString("title"),level=rs.getString("award_level"),grade=rs.getString("award_grade");
                var detail=CompetitionPoints.award(rs.getString("family"),title,date,rs.getString("contest_stage"),
                        rs.getString("award_division"),level,grade,rs.getString("contest_award"),
                        rs.getBoolean("is_starred"),null,rs.getInt("base_rating"));
                return detail.points()==0?null:new Award(user,date,detail,key(user,title,date,level,grade));
            }).stream().filter(java.util.Objects::nonNull).toList();
    }
    public static String key(long user,String event,LocalDate date,String level,String grade) {
        if(event==null || event.isBlank() || date==null || level==null || grade==null) return null;
        return user+"|"+event.replaceAll("\\s+","").toLowerCase(Locale.ROOT)+"|"+date+"|"+level+"|"+grade;
    }
}
