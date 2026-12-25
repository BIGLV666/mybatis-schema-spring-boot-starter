package io.github.biglv666.mybatisschema.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.it.basic.data.BasicDataConfig;
import io.github.biglv666.mybatisschema.it.basic.data.RoleSeedConfig;
import io.github.biglv666.mybatisschema.it.datafail.data.BadFkConfig;
import io.github.biglv666.mybatisschema.it.datafail.data.DataFailConfig;
import io.github.biglv666.mybatisschema.it.datafail.data.DuplicateOnlyConfig;
import io.github.biglv666.mybatisschema.it.datafail.data.MixedAutoIdConfig;
import io.github.biglv666.mybatisschema.it.datafail.data.ValidOnlyConfig;
import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataValidationIntegrationTest {

    private static final String ITEM_BASE = "io.github.biglv666.mybatisschema.it.datafail.entity";
    private static final String BASIC_BASE = "io.github.biglv666.mybatisschema.it.basic.entity";

    @TempDir
    Path scripts;

    @Test
    void invalidRowFailsStartupWithoutWritingAnyDataAndRecoversAfterFix() throws Exception {
        String url = ItSupport.newUrl("data_fail");

        ItSupport.runner(url, scripts.resolve("a"), ITEM_BASE, "apply")
                .withUserConfiguration(DataFailConfig.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[数据校验失败]");
                    assertThat(message).contains("版本 2");
                    assertThat(message).contains("长度 13");
                    assertThat(message).contains("VARCHAR(8)");
                    assertThat(message).contains("表结构 DDL");
                });
        assertThat(ItSupport.tableExists(url, "item")).isTrue();
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `item`")).isEqualTo(0);
        assertThat(ItSupport.queryStrings(url, "SELECT type || ':' || version FROM mybatis_schema_history ORDER BY installed_rank"))
                .containsExactly("SCHEMA:1");

        ItSupport.runner(url, scripts.resolve("a"), ITEM_BASE, "apply")
                .withUserConfiguration(ValidOnlyConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("修复后重启失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `item`")).isEqualTo(1);
        assertThat(ItSupport.queryStrings(url, "SELECT code FROM `item`")).containsExactly("ok");
        assertThat(ItSupport.queryStrings(url, "SELECT type || ':' || version FROM mybatis_schema_history ORDER BY installed_rank"))
                .containsExactly("SCHEMA:1", "DATA:1");
    }

    @Test
    void duplicateUniqueKeyRowsAreRejectedBeforeWriting() throws Exception {
        String url = ItSupport.newUrl("data_dup");
        ItSupport.runner(url, scripts.resolve("dup"), ITEM_BASE, "apply")
                .withUserConfiguration(DuplicateOnlyConfig.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[数据校验失败]");
                    assertThat(message).contains("重复");
                    assertThat(message).contains("dup");
                });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `item`")).isEqualTo(0);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM mybatis_schema_history WHERE type='DATA'")).isEqualTo(0);
    }

    @Test
    void missingForeignKeyTargetInDatabaseIsReported() throws Exception {
        String url = ItSupport.newUrl("data_fk");
        ItSupport.runner(url, scripts.resolve("fk"), BASIC_BASE, "apply")
                .withUserConfiguration(BadFkConfig.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[数据校验失败]");
                    assertThat(message).contains("99");
                    assertThat(message).contains("外键");
                });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `user`")).isEqualTo(0);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM mybatis_schema_history WHERE type='DATA'")).isEqualTo(0);
    }

    @Test
    void mixedAutoIncrementNullAndNonNullIsRejected() throws Exception {
        String url = ItSupport.newUrl("data_auto");
        ItSupport.runner(url, scripts.resolve("auto"), BASIC_BASE, "apply")
                .withUserConfiguration(MixedAutoIdConfig.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[数据校验失败]");
                    assertThat(message).contains("自增");
                });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `user`")).isEqualTo(0);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `tenant`")).isEqualTo(0);
    }

    @Test
    void validateModeReportsPendingDataWhenFailOnPendingTrue() throws Exception {
        String url = ItSupport.newUrl("data_pending");
        // 先执行结构
        ItSupport.runner(url, scripts.resolve("pending"), BASIC_BASE, "apply").run(context -> {
            if (context.getStartupFailure() != null) {
                throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
            }
        });
        ItSupport.runner(url, scripts.resolve("pending"), BASIC_BASE, "validate")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String message = ItSupport.fullMessage(context.getStartupFailure());
                    assertThat(message).contains("[数据变更待执行]");
                    assertThat(message).contains("1").contains("2").contains("3");
                });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `tenant`")).isEqualTo(0);

        // fail-on-pending=false 时 validate 仅告警并成功
        ItSupport.runner(url, scripts.resolve("pending"), BASIC_BASE, "validate")
                .withPropertyValues("mybatis.schema.data.fail-on-pending=false")
                .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError(ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `tenant`")).isEqualTo(0);
    }
}
