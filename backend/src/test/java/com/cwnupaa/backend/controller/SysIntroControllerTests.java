package com.cwnupaa.backend.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cwnupaa.backend.entity.SysIntro;
import com.cwnupaa.backend.mapper.SysIntroMapper;
import com.cwnupaa.backend.service.FileAccessPolicy;
import com.cwnupaa.backend.vo.UserProfileVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SysIntroControllerTests {
    private static final String HONOR = """
            {"uid":"a","family":"ICPC","title":"2026 区域赛","members":["甲","乙"],"rank":25,"imageUrl":""}
            """.strip();
    private final SysIntroController controller = new SysIntroController();
    private final SysIntroMapper mapper = mock(SysIntroMapper.class);
    private final FileAccessPolicy policy = mock(FileAccessPolicy.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final UserProfileVO actor = new UserProfileVO();
    private final SysIntro current = new SysIntro();

    @BeforeEach
    void init() {
        ReflectionTestUtils.setField(controller, "sysIntroMapper", mapper);
        ReflectionTestUtils.setField(controller, "fileAccessPolicy", policy);
        actor.setUserId(12L);
        actor.setRole("stu_admin");
        actor.setAccountStatus("normal");
        actor.setPermissions(List.of("manage_sys"));
        request.setAttribute("user", actor);
        current.setCategory("honors");
        current.setContent("[" + HONOR + "]");
        when(mapper.selectOne(any())).thenReturn(current);
        when(mapper.update(any(SysIntro.class), any())).thenReturn(1);
    }

    private SysIntro edit(String next) {
        SysIntro input = new SysIntro();
        input.setCategory("honors");
        input.setContent(next);
        input.setRevision(((SysIntro)controller.getIntro("honors").getData()).getRevision());
        input.setOperatorId(999L);
        return input;
    }

    @Test
    void importBetweenLoadAndSavePreventsLostUpdates() {
        var input = edit(current.getContent());
        current.setContent("[" + HONOR + ",{\"uid\":\"new\",\"family\":\"CCPC\"}]");
        assertEquals(409, controller.updateIntro(input, request).getStatusCode().value());
        verify(mapper).selectOne(argThat(q -> q instanceof QueryWrapper<?> && q.getSqlSegment().contains("FOR UPDATE")));
        verify(mapper, never()).update(any(SysIntro.class), any());
        verify(mapper, never()).insert(any(SysIntro.class));
    }

    @Test
    void photosOrderingAndManualEntriesAreEditableWithoutChangingSource() {
        var input = edit("""
                [{"members":["甲","乙"],"uid":"a","family":"ICPC","title":"2026 区域赛","rank":25,
                  "imageUrl":"/api/file/image/1","imageSizes":[],"medalUrl":"/api/file/image/2","medalSizes":[],"sortOrder":0},
                 {"uid":"manual","title":"手工荣誉"}]
                """);
        var response = controller.updateIntro(input, request);
        assertEquals(200, response.getStatusCode().value());
        assertNotEquals(input.getRevision(), response.getBody().getData());
        assertEquals(actor.getUserId(), input.getOperatorId());
        verify(mapper).update(eq(input), any());
        verify(policy).validatePublicContent(input.getContent(), actor);
    }

    @Test
    void rejectsNewSourceOrRemovalOrAnyChangedClaimField() {
        for (String updated : new String[]{"[]", "[" + HONOR.replace("区域赛", "邀请赛") + "]",
                "[" + HONOR.replace("25,", "8,") + "]",
                "[" + HONOR + ",{\"uid\":\"b\",\"family\":\"CCPC\"}]"}) {
            assertEquals(409, controller.updateIntro(edit(updated), request).getStatusCode().value());
        }
        verify(mapper, never()).update(any(SysIntro.class), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "{}", "[{}", "[{}]", "[{\"uid\":\"a\"},{\"uid\":\"a\"}]",
            "[{\"uid\":\"a\",\"uid\":\"b\"}]", "[] []"})
    void rejectsMalformedOrAmbiguousData(String content) {
        assertEquals(400, controller.updateIntro(edit(content), request).getStatusCode().value());
        verify(mapper, never()).update(any(SysIntro.class), any());
    }

    @Test
    void rejectsMissingRevisionOrMissingPermission() {
        var input = edit(current.getContent());
        input.setRevision(null);
        assertEquals(409, controller.updateIntro(input, request).getStatusCode().value());
        actor.setPermissions(List.of());
        assertEquals(403, controller.updateIntro(input, request).getStatusCode().value());
        actor.setRole("school_admin");
        actor.setPermissions(List.of("manage_sys"));
        assertEquals(403, controller.updateIntro(input, request).getStatusCode().value());
        actor.setRole("super_admin");
        actor.setUserAccount("admin");
        actor.setPermissions(List.of());
        assertEquals(409, controller.updateIntro(input, request).getStatusCode().value());
        verify(mapper, never()).update(any(SysIntro.class), any());
    }

    @Test
    void acceptsInitialEmptySeedWithoutChangingPhotoCarouselContract() {
        current.setContent("");
        assertEquals(200, controller.updateIntro(edit("[]"), request).getStatusCode().value());
        var carousel = new SysIntro();
        carousel.setCategory("showcase_bg");
        carousel.setContent("[]");
        assertEquals(200, controller.updateIntro(carousel, request).getStatusCode().value());
    }
}
