package com.cwnupaa.backend.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cwnupaa.backend.common.Result;
import com.cwnupaa.backend.entity.SysIntro;
import com.cwnupaa.backend.mapper.SysIntroMapper;
import com.cwnupaa.backend.service.FileAccessPolicy;
import com.cwnupaa.backend.utils.BestiRecordPolicy;
import com.cwnupaa.backend.utils.SecurityUtils;
import com.cwnupaa.backend.vo.UserProfileVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/intro")
public class SysIntroController {

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final List<String> PHOTO_FIELDS =
            List.of("imageUrl", "imageSizes", "medalUrl", "medalSizes", "sortOrder");

    @Autowired
    private FileAccessPolicy fileAccessPolicy;

    @Autowired
    private SysIntroMapper sysIntroMapper;

    @GetMapping("/{category}")
    public Result<?> getIntro(@PathVariable String category) {
        if ("smtp_config".equals(category) || "object_storage_config".equals(category)) {
            return Result.error("敏感配置不可通过公开接口读取");
        }
        QueryWrapper<SysIntro> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("category", category);
        SysIntro intro = sysIntroMapper.selectOne(queryWrapper);
        if ("honors".equals(category)) {
            if (intro == null) {
                intro = new SysIntro();
                intro.setCategory(category);
                intro.setContent("");
            }
            intro.setRevision(revision(intro.getContent()));
        }
        return Result.success(intro);
    }

    @PostMapping("/update")
    @Transactional(rollbackFor = Exception.class)
    public ResponseEntity<Result<String>> updateIntro(@RequestBody SysIntro intro, HttpServletRequest request) {
        UserProfileVO user = SecurityUtils.currentUser(request);
        if (user == null || user.getUserId() == null || "school_admin".equals(user.getRole())
                || !SecurityUtils.hasPermission(user, "manage_sys")) {
            return error(403, "无权限操作系统管理");
        }
        
        if (intro == null || intro.getCategory() == null || intro.getCategory().isBlank() || intro.getContent() == null) {
            return error(400, "请提供分类和内容");
        }
        if ("smtp_config".equals(intro.getCategory()) || "object_storage_config".equals(intro.getCategory())) {
            return error(400, "请通过系统配置专用接口保存敏感配置");
        }

        String fileError = fileAccessPolicy.validatePublicContent(intro.getContent(), user);
        if (fileError != null) return error(400, fileError);
        intro.setIntroId(null);
        intro.setOperatorId(user.getUserId());
        intro.setUpdateTime(LocalDateTime.now());

        QueryWrapper<SysIntro> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("category", intro.getCategory());

        if ("honors".equals(intro.getCategory())) {
            // Serialize with result import and claim review. An import can change only
            // content, so a timestamp alone cannot identify what the editor loaded.
            var current = sysIntroMapper.selectOne(new QueryWrapper<SysIntro>()
                    .eq("category", "honors").last("FOR UPDATE"));
            String previous = current == null ? "" : current.getContent();
            if (!revision(previous).equals(intro.getRevision())) {
                return error(409, "荣誉档案已更新，请重新加载后再编辑。当前修改尚未发布。");
            }
            if (intro.getContent().isBlank()) return error(400, "荣誉档案须为列表");
            try {
                if (!results(previous).equals(results(intro.getContent()))) {
                    return error(409, "不能在照片管理中新增、删除或更改比赛成绩。请使用成绩导入。");
                }
            } catch (IllegalArgumentException | JsonProcessingException ex) {
                return error(400, "荣誉档案格式错误或编号重复，请检查原始数据");
            }
        }
        int count = sysIntroMapper.update(intro, queryWrapper);
        if (count == 0) {
            sysIntroMapper.insert(intro);
        }
        return ResponseEntity.ok(Result.success("honors".equals(intro.getCategory())
                ? revision(intro.getContent()) : "保存成功"));
    }

    private static ResponseEntity<Result<String>> error(int code, String message) {
        return ResponseEntity.status(code).body(Result.error(code, message));
    }

    private static String revision(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Title and academicYear are part of the source hash used by pending claims. */
    private static Map<String, ObjectNode> results(String content) throws JsonProcessingException {
        var rows = JSON.readTree(content.isBlank() ? "[]" : content);
        if (!rows.isArray()) throw new IllegalArgumentException();
        var all = new LinkedHashMap<String, ObjectNode>();
        for (var node : rows) {
            if (!(node instanceof ObjectNode row) || !row.path("uid").isTextual()) throw new IllegalArgumentException();
            String uid = row.path("uid").asText().trim();
            if (uid.isEmpty() || uid.length() > 100 || all.putIfAbsent(uid, row) != null) {
                throw new IllegalArgumentException();
            }
            row.remove(PHOTO_FIELDS);
        }
        all.values().removeIf(row -> !BestiRecordPolicy.isXcpc(row.path("family").asText().trim()));
        return all;
    }
}
