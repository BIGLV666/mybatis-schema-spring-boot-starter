package io.github.biglv666.mybatisschema.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DataValueConverterTest {

    private static ColumnModel col(SqlType type, int length, int precision, int scale, boolean nullable) {
        return TestFixtures.plain("v", "v", String.class, type, length, precision, scale, nullable);
    }

    private static ColumnModel col(SqlType type, int length, int precision, int scale,
                                   boolean nullable, boolean autoIncrement,
                                   String defaultValue, DefaultExpression expression) {
        return TestFixtures.plainColumn("v", "v", String.class, type, length, precision, scale,
                nullable, false, autoIncrement, defaultValue, expression, null);
    }

    private static RowValue ok(ColumnModel column, Object raw) {
        DataValueConverter.Result result = DataValueConverter.convert(column, raw);
        assertFalse(result.hasError(), () -> "预期成功，实际错误：" + result.getError());
        return result.getValue();
    }

    private static String error(ColumnModel column, Object raw) {
        DataValueConverter.Result result = DataValueConverter.convert(column, raw);
        assertTrue(result.hasError(), () -> "预期失败，实际值：" + result.getValue());
        return result.getError();
    }

    @Test
    void nullRulesForNullableRequiredDefaultAndAutoIncrement() {
        // 无默认值的必填列不能为 null
        assertTrue(DataValueConverter.convert(
                col(SqlType.VARCHAR, 10, 0, 0, false, false, null, DefaultExpression.NONE), null)
                .getError().contains("必填列"));

        ColumnModel literalDefault = col(SqlType.VARCHAR, 10, 0, 0, false, false, "abc", DefaultExpression.NONE);
        assertTrue(ok(literalDefault, null).isDefault());
        ColumnModel expressionDefault = col(SqlType.DATETIME, 0, 0, 0, false, false, null,
                DefaultExpression.CURRENT_TIMESTAMP);
        assertTrue(ok(expressionDefault, null).isDefault());
        ColumnModel nullableWithDefault = col(SqlType.INT, 0, 0, 0, true, false, "0", DefaultExpression.NONE);
        assertTrue(ok(nullableWithDefault, null).isDefault());
        ColumnModel nullablePlain = col(SqlType.INT, 0, 0, 0, true);
        assertTrue(ok(nullablePlain, null).isNull());
        ColumnModel autoInc = col(SqlType.BIGINT, 0, 0, 0, false, true, null, DefaultExpression.NONE);
        assertTrue(ok(autoInc, null).isNull());
    }

    @Test
    void enumStoresNameAndCountsCodePoints() {
        ColumnModel enumCol = TestFixtures.plain("v", "v", TestFixtures.Status.class, SqlType.VARCHAR, 8, 0, 0, true);
        RowValue value = ok(enumCol, TestFixtures.Status.ACTIVE);
        assertEquals("ACTIVE", value.getValue());
        assertEquals("DISABLED", ok(enumCol, TestFixtures.Status.DISABLED).getValue());

        ColumnModel shortCol = TestFixtures.plain("v", "v", TestFixtures.Status.class, SqlType.VARCHAR, 6, 0, 0, true);
        assertTrue(error(shortCol, TestFixtures.Status.DISABLED).contains("长度 8 超过列限制 VARCHAR(6)"));

        ColumnModel intEnum = TestFixtures.plain("v", "v", TestFixtures.Status.class, SqlType.INT, 0, 0, 0, true);
        assertTrue(error(intEnum, TestFixtures.Status.ACTIVE).contains("枚举只能存入字符类型列"));
    }

    @Test
    void stringConversionAcceptsReasonableTypesAndRejectsOthers() {
        ColumnModel varchar = col(SqlType.VARCHAR, 5, 0, 0, true);
        assertEquals("abc", ok(varchar, new StringBuilder("abc")).getValue());
        assertEquals("x", ok(varchar, Character.valueOf('x')).getValue());
        UUID uuid = UUID.randomUUID();
        assertEquals(uuid.toString(), ok(col(SqlType.VARCHAR, 36, 0, 0, true), uuid).getValue());
        // 4 个 code point 的 emoji 不应按 char（8 个）误判超长
        ColumnModel emojiCol = col(SqlType.VARCHAR, 5, 0, 0, true);
        String emoji = "\uD83D\uDE00\uD83D\uDE01\uD83D\uDE02\uD83D\uDE03";
        assertEquals(emoji, ok(emojiCol, emoji).getValue());
        assertTrue(error(emojiCol, emoji + "ab").contains("长度 6 超过列限制 VARCHAR(5)"));

        ColumnModel charCol = col(SqlType.CHAR, 2, 0, 0, true);
        assertTrue(error(charCol, "abc").contains("CHAR(2)"));
        ColumnModel textCol = col(SqlType.TEXT, 0, 0, 0, true);
        assertEquals("a".repeat(1000), ok(textCol, "a".repeat(1000)).getValue());

        assertTrue(error(varchar, 123).contains("不接受 Java 类型"));
        assertTrue(error(varchar, new Object()).contains("仅接受 CharSequence"));
    }

    @Test
    void integerTypesValidateRangesAndBindTargetType() {
        ColumnModel tiny = col(SqlType.TINYINT, 0, 0, 0, true);
        ColumnModel small = col(SqlType.SMALLINT, 0, 0, 0, true);
        ColumnModel integer = col(SqlType.INT, 0, 0, 0, true);
        ColumnModel big = col(SqlType.BIGINT, 0, 0, 0, true);

        assertInstanceOf(Byte.class, ok(tiny, 127).getValue());
        assertEquals((byte) -128, ok(tiny, (byte) -128).getValue());
        assertTrue(error(tiny, 128).contains("超出 TINYINT 有符号范围"));
        assertInstanceOf(Short.class, ok(small, 32767).getValue());
        assertTrue(error(small, 32768).contains("超出 SMALLINT 有符号范围"));
        assertInstanceOf(Integer.class, ok(integer, 123L).getValue());
        assertTrue(error(integer, (long) Integer.MAX_VALUE + 1).contains("超出 INT 有符号范围"));
        assertInstanceOf(Long.class, ok(big, new BigInteger("9223372036854775807")).getValue());
        assertTrue(error(big, new BigInteger("9223372036854775808")).contains("超出 BIGINT 有符号范围"));
        assertTrue(error(big, 1.5d).contains("不接受 Java 类型"));

        // Boolean 只允许 BOOLEAN 或显式 TINYINT
        assertEquals((byte) 1, ok(tiny, Boolean.TRUE).getValue());
        assertEquals((byte) 0, ok(tiny, Boolean.FALSE).getValue());
        assertTrue(error(integer, Boolean.TRUE).contains("不接受 Boolean"));
    }

    @Test
    void floatingPointRejectsNanInfinityAndOverflow() {
        ColumnModel f = col(SqlType.FLOAT, 0, 0, 0, true);
        ColumnModel d = col(SqlType.DOUBLE, 0, 0, 0, true);
        assertInstanceOf(Float.class, ok(f, 1.25d).getValue());
        assertInstanceOf(Double.class, ok(d, BigDecimal.valueOf(2.5)).getValue());
        assertEquals(Float.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);
        assertTrue(error(f, Float.NaN).contains("NaN"));
        assertTrue(error(d, Double.NEGATIVE_INFINITY).contains("Infinity"));
        assertTrue(error(f, Double.MAX_VALUE).contains("FLOAT"));
        assertTrue(error(d, new BigDecimal("1e400")).contains("DOUBLE"));
        assertTrue(error(f, "1.0").contains("不接受 Java 类型"));
    }

    @Test
    void decimalValidatesPrecisionAndScaleWithoutRounding() {
        ColumnModel dec = col(SqlType.DECIMAL, 0, 5, 2, true);
        BigDecimal value = (BigDecimal) ok(dec, new BigDecimal("123.45")).getValue();
        assertEquals("123.45", value.toPlainString());
        // 去掉尾随零后 1.20 有效小数位为 1，应在 DECIMAL(5,2) 内
        assertEquals("1.20", ((BigDecimal) ok(dec, new BigDecimal("1.20")).getValue()).toPlainString());
        assertEquals("0.00", ((BigDecimal) ok(dec, new BigDecimal("0.00")).getValue()).toPlainString());
        assertTrue(error(dec, new BigDecimal("1.234")).contains("小数位 3 超过列精度 DECIMAL(5,2)"));
        assertTrue(error(dec, new BigDecimal("1234.5")).contains("整数位 4 超过列精度 DECIMAL(5,2)"));
        assertTrue(error(dec, new BigDecimal("1000.00")).contains("整数位 4 超过列精度 DECIMAL(5,2)"));
        assertEquals("999.99", ((BigDecimal) ok(dec, new BigDecimal("999.99")).getValue()).toPlainString());
        assertTrue(error(dec, "1.0").contains("不接受 Java 类型"));
        assertTrue(error(dec, Double.NaN).contains("NaN"));
        // 整数可转 BigDecimal；DECIMAL(3,0) 接受 123.0 去掉尾零后
        ColumnModel intDec = col(SqlType.DECIMAL, 0, 3, 0, true);
        assertEquals("123", ((BigDecimal) ok(intDec, 123L).getValue()).toPlainString());
        assertTrue(error(intDec, new BigDecimal("123.1")).contains("小数位"));
    }

    @Test
    void booleanAcceptsBooleanOrExplicitZeroOne() {
        ColumnModel bool = col(SqlType.BOOLEAN, 0, 0, 0, true);
        assertEquals(Boolean.TRUE, ok(bool, Boolean.TRUE).getValue());
        assertEquals(Boolean.FALSE, ok(bool, 0).getValue());
        assertEquals(Boolean.TRUE, ok(bool, 1L).getValue());
        assertEquals(Boolean.TRUE, ok(bool, new BigDecimal("1.0")).getValue());
        assertTrue(error(bool, 2).contains("仅接受 Boolean 或数字 0/1"));
        assertTrue(error(bool, -1).contains("仅接受 Boolean 或数字 0/1"));
        assertTrue(error(bool, "true").contains("BOOLEAN 列仅接受 Boolean"));
    }

    @Test
    void dateTimeConversionsEnforceSemantics() {
        ColumnModel date = col(SqlType.DATE, 0, 0, 0, true);
        ColumnModel time = col(SqlType.TIME, 0, 0, 0, true);
        ColumnModel dateTime = col(SqlType.DATETIME, 0, 0, 0, true);

        assertEquals(LocalDate.of(2026, 1, 2), ok(date, LocalDate.of(2026, 1, 2)).getValue());
        assertEquals(LocalDate.of(2026, 1, 2),
                ok(date, LocalDateTime.of(2026, 1, 2, 0, 0, 0)).getValue());
        assertTrue(error(date, LocalDateTime.of(2026, 1, 2, 1, 0)).contains("拒绝带非零时间"));
        assertEquals(LocalDate.of(1970, 1, 1), ok(date, Instant.EPOCH).getValue());
        assertTrue(error(date, Instant.ofEpochSecond(1)).contains("拒绝带非零时间"));
        assertEquals(LocalDate.of(2026, 1, 2),
                ok(date, OffsetDateTime.of(2026, 1, 2, 0, 0, 0, 0, ZoneOffset.ofHours(8))).getValue());
        assertTrue(error(date, OffsetDateTime.of(2026, 1, 2, 10, 0, 0, 0, ZoneOffset.UTC))
                .contains("拒绝带非零时间"));
        assertEquals(LocalDate.of(2026, 1, 2),
                ok(date, ZonedDateTime.of(2026, 1, 2, 0, 0, 0, 0, ZoneOffset.UTC)).getValue());
        assertEquals(LocalDate.of(2026, 1, 2), ok(date, java.sql.Date.valueOf("2026-01-02")).getValue());
        assertEquals(LocalDate.of(2026, 1, 2),
                ok(date, java.sql.Timestamp.valueOf("2026-01-02 00:00:00")).getValue());
        assertTrue(error(date, java.sql.Timestamp.valueOf("2026-01-02 00:00:01")).contains("拒绝带非零时间"));
        assertTrue(error(date, java.sql.Time.valueOf("10:00:00")).contains("不接受 java.sql.Time"));
        assertEquals(LocalDate.of(2026, 1, 2), ok(date, "2026-01-02").getValue());
        assertTrue(error(date, "2026/01/02").contains("DATE 列日期格式非法"));
        assertTrue(error(date, LocalTime.of(1, 0)).contains("不接受时间类型"));

        assertEquals(LocalTime.of(10, 20, 30), ok(time, LocalTime.of(10, 20, 30)).getValue());
        assertEquals(LocalTime.of(10, 20, 30),
                ok(time, java.sql.Time.valueOf("10:20:30")).getValue());
        assertEquals(LocalTime.of(10, 20, 30), ok(time, "10:20:30").getValue());
        assertTrue(error(time, "25:00:00").contains("TIME 列时间格式非法"));
        assertTrue(error(time, LocalDateTime.of(2026, 1, 2, 10, 0)).contains("TIME 列不接受"));

        assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5),
                ok(dateTime, LocalDateTime.of(2026, 1, 2, 3, 4, 5)).getValue());
        assertEquals(LocalDateTime.of(2026, 1, 2, 0, 0),
                ok(dateTime, LocalDate.of(2026, 1, 2)).getValue());
        assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5),
                ok(dateTime, "2026-01-02 03:04:05").getValue());
        assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5),
                ok(dateTime, "2026-01-02T03:04:05").getValue());
        assertEquals(LocalDateTime.of(2026, 1, 2, 0, 0),
                ok(dateTime, "2026-01-02").getValue());
        assertEquals(LocalDateTime.of(2020, 1, 2, 3, 4, 5),
                ok(dateTime, Instant.parse("2020-01-02T03:04:05Z")).getValue());
        assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5),
                ok(dateTime, OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.ofHours(8))).getValue());
        assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5),
                ok(dateTime, ZonedDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC)).getValue());
        assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5),
                ok(dateTime, java.sql.Timestamp.valueOf("2026-01-02 03:04:05")).getValue());
        assertEquals(LocalDateTime.of(2026, 1, 2, 0, 0),
                ok(dateTime, java.sql.Date.valueOf("2026-01-02")).getValue());
        assertTrue(error(dateTime, "2026-01-02 03:04:05xyz").contains("日期时间格式非法"));
        assertTrue(error(dateTime, LocalTime.of(1, 2)).contains("DATETIME/TIMESTAMP 列不接受"));
    }

    @Test
    void binaryLengthValidation() {
        ColumnModel vb = col(SqlType.VARBINARY, 4, 0, 0, true);
        byte[] bytes = "abc".getBytes(StandardCharsets.UTF_8);
        assertEquals(bytes, ok(vb, bytes).getValue());
        assertTrue(error(vb, new byte[5]).contains("二进制长度 5 超过列限制 VARBINARY(4)"));
        ColumnModel blob = col(SqlType.BLOB, 0, 0, 0, true);
        assertTrue(ok(blob, new byte[100]).getValue() instanceof byte[]);
        assertTrue(error(vb, "abc").contains("只接受 byte[]"));
    }

    @Test
    void jsonSerializesAndValidates() {
        ColumnModel json = col(SqlType.JSON, 0, 0, 0, true);
        assertEquals("{\"a\":1}", ok(json, "{\"a\":1}").getValue());
        assertTrue(error(json, "{bad").contains("不是合法 JSON"));
        assertTrue(error(json, "   ").contains("内容为空"));
        assertTrue(error(json, "{\"a\":1} trailing").contains("不是合法 JSON"));
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", "角色");
        map.put("count", 2);
        String serialized = (String) ok(json, map).getValue();
        assertTrue(serialized.contains("\"name\":\"角色\""), serialized);
        assertTrue(serialized.contains("\"count\":2"), serialized);
        assertTrue(error(json, new Object()).contains("JSON 列"));
    }

    @Test
    void canonicalFormsForChecksumAndKeys() {
        assertEquals("String:abc", DataValueConverter.checksumCanonical("abc"));
        assertEquals("BigDecimal:1.20", DataValueConverter.checksumCanonical(new BigDecimal("1.20")));
        assertEquals("null", DataValueConverter.checksumCanonical(null));
        assertEquals("byte[]:YWJj", DataValueConverter.checksumCanonical("abc".getBytes(StandardCharsets.UTF_8)));
        assertEquals("LocalDate:2026-01-02", DataValueConverter.checksumCanonical(LocalDate.of(2026, 1, 2)));

        assertEquals(DataValueConverter.keyCanonical(new BigDecimal("1.20")),
                DataValueConverter.keyCanonical(new BigDecimal("1.200")));
        assertEquals("BigDecimal:1.2", DataValueConverter.keyCanonical(new BigDecimal("1.20")));
        assertEquals(DataValueConverter.keyCanonical((byte) 1),
                DataValueConverter.keyCanonical(1L));
        assertEquals(DataValueConverter.keyCanonical("abc".getBytes(StandardCharsets.UTF_8)),
                DataValueConverter.keyCanonical("abc".getBytes(StandardCharsets.UTF_8)));
        assertEquals("0x616263",
                DataValueConverter.displayValue("abc".getBytes(StandardCharsets.UTF_8)));
        assertEquals("DEFAULT", DataValueConverter.displayRowValue(RowValue.defaultValue()));
        assertEquals("NULL", DataValueConverter.displayRowValue(RowValue.nullValue()));
    }
}
