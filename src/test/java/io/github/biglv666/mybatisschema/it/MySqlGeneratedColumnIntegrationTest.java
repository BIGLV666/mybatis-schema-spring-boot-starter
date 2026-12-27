package io.github.biglv666.mybatisschema.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.config.MybatisSchemaAutoConfiguration;
import io.github.biglv666.mybatisschema.it.mysql.data.V1GenSampleSeed;
import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 真实 MySQL 8 验证生成列、生成列唯一索引、DATETIME(3) 精度与数据变更 INSERT。
 * 需要设置 MYSQL_TEST_URL（指向可建表的测试库）。
 */
@EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
class MySqlGeneratedColumnIntegrationTest {

    private static final String BASE = "io.github.biglv666.mybatisschema.it.mysql.entity";

    @TempDir
    Path scripts;

    private static String url() {
        return System.getenv("MYSQL_TEST_URL");
    }

    private static String user() {
        return System.getenv().getOrDefault("MYSQL_TEST_USER", "root");
    }

    private static String password() {
        return System.getenv().getOrDefault("MYSQL_TEST_PASSWORD", "test");
    }

    private static DataSource dataSource() {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setUrl(url());
        ds.setUsername(user());
        ds.setPassword(password());
        return ds;
    }

    private ApplicationContextRunner runner(String mode) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MybatisSchemaAutoConfiguration.class))
                .withBean(DataSource.class, MySqlGeneratedColumnIntegrationTest::dataSource)
                .withUserConfiguration(SeedConfig.class)
                .withPropertyValues(
                        "mybatis.schema.base-packages=" + BASE,
                        "mybatis.schema.mode=" + mode,
                        "mybatis.schema.script-location=file:" + scripts.toAbsolutePath());
    }

    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    static class SeedConfig {
        @org.springframework.context.annotation.Bean
        V1GenSampleSeed v1GenSampleSeed() {
            return new V1GenSampleSeed();
        }
    }

    private static void clean() throws SQLException {
        try (Connection c = DriverManager.getConnection(url(), user(), password());
             Statement s = c.createStatement()) {
            s.execute("DROP TABLE IF EXISTS `gen_sample`");
            s.execute("DROP TABLE IF EXISTS `mybatis_schema_history`");
        }
    }

    private static List<String> queryStrings(String sql) throws SQLException {
        List<String> result = new ArrayList<>();
        try (Connection c = DriverManager.getConnection(url(), user(), password());
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                result.add(rs.getString(1));
            }
        }
        return result;
    }

    @Test
    void appliesGeneratedColumnAndFractionalSecondsThenValidateIsIdempotent() throws Exception {
        clean();
        runner("apply").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError("启动失败：" + ItSupport.fullMessage(context.getStartupFailure()));
            }
        });

        assertThat(queryStrings("SELECT COLUMN_TYPE FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'gen_sample' AND COLUMN_NAME = 'created_at'"))
                .containsExactly("datetime(3)");
        assertThat(queryStrings("SELECT EXTRA FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'gen_sample' AND COLUMN_NAME = 'active_name'"))
                .containsExactly("STORED GENERATED");
        assertThat(queryStrings("SELECT CONCAT(name, ':', IFNULL(active_name, 'NULL')) FROM gen_sample ORDER BY id"))
                .containsExactly("A:A", "B:NULL");
        assertThat(queryStrings("SELECT CONCAT(DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s.%f')) FROM gen_sample ORDER BY id"))
                .containsExactly("2026-01-01 12:00:00.123000", "2026-01-01 12:00:00.123000");
        assertThat(queryStrings("SELECT CONCAT(type, ':', version) FROM mybatis_schema_history ORDER BY installed_rank"))
                .containsExactly("SCHEMA:1", "DATA:1");
        assertThat(Files.readString(scripts.resolve("V1__init.sql")))
                .contains("`active_name` VARCHAR(64) GENERATED ALWAYS AS (if(deleted = 1, name, null)) STORED")
                .contains("UNIQUE KEY `uk_gen_sample_active_name` (`active_name`)")
                .contains("`created_at` DATETIME(3) NOT NULL");

        // 生成列唯一约束由数据库兜底：同名有效行不能重复插入。
        try (Connection c = DriverManager.getConnection(url(), user(), password());
             Statement s = c.createStatement()) {
            SQLException ex = org.junit.jupiter.api.Assertions.assertThrows(SQLException.class,
                    () -> s.executeUpdate("INSERT INTO gen_sample(name, deleted, created_at) "
                            + "VALUES ('A', 1, NOW(3))"));
            assertThat(ex.getMessage()).containsIgnoringCase("Duplicate");
        }

        // 二次 apply / validate：无差异、不重复执行、不生成新脚本。
        runner("validate").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError("validate 失败：" + ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
        runner("apply").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError("再次 apply 失败：" + ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
        assertThat(Files.list(scripts).map(p -> p.getFileName().toString()).toList()).containsExactly("V1__init.sql");
        assertThat(queryStrings("SELECT COUNT(*) FROM gen_sample")).containsExactly("2");
        assertThat(queryStrings("SELECT COUNT(*) FROM mybatis_schema_history")).containsExactly("2");

        clean();
    }
}
