package io.github.biglv666.mybatisschema.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.db.SchemaChange;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScriptWriterTest {

    @TempDir
    Path tempDir;

    @Test
    void versionResolverShouldScanFilesAndComputeNextVersion() throws Exception {
        Files.writeString(tempDir.resolve("V1__init.sql"), "-- header\nCREATE TABLE a (id INT);\n", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("V3__auto_sync_20260101_010203.sql"), "-- header\nALTER TABLE a ADD b INT;\n",
                StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("readme.txt"), "ignored", StandardCharsets.UTF_8);

        VersionResolver resolver = new VersionResolver(tempDir.toString());
        assertEquals(3, resolver.maxFileVersion());
        assertEquals(4, resolver.nextVersion(List.of()));
        assertEquals(6, resolver.nextVersion(List.of(2, 5)));
        assertEquals(4, resolver.nextVersion(List.of(1, 2)));
        assertNotNull(resolver.findByFilename("V1__init.sql"));
        assertTrue(resolver.findByFilename("V1__init.sql").getContent().contains("CREATE TABLE"));
        List<VersionResolver.ScriptFile> pending = resolver.pendingConfigFiles(1);
        assertEquals(1, pending.size());
        assertEquals(3, pending.get(0).getVersion());
    }

    @Test
    void writerShouldGenerateFlywayCompatibleFileWithFixedWarningHeader() throws Exception {
        VersionResolver resolver = new VersionResolver(tempDir.toString());
        ScriptWriter writer = new ScriptWriter(resolver);
        List<SchemaChange> changes = List.of(
                new SchemaChange(SchemaChange.Type.CREATE_TABLE, "user",
                        List.of("CREATE TABLE `user` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))"),
                        "[新增表] user (1 列)"),
                new SchemaChange(SchemaChange.Type.ADD_INDEX, "user",
                        List.of("ALTER TABLE `user` ADD INDEX `idx_user_id` (`id`)"),
                        "[新增索引] idx_user_id (id)"));

        ScriptWriter.WriteResult result = writer.write(2, "auto_sync_20261225_010000", "demo-app", changes);

        assertEquals("V2__auto_sync_20261225_010000.sql", result.getFilename());
        assertTrue(Files.exists(tempDir.resolve(result.getFilename())));
        String content = Files.readString(result.getPath(), StandardCharsets.UTF_8);
        assertEquals(result.getContent(), content);
        String[] lines = content.split("\n");
        assertEquals("-- ============================================================", lines[0]);
        assertTrue(lines[1].contains("警告：本文件由 mybatis-schema-spring-boot-starter 自动生成，禁止手动修改"));
        assertTrue(content.contains("-- 版本: V2"));
        assertTrue(content.contains("-- 生成器: mybatis-schema-spring-boot-starter " + ScriptWriter.STARTER_VERSION + ""));
        assertTrue(content.contains("-- 应用: demo-app"));
        assertTrue(content.contains("--   [新增表] user (1 列)"));
        assertTrue(content.contains("CREATE TABLE `user` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`));\n"));
        assertTrue(content.contains("ALTER TABLE `user` ADD INDEX `idx_user_id` (`id`);\n"));
        assertEquals(result.getChecksum(), Checksum.bodyChecksum(content));
        assertTrue(result.getSqlBody().endsWith(";\n"));
        assertFalse(result.getSqlBody().contains("警告"));
    }

    @Test
    void writerShouldRefuseExistingTargetAndInvalidDescription() {
        VersionResolver resolver = new VersionResolver(tempDir.toString());
        ScriptWriter writer = new ScriptWriter(resolver);
        List<SchemaChange> changes = List.of(new SchemaChange(SchemaChange.Type.CREATE_TABLE, "t",
                List.of("CREATE TABLE t (id INT)"), "[新增表] t"));
        writer.write(1, "init", "app", changes);
        MybatisSchemaException exists = assertThrows(MybatisSchemaException.class,
                () -> writer.write(1, "init", "app", changes));
        assertTrue(exists.getMessage().contains("已存在"));
        MybatisSchemaException badDesc = assertThrows(MybatisSchemaException.class,
                () -> writer.write(2, "Bad-Desc", "app", changes));
        assertTrue(badDesc.getMessage().contains("脚本描述非法"));
    }

    @Test
    void autoSyncDescriptionShouldMatchPattern() {
        String desc = ScriptWriter.autoSyncDescription(OffsetDateTime.parse("2026-12-25T01:02:03+08:00"));
        assertEquals("auto_sync_20261225_010203", desc);
    }

    @Test
    void joinStatementsShouldRemoveDuplicatedSemicolonsAndTrim() {
        assertEquals("A;\nB;\n", ScriptWriter.joinStatements(List.of(" A; ", "B", "  ")));
    }
}
