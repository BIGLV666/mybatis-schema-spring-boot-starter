package io.github.biglv666.mybatisschema.script;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.db.SchemaChange;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 生成 Flyway 兼容的 SQL 脚本文件（V{n}__{描述}.sql）。
 */
public class ScriptWriter {

    public static final String STARTER_VERSION = "0.1.0";
    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final VersionResolver versionResolver;

    public ScriptWriter(VersionResolver versionResolver) {
        this.versionResolver = versionResolver;
    }

    /**
     * 写入结果。
     */
    public static class WriteResult {
        private final int version;
        private final String description;
        private final String filename;
        private final Path path;
        private final String content;
        private final String sqlBody;
        private final String checksum;

        public WriteResult(int version, String description, String filename, Path path,
                           String content, String sqlBody, String checksum) {
            this.version = version;
            this.description = description;
            this.filename = filename;
            this.path = path;
            this.content = content;
            this.sqlBody = sqlBody;
            this.checksum = checksum;
        }

        public int getVersion() {
            return version;
        }

        public String getDescription() {
            return description;
        }

        public String getFilename() {
            return filename;
        }

        public Path getPath() {
            return path;
        }

        public String getContent() {
            return content;
        }

        public String getSqlBody() {
            return sqlBody;
        }

        public String getChecksum() {
            return checksum;
        }
    }

    /**
     * 组装 SQL 正文（每条语句以分号换行结尾）。
     */
    public static String buildSqlBody(List<SchemaChange> changes) {
        List<String> statements = new ArrayList<>();
        for (SchemaChange change : changes) {
            for (String statement : change.getStatements()) {
                if (statement != null && !statement.trim().isEmpty()) {
                    statements.add(statement.trim());
                }
            }
        }
        return joinStatements(statements);
    }

    public static String joinStatements(List<String> statements) {
        StringBuilder sb = new StringBuilder();
        for (String statement : statements) {
            if (statement == null) {
                continue;
            }
            String trimmed = statement.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.endsWith(";")) {
                trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
            }
            sb.append(trimmed).append(";\n");
        }
        return sb.toString();
    }

    /**
     * 生成文件完整内容（固定警告块位于第 1 行）。
     */
    public String renderContent(int version, String description, String applicationName,
                                List<SchemaChange> changes, String sqlBody) {
        validateDescription(description);
        String app = applicationName == null || applicationName.trim().isEmpty()
                ? "application" : applicationName.trim();
        String now = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).format(TIMESTAMP_FORMAT);
        StringBuilder sb = new StringBuilder();
        sb.append("-- ============================================================\n");
        sb.append("-- 警告：本文件由 mybatis-schema-spring-boot-starter 自动生成，禁止手动修改！\n");
        sb.append("-- 如需变更表结构，请修改实体注解后重新生成；如需变更数据，请新增数据变更版本。\n");
        sb.append("-- 手动修改或改动生成配置会导致校验和不一致，启动校验将直接失败。\n");
        sb.append("-- ============================================================\n");
        sb.append("-- 版本: V").append(version).append('\n');
        sb.append("-- 生成时间: ").append(now).append('\n');
        sb.append("-- 生成器: mybatis-schema-spring-boot-starter ").append(STARTER_VERSION).append('\n');
        sb.append("-- 应用: ").append(app).append('\n');
        sb.append("-- 变更摘要:\n");
        for (SchemaChange change : changes) {
            sb.append("--   ").append(change.getSummary().replace("\n", " ")).append('\n');
        }
        sb.append("-- ============================================================\n");
        sb.append(sqlBody);
        if (!sqlBody.endsWith("\n")) {
            sb.append('\n');
        }
        return sb.toString();
    }

    public WriteResult write(int version, String description, String applicationName,
                             List<SchemaChange> changes) {
        if (version < 1) {
            throw new MybatisSchemaException("[脚本写入失败] 版本号必须 >= 1，当前为：" + version);
        }
        validateDescription(description);
        String filename = "V" + version + "__" + description + ".sql";
        String sqlBody = buildSqlBody(changes);
        if (sqlBody.trim().isEmpty()) {
            throw new MybatisSchemaException("[脚本写入失败] 没有可写入的 SQL 语句，版本 V" + version);
        }
        String content = renderContent(version, description, applicationName, changes, sqlBody);
        String checksum = Checksum.bodyChecksum(content);
        Path dir = versionResolver.getScriptDirectory();
        Path target = dir.resolve(filename);
        try {
            Files.createDirectories(dir);
            if (Files.exists(target)) {
                throw new MybatisSchemaException("[脚本写入失败] 目标 SQL 文件已存在："
                        + target + "，拒绝覆盖已存在的脚本文件");
            }
            Path temp = Files.createTempFile(dir, ".migration-", ".tmp");
            try {
                Files.writeString(temp, content, StandardCharsets.UTF_8);
                try {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (MybatisSchemaException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new MybatisSchemaException("[脚本写入失败] 无法写入 SQL 目录 " + dir
                    + "（文件 " + filename + "）：" + ex.getMessage()
                    + "。请检查目录权限，或把 mybatis.schema.script-location 配置为可写的外部目录（例如 file:/opt/app/db/migration）", ex);
        }
        return new WriteResult(version, description, filename, target, content, sqlBody, checksum);
    }

    private void validateDescription(String description) {
        if (description == null || !description.matches("^[a-z0-9_]+$")) {
            throw new MybatisSchemaException("[脚本写入失败] 脚本描述非法：'" + description
                    + "'，只允许小写字母、数字与下划线");
        }
    }

    /** 生成 auto_sync_{yyyyMMdd_HHmmss} 描述。 */
    public static String autoSyncDescription(OffsetDateTime now) {
        return "auto_sync_" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
    }
}
