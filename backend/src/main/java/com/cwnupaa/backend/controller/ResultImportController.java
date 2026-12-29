package com.cwnupaa.backend.controller;

import com.cwnupaa.backend.common.Result;
import com.cwnupaa.backend.service.ResultImportService;
import com.cwnupaa.backend.service.competitionimport.CompetitionSources;
import com.cwnupaa.backend.service.competitionimport.ResultTable;
import com.cwnupaa.backend.utils.SecurityUtils;
import com.cwnupaa.backend.vo.UserProfileVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/admin/results-import")
public class ResultImportController {
    private final ResultImportService service;
    private final CompetitionSources sources;

    public ResultImportController(ResultImportService service, CompetitionSources sources) {
        this.service=service;
        this.sources=sources;
    }

    @ModelAttribute
    void privateData(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL,"private, no-store");
    }

    private UserProfileVO actor(HttpServletRequest request) {
        return ResultImportService.check(SecurityUtils.currentUser(request));
    }

    @GetMapping("/template")
    public ResponseEntity<byte[]> template(HttpServletRequest request,@RequestParam String family) throws IOException {
        actor(request);
        CompetitionSources.checkFamily(family);
        if ("自动".equals(family)) throw new IllegalArgumentException("请选择模板赛种");
        var name=ContentDisposition.attachment().filename(family+"成绩导入模板.xlsx", StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,name.toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(ResultTable.template(family));
    }

    @PostMapping(value="/preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<?> preview(HttpServletRequest request,@RequestParam(defaultValue="自动") String family,
                             @RequestParam(required=false) List<MultipartFile> files,
                             @RequestParam(defaultValue="") String url,
                             @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date) {
        var user=actor(request);
        return Result.success(service.preview(user,sources.read(family,files,url,date)));
    }

    @PostMapping("/date")
    public Result<?> setDate(HttpServletRequest request,@RequestBody ResultImportService.SetDate input) {
        return Result.success(service.setDate(actor(request),input));
    }

    @PostMapping("/confirm")
    public Result<?> confirm(HttpServletRequest request,@RequestBody ResultImportService.Confirm input) {
        return Result.success(service.confirm(actor(request),input));
    }

    @GetMapping("/history")
    public Result<?> history(HttpServletRequest request) {
        return Result.success(service.recent(actor(request)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Result<String>> invalid(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Result.error(400,e.getMessage()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Result<String>> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Result.error(e.getStatusCode().value(),e.getReason()));
    }
}
