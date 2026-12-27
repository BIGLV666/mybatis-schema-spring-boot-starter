package io.github.biglv666.mybatisschema.support;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.config.MybatisSchemaAutoConfiguration;
import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.sql.DriverManager;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.nio.file.Path;

class DataSourceSelectionIntegrationTest {

    private static final String BASE = "io.github.biglv666.mybatisschema.it.basic.entity";

    @TempDir
    Path scripts;

    @Configuration(proxyBeanMethods = false)
    static class TwoDataSourcesWithPrimary {
        static final String MYSQL_URL = h2Url("primary");
        static final String TD_URL = h2Url("secondary");

        @Bean
        DataSource tdengineDataSource() {
            return h2(TD_URL);
        }

        @Bean
        @Primary
        DataSource mysqlDataSource() {
            return h2(MYSQL_URL);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class TwoDataSourcesNoPrimary {
        static final String FIRST_URL = h2Url("noprimary_first");
        static final String SECOND_URL = h2Url("noprimary_second");

        @Bean
        DataSource tdengineDataSource() {
            return h2(FIRST_URL);
        }

        @Bean
        DataSource mysqlDataSource() {
            return h2(SECOND_URL);
        }
    }

    private static String h2Url(String prefix) {
        return "jdbc:h2:mem:mss_ds_" + prefix + "_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
    }

    private static DataSource h2(String url) {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("org.h2.Driver");
        ds.setUrl(url);
        ds.setUsername("sa");
        ds.setPassword("");
        return ds;
    }

    private static boolean tableExists(String url, String table) throws Exception {
        try (var c = DriverManager.getConnection(url, "sa", "");
             var rs = c.getMetaData().getTables(c.getCatalog(), c.getSchema(), table, null)) {
            return rs.next();
        }
    }

    private ApplicationContextRunner baseRunner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MybatisSchemaAutoConfiguration.class))
                .withPropertyValues(
                        "mybatis.schema.base-packages=" + BASE,
                        "mybatis.schema.mode=apply",
                        "mybatis.schema.script-location=file:" + scripts.toAbsolutePath());
    }

    @Test
    void selectsUniquePrimaryDataSourceAutomatically() throws Exception {
        baseRunner()
                .withUserConfiguration(TwoDataSourcesWithPrimary.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("启动失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(tableExists(TwoDataSourcesWithPrimary.MYSQL_URL, "user")).isTrue();
        assertThat(tableExists(TwoDataSourcesWithPrimary.TD_URL, "user")).isFalse();
    }

    @Test
    void configuredDataSourceNameOverridesMissingPrimary() throws Exception {
        baseRunner()
                .withUserConfiguration(TwoDataSourcesNoPrimary.class)
                .withPropertyValues("mybatis.schema.data-source=mysqlDataSource")
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("启动失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(tableExists(TwoDataSourcesNoPrimary.SECOND_URL, "user")).isTrue();
        assertThat(tableExists(TwoDataSourcesNoPrimary.FIRST_URL, "user")).isFalse();
    }

    @Test
    void multipleDataSourcesWithoutPrimaryOrConfigFailsWithClearMessage() {
        baseRunner()
                .withUserConfiguration(TwoDataSourcesNoPrimary.class)
                .run(context -> {
                    assertThat(context.getStartupFailure()).isNotNull();
                    assertThat(ItSupport.fullMessage(context.getStartupFailure()))
                            .contains("找到多个 DataSource Bean")
                            .contains("mybatis.schema.data-source")
                            .contains("tdengineDataSource")
                            .contains("mysqlDataSource");
                });
    }
}
