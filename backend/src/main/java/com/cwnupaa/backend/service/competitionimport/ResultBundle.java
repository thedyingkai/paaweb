package com.cwnupaa.backend.service.competitionimport;

import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.zip.CRC32;

/** A single layer of result files. No extraction paths or files on the host. */
final class ResultBundle {
    private static final int MIB = 1024 * 1024;
    private static final int MAX_FILE = 10 * MIB;
    private static final int MAX_TOTAL = 32 * MIB;
    private static final int MAX_ENTRIES = 32;
    private static final Set<String> FORMATS = Set.of("xls","xlsx","csv","tsv","pdf","docx","json");
    record Part(int bundle, String archive, String name, byte[] bytes) {
        String origin() { return archive.isEmpty() ? name : archive + " / " + name; }
    }

    private ResultBundle() {}

    static List<Part> unpack(List<MultipartFile> files) {
        if (files.size() > 8) throw new IllegalArgumentException("每次最多选择 8 个文件");
        long total = 0;
        for (var file: files) {
            if (file == null || file.isEmpty()) throw new IllegalArgumentException("上传文件不能为空");
            if (file.getSize() > MAX_FILE) throw new IllegalArgumentException("每个文件最多 10 MiB");
            if ((total += file.getSize()) > MAX_TOTAL) throw new IllegalArgumentException("文件总计不能超过 32 MiB");
        }
        List<Part> parts = new ArrayList<>();
        int remaining = MAX_TOTAL;
        int group = 0;
        for (var file: files) {
            String name = filename(file.getOriginalFilename());
            try {
                if (name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    remaining = readArchive(file.getBytes(), ++group, name, parts, remaining);
                } else {
                    checkSize(parts, file.getSize(), remaining);
                    parts.add(new Part(0, "", name, file.getBytes()));
                    remaining -= (int) file.getSize();
                }
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(name + " · " + ex.getMessage(), ex);
            } catch (IOException ex) {
                throw new IllegalArgumentException(name + " · 文件读取失败，请核对文件完整性和压缩格式", ex);
            }
        }
        return parts;
    }

    private static int readArchive(byte[] data, int group, String name, List<Part> parts, int remaining) throws IOException {
        int before = parts.size();
        // Legacy Windows ZIPs use GBK unless the UTF-8 filename flag is set.
        try (var zip = new ZipFile(new SeekableInMemoryByteChannel(data), "成绩压缩包", "GBK", true)) {
            var entries = zip.getEntries();
            int visited = 0;
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (++visited > 128) throw new IllegalArgumentException("压缩包目录或文件过多，请分批上传");
                String path = entry.getName().replace('\\','/');
                if (entry.isDirectory() || path.startsWith("__MACOSX/") || path.endsWith(".DS_Store")
                        || path.endsWith("Thumbs.db") || path.startsWith("._") || path.contains("/._")) continue;
                String child = filename(path);
                String suffix = child.substring(child.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                if (!FORMATS.contains(suffix))
                    throw new IllegalArgumentException(child + " 格式不支持，请仅打包成绩文件，不要嵌套压缩包");
                if (entry.isUnixSymlink() || !zip.canReadEntryData(entry))
                    throw new IllegalArgumentException("请使用未加密且不含链接的 ZIP");
                checkSize(parts, entry.getSize(), remaining);
                int size = (int) entry.getSize();
                byte[] content;
                try (var input = zip.getInputStream(entry)) {
                    content = input.readNBytes(size + 1);
                }
                var crc = new CRC32();
                crc.update(content);
                if (content.length != size || crc.getValue() != entry.getCrc())
                    throw new IllegalArgumentException(child + " 不完整，请重新下载原件");
                parts.add(new Part(group, name, child, content));
                remaining -= size;
            }
        }
        if (before == parts.size()) throw new IllegalArgumentException("压缩包中没有成绩文件");
        return remaining;
    }

    private static void checkSize(List<Part> parts, long size, int remaining) {
        if (parts.size() >= MAX_ENTRIES) throw new IllegalArgumentException("解压后每批最多 32 个文件");
        if (size <= 0 || size > MAX_FILE) throw new IllegalArgumentException("成绩文件不能为空，单个文件解压后最多 10 MiB");
        if (size > remaining) throw new IllegalArgumentException("整批文件解压后合计不能超过 32 MiB");
    }

    private static String filename(String original) {
        String name = Objects.toString(original, "").replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cc}\\p{Cf}]", "").strip();
        if (name.isEmpty() || name.length() > 180 || !name.contains(".")) throw new IllegalArgumentException("请检查文件名和扩展名");
        return name;
    }
}
