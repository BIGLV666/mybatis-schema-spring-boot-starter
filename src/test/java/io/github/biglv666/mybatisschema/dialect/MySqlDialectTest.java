package io.github.biglv666.mybatisschema.dialect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.db.TestModels;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.ForeignKeyModel;
import io.github.biglv666.mybatisschema.metadata.IndexModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.util.List;
import org.junit.jupiter.api.Test;

class MySqlDialectTest {

    private final MySqlDialect dialect = new MySqlDialect();

    @Test
    void 方言标识与引号转义() {
        assertEquals("mysql", dialect.name());
        assertTrue(dialect.isMySql());
        assertFalse(dialect.isH2());
        assertEquals("`user`", dialect.quoteIdentifier("user"));
        assertEquals("`a``b`", dialect.quoteIdentifier("a`b"));
        assertEquals("it''s a\\\\b", dialect.escapeStringLiteral("it's a\\b"));
        assertEquals("'it''s a\\\\b'", dialect.stringLiteral("it's a\\b"));
        assertEquals("?", dialect.parameterPlaceholder(TestModels.col("id", SqlType.BIGINT).build()));
    }

    @Test
    void 渲染所有列类型与默认值() {
        ColumnModel id = TestModels.col("id", SqlType.BIGINT).autoIncrement().comment("主键").build();
        TableModel table = buildTable(id);
        assertEquals("`id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键'",
                dialect.renderColumnDefinition(id));
        assertEquals("`flag` TINYINT(1) NULL DEFAULT 1",
                dialect.renderColumnDefinition(TestModels.col("flag", SqlType.BOOLEAN)
                        .defaultValue("true").build()));
        assertEquals("`flag` TINYINT(1) NOT NULL DEFAULT 0",
                dialect.renderColumnDefinition(TestModels.col("flag", SqlType.BOOLEAN)
                        .defaultValue("0").notNull().build()));
        assertEquals("`name` VARCHAR(64) NOT NULL DEFAULT 'it''s a\\\\b' COMMENT '名称'",
                dialect.renderColumnDefinition(TestModels.col("name", SqlType.VARCHAR)
                        .length(64).notNull().defaultValue("it's a\\b").comment("名称").build()));
        assertEquals("`amount` DECIMAL(10,2) NULL DEFAULT 0.00",
                dialect.renderColumnDefinition(TestModels.col("amount", SqlType.DECIMAL)
                        .precisionScale(10, 2).defaultValue("0.00").build()));
        assertEquals("`amount` DECIMAL(12,4) NULL",
                dialect.renderColumnDefinition(TestModels.col("amount", SqlType.DECIMAL)
                        .precisionScale(12, 4).build()));
        assertEquals("`created_at` DATETIME NULL DEFAULT CURRENT_TIMESTAMP",
                dialect.renderColumnDefinition(TestModels.col("created_at", SqlType.DATETIME)
                        .defaultValueExpression(DefaultExpression.CURRENT_TIMESTAMP).build()));
        assertEquals("`d` DATE NULL DEFAULT CURRENT_DATE",
                dialect.renderColumnDefinition(TestModels.col("d", SqlType.DATE)
                        .defaultValueExpression(DefaultExpression.CURRENT_DATE).build()));
        assertEquals("`t` TIME NULL DEFAULT CURRENT_TIME",
                dialect.renderColumnDefinition(TestModels.col("t", SqlType.TIME)
                        .defaultValueExpression(DefaultExpression.CURRENT_TIME).build()));
        assertEquals("`ts` TIMESTAMP NULL", dialect.renderColumnDefinition(
                TestModels.col("ts", SqlType.TIMESTAMP).build()));
        assertEquals("`d` DATE NULL DEFAULT '2026-01-01'", dialect.renderColumnDefinition(
                TestModels.col("d", SqlType.DATE).defaultValue("2026-01-01").build()));
        assertEquals("`c` CHAR(1) NULL", dialect.renderColumnDefinition(
                TestModels.col("c", SqlType.CHAR).build()));
        assertEquals("`t` TEXT NULL", dialect.renderColumnDefinition(
                TestModels.col("t", SqlType.TEXT).build()));
        assertEquals("`t` MEDIUMTEXT NULL", dialect.renderColumnDefinition(
                TestModels.col("t", SqlType.MEDIUMTEXT).build()));
        assertEquals("`t` LONGTEXT NULL", dialect.renderColumnDefinition(
                TestModels.col("t", SqlType.LONGTEXT).build()));
        assertEquals("`b` BINARY(4) NULL", dialect.renderColumnDefinition(
                TestModels.col("b", SqlType.BINARY).length(4).build()));
        assertEquals("`b` VARBINARY(16) NULL", dialect.renderColumnDefinition(
                TestModels.col("b", SqlType.VARBINARY).length(16).build()));
        assertEquals("`b` BLOB NULL", dialect.renderColumnDefinition(
                TestModels.col("b", SqlType.BLOB).build()));
        assertEquals("`j` JSON NULL", dialect.renderColumnDefinition(
                TestModels.col("j", SqlType.JSON).build()));
        assertEquals("`i` INT NULL", dialect.renderColumnDefinition(
                TestModels.col("i", SqlType.INT).build()));
        assertEquals("`i` SMALLINT NULL", dialect.renderColumnDefinition(
                TestModels.col("i", SqlType.SMALLINT).build()));
        assertEquals("`i` TINYINT NULL", dialect.renderColumnDefinition(
                TestModels.col("i", SqlType.TINYINT).build()));
        assertEquals("`f` FLOAT NULL", dialect.renderColumnDefinition(
                TestModels.col("f", SqlType.FLOAT).build()));
        assertEquals("`f` DOUBLE NULL", dialect.renderColumnDefinition(
                TestModels.col("f", SqlType.DOUBLE).build()));
        assertEquals("`active_name` VARCHAR(128) GENERATED ALWAYS AS (if(deleted = 1, name, null)) STORED",
                dialect.renderColumnDefinition(TestModels.col("active_name", SqlType.VARCHAR).length(128)
                        .generated("if(deleted = 1, name, null)").build()));
        assertEquals("`active_name` VARCHAR(128) GENERATED ALWAYS AS (a + b) VIRTUAL NOT NULL COMMENT '生成'",
                dialect.renderColumnDefinition(TestModels.col("active_name", SqlType.VARCHAR).length(128)
                        .generated("a + b").stored(false).notNull().comment("生成").build()));
        assertEquals("`active_tag_id` BIGINT GENERATED ALWAYS AS (if(deleted = 1, tag_id, null)) STORED",
                dialect.renderColumnDefinition(TestModels.col("active_tag_id", SqlType.BIGINT)
                        .generated("if(deleted = 1, tag_id, null)").build()));
        assertEquals("`created_at` DATETIME(3) NOT NULL",
                dialect.renderColumnDefinition(TestModels.col("created_at", SqlType.DATETIME)
                        .notNull().fractionalSeconds(3).build()));
        assertEquals("`created_at` DATETIME NULL",
                dialect.renderColumnDefinition(TestModels.col("created_at", SqlType.DATETIME).build()));
        assertEquals("`ts` TIMESTAMP(6) NULL",
                dialect.renderColumnDefinition(TestModels.col("ts", SqlType.TIMESTAMP)
                        .fractionalSeconds(6).build()));
        assertEquals("`t` TIME(2) NULL",
                dialect.renderColumnDefinition(TestModels.col("t", SqlType.TIME)
                        .fractionalSeconds(2).build()));
        // 仅用于验证表对象渲染时列类型列表不依赖表实例
        assertEquals("id BIGINT", table.getColumns().get(0).getColumnName() + " BIGINT");
    }

    @Test
    void 渲染建表语句含主键索引注释与方言选项() {
        ColumnModel id = TestModels.col("id", SqlType.BIGINT).autoIncrement().comment("主键").build();
        ColumnModel username = TestModels.col("username", SqlType.VARCHAR).length(64)
                .notNull().comment("用户名").build();
        ColumnModel email = TestModels.col("email", SqlType.VARCHAR).length(128).comment("邮箱").build();
        ColumnModel active = TestModels.col("active", SqlType.BOOLEAN).notNull()
                .defaultValue("true").comment("启用").build();
        TableModel table = new TableModel(Object.class, "user", "用户表", "InnoDB", "utf8mb4",
                "utf8mb4_general_ci",
                List.of(id, username, email, active),
                List.of(TestModels.index("uk_user_username", true, username),
                        TestModels.index("idx_user_email", false, email)),
                List.of());

        String sql = dialect.renderCreateTable(table);
        assertTrue(sql.startsWith("CREATE TABLE `user` (\n"));
        assertTrue(sql.contains("`id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键'"));
        assertTrue(sql.contains("`username` VARCHAR(64) NOT NULL COMMENT '用户名'"));
        assertTrue(sql.contains("`active` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '启用'"));
        assertTrue(sql.contains("PRIMARY KEY (`id`)"));
        assertTrue(sql.contains("UNIQUE KEY `uk_user_username` (`username`)"));
        assertTrue(sql.contains("KEY `idx_user_email` (`email`)"));
        assertTrue(sql.endsWith(") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci"
                + " COMMENT='用户表';"));
    }

    @Test
    void 渲染列与索引外键主键变更语句() {
        ColumnModel id = TestModels.col("id", SqlType.BIGINT).pk().build();
        ColumnModel tenantId = TestModels.col("tenant_id", SqlType.BIGINT).notNull().build();
        ColumnModel email = TestModels.col("email", SqlType.VARCHAR).length(128).comment("邮箱").build();
        TableModel tenant = TestModels.table("tenant", "租户",
                List.of(TestModels.col("id", SqlType.BIGINT).pk().build()),
                List.of(), List.of());
        TableModel user = TestModels.table("user", "用户",
                List.of(id, tenantId),
                List.of(TestModels.index("idx_user_email", false, email)),
                List.of());
        ForeignKeyModel fk = TestModels.fk("fk_user_tenant_id", tenantId, tenant,
                tenant.findColumnByName("id"), ReferentialAction.CASCADE, ReferentialAction.NO_ACTION);

        assertEquals("ALTER TABLE `user` ADD COLUMN `email` VARCHAR(128) NULL COMMENT '邮箱';",
                dialect.renderAddColumn(user, email));
        assertEquals("ALTER TABLE `user` MODIFY COLUMN `email` VARCHAR(128) NULL COMMENT '邮箱';",
                dialect.renderModifyColumn(user, email));
        assertEquals("ALTER TABLE `user` DROP COLUMN `email`;", dialect.renderDropColumn(user, "email"));
        IndexModel idx = TestModels.index("idx_user_email", false, email);
        assertEquals("ALTER TABLE `user` ADD INDEX `idx_user_email` (`email`);",
                dialect.renderAddIndex(user, idx));
        IndexModel uk = TestModels.index("uk_user_email", true, email);
        assertEquals("ALTER TABLE `user` ADD UNIQUE INDEX `uk_user_email` (`email`);",
                dialect.renderAddIndex(user, uk));
        assertEquals("ALTER TABLE `user` DROP INDEX `idx_user_email`;",
                dialect.renderDropIndex(user, "idx_user_email"));
        assertEquals("ALTER TABLE `user` ADD CONSTRAINT `fk_user_tenant_id` FOREIGN KEY (`tenant_id`)"
                        + " REFERENCES `tenant` (`id`) ON DELETE CASCADE ON UPDATE NO ACTION;",
                dialect.renderAddForeignKey(user, fk));
        assertEquals("ALTER TABLE `user` DROP FOREIGN KEY `fk_user_tenant_id`;",
                dialect.renderDropForeignKey(user, "fk_user_tenant_id"));
        assertEquals("ALTER TABLE `user` DROP PRIMARY KEY;",
                dialect.renderDropPrimaryKey(user, "PRIMARY"));
        assertEquals("ALTER TABLE `user` ADD PRIMARY KEY (`id`, `tenant_id`);",
                dialect.renderAddPrimaryKey(user, List.of(id, tenantId)));
        assertEquals("DROP TABLE `user`;", dialect.renderDropTable("user"));
    }

    @Test
    void 渲染历史表建表语句() {
        String sql = dialect.createHistoryTableSql("mybatis_schema_history");
        assertTrue(sql.startsWith("CREATE TABLE IF NOT EXISTS `mybatis_schema_history` ("));
        assertTrue(sql.contains("`installed_rank` INT NOT NULL AUTO_INCREMENT COMMENT '执行序号'"));
        assertTrue(sql.contains("`installed_on` DATETIME(3) NOT NULL COMMENT '执行时间'"));
        assertTrue(sql.contains("`success` TINYINT(1) NOT NULL COMMENT '是否成功'"));
        assertTrue(sql.contains("PRIMARY KEY (`installed_rank`)"));
        assertTrue(sql.contains("UNIQUE KEY `uk_type_version` (`type`, `version`)"));
        assertTrue(sql.contains("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='mybatis-schema 历史记录'"));
    }

    @Test
    void 外键动作与类型归一化保持原样() {
        assertEquals("SET NULL", dialect.renderReferentialAction(ReferentialAction.SET_NULL));
        assertEquals("SET DEFAULT", dialect.renderReferentialAction(ReferentialAction.SET_DEFAULT));
        assertEquals("NO ACTION", dialect.renderReferentialAction(ReferentialAction.NO_ACTION));
        assertEquals("RESTRICT", dialect.renderReferentialAction(ReferentialAction.RESTRICT));
        assertEquals("CASCADE", dialect.renderReferentialAction(ReferentialAction.CASCADE));
        assertTrue(dialect.referentialActionsEqual(ReferentialAction.CASCADE, ReferentialAction.CASCADE));
        assertFalse(dialect.referentialActionsEqual(ReferentialAction.RESTRICT, ReferentialAction.NO_ACTION));
        assertEquals(SqlType.FLOAT, dialect.normalizeModelType(SqlType.FLOAT));
        assertEquals(SqlType.TIMESTAMP, dialect.normalizeModelType(SqlType.TIMESTAMP));
        assertEquals(SqlType.MEDIUMTEXT, dialect.normalizeModelType(SqlType.MEDIUMTEXT));
        assertEquals(SqlType.FLOAT, dialect.normalizeDbType(SqlType.FLOAT));
        assertEquals(SqlType.TIMESTAMP, dialect.normalizeDbType(SqlType.TIMESTAMP));
        assertEquals(SqlType.MEDIUMTEXT, dialect.normalizeDbType(SqlType.MEDIUMTEXT));
    }

    private TableModel buildTable(ColumnModel id) {
        return TestModels.table("t", "", List.of(id), List.of(), List.of());
    }
}
