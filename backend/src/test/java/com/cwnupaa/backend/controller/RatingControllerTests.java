package com.cwnupaa.backend.controller;

import com.cwnupaa.backend.entity.RatingComposition;
import com.cwnupaa.backend.entity.RatingTermRecord;
import com.cwnupaa.backend.entity.Term;
import com.cwnupaa.backend.mapper.RatingCompositionMapper;
import com.cwnupaa.backend.mapper.RatingTermRecordMapper;
import com.cwnupaa.backend.mapper.TermMapper;
import com.cwnupaa.backend.utils.BestiRecordPolicy;
import com.cwnupaa.backend.vo.CompetitionPoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RatingControllerTests {
    private final RatingController controller=new RatingController();
    private final RatingTermRecordMapper records=mock(RatingTermRecordMapper.class);
    private final RatingCompositionMapper current=mock(RatingCompositionMapper.class);
    private final TermMapper terms=mock(TermMapper.class);

    @BeforeEach void setUp() {
        ReflectionTestUtils.setField(controller,"ratingTermRecordMapper",records);
        ReflectionTestUtils.setField(controller,"ratingCompositionMapper",current);
        ReflectionTestUtils.setField(controller,"termMapper",terms);
    }

    @Test void currentScoresAreAvailableWithoutCreatingTermsOrEmptyZeroHistory() {
        var score=new RatingComposition();
        score.setRatingAll(0);
        when(current.selectById(7L)).thenReturn(score);
        assertThat(controller.getUserRatingHistory(7L).getData()).isEmpty();
        var detail=new CompetitionPoint("蓝桥杯","测试","2025-01-01","B 组省赛","一等奖",250);
        score.setRatingAll(400);score.setRatingCertificate(250);score.setRatingPractice(150);
        score.setCompetitionDetails(List.of(detail));
        var rows=controller.getUserRatingHistory(7L).getData();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst()).containsEntry("termName","当前").containsEntry("ratingAll",400)
                .containsEntry("ratingPractice",150).containsEntry("competitionDetails",List.of(detail));
        verifyNoInteractions(terms);
    }

    @Test void currentTermHasOnePointAndTheBreakUsesTheLiveComposition() {
        var today=BestiRecordPolicy.today();
        var first=new Term();first.setTermId(1L);first.setTermName("甲");
        first.setStartTime(today.minusMonths(6));first.setEndTime(today.minusMonths(3));
        var second=new Term();second.setTermId(2L);second.setTermName("乙");
        second.setStartTime(today.minusMonths(2));second.setEndTime(today);
        var a=new RatingTermRecord();a.setTermId(1L);a.setRatingAll(100);
        var b=new RatingTermRecord();b.setTermId(2L);b.setRatingAll(200);
        when(records.selectList(any())).thenReturn(List.of(b,a));
        when(terms.selectBatchIds(any())).thenReturn(List.of(second,first));
        assertThat(controller.getUserRatingHistory(7L).getData()).extracting(row->row.get("termName"))
                .containsExactly("甲","乙");
        verifyNoInteractions(current);
        second.setEndTime(today.minusDays(1));
        var score=new RatingComposition();score.setRatingAll(300);
        when(current.selectById(7L)).thenReturn(score);
        assertThat(controller.getUserRatingHistory(7L).getData()).extracting(row->row.get("ratingAll"))
                .containsExactly(100,200,300);
    }
}
