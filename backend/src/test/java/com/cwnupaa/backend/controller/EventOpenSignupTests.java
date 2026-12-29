package com.cwnupaa.backend.controller;

import com.cwnupaa.backend.dto.EventDTO;
import com.cwnupaa.backend.entity.*;
import com.cwnupaa.backend.mapper.*;
import com.cwnupaa.backend.service.EventSignupPolicy;
import com.cwnupaa.backend.service.TeamMembershipService;
import com.cwnupaa.backend.vo.UserProfileVO;
import com.cwnupaa.backend.common.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EventOpenSignupTests {
    EventController controller;
    Event event;
    Users user;
    MockHttpServletRequest request;
    @SuppressWarnings("unchecked") <T> T dep(String name) { return (T)ReflectionTestUtils.getField(controller,name); }
    @BeforeEach void setup() {
        controller=new EventController();
        for(var field:EventController.class.getDeclaredFields())if(field.isAnnotationPresent(Autowired.class))ReflectionTestUtils.setField(controller,field.getName(),mock(field.getType()));
        event=new Event();event.setEventId(9L);event.setCategoryId(1L);event.setTermId(1L);event.setName("固定名单报名确认");event.setIsTeam(0);event.setType("XCPC");event.setStatus(1);
        event.setSignupStart(EventSignupPolicy.now().minusDays(1));event.setEventStart(EventSignupPolicy.now().plusDays(15));event.setEventEnd(EventSignupPolicy.now().plusDays(15).plusHours(5));
        EventMapper events=dep("eventMapper");when(events.selectForSignupUpdate(9L)).thenReturn(event);when(events.selectById(9L)).thenReturn(event);
        user=new Users();user.setUserId(6L);user.setRealName("合成测试成员");user.setEmail("synthetic@example.invalid");user.setGender(1);user.setAccountStatus("normal");user.setIdPhotoFileId(1L);
        UserMapper users=dep("userMapper");when(users.selectById(6L)).thenReturn(user);
        request=new MockHttpServletRequest();var snapshot=new UserProfileVO();snapshot.setUserId(6L);request.setAttribute("user",snapshot);
    }
    Map<String,Object> form() { return Map.of("eventId",9,"teamType","official","isRanking",1); }
    private TeamMembershipService squadEvent() {
        event.setSignupMode("squad");
        event.setType("NOWCODER");
        event.setSignupEnd(event.getSignupStart().plusDays(14));
        return dep("membership");
    }
    @Test void squadRequiresCurrentMembershipEvenAfterSuccessfulPreview() {
        var members = squadEvent();
        when(members.isCurrentMember(6L)).thenReturn(true, false);
        assertThat(controller.signupPreview(Map.of("eventId",9,"nowcoderUid","123456"), request).getCode()).isEqualTo(200);
        assertThat(controller.signup(Map.of("eventId",9,"userId",42), request).getCode()).isEqualTo(403);
        assertThat(controller.signupPreview(form(), request).getCode()).isEqualTo(403);
        verifyNoInteractions((SignupPersonalMapper)dep("signupPersonalMapper"));
    }
    @Test void rosteredMemberCanConfirmOnlineWithoutPhotoOrProxyOrManualReview() {
        when(squadEvent().isCurrentMember(6L)).thenReturn(true);
        user.setIdPhotoFileId(null);
        assertThat(controller.signup(Map.of("eventId",9,"userId",42,"nowcoderUid"," 123456 ","teamType","star","isRanking",0),request).getCode()).isEqualTo(200);
        var saved=ArgumentCaptor.forClass(SignupPersonal.class);
        SignupPersonalMapper signups=dep("signupPersonalMapper");
        verify(signups).insert(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo(6L);
        assertThat(saved.getValue().getStatus()).isEqualTo("approved");
        assertThat(saved.getValue().getType()).isEqualTo("official");
        assertThat(saved.getValue().getContestAccount()).isEqualTo("123456");
        verifyNoInteractions((Object)dep("signupNotifications"));
    }
    @Test void squadBlocksBulkRegistrationReactivationAndPublicRoster() {
        squadEvent();
        assertThat(controller.batchImport(Map.of("eventId",9,"content","row")).getCode()).isEqualTo(403);
        assertThat(controller.batchUpdateStatus(Map.of("eventId",9,"signupIds",java.util.List.of(7),"status","approved")).getCode()).isEqualTo(403);
        assertThat(controller.publicSignups(9L,1,20,null,null).getCode()).isEqualTo(403);
        verifyNoInteractions((SignupPersonalMapper)dep("signupPersonalMapper"));
    }
    @Test void squadChecksWindowAndUidOnBothPreviewAndWrite() {
        when(squadEvent().isCurrentMember(6L)).thenReturn(true);
        assertThat(controller.signupPreview(form(),request).getMsg()).contains("请填写参赛牛客 UID");
        assertThat(controller.signup(form(),request).getMsg()).contains("请填写参赛牛客 UID");
        for (String value : List.of("", "  ", "0", "-1", "12 34", "1234567890123456789", "12345678901234567890")) {
            var data = Map.<String,Object>of("eventId",9,"nowcoderUid",value);
            assertThat(controller.signupPreview(data,request).getMsg()).contains("UID");
            assertThat(controller.signup(data,request).getMsg()).contains("UID");
        }
        var invalid = Map.<String,Object>of("eventId",9,"nowcoderUid","abc");
        assertThat(controller.signupPreview(invalid,request).getMsg()).contains("UID");
        assertThat(controller.signup(invalid,request).getMsg()).contains("UID");
        event.setSignupStart(EventSignupPolicy.now().plusMinutes(1));
        assertThat(controller.signup(form(),request).getMsg()).contains("未开始");
        event.setSignupStart(EventSignupPolicy.now().minusDays(14));
        event.setSignupEnd(event.getSignupStart().plusDays(14));
        assertThat(controller.signupPreview(form(),request).getMsg()).contains("截止");
        assertThat(controller.signup(form(),request).getMsg()).contains("截止");
        verifyNoInteractions((SignupPersonalMapper)dep("signupPersonalMapper"));
    }
    @Test void duplicateNowcoderUidIsRecheckedUnderTheEventLock() {
        when(squadEvent().isCurrentMember(6L)).thenReturn(true);
        EventSignupPolicy policy=dep("signupPolicy");
        String uid="123456789012345678";
        when(policy.nowcoderUidTaken(9L,6L,uid)).thenReturn(false,true);
        var data=Map.<String,Object>of("eventId",9,"nowcoderUid"," "+uid+" ");
        assertThat(controller.signupPreview(data,request).getCode()).isEqualTo(200);
        assertThat(controller.signup(data,request).getMsg()).contains("已用于本场报名");
        assertThat(controller.signupPreview(data,request).getMsg()).contains("已用于本场报名");
        verifyNoInteractions((SignupPersonalMapper)dep("signupPersonalMapper"));
    }
    @Test void fixedRosterRejectsSelfSubmissionPreviewCancellationAndLegacyImport() {
        event.setSignupMode("roster");
        assertThat(controller.signup(form(),request).getCode()).isEqualTo(403);
        assertThat(controller.signupPreview(form(),request).getCode()).isEqualTo(403);
        assertThat(controller.cancel(Map.of("eventId",9L),request).getCode()).isEqualTo(403);
        assertThat(controller.batchImport(Map.of("eventId",9L,"content","not-a-member")).getCode()).isEqualTo(403);
        assertThat(controller.detail(9L).getData().getState()).isEqualTo("waiting");
        SignupPersonalMapper signups=dep("signupPersonalMapper");verify(signups,never()).insert(any(SignupPersonal.class));
        verify(signups,never()).updateById(any(SignupPersonal.class));
    }
    @Test void noDeadlineOrQuotaAllowsNormalApplicantAndKeepsManualReview() {
        assertThat(controller.detail(9L).getData().getState()).isEqualTo("registering");
        assertThat(controller.signup(form(),request).getCode()).isEqualTo(200);
        var saved=ArgumentCaptor.forClass(SignupPersonal.class);
        SignupPersonalMapper signups=dep("signupPersonalMapper");verify(signups).insert(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo("pending");assertThat(saved.getValue().getUserId()).isEqualTo(6L);
    }
    @Test void openEndedSignupDoesNotMaskMatchPhase() {
        event.setEventStart(EventSignupPolicy.now().minusHours(2));
        assertThat(controller.detail(9L).getData().getState()).isEqualTo("ongoing");
        event.setEventEnd(EventSignupPolicy.now().minusHours(1));
        assertThat(controller.detail(9L).getData().getState()).isEqualTo("ended");
    }
    @Test void previewHonorsOpenSignupWindowAccountPhotoAndCapacity() {
        event.setStatus(0);
        assertThat(controller.signupPreview(form(),request).getCode()).isEqualTo(403);
        assertThat(controller.signup(form(),request).getCode()).isEqualTo(403);
        event.setStatus(1);
        event.setSignupStart(EventSignupPolicy.now().plusHours(1));
        assertThat(controller.signupPreview(form(),request).getMsg()).contains("未开始");
        event.setSignupStart(EventSignupPolicy.now().minusDays(1));
        event.setSignupEnd(EventSignupPolicy.now().minusSeconds(1));
        assertThat(controller.signupPreview(form(),request).getMsg()).contains("截止");
        event.setSignupEnd(null);
        user.setAccountStatus("pending");
        assertThat(controller.signupPreview(form(),request).getMsg()).contains("账号状态");
        user.setAccountStatus("normal");
        user.setIdPhotoFileId(null);
        assertThat(controller.signupPreview(form(),request).getMsg()).contains("证件照");
        user.setIdPhotoFileId(1L);
        event.setMaxSignup(1);
        SignupPersonalMapper personal=dep("signupPersonalMapper");
        when(personal.countApproved(9L)).thenReturn(0L,1L);
        assertThat(controller.signupPreview(form(),request).getCode()).isEqualTo(200);
        assertThat(controller.signup(form(),request).getMsg()).contains("名额已满");
        assertThat(controller.signupPreview(form(),request).getMsg()).contains("名额已满");
        verify(personal,never()).insert(any(SignupPersonal.class));
    }
    @Test void individualContestGroupSurvivesPreviewAndSubmission() {
        event.setType("GPLT");
        var data=Map.<String,Object>of("eventId",9,"teamType","长风破浪","isRanking",0);
        assertThat(controller.signupPreview(data,request).getData().getTeamTypeDisplay()).isEqualTo("长风破浪");
        assertThat(controller.signup(data,request).getCode()).isEqualTo(200);
        var saved=ArgumentCaptor.forClass(SignupPersonal.class);
        SignupPersonalMapper personal=dep("signupPersonalMapper");
        verify(personal).insert(saved.capture());
        assertThat(saved.getValue().getType()).isEqualTo("长风破浪");
        assertThat(saved.getValue().getIsRanking()).isZero();
    }
    @Test void teamUsesSameConfirmedMembersAndGroupForPreviewAndSubmission() throws Exception {
        event.setIsTeam(1);event.setMinMember(2);event.setMaxMember(2);
        Team team=new Team();team.setTeamId(11L);team.setTeamName("合成测试队伍");team.setLeaderId(6L);
        TeamMapper teams=dep("teamMapper");when(teams.selectById(11L)).thenReturn(team);
        TeamMember relation=new TeamMember();relation.setMemberId(8L);
        TeamMemberMapper members=dep("teamMemberMapper");when(members.selectList(any())).thenReturn(List.of(),List.of(relation));
        Users other=new Users();other.setUserId(8L);other.setAccountStatus("normal");other.setGender(2);other.setIdPhotoFileId(2L);
        UserMapper users=dep("userMapper");when(users.selectBatchIds(any())).thenReturn(List.of(other,user));
        var data=Map.<String,Object>of("eventId",9,"teamId",11,"teamType","girl");
        assertThat(controller.signupPreview(data,request).getMsg()).contains("队伍人数");
        assertThat(controller.signupPreview(data,request).getMsg()).contains("女性");
        assertThat(controller.signup(data,request).getMsg()).contains("女性");
        user.setGender(2);
        var standard=Map.<String,Object>of("eventId",9,"teamId",11,"teamType","official");
        var preview=controller.signupPreview(standard,request).getData();
        assertThat(preview.getTeamTypeDisplay()).isEqualTo("女生队伍");
        var captain=preview.getMembers().getFirst();
        assertThat(captain.getUserId()).isEqualTo(6L);
        assertThat(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(captain)).contains("\"captain\":true");
        other.setAccountStatus("pending");
        assertThat(controller.signup(standard,request).getMsg()).contains("账号异常");
        other.setAccountStatus("normal");
        assertThat(controller.signup(standard,request).getCode()).isEqualTo(200);
        SignupTeamMapper signups=dep("signupTeamMapper");
        var saved=ArgumentCaptor.forClass(SignupTeam.class);
        verify(signups).insert(saved.capture());
        assertThat(saved.getValue().getType()).isEqualTo("girl");
    }
    @Test void noDeadlineDoesNotBypassStartIdentityPhotoOrQuotaChecks() {
        event.setSignupStart(EventSignupPolicy.now().plusDays(1));assertThat(controller.signup(form(),request).getMsg()).contains("未开始");
        event.setSignupStart(EventSignupPolicy.now().minusDays(1));user.setAccountStatus("pending");assertThat(controller.signup(form(),request).getCode()).isNotEqualTo(200);
        user.setAccountStatus("normal");user.setIdPhotoFileId(null);assertThat(controller.signup(form(),request).getMsg()).contains("证件照");
        user.setIdPhotoFileId(1L);event.setMaxSignup(61);SignupPersonalMapper signups=dep("signupPersonalMapper");when(signups.countApproved(9L)).thenReturn(61L);
        assertThat(controller.signup(form(),request).getMsg()).contains("名额已满");verify(signups,never()).insert(any(SignupPersonal.class));
    }
    @Test void configuredDeadlineStillStopsSubmissionAndCancellationAtCutoff() {
        event.setSignupEnd(EventSignupPolicy.now().minusSeconds(1));assertThat(controller.signup(form(),request).getMsg()).contains("截止");
        var policy=new EventSignupPolicy(mock(SignupPersonalMapper.class),mock(SignupTeamMapper.class));
        var cutoff=LocalDateTime.of(2026,11,26,23,59);event.setSignupEnd(cutoff);
        assertThat(policy.isCancellationClosed(event,cutoff.minusNanos(1))).isFalse();assertThat(policy.isCancellationClosed(event,cutoff)).isTrue();
        event.setSignupEnd(null);assertThat(policy.isCancellationClosed(event,cutoff.plusYears(1))).isFalse();
    }
    @Test void publishingAcceptsExplicitlyAbsentDeadlineButRejectsInvalidProvidedDates() {
        var dto=new EventDTO();dto.setName("测试赛");dto.setCategoryId(1L);dto.setTermId(1L);dto.setIsTeam(0);
        dto.setSignupStart(event.getSignupStart());dto.setEventStart(event.getEventStart());dto.setEventEnd(event.getEventEnd());
        Result<?> result=ReflectionTestUtils.invokeMethod(controller,"validateEventDTO",dto);assertThat(result).isNull();
        dto.setSignupEnd(dto.getSignupStart());result=ReflectionTestUtils.invokeMethod(controller,"validateEventDTO",dto);assertThat(result.getCode()).isNotEqualTo(200);
    }
}
