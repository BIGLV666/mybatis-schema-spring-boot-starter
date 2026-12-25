package io.github.biglv666.mybatisschema.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.it.basic.data.BasicDataConfig;
import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.FilteredClassLoader;

class StartupValidationIntegrationTest {

    private static final String BASE = "io.github.biglv666.mybatisschema.it.basic.entity";

    @TempDir
    Path scripts;

    @Test
    void invalidPropertiesFailWithChineseConfigError() throws Exception {
        String url = ItSupport.newUrl("bad_prop");
        ItSupport.runner(url, scripts, BASE, "bad-mode").run(context -> {
            assertThat(context).hasFailed();
            String message = ItSupport.fullMessage(context.getStartupFailure());
            assertThat(message).contains("[配置错误]").contains("mybatis.schema.mode");
        });
        assertThat(Files.list(scripts).count()).isEqualTo(0);

        ItSupport.runner(url, scripts, BASE, "validate")
                .withPropertyValues("mybatis.schema.data.batch-size=0")
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[配置错误]").contains("batch-size");
                });

        ItSupport.runner(url, scripts, BASE, "validate")
                .withPropertyValues("mybatis.schema.lock-timeout=abc")
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[配置错误]").contains("lock-timeout");
                });
    }

    @Test
    void invalidEntityModelFailsBeforeDatabaseRead() throws Exception {
        String url = ItSupport.newUrl("bad_model");
        ItSupport.runner(url, scripts, "io.github.biglv666.mybatisschema.it.invalid", "validate")
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[模型校验失败]");
                    assertThat(message).contains("UnmappedFieldEntity").contains("forgotColumn");
                    assertThat(message).contains("DuplicateColumnEntity");
                });
        assertThat(Files.list(scripts).count()).isEqualTo(0);
        assertThat(ItSupport.tableExists(url, "unmapped_field_entity")).isFalse();
    }

    @Test
    void disabledStarterDoesNotRequireDataSource() {
        ItSupport.runner(ItSupport.newUrl("disabled"), scripts, BASE, "apply")
                .withPropertyValues("mybatis.schema.enabled=false")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void starterWorksWithoutMyBatisOnClasspath() throws Exception {
        String url = ItSupport.newUrl("no_mybatis");
        ItSupport.runner(url, scripts, BASE, "apply")
                .withClassLoader(new FilteredClassLoader("org.apache.ibatis"))
                .withUserConfiguration(BasicDataConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(ItSupport.tableExists(url, "tenant")).isTrue();
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `tenant`")).isEqualTo(1);
    }

    @Test
    void jpaEntitiesFromJakartaAndJavaxAreSupported() throws Exception {
        String url = ItSupport.newUrl("jpa");
        ItSupport.runner(url, scripts, "io.github.biglv666.mybatisschema.it.jpa.entity", "apply")
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(ItSupport.tableExists(url, "jpa_account")).isTrue();
        assertThat(ItSupport.tableExists(url, "legacy_note")).isTrue();
        assertThat(ItSupport.queryStrings(url,
                "SELECT column_name FROM information_schema.columns WHERE table_name='jpa_account' ORDER BY ordinal_position"))
                .containsExactly("id", "login_name", "age");
        String script = Files.list(scripts).findFirst().orElseThrow().toFile().getName();
        String content = Files.readString(scripts.resolve(script));
        assertThat(content).contains("jpa_account").contains("legacy_note");
        assertThat(content).contains("AUTO_INCREMENT");
    }
}
