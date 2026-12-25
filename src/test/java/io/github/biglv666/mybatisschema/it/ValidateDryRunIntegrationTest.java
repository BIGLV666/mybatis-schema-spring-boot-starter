package io.github.biglv666.mybatisschema.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.it.basic.data.BasicDataConfig;
import io.github.biglv666.mybatisschema.it.basic.data.RoleSeedConfig;
import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ValidateDryRunIntegrationTest {

    private static final String BASE = "io.github.biglv666.mybatisschema.it.basic.entity";

    @TempDir
    Path scripts;

    @Test
    void validateWithDiffFailsAndDryRunWritesScriptWithoutExecuting() throws Exception {
        String url = ItSupport.newUrl("validate_dryrun");

        ItSupport.runner(url, scripts, BASE, "validate").run(context -> {
            assertThat(context).hasFailed();
            String message = ItSupport.fullMessage(context.getStartupFailure());
            assertThat(message).contains("[结构校验失败]").contains("CREATE TABLE");
        });
        assertThat(Files.list(scripts).count()).isEqualTo(0);
        assertThat(ItSupport.tableExists(url, "tenant")).isFalse();

        // fail-on-diff=false 时 validate 仅告警并允许启动，但不建表
        ItSupport.runner(url, scripts, BASE, "validate")
                .withPropertyValues("mybatis.schema.fail-on-diff=false")
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(ItSupport.tableExists(url, "tenant")).isFalse();
        assertThat(Files.list(scripts).count()).isEqualTo(0);

        // dry-run 生成 V1__init.sql，不执行
        ItSupport.runner(url, scripts, BASE, "dry-run").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
        List<String> files = Files.list(scripts).map(p -> p.getFileName().toString()).sorted()
                .collect(Collectors.toList());
        assertThat(files).containsExactly("V1__init.sql");
        assertThat(ItSupport.tableExists(url, "tenant")).isFalse();
        assertThat(ItSupport.tableExists(url, "mybatis_schema_history")).isFalse();

        // 再次 dry-run：内容一致，去重不再生成新文件
        ItSupport.runner(url, scripts, BASE, "dry-run").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
        assertThat(Files.list(scripts).count()).isEqualTo(1);

        // 切 apply：由于已有 V1 文件，版本号递增生成 V2 并执行
        ItSupport.runner(url, scripts, BASE, "apply").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
        files = Files.list(scripts).map(p -> p.getFileName().toString()).sorted().collect(Collectors.toList());
        assertThat(files).hasSize(2);
        assertThat(files.get(0)).isEqualTo("V1__init.sql");
        assertThat(files.get(1)).startsWith("V2__init.sql");
        assertThat(ItSupport.tableExists(url, "tenant")).isTrue();
        assertThat(ItSupport.queryStrings(url, "SELECT version FROM mybatis_schema_history WHERE type='SCHEMA'"))
                .containsExactly("2");

        // 无差异的 validate 应成功
        ItSupport.runner(url, scripts, BASE, "validate").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
    }

    @Test
    void dataModeCanBeConfiguredSeparately() throws Exception {
        String url = ItSupport.newUrl("data_mode");
        Path dataScripts = scripts.resolve("data-mode");
        Files.createDirectories(dataScripts);

        // 先只执行结构（不注册数据定义）
        ItSupport.runner(url, dataScripts, BASE, "apply").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `user`")).isEqualTo(0);

        // schema=validate，data=dry-run：结构无差异，数据待执行只输出不写入
        ItSupport.runner(url, dataScripts, BASE, "validate")
                .withPropertyValues("mybatis.schema.data.mode=dry-run")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `user`")).isEqualTo(0);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM mybatis_schema_history WHERE type='DATA'")).isEqualTo(0);

        // schema=validate，data=apply：只执行数据
        ItSupport.runner(url, dataScripts, BASE, "validate")
                .withPropertyValues("mybatis.schema.data.mode=apply")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `tenant`")).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `user`")).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM mybatis_schema_history WHERE type='DATA'")).isEqualTo(3);
    }
}
