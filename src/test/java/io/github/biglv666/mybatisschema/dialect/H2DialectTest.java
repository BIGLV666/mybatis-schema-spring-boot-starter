package io.github.biglv666.mybatisschema.dialect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.db.TestModels;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.util.List;
import org.junit.jupiter.api.Test;

class H2DialectTest {

    private final H2Dialect dialect = new H2Dialect();

    @Test
    void 方言标识与布尔渲染() {
        assertEquals("h2", dialect.name());
        assertFalse(dialect.isMySql());
        assertTrue(dialect.isH2());
        assertEquals("BOOLEAN", dialect.renderBooleanType());
        assertEquals("TRUE", dialect.renderBooleanDefault(true));
        assertEquals("FALSE", dialect.renderBooleanDefault(false));
        assertEquals("BOOLEAN", dialect.renderSqlType(SqlType.BOOLEAN, 0, 0, 0));
        assertEquals("TINYINT(1)", new MySqlDialect().renderSqlType(SqlType.BOOLEAN, 0, 0, 0));
    }

    @Test
    void 字符串转义与建表语句省略引擎选项但保留注释() {
        assertEquals("'it''s a\\b'", dialect.stringLiteral("it's a\\b"));
        ColumnModel id = TestModels.col("id", SqlType.BIGINT).autoIncrement().comment("主键").build();
        ColumnModel flag = TestModels.col("flag", SqlType.BOOLEAN).notNull()
                .defaultValueExpression(io.github.biglv666.mybatisschema.enums.DefaultExpression.CURRENT_TIME)
                .comment("时间").build();
        ColumnModel active = TestModels.col("active", SqlType.BOOLEAN).notNull()
                .defaultValue("false").comment("启用").build();
        ColumnModel name = TestModels.col("name", SqlType.VARCHAR).length(32).notNull().build();
        TableModel table = TestModels.table("t_user", "用户表",
                List.of(id, flag, active, name),
                List.of(TestModels.index("uk_t_user_name", true, name)), List.of());

        String sql = dialect.renderCreateTable(table);
        assertTrue(sql.startsWith("CREATE TABLE `t_user` (\n"));
        assertTrue(sql.contains("`id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键'"));
        assertTrue(sql.contains("`flag` BOOLEAN NOT NULL DEFAULT CURRENT_TIME COMMENT '时间'"));
        assertTrue(sql.contains("`active` BOOLEAN NOT NULL DEFAULT FALSE COMMENT '启用'"));
        assertTrue(sql.contains("UNIQUE KEY `uk_t_user_name` (`name`)"));
        assertFalse(sql.contains("ENGINE="));
        assertFalse(sql.contains("CHARSET="));
        assertFalse(sql.contains("COLLATE="));
        assertTrue(sql.endsWith(") COMMENT='用户表';"));
    }

    @Test
    void 删除主键使用双引号约束名避免小写化() {
        TableModel table = TestModels.table("t", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build()), List.of(), List.of());
        assertEquals("ALTER TABLE `t` DROP CONSTRAINT \"CONSTRAINT_C\";",
                dialect.renderDropPrimaryKey(table, "CONSTRAINT_C"));
        assertEquals("ALTER TABLE `t` DROP PRIMARY KEY;",
                dialect.renderDropPrimaryKey(table, null));
    }

    @Test
    void 类型归一化与默认值布尔() {
        assertEquals(SqlType.DOUBLE, dialect.normalizeModelType(SqlType.FLOAT));
        assertEquals(SqlType.DOUBLE, dialect.normalizeModelType(SqlType.DOUBLE));
        assertEquals(SqlType.DATETIME, dialect.normalizeModelType(SqlType.TIMESTAMP));
        assertEquals(SqlType.DATETIME, dialect.normalizeModelType(SqlType.DATETIME));
        assertEquals(SqlType.TEXT, dialect.normalizeModelType(SqlType.MEDIUMTEXT));
        assertEquals(SqlType.TEXT, dialect.normalizeModelType(SqlType.LONGTEXT));
        assertEquals(SqlType.TEXT, dialect.normalizeModelType(SqlType.TEXT));
        assertEquals(SqlType.VARCHAR, dialect.normalizeModelType(SqlType.VARCHAR));
        assertEquals(SqlType.DECIMAL, dialect.normalizeModelType(SqlType.DECIMAL));
        assertEquals(SqlType.DOUBLE, dialect.normalizeDbType(SqlType.FLOAT));
        assertEquals(SqlType.DATETIME, dialect.normalizeDbType(SqlType.TIMESTAMP));
        assertEquals(SqlType.TEXT, dialect.normalizeDbType(SqlType.MEDIUMTEXT));
        assertEquals("TRUE", dialect.renderDefaultLiteral(SqlType.BOOLEAN, "1"));
        assertEquals("FALSE", dialect.renderDefaultLiteral(SqlType.BOOLEAN, "false"));
    }

    @Test
    void 外键动作比较把RESTRICT与NO_ACTION视为等价() {
        assertTrue(dialect.referentialActionsEqual(ReferentialAction.RESTRICT, ReferentialAction.NO_ACTION));
        assertTrue(dialect.referentialActionsEqual(ReferentialAction.NO_ACTION, ReferentialAction.RESTRICT));
        assertTrue(dialect.referentialActionsEqual(ReferentialAction.NO_ACTION, ReferentialAction.NO_ACTION));
        assertTrue(dialect.referentialActionsEqual(ReferentialAction.CASCADE, ReferentialAction.CASCADE));
        assertFalse(dialect.referentialActionsEqual(ReferentialAction.CASCADE, ReferentialAction.RESTRICT));
        assertFalse(dialect.referentialActionsEqual(ReferentialAction.SET_NULL, ReferentialAction.NO_ACTION));
        assertFalse(dialect.referentialActionsEqual(ReferentialAction.SET_DEFAULT, ReferentialAction.RESTRICT));
    }

    @Test
    void 渲染历史表建表语句() {
        String sql = dialect.createHistoryTableSql("mybatis_schema_history");
        assertTrue(sql.startsWith("CREATE TABLE IF NOT EXISTS `mybatis_schema_history` ("));
        assertTrue(sql.contains("`installed_on` DATETIME(3) NOT NULL COMMENT '执行时间'"));
        assertTrue(sql.contains("`success` TINYINT(1) NOT NULL COMMENT '是否成功'"));
        assertTrue(sql.contains("UNIQUE KEY `uk_type_version` (`type`, `version`)"));
        assertFalse(sql.contains("ENGINE="));
        assertTrue(sql.contains("COMMENT='mybatis-schema 历史记录'"));
    }
}
