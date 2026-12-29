package com.cwnupaa.backend.service.competitionimport;

import com.fasterxml.jackson.databind.JsonNode;

import javax.net.ssl.HttpsURLConnection;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/** A board link selects a station. No URL embedded in an uploaded or remote file is followed. */
final class XcpcDownload {
    private static final String BOARD = "https://board.xcpcio.com/";
    private static final String DATA = "https://xcpcio.com/board/data/";
    private static final Pattern STATION = Pattern.compile(
            "(?:icpc|ccpc)/[0-9]{1,4}(?:st|nd|rd|th)?/[a-zA-Z0-9][a-zA-Z0-9_-]{0,94}");
    private static final int MB = 1024 * 1024;

    private final String station;
    private final long started = System.nanoTime();

    XcpcDownload(String url) {
        station = stationOf(url);
        if (station.isEmpty()) {
            throw new IllegalArgumentException("请填写 XCPCIO 官方 ICPC 或 CCPC 赛站链接，例如 " + BOARD + "icpc/51st/nanchang");
        }
    }

    static String stationOf(String url) {
        if (url == null || url.length() > 1024) return "";
        URI uri;
        try {
            uri = URI.create(url.strip());
        } catch (IllegalArgumentException ex) {
            return "";
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                || uri.getHost() == null || (uri.getPort() != -1 && uri.getPort() != 443)) return "";
        String path = uri.getRawPath();
        if ("board.xcpcio.com".equalsIgnoreCase(uri.getHost())) {
            path = path.replaceFirst("^/", "");
        } else if ("xcpcio.com".equalsIgnoreCase(uri.getHost()) && path.startsWith("/board/")) {
            path = path.substring("/board/".length()).replaceFirst("^data/", "");
        } else return "";
        path = path.replaceFirst("/(?:config\\.json)?$", "");
        return STATION.matcher(path).matches() ? path : "";
    }

    static String canonical(String station) {
        return STATION.matcher(station).matches() ? BOARD + station : "";
    }

    String source() {
        return canonical(station);
    }

    JsonNode config() throws IOException {
        return read("config", MB / 2);
    }

    JsonNode teams() throws IOException {
        return read("team", 4 * MB);
    }

    JsonNode organizations() throws IOException {
        return read("organizations", 2 * MB);
    }

    JsonNode submissions() throws IOException {
        return read("run", 10 * MB);
    }

    private JsonNode read(String name, int limit) throws IOException {
        String file = name + ".json";
        HttpsURLConnection connection = (HttpsURLConnection) URI.create(DATA + station + "/" + file)
                .toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(Math.min(5000, remainingMs()));
        connection.setReadTimeout(Math.min(7000, remainingMs()));
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Accept-Encoding", "gzip");
        try {
            int status = connection.getResponseCode();
            if (status != 200) {
                throw new IOException("XCPCIO 未提供 " + file + "（HTTP " + status + "），请核对赛站或上传完整的赛站 JSON");
            }
            if (connection.getContentLengthLong() > limit) throw tooLarge(file);
            // Check both the response and its decoded size, including for chunked responses.
            byte[] bytes;
            try (InputStream body = connection.getInputStream()) {
                bytes = readLimited(body, file, limit);
            }
            if ("gzip".equalsIgnoreCase(connection.getContentEncoding())) {
                try (var gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                    bytes = readLimited(gzip, file, limit);
                }
            }
            return XcpcSource.readJson(bytes);
        } finally {
            connection.disconnect();
        }
    }

    private byte[] readLimited(InputStream stream, String file, int limit) throws IOException {
        var out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = stream.read(buf)) != -1;) {
            remainingMs();
            if (n > limit - out.size()) throw tooLarge(file);
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private int remainingMs() throws IOException {
        long left = 30000 - Duration.ofNanos(System.nanoTime() - started).toMillis();
        if (left <= 0) throw new IOException("读取 XCPCIO 赛站超时，请稍后重试或上传本地赛站 JSON");
        return (int) left;
    }

    private static IOException tooLarge(String file) {
        return new IOException("XCPCIO 返回的 " + file + " 过大，已停止下载");
    }
}
