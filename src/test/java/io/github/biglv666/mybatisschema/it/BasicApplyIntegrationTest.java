package io.github.biglv666.mybatisschema.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.it.basic.data.BasicDataConfig;
import io.github.biglv666.mybatisschema.it.basic.data.RoleSeedConfig;
import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BasicApplyIntegrationTest {

    private static final String BASE = "io.github.biglv666.mybatisschema.it.basic.entity";

    @TempDir
    Path scripts;

    @Test
    void applyOnEmptyDatabaseCreatesSchemaWritesScriptAndSeedsDataThenRestartIsIdempotent() throws Exception {
        String url = ItSupport.newUrl("basic_apply");

        ItSupport.runner(url, scripts, BASE, "apply")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("启动失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });

        List<String> files = Files.list(scripts).map(p -> p.getFileName().toString()).sorted()
                .collect(Collectors.toList());
        assertThat(files).containsExactly("V1__init.sql");
        String content = Files.readString(scripts.resolve("V1__init.sql"), StandardCharsets.UTF_8);
        String firstLine = content.substring(0, content.indexOf('\n'));
        assertThat(firstLine).isEqualTo("-- ============================================================");
        assertThat(content).contains("警告：本文件由 mybatis-schema-spring-boot-starter 自动生成，禁止手动修改");
        assertThat(content).contains("-- 版本: V1");
        assertThat(content).contains("CREATE TABLE `tenant`");
        assertThat(content).contains("CREATE TABLE `user`");
        assertThat(content).contains("CREATE TABLE `role`");
        assertThat(content).contains("fk_user_tenant_id");
        assertThat(content).contains("ALTER TABLE `user` ADD CONSTRAINT `fk_user_tenant_id`");

        assertThat(ItSupport.tableExists(url, "tenant")).isTrue();
        assertThat(ItSupport.tableExists(url, "user")).isTrue();
        assertThat(ItSupport.tableExists(url, "role")).isTrue();
        assertThat(ItSupport.tableExists(url, "mybatis_schema_history")).isTrue();

        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `tenant`")).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `user`")).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `role`")).isEqualTo(2);
        assertThat(ItSupport.queryStrings(url, "SELECT username FROM `user`")).containsExactly("admin");
        assertThat(ItSupport.queryStrings(url, "SELECT CAST(balance AS VARCHAR) FROM `user`")).containsExactly("0.00");
        assertThat(ItSupport.queryStrings(url, "SELECT FORMATDATETIME(create_time, 'yyyy-MM-dd HH:mm:ss') FROM `user`"))
                .containsExactly("2026-01-01 12:00:00");
        assertThat(ItSupport.queryStrings(url, "SELECT code || ':' || CAST(enabled AS VARCHAR) FROM `role` ORDER BY code"))
                .containsExactly("ADMIN:TRUE", "USER:TRUE");

        List<String> history = ItSupport.queryStrings(url,
                "SELECT type || ':' || version FROM mybatis_schema_history ORDER BY installed_rank");
        assertThat(history).containsExactly("SCHEMA:1", "DATA:1", "DATA:2", "DATA:3");

        // 再次启动：无差异、不生成新脚本、不重复插入
        ItSupport.runner(url, scripts, BASE, "apply")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("重启失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(Files.list(scripts).count()).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `tenant`")).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `user`")).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM mybatis_schema_history")).isEqualTo(4);

        // validate 模式无差异应成功（带同样数据定义，校验已执行 checksum）
        ItSupport.runner(url, scripts, BASE, "validate")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("validate 失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
    }
}
