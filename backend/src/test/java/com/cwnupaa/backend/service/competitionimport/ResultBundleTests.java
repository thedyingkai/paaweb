package com.cwnupaa.backend.service.competitionimport;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResultBundleTests {
    static MultipartFile archive(String name, Map<String,byte[]> entries, Charset charset) throws IOException {
        var result = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(result, charset)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return new MockMultipartFile("files", name, "application/zip", result.toByteArray());
    }

    @Test void combinesChineseFilenamesAndMultipleSheetsWithoutListingEveryEmptyGroup() throws IOException {
        var parts = new LinkedHashMap<String,byte[]>();
        for (int i = 0; i < 14; i++) {
            parts.put("国赛/分科" + i + ".csv", "赛事,学校,姓名,奖项\n天梯赛,其他高校,样例,国一".getBytes(StandardCharsets.UTF_8));
        }
        parts.put("国赛/天梯赛.csv", "赛事,姓名,奖项\n第十一届团体程序设计天梯赛,样例甲,个人国二".getBytes(StandardCharsets.UTF_8));
        parts.put("国赛/蓝桥杯.tsv", "赛事\t姓名\t奖项\t组别\n第十七届蓝桥杯全国总决赛\t样例乙\t国一\tB组".getBytes(StandardCharsets.UTF_8));
        parts.put("__MACOSX/._蓝桥杯.tsv", new byte[0]);
        for (var charset: List.of(StandardCharsets.UTF_8, Charset.forName("GBK"))) {
            var file = archive("成绩.zip",parts,charset);
            var result = new CompetitionSources("").read("自动", List.of(file), "", null);
            assertThat(result.entries()).extracting(e -> e.result().family()).containsExactly("天梯赛","蓝桥杯");
            assertThat(result.entries().getFirst().origin()).startsWith("成绩.zip / 天梯赛.csv");
            assertThat(result.warnings()).isEmpty();
        }
    }

    @Test void refusesEmptyNestedUnreadableOrOversizeBundlesBeforeParsing() throws IOException {
        var docs = new LinkedHashMap<String,byte[]>();
        for (int i=0; i<33; i++) docs.put(i + ".pdf", new byte[]{1});
        var tooMany = archive("列表.zip", docs, StandardCharsets.UTF_8);
        var tooBig = archive("列表.zip", Map.of("表格.csv",new byte[10*1024*1024 + 1]), StandardCharsets.UTF_8);
        var nested = archive("列表.zip", Map.of("表格.zip",tooMany.getBytes()), StandardCharsets.UTF_8);
        var damaged = new MockMultipartFile("files","损坏.zip","application/zip",new byte[]{1,2});
        var empty = archive("列表.zip", Map.of(), StandardCharsets.UTF_8);
        for (var file : List.of(tooMany,tooBig,nested,damaged,empty)) {
            assertThatThrownBy(() -> ResultBundle.unpack(List.of(file)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(".zip");
        }
    }
}
