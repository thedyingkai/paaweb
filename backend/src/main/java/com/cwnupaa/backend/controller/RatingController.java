package com.cwnupaa.backend.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cwnupaa.backend.common.Result;
import com.cwnupaa.backend.entity.RatingComposition;
import com.cwnupaa.backend.entity.RatingTermRecord;
import com.cwnupaa.backend.entity.Term;
import com.cwnupaa.backend.mapper.RatingCompositionMapper;
import com.cwnupaa.backend.mapper.RatingTermRecordMapper;
import com.cwnupaa.backend.mapper.TermMapper;
import com.cwnupaa.backend.service.RatingService;
import com.cwnupaa.backend.utils.BestiRecordPolicy;
import com.cwnupaa.backend.vo.CompetitionPoint;
import com.cwnupaa.backend.vo.LeaderboardVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/rating")
public class RatingController {

    @Autowired
    private RatingService ratingService;

    @Autowired
    private TermMapper termMapper;
    @Autowired
    private RatingTermRecordMapper ratingTermRecordMapper;
    @Autowired
    private RatingCompositionMapper ratingCompositionMapper;

    @GetMapping("/leaderboard")
    public Result<List<LeaderboardVO>> getLeaderboard(@RequestParam(required = false) Long termId) {
        return Result.success(ratingService.getLeaderboard(termId));
    }

    @GetMapping("/competition-points")
    public Result<List<com.cwnupaa.backend.service.CompetitionPoints.Band>> competitionPoints() {
        return Result.success(com.cwnupaa.backend.service.CompetitionPoints.RULES);
    }

    @GetMapping("/terms")
    public Result<List<Term>> getTerms() {
        return Result.success(termMapper.selectList(new QueryWrapper<Term>()
                .le("start_time",BestiRecordPolicy.today()).orderByDesc("start_time")));
    }

    @PostMapping("/admin/settle-contest/{eventId}")
    public Result<String> settleContest(@PathVariable Long eventId) {
        ratingService.settleContestRating(eventId);
        return Result.success("结算成功");
    }

    @PostMapping("/admin/settle-daily-practice")
    public Result<String> settlePractice() {
        ratingService.refreshAllRatings();
        return Result.success("全量刷新触发成功");
    }

    @GetMapping("/history")
    public Result<List<Map<String, Object>>> getUserRatingHistory(@RequestParam Long userId) {
        List<RatingTermRecord> records = ratingTermRecordMapper.selectList(new QueryWrapper<RatingTermRecord>().eq("user_id", userId));

        var today=BestiRecordPolicy.today();
        Map<Long,RatingTermRecord> byTerm=new HashMap<>();
        records.forEach(r -> byTerm.put(r.getTermId(),r));
        List<Term> terms=byTerm.isEmpty()?List.of():termMapper.selectBatchIds(byTerm.keySet());
        var result=new ArrayList<Map<String,Object>>();
        boolean currentTerm=false;
        for (var t : terms.stream().filter(t -> t.getStartTime()!=null && !t.getStartTime().isAfter(today))
                .sorted(Comparator.comparing(Term::getStartTime).thenComparing(Term::getTermId)).toList()) {
            var r=byTerm.get(t.getTermId());
            result.add(historyItem(t.getTermName(),t.getStartTime(),r.getRatingAll(),r.getRatingContest(),
                    r.getRatingCertificate(),r.getRatingPractice(),r.getCompetitionDetails()));
            if (t.getEndTime()==null || !t.getEndTime().isBefore(today)) currentTerm=true;
        }
        // Between terms the latest leaderboard may already include new results.
        if (!currentTerm) {
            RatingComposition current=ratingCompositionMapper.selectById(userId);
            if (current!=null && (!result.isEmpty() || current.getRatingAll()!=null && current.getRatingAll()>0)) {
                result.add(historyItem("当前",today,current.getRatingAll(),current.getRatingContest(),
                        current.getRatingCertificate(),current.getRatingPractice(),current.getCompetitionDetails()));
            }
        }
        return Result.success(result);
    }

    private static Map<String,Object> historyItem(String name,LocalDate start,Integer total,Integer contest,
                                                   Integer certificate,Integer practice,List<CompetitionPoint> details) {
        Map<String,Object> map=new HashMap<>();
        map.put("termName",name);
        map.put("startTime",start);
        map.put("ratingAll",total);
        map.put("ratingContest",contest);
        map.put("ratingCertificate",certificate);
        map.put("ratingPractice",practice);
        map.put("competitionDetails",details==null?List.of():details);
        return map;
    }
}
