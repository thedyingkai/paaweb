package com.cwnupaa.backend.service.competitionimport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.Semaphore;

/** Parse and discard the original upload before opening a write transaction. */
@Component
public class CompetitionSources {
    public static final int MAX_ITEMS = 2000;
    private static final long MIB = 1024 * 1024;
    private static final Set<String> FAMILIES = Set.of("自动", "蓝桥杯", "天梯赛", "XCPC");
    private static final Set<String> BOARD_FILES = Set.of("config.json","team.json","run.json","organizations.json");
    private final Semaphore readers = new Semaphore(1);
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final String ocr;
    private final ObjectMapper json = new ObjectMapper();

    public record Entry(String origin, IncomingResult result) {}
    public record Batch(String family, List<Entry> entries, List<String> warnings, boolean scanned) {}
    private record Recognized(List<String> pages) {}

    public CompetitionSources(@Value("${BESTI_AWARD_OCR_URL:}") String ocr) {
        this.ocr = ocr == null ? "" : ocr.trim();
    }

    public static void checkFamily(String family) {
        if (family == null || !FAMILIES.contains(family)) throw new IllegalArgumentException("请选择蓝桥杯、XCPC 或天梯赛");
    }

    public Batch read(String family, List<MultipartFile> files, String url, LocalDate fallback) {
        checkFamily(family);
        boolean fromBoard = url != null && !url.isBlank();
        boolean fromFiles = files != null && !files.isEmpty();
        boolean auto = "自动".equals(family);
        if (fromBoard == fromFiles || (fromBoard && !auto && !"XCPC".equals(family)))
            throw new IllegalArgumentException("请选择文件或填写一个 XCPCIO 赛站链接");
        if (!readers.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "正在解析另一批成绩，请稍后再试");
        try {
            List<Entry> entries = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            boolean scanned = false;
            if (fromBoard) {
                if (url.length() > 512) throw new IllegalArgumentException("请检查 XCPCIO 链接");
                append(entries, XcpcSource.fetch(url.trim(), fallback), "XCPCIO");
            } else {
                var inputs = ResultBundle.unpack(files);
                var boards = (auto || "XCPC".equals(family)) ? boardFiles(inputs)
                        : Map.<Integer,Map<String,ResultBundle.Part>>of();
                Set<Integer> completed = new HashSet<>();
                Map<Integer,String> emptyArchives = new LinkedHashMap<>();
                for (var part : inputs) if (part.bundle() != 0) emptyArchives.put(part.bundle(), part.archive());
                int scans = 0;
                for (var file : inputs) {
                    String name = file.origin();
                    String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                    try {
                        var board = boards.get(file.bundle());
                        if (board != null && board.containsKey(file.name().toLowerCase(Locale.ROOT))) {
                            if (!completed.add(file.bundle())) continue;
                            Map<String, JsonNode> parts = new LinkedHashMap<>();
                            for (var part : board.entrySet()) {
                                name = part.getValue().origin();
                                parts.put(part.getKey(), XcpcSource.readJson(part.getValue().bytes()));
                            }
                            name = file.archive().isBlank() ? "XCPCIO 赛站文件" : file.archive();
                            var results = XcpcSource.parseParts(parts, fallback);
                            if (results.isEmpty() && file.bundle() == 0) warnings.add(name + " · 未找到本校可用成绩");
                            if (!results.isEmpty()) emptyArchives.remove(file.bundle());
                            append(entries, results, name);
                            continue;
                        }
                        byte[] bytes = file.bytes();
                        List<IncomingResult> rows;
                        if (Set.of("xlsx","xls","csv","tsv").contains(extension)) {
                            rows = ResultTable.parse(family, file.name(), bytes, fallback, warnings);
                        } else if ((auto || "XCPC".equals(family)) && "json".equals(extension)) {
                            rows = XcpcSource.parse(bytes, fallback);
                        } else if ("pdf".equals(extension) || "docx".equals(extension)) {
                            try {
                                rows = OfficialLists.parse(family, name, bytes, fallback);
                            } catch (OfficialLists.ScanRequiredException ex) {
                                if (!auto && !"蓝桥杯".equals(family)) throw new IllegalArgumentException("扫描识别仅支持蓝桥杯，请改用文字名单或表格模板");
                                if (++scans > 8) throw new IllegalArgumentException("请将扫描件分批上传，每批最多 8 份");
                                scanned = true;
                                var notes = new ArrayList<String>();
                                rows = OfficialLists.parseRecognized(auto ? "蓝桥杯" : family, name, recognize(bytes), fallback, notes);
                                for (String note : notes) warnings.add(name + " · " + note);
                            }
                        } else throw new IllegalArgumentException("请使用对应赛种的文件或下载表格模板");
                        if (rows.isEmpty() && file.bundle() == 0) warnings.add(name + " · 未找到本校可用成绩");
                        if (!rows.isEmpty()) emptyArchives.remove(file.bundle());
                        append(entries, rows, name);
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException(name + " · " + e.getMessage(), e);
                    } catch (IOException e) {
                        throw new IllegalArgumentException(name + " · 无法读取文件，请检查内容和格式", e);
                    }
                }
                for (String archive : emptyArchives.values()) warnings.add(archive + " · 未找到本校可用成绩");
            }
            if (entries.isEmpty()) throw new IllegalArgumentException("未找到北京电子科技学院的可用成绩，请检查赛种、名单及学校列");
            var families = entries.stream().map(e -> e.result().family())
                    .map(f -> "ICPC".equals(f) || "CCPC".equals(f) ? "XCPC" : f).distinct().toList();
            return new Batch(String.join("、", families), List.copyOf(entries), List.copyOf(warnings), scanned);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "未能读取 XCPCIO 赛站，请检查链接或改用榜单文件");
        } finally {
            readers.release();
        }
    }

    // Each archive is its own station. Never combine a team's submissions with a different ZIP.
    private static Map<Integer,Map<String,ResultBundle.Part>> boardFiles(List<ResultBundle.Part> files) {
        Map<Integer,Map<String,ResultBundle.Part>> groups = new HashMap<>();
        for (var file : files) {
            String name = file.name().toLowerCase(Locale.ROOT);
            if (!BOARD_FILES.contains(name)) continue;
            var parts = groups.computeIfAbsent(file.bundle(), key -> new LinkedHashMap<>());
            if (parts.putIfAbsent(name, file) != null)
                throw new IllegalArgumentException(file.origin() + " 重复，请将不同赛站分别打包");
        }
        // A single complete archive is allowed to have any filename, including config.json.
        groups.values().removeIf(parts -> parts.size() == 1);
        return groups;
    }

    private static void append(List<Entry> target, List<IncomingResult> rows, String name) {
        if (target.size() + rows.size() > MAX_ITEMS) throw new IllegalArgumentException("单批本校成绩不能超过 " + MAX_ITEMS + " 条，请分批上传");
        for (var r : rows) target.add(new Entry(name + (r.row().isBlank() ? "" : " · " + r.row()), r));
    }

    private List<String> recognize(byte[] file) {
        if (ocr.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "未启用离线扫描识别，请上传文字版 PDF 或表格");
        try {
            var request = HttpRequest.newBuilder(URI.create(ocr)).timeout(Duration.ofSeconds(85))
                    .header("Content-Type", "application/pdf")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(file)).build();
            var reply = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (reply.statusCode() == 422 || reply.statusCode() == 400)
                throw new IllegalArgumentException("未能识别扫描表格，请核对表格边框、页数（最多 12 页）或改用表格模板");
            if (reply.statusCode() != 200 || reply.body().length > 2 * MIB) throw new IOException();
            var data = json.readerFor(Recognized.class)
                    .without(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .<Recognized>readValue(reply.body());
            if (data == null || data.pages() == null) throw new IOException();
            return data.pages();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "扫描识别已中断，请重试");
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "离线识别暂时不可用，请稍后重试或改用表格");
        }
    }
}
