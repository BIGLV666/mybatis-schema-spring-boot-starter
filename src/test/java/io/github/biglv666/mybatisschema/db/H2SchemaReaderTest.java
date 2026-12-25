package io.github.biglv666.mybatisschema.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class H2SchemaReaderTest extends H2TestSupport {

    @BeforeEach
    void setUp() throws SQLException {
        openDatabase();
    }

    @AfterEach
    void tearDown() throws SQLException {
        closeDatabase();
    }

    @Test
    void 空数据库时无表无其他表() throws SQLException {
        DbSchema schema = read(List.of("tenant", "user"));
        assertTrue(schema.getTables().isEmpty());
        assertTrue(schema.getOtherTables().isEmpty());
    }

    @Test
    void 读取表列类型默认值注释索引主键外键() throws SQLException {
        execute("CREATE TABLE `tenant` ("
                + "`id` BIGINT NOT NULL COMMENT '主键',"
                + "`name` VARCHAR(32) NOT NULL COMMENT '名称',"
                + "`active` BOOLEAN NULL DEFAULT FALSE,"
                + "`amount` DECIMAL(10,2) NULL DEFAULT 0.00,"
                + "`created_at` DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP,"
                + "`quote_text` VARCHAR(64) NULL DEFAULT 'it''s a\\b',"
                + "`expr_text` VARCHAR(64) NULL DEFAULT 'CURRENT_TIMESTAMP',"
                + "`birthday` DATE NULL DEFAULT '2026-01-01',"
                + "`note` TEXT NULL,"
                + "`attrs` JSON NULL,"
                + "`bin` BINARY(4) NULL,"
                + "`vbin` VARBINARY(8) NULL,"
                + "PRIMARY KEY (`id`),"
                + "UNIQUE KEY `uk_tenant_name` (`name`)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='租户表'");
        execute("CREATE TABLE `user` ("
                + "`id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',"
                + "`tenant_id` BIGINT NOT NULL,"
                + "`email` VARCHAR(128) NULL,"
                + "PRIMARY KEY (`id`),"
                + "UNIQUE KEY `uk_user_email` (`email`),"
                + "KEY `idx_user_tenant` (`tenant_id`),"
                + "CONSTRAINT `fk_user_tenant` FOREIGN KEY (`tenant_id`) REFERENCES `tenant` (`id`)"
                + " ON DELETE CASCADE ON UPDATE NO ACTION)");
        execute("CREATE TABLE `legacy_extra` (`id` INT NOT NULL, PRIMARY KEY (`id`))");

        DbSchema schema = reader.read(connection, List.of("tenant", "user", "missing_table"));
        assertEquals(2, schema.getTables().size());
        assertNull(schema.getTable("missing_table"));
        assertEquals(java.util.Set.of("legacy_extra"), schema.getOtherTables());

        DbTable tenant = schema.getTable("tenant");
        assertEquals("tenant", tenant.getName());
        assertEquals("租户表", tenant.getComment());
        assertEquals(List.of("id"), tenant.getPrimaryKeyColumns());
        assertNotNull(tenant.getPrimaryKeyConstraintName());

        DbColumn active = tenant.getColumn("active");
        assertEquals(SqlType.BOOLEAN, active.getSqlType());
        assertTrue(active.isNullable());
        assertEquals("false", active.getDefaultValue());
        assertEquals(DefaultExpression.NONE, active.getDefaultExpression());

        DbColumn amount = tenant.getColumn("amount");
        assertEquals(SqlType.DECIMAL, amount.getSqlType());
        assertEquals(10, amount.getPrecision());
        assertEquals(2, amount.getScale());
        assertEquals("0.00", amount.getDefaultValue());

        DbColumn createdAt = tenant.getColumn("created_at");
        assertEquals(SqlType.DATETIME, createdAt.getSqlType());
        assertEquals(DefaultExpression.CURRENT_TIMESTAMP, createdAt.getDefaultExpression());
        assertNull(createdAt.getDefaultValue());

        DbColumn quoteText = tenant.getColumn("quote_text");
        assertEquals("it's a\\b", quoteText.getDefaultValue());

        DbColumn exprText = tenant.getColumn("expr_text");
        assertEquals("CURRENT_TIMESTAMP", exprText.getDefaultValue());
        assertEquals(DefaultExpression.NONE, exprText.getDefaultExpression());

        DbColumn birthday = tenant.getColumn("birthday");
        assertEquals(SqlType.DATE, birthday.getSqlType());
        assertEquals("2026-01-01", birthday.getDefaultValue());

        assertEquals(SqlType.TEXT, tenant.getColumn("note").getSqlType());
        assertEquals(SqlType.JSON, tenant.getColumn("attrs").getSqlType());
        assertEquals(SqlType.BINARY, tenant.getColumn("bin").getSqlType());
        assertEquals(4, tenant.getColumn("bin").getLength());
        assertEquals(SqlType.VARBINARY, tenant.getColumn("vbin").getSqlType());
        assertEquals(8, tenant.getColumn("vbin").getLength());
        assertEquals("主键", tenant.getColumn("id").getComment());
        assertFalse(tenant.getColumn("id").isNullable());

        assertNotNull(tenant.getIndex("uk_tenant_name"));
        assertTrue(tenant.getIndex("uk_tenant_name").isUnique());
        assertEquals(List.of("name"), tenant.getIndex("uk_tenant_name").getColumns());
        assertFalse(tenant.getIndexes().containsKey("uk_tenant_name_INDEX_C"));

        DbTable user = schema.getTable("user");
        assertTrue(user.getColumn("id").isAutoIncrement());
        assertEquals(List.of("id"), user.getPrimaryKeyColumns());
        assertTrue(user.getIndex("uk_user_email").isUnique());
        assertEquals(List.of("tenant_id"), user.getIndex("idx_user_tenant").getColumns());
        assertFalse(user.getIndex("idx_user_tenant").isUnique());
        assertEquals(2, user.getIndexes().size());

        DbForeignKey fk = user.getForeignKey("fk_user_tenant");
        assertNotNull(fk);
        assertEquals("tenant_id", fk.getColumn());
        assertEquals("tenant", fk.getReferencedTable());
        assertEquals("id", fk.getReferencedColumn());
        assertEquals(ReferentialAction.CASCADE, fk.getOnDelete());
        // H2 把 NO ACTION 报告为 RESTRICT
        assertEquals(ReferentialAction.RESTRICT, fk.getOnUpdate());
        assertTrue(dialect.referentialActionsEqual(ReferentialAction.NO_ACTION, fk.getOnUpdate()));
    }

    @Test
    void 过滤外键自动创建的支持索引() throws SQLException {
        execute("CREATE TABLE `parent` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        execute("CREATE TABLE `child` (`id` BIGINT NOT NULL, `parent_id` BIGINT NOT NULL,"
                + " PRIMARY KEY (`id`),"
                + " CONSTRAINT `fk_child_parent` FOREIGN KEY (`parent_id`) REFERENCES `parent` (`id`))");
        DbTable child = read("parent", "child").getTable("child");
        assertEquals(1, child.getForeignKeys().size());
        assertTrue(child.getIndexes().isEmpty(), "外键支持索引不应出现在索引列表：" + child.getIndexes().keySet());
    }

    @Test
    void 表名按大小写无关匹配且key为模型表名() throws SQLException {
        execute("CREATE TABLE `tenant` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        DbSchema schema = reader.read(connection, List.of("TENANT"));
        assertTrue(schema.getTables().containsKey("TENANT"));
        assertEquals(List.of("id"), schema.getTable("TENANT").getPrimaryKeyColumns());
        assertTrue(schema.getOtherTables().isEmpty());
    }

    @Test
    void 不支持的类型抛中文异常() throws SQLException {
        execute("CREATE TABLE `t` (`id` BIGINT NOT NULL, `u` UUID NULL, PRIMARY KEY (`id`))");
        MybatisSchemaException ex = assertThrows(MybatisSchemaException.class, () -> read("t"));
        assertTrue(ex.getMessage().contains("数据库读取失败"));
        assertTrue(ex.getMessage().contains("不受支持"));
        assertTrue(ex.getMessage().contains("UUID"));
    }

    @Test
    void 复合外键抛中文异常() throws SQLException {
        execute("CREATE TABLE `p` (`a` BIGINT NOT NULL, `b` BIGINT NOT NULL, PRIMARY KEY (`a`, `b`))");
        execute("CREATE TABLE `c` (`id` BIGINT NOT NULL, `a` BIGINT NOT NULL, `b` BIGINT NOT NULL,"
                + " PRIMARY KEY (`id`),"
                + " CONSTRAINT `fk_c_ab` FOREIGN KEY (`a`, `b`) REFERENCES `p` (`a`, `b`))");
        MybatisSchemaException ex = assertThrows(MybatisSchemaException.class, () -> read("p", "c"));
        assertTrue(ex.getMessage().contains("复合外键"));
        assertTrue(ex.getMessage().contains("仅支持单列外键"));
    }

    @Test
    void 不支持的默认值表达式抛中文异常() throws SQLException {
        execute("CREATE TABLE `t` (`id` BIGINT NOT NULL, `x` INT NULL DEFAULT RAND(), PRIMARY KEY (`id`))");
        MybatisSchemaException ex = assertThrows(MybatisSchemaException.class, () -> read("t"));
        assertTrue(ex.getMessage().contains("默认值表达式"));
        assertTrue(ex.getMessage().contains("不受支持"));
    }

    @Test
    void 额外表记录外键依赖() throws SQLException {
        execute("CREATE TABLE `old_parent` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        execute("CREATE TABLE `old_child` (`id` BIGINT NOT NULL, `parent_id` BIGINT NOT NULL,"
                + " PRIMARY KEY (`id`),"
                + " CONSTRAINT `fk_old_child_parent` FOREIGN KEY (`parent_id`) REFERENCES `old_parent` (`id`))");
        DbSchema schema = read(List.of("managed_absent"));
        assertEquals(java.util.Set.of("old_parent", "old_child"), schema.getOtherTables());
        assertTrue(schema instanceof ExtendedDbSchema);
        ExtendedDbSchema extended = (ExtendedDbSchema) schema;
        assertTrue(extended.getForeignKeyDependencies().get("old_child").contains("old_parent"));
        assertFalse(extended.getForeignKeyDependencies().containsKey("old_parent"));
    }

    @Test
    void 索引后缀剥离工具() {
        assertEquals("uk_user_email", H2SchemaReader.stripH2IndexSuffix("uk_user_email_INDEX_7A"));
        assertEquals("uk_user_email", H2SchemaReader.stripH2IndexSuffix("uk_user_email_INDEX_C"));
        assertEquals("idx_plain", H2SchemaReader.stripH2IndexSuffix("idx_plain"));
    }
}
