package com.cwnupaa.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cwnupaa.backend.entity.OjPracticeRecord;
import org.apache.ibatis.annotations.MapKey;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface OjPracticeRecordMapper extends BaseMapper<OjPracticeRecord> {
    @Select("SELECT * FROM oj_effective_practice_record WHERE user_id=#{userId}")
    List<OjPracticeRecord> selectEffectiveRecords(@Param("userId") Long userId);

    @Select("SELECT * FROM oj_effective_practice_record ${ew.customSqlSegment}")
    com.baomidou.mybatisplus.core.metadata.IPage<OjPracticeRecord> selectEffectivePage(
            com.baomidou.mybatisplus.core.metadata.IPage<OjPracticeRecord> page,
            @Param("ew") com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<OjPracticeRecord> wrapper);

    @Select("SELECT owner_id FROM oj_tracker_peers WHERE user_id=#{userId} AND owner_id<>#{userId}")
    List<Long> selectTrackerPeers(@Param("userId") Long userId);

    @Select("select practice_problem_id, problem_id, problem_difficulty from oj_practice_record where user_id = #{userId} and source_id = #{sourceId}")
    List<OjPracticeRecord> selectSolvedProblems(@Param("userId") Long userId, @Param("sourceId") Long sourceId);

    @Select("select problem_id from oj_practice_record where user_id = #{userId} and source_id = #{sourceId}")
    List<String> selectSolvedProblemIds(@Param("userId") Long userId, @Param("sourceId") Long sourceId);

    @Select("select max(ac_time) from oj_practice_record where user_id = #{userId} and source_id = #{sourceId}")
    LocalDateTime selectMaxAcTime(@Param("userId") Long userId, @Param("sourceId") Long sourceId);

    @MapKey("user_id")
    @Select("SELECT user_id, COUNT(DISTINCT problem_id) as solved_count " + "FROM oj_effective_practice_record " + "WHERE ac_time >= #{start} AND ac_time <= #{end} " + "GROUP BY user_id")
    List<Map<String, Object>> selectDailySolvedStats(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("SELECT user_id, TO_CHAR(ac_time, 'YYYY-MM-DD') as date_str, COUNT(DISTINCT (source_id,problem_id)) as solved_count " + "FROM oj_effective_practice_record " + "WHERE ac_time > #{minTime} AND ac_time <= #{maxTime} " + "GROUP BY user_id, TO_CHAR(ac_time, 'YYYY-MM-DD')")
    List<Map<String, Object>> selectAllUserDailyStatsAfter(@Param("minTime") LocalDateTime minTime,@Param("maxTime") LocalDateTime maxTime);

    // Preserve the shared tracker view for analytics. Only a bound owner's
    // passes may create a point. A mirror can supply metadata, never a solve.
    @Select("""
        WITH own AS (
          SELECT r.user_id, r.ac_time, r.problem_name, r.problem_tag, r.problem_difficulty,
            CASE WHEN r.source_id=7 THEN 6
                 WHEN r.source_id=4 AND upper(r.problem_id) ~ '^CF[0-9]+[A-Z][0-9]*$' THEN 1
                 WHEN r.source_id=4 AND upper(r.problem_id) LIKE 'AT!_%' ESCAPE '!' THEN 2
                 ELSE r.source_id END AS platform,
            CASE WHEN r.source_id=4 AND upper(r.problem_id) LIKE 'AT!_%' ESCAPE '!'
                 THEN lower(substr(r.problem_id,4))
                 WHEN r.source_id IN (1,2,4) THEN lower(trim(r.problem_id))
                 ELSE trim(r.problem_id) END AS pid,
            r.source_id
          FROM oj_practice_record r JOIN oj_user_account a ON a.user_id=r.user_id
          WHERE r.ac_time<=#{cutoff} AND trim(r.problem_id)<>''
            AND nullif(trim(CASE r.source_id
              WHEN 1 THEN a.codeforces_id WHEN 2 THEN a.atcoder_id WHEN 3 THEN a.newcoder_id
              WHEN 4 THEN a.luogu_id WHEN 5 THEN a.cwnuoj_id WHEN 6 THEN a.qoj_id WHEN 7 THEN a.ucup_id
            END),'') IS NOT NULL
        ), qualified AS (
          SELECT user_id,platform,pid,
            max(CASE WHEN (source_id=4 AND problem_difficulty='800')
              OR coalesce(problem_difficulty,'') IN ('入门','基础语法','语法基础')
              OR coalesce(problem_tag,'') ~* '(^|[,，; ])(入门|基础语法|语法基础|beginner|basic syntax)([,，; ]|$)'
              OR coalesce(problem_name,'') ~* '^[[:space:]]*((【|[[])(入门|基础语法|语法基础)(】|[]])|(A[[:space:]]*[+][[:space:]]*B([[:space:]]*Problem)?|Hello,?[[:space:]]*World[!！]?)[[:space:]]*$)'
              THEN 1 ELSE 0 END) OVER (PARTITION BY platform,pid) AS introductory
          FROM own
        )
        SELECT user_id,count(DISTINCT (platform,pid)) AS solved_count
        FROM qualified WHERE introductory=0 GROUP BY user_id
        """)
    List<Map<String,Object>> selectPersonalSolves(@Param("cutoff") LocalDateTime cutoff);

    @Select("SELECT count(1) FROM oj_effective_practice_record opr LEFT JOIN users u ON opr.user_id = u.user_id WHERE u.is_enrolled_stu = 1")
    Long countSolvedByEnrolledUsers();
}
