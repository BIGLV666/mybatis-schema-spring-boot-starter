package io.github.biglv666.mybatisschema.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import org.junit.jupiter.api.Test;

class MySqlSchemaReaderParsingTest {

    @Test
    void 解析MySQL常见COLUMN_TYPE() {
        assertType("tinyint(1)", SqlType.BOOLEAN, 0, 0, 0);
        assertType("tinyint(4)", SqlType.TINYINT, 0, 0, 0);
        assertType("bool", SqlType.BOOLEAN, 0, 0, 0);
        assertType("boolean", SqlType.BOOLEAN, 0, 0, 0);
        assertType("smallint", SqlType.SMALLINT, 0, 0, 0);
        assertType("int(11)", SqlType.INT, 0, 0, 0);
        assertType("integer", SqlType.INT, 0, 0, 0);
        assertType("bigint", SqlType.BIGINT, 0, 0, 0);
        assertType("float", SqlType.FLOAT, 0, 0, 0);
        assertType("double", SqlType.DOUBLE, 0, 0, 0);
        assertType("double precision", SqlType.DOUBLE, 0, 0, 0);
        assertType("decimal(10,2)", SqlType.DECIMAL, 0, 10, 2);
        assertType("decimal(12)", SqlType.DECIMAL, 0, 12, 0);
        assertType("decimal", SqlType.DECIMAL, 0, 10, 0);
        assertType("numeric(8,3)", SqlType.DECIMAL, 0, 8, 3);
        assertType("char(3)", SqlType.CHAR, 3, 0, 0);
        assertType("char", SqlType.CHAR, 1, 0, 0);
        assertType("varchar(128)", SqlType.VARCHAR, 128, 0, 0);
        assertType("text", SqlType.TEXT, 0, 0, 0);
        assertType("mediumtext", SqlType.MEDIUMTEXT, 0, 0, 0);
        assertType("longtext", SqlType.LONGTEXT, 0, 0, 0);
        assertType("date", SqlType.DATE, 0, 0, 0);
        assertType("time(3)", SqlType.TIME, 0, 3, 0);
        assertType("datetime(3)", SqlType.DATETIME, 0, 3, 0);
        assertType("timestamp(6)", SqlType.TIMESTAMP, 0, 6, 0);
        assertType("binary(4)", SqlType.BINARY, 4, 0, 0);
        assertType("varbinary(16)", SqlType.VARBINARY, 16, 0, 0);
        assertType("blob", SqlType.BLOB, 0, 0, 0);
        assertType("json", SqlType.JSON, 0, 0, 0);
    }

    @Test
    void 不支持的MySQL类型抛中文异常() {
        for (String raw : new String[]{"enum('A','B')", "set('A')", "bit(1)", "int unsigned",
                "bigint unsigned", "year", "tinytext", "mediumblob", "longblob", "mediumint",
                "geometry"}) {
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> MySqlSchemaReader.parseMySqlType(raw, "t", "c"),
                    "应拒绝类型：" + raw);
            assertTrue(ex.getMessage().contains("数据库读取失败"), ex.getMessage());
            assertTrue(ex.getMessage().contains(raw), ex.getMessage());
        }
        assertThrows(MybatisSchemaException.class,
                () -> MySqlSchemaReader.parseMySqlType("varchar", "t", "c"));
        assertThrows(MybatisSchemaException.class,
                () -> MySqlSchemaReader.parseMySqlType(null, "t", "c"));
        assertThrows(MybatisSchemaException.class,
                () -> MySqlSchemaReader.parseMySqlType("datetime(9)", "t", "c"));
    }

    @Test
    void 归一化生成列表达式兼容MySQL回写格式() {
        assertEquals(SchemaDiffer.normalizeGeneratedExpression("if(deleted = 1, name, null)"),
                SchemaDiffer.normalizeGeneratedExpression("if((`deleted` = 1),`name`,NULL)"));
        String model = "if(deleted = 1 and account_level = 'GROUP', group_id, null)";
        String db = "if(((`deleted` = 1) and (`account_level` = _latin1\\'GROUP\\')),`group_id`,NULL)";
        assertEquals(SchemaDiffer.normalizeGeneratedExpression(model),
                SchemaDiffer.normalizeGeneratedExpression(db));
        assertTrue(!SchemaDiffer.normalizeGeneratedExpression(model)
                .equals(SchemaDiffer.normalizeGeneratedExpression(
                        "if(deleted = 1 and account_level = 'TENANT', group_id, null)")));
    }

    @Test
    void 解析MySQL默认值字面量与表达式() {
        MySqlSchemaReader.ParsedType varchar = MySqlSchemaReader.parseMySqlType("varchar(32)", "t", "c");
        MySqlSchemaReader.ParsedType bool = MySqlSchemaReader.parseMySqlType("tinyint(1)", "t", "c");
        MySqlSchemaReader.ParsedType datetime = MySqlSchemaReader.parseMySqlType("datetime(3)", "t", "c");
        MySqlSchemaReader.ParsedType decimal = MySqlSchemaReader.parseMySqlType("decimal(10,2)", "t", "c");

        MySqlSchemaReader.ParsedDefault none = MySqlSchemaReader.parseMySqlDefault(null, "", varchar, "t", "c");
        assertNull(none.literal);
        assertEquals(DefaultExpression.NONE, none.expression);

        MySqlSchemaReader.ParsedDefault empty = MySqlSchemaReader.parseMySqlDefault("", "", varchar, "t", "c");
        assertEquals("", empty.literal);
        assertEquals(DefaultExpression.NONE, empty.expression);

        MySqlSchemaReader.ParsedDefault literalExprText = MySqlSchemaReader.parseMySqlDefault(
                "CURRENT_TIMESTAMP", "", varchar, "t", "c");
        assertEquals("CURRENT_TIMESTAMP", literalExprText.literal);
        assertEquals(DefaultExpression.NONE, literalExprText.expression);

        MySqlSchemaReader.ParsedDefault boolOne = MySqlSchemaReader.parseMySqlDefault("1", "", bool, "t", "c");
        assertEquals("true", boolOne.literal);
        MySqlSchemaReader.ParsedDefault boolZero = MySqlSchemaReader.parseMySqlDefault("0", "", bool, "t", "c");
        assertEquals("false", boolZero.literal);

        MySqlSchemaReader.ParsedDefault decimalDefault = MySqlSchemaReader.parseMySqlDefault(
                "0.00", "", decimal, "t", "c");
        assertEquals("0.00", decimalDefault.literal);

        MySqlSchemaReader.ParsedDefault generated = MySqlSchemaReader.parseMySqlDefault(
                "CURRENT_TIMESTAMP", "DEFAULT_GENERATED", datetime, "t", "c");
        assertEquals(DefaultExpression.CURRENT_TIMESTAMP, generated.expression);
        assertNull(generated.literal);

        MySqlSchemaReader.ParsedDefault generatedDate = MySqlSchemaReader.parseMySqlDefault(
                "curdate()", "DEFAULT_GENERATED", datetime, "t", "c");
        assertEquals(DefaultExpression.CURRENT_DATE, generatedDate.expression);

        MySqlSchemaReader.ParsedDefault generatedTime = MySqlSchemaReader.parseMySqlDefault(
                "current_time()", "default_generated", datetime, "t", "c");
        assertEquals(DefaultExpression.CURRENT_TIME, generatedTime.expression);

        MySqlSchemaReader.ParsedDefault temporalNoExtra = MySqlSchemaReader.parseMySqlDefault(
                "CURRENT_TIMESTAMP", "", datetime, "t", "c");
        assertEquals(DefaultExpression.CURRENT_TIMESTAMP, temporalNoExtra.expression);

        MySqlSchemaReader.ParsedDefault stringDefault = MySqlSchemaReader.parseMySqlDefault(
                "it's", "", varchar, "t", "c");
        assertEquals("it's", stringDefault.literal);

        MySqlSchemaExceptionHolder.assertUnsupported(() -> MySqlSchemaReader.parseMySqlDefault(
                "uuid()", "DEFAULT_GENERATED", varchar, "t", "c"));
    }

    @Test
    void 空数据库名时读取报中文异常() {
        Connection connection = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("getCatalog".equals(method.getName())) {
                        return null;
                    }
                    return null;
                });
        MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                () -> new MySqlSchemaReader().read(connection, java.util.List.of()));
        assertTrue(ex.getMessage().contains("无法获取当前数据库名"));
    }

    private void assertType(String raw, SqlType type, int length, int precision, int scale) {
        MySqlSchemaReader.ParsedType parsed = MySqlSchemaReader.parseMySqlType(raw, "t", "c");
        assertEquals(type, parsed.sqlType, raw);
        assertEquals(length, parsed.length, raw);
        assertEquals(precision, parsed.precision, raw);
        assertEquals(scale, parsed.scale, raw);
        assertEquals(raw, parsed.rawType, raw);
    }

    private static final class MySqlSchemaExceptionHolder {
        static void assertUnsupported(Runnable action) {
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class, action::run);
            assertTrue(ex.getMessage().contains("默认值表达式"));
            assertTrue(ex.getMessage().contains("不受支持"));
        }
    }
}
