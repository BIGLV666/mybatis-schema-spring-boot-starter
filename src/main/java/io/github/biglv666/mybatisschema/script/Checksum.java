package io.github.biglv666.mybatisschema.script;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL 文件与数据变更的 SHA-256 校验和工具。
 */
public final class Checksum {

    private Checksum() {
    }

    public static String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(content.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JVM 不支持 SHA-256", ex);
        }
    }

    public static String normalizeLineEndings(String content) {
        if (content == null) {
            return "";
        }
        return content.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * 提取 SQL 文件正文：规范化换行，去除文件开头的空行与注释行（固定警告块与头部注释），
     * 并去掉末尾空白。用于 checksum 与 dry-run 去重比较。
     */
    public static String extractSqlBody(String fileContent) {
        String normalized = normalizeLineEndings(fileContent);
        String[] lines = normalized.split("\n", -1);
        List<String> body = new ArrayList<>();
        boolean started = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (!started) {
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                started = true;
            }
            body.add(line);
        }
        int end = body.size();
        while (end > 0 && body.get(end - 1).trim().isEmpty()) {
            end--;
        }
        return String.join("\n", body.subList(0, end));
    }

    public static String bodyChecksum(String fileContent) {
        return sha256(extractSqlBody(fileContent));
    }
}
