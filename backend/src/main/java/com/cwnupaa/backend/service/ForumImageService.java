package com.cwnupaa.backend.service;

import net.coobird.thumbnailator.Thumbnails;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class ForumImageService {
    public enum Parent {
        TOPIC("topic_id"), REPLY("reply_id");
        final String column;
        Parent(String column) { this.column = column; }
    }
    public record Image(String mediaType, byte[] bytes) {}
    private static final Pattern REFERENCE = Pattern.compile(
        "\\[\\[forum-image:([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\\]\\]");
    private static final int MAX_IMAGES = 8;
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private final JdbcTemplate db;

    public ForumImageService(JdbcTemplate db) { this.db = db; }

    public Image read(UUID id) {
        return db.query("SELECT media_type, image_data FROM besti_forum_image WHERE id=?",
                (rs, n) -> new Image(rs.getString(1), rs.getBytes(2)), id)
            .stream().findFirst().orElseThrow(() -> error(HttpStatus.NOT_FOUND, "图片已移除"));
    }

    /** Called in the same transaction as the parent insert or locked edit. */
    public void sync(Parent parent, long parentId, String content, List<MultipartFile> uploads) {
        Set<UUID> referenced = new LinkedHashSet<>();
        var matches = REFERENCE.matcher(content);
        while (matches.find()) referenced.add(UUID.fromString(matches.group(1)));
        if (referenced.size() > MAX_IMAGES || uploads.size() > MAX_IMAGES)
            throw error(HttpStatus.BAD_REQUEST, "每篇帖子或回复最多插入 8 张图片");
        if (uploads.stream().mapToLong(MultipartFile::getSize).sum() > 4L * MAX_BYTES)
            throw error(HttpStatus.PAYLOAD_TOO_LARGE, "一次提交的图片总大小不能超过 20 MB");

        String owner = parent.column;
        Set<UUID> existing = new HashSet<>(db.queryForList(
            "SELECT id FROM besti_forum_image WHERE " + owner + "=?", UUID.class, parentId));
        Set<UUID> supplied = new HashSet<>();
        for (MultipartFile file : uploads) {
            UUID id = partId(file.getOriginalFilename());
            if (!referenced.contains(id) || !supplied.add(id))
                throw error(HttpStatus.BAD_REQUEST, "插图与正文不匹配，请重新插入图片");
            if (existing.contains(id)) continue; // A retried edit already saved these bytes.
            Image image = normalize(file);
            int inserted = db.update("INSERT INTO besti_forum_image(id," + owner
                    + ",media_type,image_data) VALUES(?,?,?,?) ON CONFLICT(id) DO NOTHING",
                id, parentId, image.mediaType(), image.bytes());
            if (inserted != 1) throw error(HttpStatus.CONFLICT, "图片已被其他内容使用，请重新插入");
        }
        for (UUID id : referenced) {
            if (!existing.contains(id) && !supplied.contains(id))
                throw error(HttpStatus.BAD_REQUEST, "正文包含不属于本帖或回复的图片，请重新插入");
        }
        for (UUID id : existing) {
            if (!referenced.contains(id))
                db.update("DELETE FROM besti_forum_image WHERE id=? AND " + owner + "=?", id, parentId);
        }
    }

    private static UUID partId(String name) {
        if (name != null) {
            try {
                UUID id = UUID.fromString(name);
                if (id.toString().equals(name)) return id;
            } catch (IllegalArgumentException ignored) { }
        }
        throw error(HttpStatus.BAD_REQUEST, "无效的插图标识，请重新插入图片");
    }

    private static Image normalize(MultipartFile file) {
        if (file.getSize() > MAX_BYTES) throw error(HttpStatus.PAYLOAD_TOO_LARGE, "每张图片不能超过 5 MB");
        try (var stream = file.getInputStream(); var input = new MemoryCacheImageInputStream(stream)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw error(HttpStatus.BAD_REQUEST, "请插入 PNG 或 JPEG 图片");
            var reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!Set.of("png", "jpeg").contains(format))
                    throw error(HttpStatus.BAD_REQUEST, "请插入 PNG 或 JPEG 图片");
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > 25_000_000L)
                    throw error(HttpStatus.BAD_REQUEST, "图片像素过大，请缩小后重试");
                var params = reader.getDefaultReadParam();
                int sample = Math.max(1, Math.max(width, height) / 2560);
                params.setSourceSubsampling(sample, sample, 0, 0);
                var pixels = reader.read(0, params);
                double scale = Math.min(1.0, 2560.0 / Math.max(pixels.getWidth(), pixels.getHeight()));
                var output = new ByteArrayOutputStream();
                Thumbnails.of(pixels).scale(scale).outputFormat(format).outputQuality(0.9).toOutputStream(output);
                if (output.size() > MAX_BYTES) throw error(HttpStatus.PAYLOAD_TOO_LARGE, "图片处理后超过 5 MB，请缩小后重试");
                return new Image("image/" + format, output.toByteArray());
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            throw error(HttpStatus.BAD_REQUEST, "图片无法读取，请重新选择 PNG 或 JPEG 文件");
        }
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
