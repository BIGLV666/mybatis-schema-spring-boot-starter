package io.github.biglv666.mybatisschema.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.it.basic.data.BasicDataConfig;
import io.github.biglv666.mybatisschema.it.basic.data.RoleSeedConfig;
import io.github.biglv666.mybatisschema.it.basic.data.ToggleDataConfig;
import io.github.biglv666.mybatisschema.it.basic.data.ToggleUserSeed;
import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ChecksumAndHistoryIntegrationTest {

    private static final String BASE = "io.github.biglv666.mybatisschema.it.basic.entity";

    @TempDir
    Path scripts;

    @Test
    void manuallyEditedExecutedSqlFileFailsChecksumButHeaderEditIsAllowed() throws Exception {
        String url = ItSupport.newUrl("tamper");
        Path dir = scripts.resolve("sql");
        ItSupport.runner(url, dir, BASE, "apply")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        Path file = dir.resolve("V1__init.sql");
        String original = Files.readString(file, StandardCharsets.UTF_8);

        // 仅修改头部注释不影响 checksum
        String headerEdited = original.replace("-- 版本: V1", "-- 版本: V1（注释修改）");
        Files.writeString(file, headerEdited, StandardCharsets.UTF_8);
        ItSupport.runner(url, dir, BASE, "validate")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("修改头部注释不应失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });

        // 修改可执行 SQL 必须启动失败
        String bodyEdited = original.replace("VARCHAR(64)", "VARCHAR(65)");
        assertThat(bodyEdited).isNotEqualTo(original);
        Files.writeString(file, bodyEdited, StandardCharsets.UTF_8);
        ItSupport.runner(url, dir, BASE, "validate")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[结构校验失败]").contains("checksum");
                });
        Files.writeString(file, original, StandardCharsets.UTF_8);
    }

    @Test
    void modifiedAppliedDataDefinitionFailsChecksumUnlessValidationDisabled() throws Exception {
        String url = ItSupport.newUrl("data_checksum");
        Path dir = scripts.resolve("sql");
        ToggleUserSeed.EMAIL.set("first@example.com");
        try {
            ItSupport.runner(url, dir, BASE, "apply")
                    .withUserConfiguration(ToggleDataConfig.class)
                    .run(context -> {
                        if (context.getStartupFailure() != null) {
                            throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
                        }
                    });
            assertThat(ItSupport.queryStrings(url, "SELECT email FROM `user` WHERE username='toggle'"))
                    .containsExactly("first@example.com");

            ToggleUserSeed.EMAIL.set("changed@example.com");
            ItSupport.runner(url, dir, BASE, "validate")
                    .withUserConfiguration(ToggleDataConfig.class)
                    .run(context -> {
                        assertThat(context).hasFailed();
                        String message = ItSupport.fullMessage(context.getStartupFailure());
                        assertThat(message).contains("[数据校验失败]").contains("校验和");
                    });

            ItSupport.runner(url, dir, BASE, "validate")
                    .withPropertyValues("mybatis.schema.data.validate-applied-checksum=false")
                    .withUserConfiguration(ToggleDataConfig.class)
                    .run(context -> {
                        if (context.getStartupFailure() != null) {
                            throw new AssertionError("关闭数据 checksum 校验后应成功："
                                    + ItSupport.fullMessage(context.getStartupFailure()));
                        }
                    });
        } finally {
            ToggleUserSeed.EMAIL.set("first@example.com");
        }
    }

    @Test
    void failedHistoryRecordBlocksStartup() throws Exception {
        String url = ItSupport.newUrl("failed_history");
        Path dir = scripts.resolve("sql");
        ItSupport.runner(url, dir, BASE, "apply").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
        try (Connection c = ItSupport.connection(url); Statement s = c.createStatement()) {
            s.execute("INSERT INTO mybatis_schema_history (type, version, description, script, checksum, installed_on, execution_time_ms, success, error_message) "
                    + "VALUES ('SCHEMA', 9, '模拟失败', 'V9__bad.sql', NULL, CURRENT_TIMESTAMP, 1, 0, '模拟失败原因')");
        }
        ItSupport.runner(url, dir, BASE, "validate").run(context -> {
            assertThat(context).hasFailed();
            String message = ItSupport.fullMessage(context.getStartupFailure());
            assertThat(message).contains("[历史记录异常]").contains("模拟失败原因");
        });
    }
}
