package io.github.biglv666.mybatisschema.data;

import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

/**
 * 将 Java 字段值校验并转换为对应 SQL 列类型的 JDBC 绑定值。
 *
 * <p>严格校验，不做隐式四舍五入或静默字符串化。返回的绑定值类型固定：</p>
 * <ul>
 *   <li>整型：TINYINT → Byte、SMALLINT → Short、INT → Integer、BIGINT → Long（Boolean 映射到显式 TINYINT 时为 1/0）；</li>
 *   <li>BOOLEAN → Boolean；FLOAT → Float；DOUBLE → Double；DECIMAL → BigDecimal；</li>
 *   <li>字符/文本/JSON → String；枚举 → 枚举 {@code name()}；</li>
 *   <li>日期时间 → LocalDate / LocalTime / LocalDateTime（Instant 等按 UTC 归一化，保证跨机器确定性）；</li>
 *   <li>二进制 → byte[]。</li>
 * </ul>
 */
final class DataValueConverter {

    private DataValueConverter() {
    }

    /** 单元格校验结果。 */
    static final class Result {
        private final RowValue value;
        private final String error;

        private Result(RowValue value, String error) {
            this.value = value;
            this.error = error;
        }

        static Result ok(RowValue value) {
            return new Result(value, null);
        }

        static Result error(String message) {
            return new Result(null, message);
        }

        boolean hasError() {
            return error != null;
        }

        RowValue getValue() {
            return value;
        }

        String getError() {
            return error;
        }
    }

    private static final class ValueException extends RuntimeException {
        ValueException(String message) {
            super(message);
        }
    }

    static Result convert(ColumnModel column, Object raw) {
        if (raw == null) {
            return convertNull(column);
        }
        try {
            return Result.ok(convertNonNull(column, raw));
        } catch (ValueException ex) {
            return Result.error(ex.getMessage());
        }
    }

    private static Result convertNull(ColumnModel column) {
        if (column.isAutoIncrement()) {
            return Result.ok(RowValue.nullValue());
        }
        if (!column.isNullable()) {
            if (column.hasAnyDefault()) {
                return Result.ok(RowValue.defaultValue());
            }
            return Result.error("必填列（nullable=false 且未配置默认值）不能为 null");
        }
        if (column.hasAnyDefault()) {
            return Result.ok(RowValue.defaultValue());
        }
        return Result.ok(RowValue.nullValue());
    }

    private static RowValue convertNonNull(ColumnModel column, Object raw) {
        SqlType sqlType = column.getSqlType();
        if (sqlType == null || sqlType == SqlType.AUTO) {
            throw new ValueException("列类型不能为 AUTO（未解析的列类型）");
        }
        if (column.isEnumType() || raw instanceof Enum) {
            return convertEnum(column, raw);
        }
        switch (sqlType) {
            case CHAR:
            case VARCHAR:
            case TEXT:
            case MEDIUMTEXT:
            case LONGTEXT:
                return convertString(column, raw);
            case TINYINT:
            case SMALLINT:
            case INT:
            case BIGINT:
                return convertInteger(column, raw);
            case FLOAT:
            case DOUBLE:
                return convertFloating(column, raw);
            case DECIMAL:
                return convertDecimal(column, raw);
            case BOOLEAN:
                return convertBoolean(raw);
            case DATE:
                return RowValue.of(convertDate(raw));
            case TIME:
                return RowValue.of(convertTime(raw));
            case DATETIME:
            case TIMESTAMP:
                return RowValue.of(convertDateTime(raw));
            case BINARY:
            case VARBINARY:
            case BLOB:
                return convertBinary(column, raw);
            case JSON:
                return RowValue.of(convertJson(raw));
            default:
                throw new ValueException("不支持的列类型：" + sqlType);
        }
    }

    private static RowValue convertEnum(ColumnModel column, Object raw) {
        if (!(raw instanceof Enum)) {
            throw new ValueException("枚举列的值必须是枚举类型，当前为 " + describeType(raw));
        }
        SqlType sqlType = column.getSqlType();
        if (!isStringType(sqlType)) {
            throw new ValueException("枚举只能存入字符类型列（CHAR/VARCHAR/TEXT*），当前列类型为 " + sqlType);
        }
        String name = ((Enum<?>) raw).name();
        checkStringLength(column, name);
        return RowValue.of(name);
    }

    private static RowValue convertString(ColumnModel column, Object raw) {
        String text;
        if (raw instanceof CharSequence) {
            text = raw.toString();
        } else if (raw instanceof Character) {
            text = raw.toString();
        } else if (raw instanceof UUID) {
            text = raw.toString();
        } else if (raw instanceof Enum) {
            text = ((Enum<?>) raw).name();
        } else {
            throw new ValueException("列类型 " + column.getSqlType()
                    + " 不接受 Java 类型 " + describeType(raw)
                    + " 的值（仅接受 CharSequence、Character、UUID、枚举）");
        }
        checkStringLength(column, text);
        return RowValue.of(text);
    }

    private static void checkStringLength(ColumnModel column, String text) {
        SqlType sqlType = column.getSqlType();
        if (sqlType != SqlType.CHAR && sqlType != SqlType.VARCHAR) {
            return;
        }
        int length = column.getLength() > 0 ? column.getLength()
                : (sqlType == SqlType.CHAR ? 1 : 255);
        int actual = text.codePointCount(0, text.length());
        if (actual > length) {
            throw new ValueException("长度 " + actual + " 超过列限制 " + sqlType + "(" + length + ")");
        }
    }

    private static RowValue convertInteger(ColumnModel column, Object raw) {
        SqlType sqlType = column.getSqlType();
        if (raw instanceof Boolean) {
            if (sqlType == SqlType.TINYINT) {
                return RowValue.of((byte) (Boolean.TRUE.equals(raw) ? 1 : 0));
            }
            throw new ValueException("列类型 " + sqlType
                    + " 不接受 Boolean 值；Boolean 只能映射到 BOOLEAN 或显式 TINYINT 列");
        }
        BigInteger number;
        if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long) {
            number = BigInteger.valueOf(((Number) raw).longValue());
        } else if (raw instanceof BigInteger) {
            number = (BigInteger) raw;
        } else {
            throw new ValueException("列类型 " + sqlType + " 不接受 Java 类型 " + describeType(raw)
                    + " 的值（需要整数类型 Byte/Short/Integer/Long/BigInteger）");
        }
        long min;
        long max;
        switch (sqlType) {
            case TINYINT:
                min = Byte.MIN_VALUE;
                max = Byte.MAX_VALUE;
                break;
            case SMALLINT:
                min = Short.MIN_VALUE;
                max = Short.MAX_VALUE;
                break;
            case INT:
                min = Integer.MIN_VALUE;
                max = Integer.MAX_VALUE;
                break;
            case BIGINT:
                min = Long.MIN_VALUE;
                max = Long.MAX_VALUE;
                break;
            default:
                throw new ValueException("不支持的整数列类型：" + sqlType);
        }
        if (number.compareTo(BigInteger.valueOf(min)) < 0
                || number.compareTo(BigInteger.valueOf(max)) > 0) {
            throw new ValueException("值 " + number + " 超出 " + sqlType + " 有符号范围（"
                    + min + " ~ " + max + "）");
        }
        switch (sqlType) {
            case TINYINT:
                return RowValue.of(number.byteValue());
            case SMALLINT:
                return RowValue.of(number.shortValue());
            case INT:
                return RowValue.of(number.intValue());
            default:
                return RowValue.of(number.longValue());
        }
    }

    private static RowValue convertFloating(ColumnModel column, Object raw) {
        SqlType sqlType = column.getSqlType();
        if (!(raw instanceof Number)) {
            throw new ValueException("列类型 " + sqlType + " 不接受 Java 类型 " + describeType(raw)
                    + " 的值（需要数值类型）");
        }
        if (raw instanceof Float) {
            float value = (Float) raw;
            if (Float.isNaN(value) || Float.isInfinite(value)) {
                throw new ValueException("浮点列不允许 NaN 或 Infinity，当前值为 " + value);
            }
        }
        if (raw instanceof Double) {
            double value = (Double) raw;
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                throw new ValueException("浮点列不允许 NaN 或 Infinity，当前值为 " + value);
            }
        }
        if (sqlType == SqlType.FLOAT) {
            float value;
            if (raw instanceof Float) {
                value = (Float) raw;
            } else if (raw instanceof BigDecimal) {
                value = ((BigDecimal) raw).floatValue();
            } else if (raw instanceof BigInteger) {
                value = ((BigInteger) raw).floatValue();
            } else {
                value = ((Number) raw).floatValue();
            }
            if (Float.isNaN(value) || Float.isInfinite(value)) {
                throw new ValueException("值 " + raw + " 超出 FLOAT 可表示范围或为非法浮点值");
            }
            return RowValue.of(value);
        }
        double value;
        if (raw instanceof BigDecimal) {
            value = ((BigDecimal) raw).doubleValue();
        } else if (raw instanceof BigInteger) {
            value = ((BigInteger) raw).doubleValue();
        } else {
            value = ((Number) raw).doubleValue();
        }
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new ValueException("值 " + raw + " 超出 DOUBLE 可表示范围或为非法浮点值");
        }
        return RowValue.of(value);
    }

    private static RowValue convertDecimal(ColumnModel column, Object raw) {
        if (!(raw instanceof Number)) {
            throw new ValueException("列类型 DECIMAL 不接受 Java 类型 " + describeType(raw)
                    + " 的值（需要数值类型或 BigDecimal）");
        }
        if (raw instanceof Float) {
            float value = (Float) raw;
            if (Float.isNaN(value) || Float.isInfinite(value)) {
                throw new ValueException("DECIMAL 列不允许 NaN 或 Infinity");
            }
        }
        if (raw instanceof Double) {
            double value = (Double) raw;
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                throw new ValueException("DECIMAL 列不允许 NaN 或 Infinity");
            }
        }
        BigDecimal decimal;
        if (raw instanceof BigDecimal) {
            decimal = (BigDecimal) raw;
        } else if (raw instanceof BigInteger) {
            decimal = new BigDecimal((BigInteger) raw);
        } else if (raw instanceof Byte || raw instanceof Short
                || raw instanceof Integer || raw instanceof Long) {
            decimal = BigDecimal.valueOf(((Number) raw).longValue());
        } else if (raw instanceof Float) {
            decimal = new BigDecimal(Float.toString((Float) raw));
        } else if (raw instanceof Double) {
            decimal = BigDecimal.valueOf((Double) raw);
        } else {
            throw new ValueException("列类型 DECIMAL 不接受数值类型 " + describeType(raw));
        }
        int precision = column.getPrecision() > 0 ? column.getPrecision() : 10;
        int scale = column.getPrecision() > 0 ? Math.max(column.getScale(), 0) : 2;
        int actualScale;
        int integerDigits;
        if (decimal.compareTo(BigDecimal.ZERO) == 0) {
            actualScale = 0;
            integerDigits = 0;
        } else {
            BigDecimal stripped = decimal.stripTrailingZeros();
            actualScale = Math.max(stripped.scale(), 0);
            integerDigits = Math.max(stripped.precision() - stripped.scale(), 0);
        }
        if (actualScale > scale) {
            throw new ValueException("小数位 " + actualScale + " 超过列精度 DECIMAL("
                    + precision + "," + scale + ") 允许的 " + scale + " 位（不做隐式四舍五入）");
        }
        int maxIntegerDigits = Math.max(precision - scale, 0);
        if (integerDigits > maxIntegerDigits) {
            throw new ValueException("整数位 " + integerDigits + " 超过列精度 DECIMAL("
                    + precision + "," + scale + ") 允许的 " + maxIntegerDigits + " 位");
        }
        return RowValue.of(decimal);
    }

    private static RowValue convertBoolean(Object raw) {
        if (raw instanceof Boolean) {
            return RowValue.of(raw);
        }
        if (!(raw instanceof Number)) {
            throw new ValueException("BOOLEAN 列仅接受 Boolean 或数字 0/1，当前为 Java 类型 "
                    + describeType(raw));
        }
        BigDecimal decimal;
        if (raw instanceof Float) {
            float f = (Float) raw;
            if (Float.isNaN(f) || Float.isInfinite(f)) {
                throw new ValueException("BOOLEAN 列不允许 NaN 或 Infinity");
            }
            decimal = new BigDecimal(Float.toString(f));
        } else if (raw instanceof Double) {
            double d = (Double) raw;
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new ValueException("BOOLEAN 列不允许 NaN 或 Infinity");
            }
            decimal = BigDecimal.valueOf(d);
        } else if (raw instanceof BigDecimal) {
            decimal = (BigDecimal) raw;
        } else if (raw instanceof BigInteger) {
            decimal = new BigDecimal((BigInteger) raw);
        } else {
            decimal = BigDecimal.valueOf(((Number) raw).longValue());
        }
        int cmpZero = decimal.compareTo(BigDecimal.ZERO);
        int cmpOne = decimal.compareTo(BigDecimal.ONE);
        if (cmpZero == 0) {
            return RowValue.of(Boolean.FALSE);
        }
        if (cmpOne == 0) {
            return RowValue.of(Boolean.TRUE);
        }
        throw new ValueException("BOOLEAN 列仅接受 Boolean 或数字 0/1，当前为 " + displayValue(raw));
    }

    private static LocalDate convertDate(Object raw) {
        if (raw instanceof LocalDate) {
            return (LocalDate) raw;
        }
        if (raw instanceof LocalDateTime) {
            LocalDateTime value = (LocalDateTime) raw;
            checkMidnight(value.toLocalTime(), raw);
            return value.toLocalDate();
        }
        if (raw instanceof OffsetDateTime) {
            OffsetDateTime value = (OffsetDateTime) raw;
            checkMidnight(value.toLocalTime(), raw);
            return value.toLocalDate();
        }
        if (raw instanceof ZonedDateTime) {
            ZonedDateTime value = (ZonedDateTime) raw;
            checkMidnight(value.toLocalTime(), raw);
            return value.toLocalDate();
        }
        if (raw instanceof Instant) {
            LocalDateTime value = LocalDateTime.ofInstant((Instant) raw, ZoneOffset.UTC);
            checkMidnight(value.toLocalTime(), raw);
            return value.toLocalDate();
        }
        if (raw instanceof java.sql.Date) {
            return ((java.sql.Date) raw).toLocalDate();
        }
        if (raw instanceof java.sql.Time) {
            throw new ValueException("DATE 列不接受 java.sql.Time 类型的值：" + raw);
        }
        if (raw instanceof java.sql.Timestamp) {
            LocalDateTime value = ((java.sql.Timestamp) raw).toLocalDateTime();
            checkMidnight(value.toLocalTime(), raw);
            return value.toLocalDate();
        }
        if (raw instanceof java.util.Date) {
            LocalDateTime value = LocalDateTime.ofInstant(((java.util.Date) raw).toInstant(), ZoneOffset.UTC);
            checkMidnight(value.toLocalTime(), raw);
            return value.toLocalDate();
        }
        if (raw instanceof LocalTime || raw instanceof OffsetTime) {
            throw new ValueException("DATE 列不接受时间类型 " + describeType(raw) + " 的值");
        }
        if (raw instanceof CharSequence) {
            String text = raw.toString().trim();
            try {
                return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE);
            } catch (DateTimeParseException ex) {
                throw new ValueException("DATE 列日期格式非法：'" + raw + "'，应为 yyyy-MM-dd");
            }
        }
        throw new ValueException("DATE 列不接受 Java 类型 " + describeType(raw) + " 的值");
    }

    private static void checkMidnight(LocalTime time, Object original) {
        if (!LocalTime.MIDNIGHT.equals(time)) {
            throw new ValueException("DATE 列只接受日期，拒绝带非零时间的值：" + original);
        }
    }

    private static LocalTime convertTime(Object raw) {
        if (raw instanceof LocalTime) {
            return (LocalTime) raw;
        }
        if (raw instanceof java.sql.Time) {
            return ((java.sql.Time) raw).toLocalTime();
        }
        if (raw instanceof CharSequence) {
            String text = raw.toString().trim();
            try {
                return LocalTime.parse(text, DateTimeFormatter.ISO_LOCAL_TIME);
            } catch (DateTimeParseException ex) {
                throw new ValueException("TIME 列时间格式非法：'" + raw + "'，应为 HH:mm[:ss[.SSS]]");
            }
        }
        throw new ValueException("TIME 列不接受 Java 类型 " + describeType(raw)
                + " 的值（需要 LocalTime、java.sql.Time 或时间字符串）");
    }

    private static LocalDateTime convertDateTime(Object raw) {
        if (raw instanceof LocalDateTime) {
            return (LocalDateTime) raw;
        }
        if (raw instanceof LocalDate) {
            return ((LocalDate) raw).atStartOfDay();
        }
        if (raw instanceof Instant) {
            return LocalDateTime.ofInstant((Instant) raw, ZoneOffset.UTC);
        }
        if (raw instanceof OffsetDateTime) {
            return ((OffsetDateTime) raw).toLocalDateTime();
        }
        if (raw instanceof ZonedDateTime) {
            return ((ZonedDateTime) raw).toLocalDateTime();
        }
        if (raw instanceof java.sql.Timestamp) {
            return ((java.sql.Timestamp) raw).toLocalDateTime();
        }
        if (raw instanceof java.sql.Date) {
            return ((java.sql.Date) raw).toLocalDate().atStartOfDay();
        }
        if (raw instanceof java.sql.Time) {
            throw new ValueException("DATETIME/TIMESTAMP 列不接受 java.sql.Time 类型的值：" + raw);
        }
        if (raw instanceof java.util.Date) {
            return LocalDateTime.ofInstant(((java.util.Date) raw).toInstant(), ZoneOffset.UTC);
        }
        if (raw instanceof LocalTime || raw instanceof OffsetTime) {
            throw new ValueException("DATETIME/TIMESTAMP 列不接受时间类型 " + describeType(raw) + " 的值");
        }
        if (raw instanceof CharSequence) {
            String text = raw.toString().trim();
            if (text.isEmpty()) {
                throw new ValueException("DATETIME 列日期时间格式非法：内容为空");
            }
            if (text.matches("\\d{4}-\\d{2}-\\d{2}")) {
                try {
                    return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE).atStartOfDay();
                } catch (DateTimeParseException ex) {
                    throw new ValueException("DATETIME 列日期时间格式非法：'" + raw
                            + "'，应为 yyyy-MM-dd HH:mm:ss 或 ISO-8601 格式");
                }
            }
            String normalized = text;
            if (text.length() > 10 && text.charAt(10) == ' ') {
                normalized = text.substring(0, 10) + 'T' + text.substring(11);
            }
            try {
                return LocalDateTime.parse(normalized, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            } catch (DateTimeParseException ex) {
                throw new ValueException("DATETIME 列日期时间格式非法：'" + raw
                        + "'，应为 yyyy-MM-dd HH:mm:ss 或 ISO-8601 格式");
            }
        }
        throw new ValueException("DATETIME/TIMESTAMP 列不接受 Java 类型 " + describeType(raw) + " 的值");
    }

    private static RowValue convertBinary(ColumnModel column, Object raw) {
        if (!(raw instanceof byte[])) {
            throw new ValueException("列类型 " + column.getSqlType() + " 只接受 byte[]，当前为 Java 类型 "
                    + describeType(raw));
        }
        byte[] bytes = (byte[]) raw;
        SqlType sqlType = column.getSqlType();
        if (sqlType == SqlType.BINARY || sqlType == SqlType.VARBINARY) {
            int length = column.getLength() > 0 ? column.getLength()
                    : (sqlType == SqlType.BINARY ? 1 : 255);
            if (bytes.length > length) {
                throw new ValueException("二进制长度 " + bytes.length + " 超过列限制 "
                        + sqlType + "(" + length + ")");
            }
        }
        return RowValue.of(bytes);
    }

    private static String convertJson(Object raw) {
        JsonSupport.ensureAvailable();
        if (raw instanceof CharSequence) {
            String text = raw.toString();
            if (text.trim().isEmpty()) {
                throw new ValueException("JSON 列的值不是合法 JSON：内容为空");
            }
            JsonSupport.validateJson(text);
            return text;
        }
        String json = JsonSupport.writeValue(raw);
        try {
            JsonSupport.validateJson(json);
        } catch (ValueException ex) {
            throw new ValueException("JSON 列序列化结果不是合法 JSON：" + ex.getMessage());
        }
        return json;
    }

    private static boolean isStringType(SqlType sqlType) {
        return sqlType == SqlType.CHAR || sqlType == SqlType.VARCHAR
                || sqlType == SqlType.TEXT || sqlType == SqlType.MEDIUMTEXT || sqlType == SqlType.LONGTEXT;
    }

    private static String describeType(Object raw) {
        return raw == null ? "null" : raw.getClass().getName();
    }

    static String displayValue(Object value) {
        if (value == null) {
            return "NULL";
        }
        if (value instanceof byte[]) {
            byte[] bytes = (byte[]) value;
            StringBuilder sb = new StringBuilder("0x");
            for (byte b : bytes) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        }
        return String.valueOf(value);
    }

    static String displayRowValue(RowValue value) {
        if (value == null) {
            return "NULL";
        }
        if (value.isNull()) {
            return "NULL";
        }
        if (value.isDefault()) {
            return "DEFAULT";
        }
        return displayValue(value.getValue());
    }

    /**
     * 内容校验和使用的类型化规范字符串：保留 BigDecimal 的原始标度，保证内容变化可被检测。
     */
    static String checksumCanonical(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String) {
            return "String:" + value;
        }
        if (value instanceof Byte || value instanceof Short
                || value instanceof Integer || value instanceof Long) {
            return value.getClass().getSimpleName() + ":" + value;
        }
        if (value instanceof BigDecimal) {
            return "BigDecimal:" + ((BigDecimal) value).toPlainString();
        }
        if (value instanceof Float) {
            return "Float:" + Float.toString((Float) value);
        }
        if (value instanceof Double) {
            return "Double:" + Double.toString((Double) value);
        }
        if (value instanceof Boolean) {
            return "Boolean:" + value;
        }
        if (value instanceof byte[]) {
            return "byte[]:" + Base64.getEncoder().encodeToString((byte[]) value);
        }
        if (value instanceof LocalDate || value instanceof LocalTime || value instanceof LocalDateTime) {
            return value.getClass().getSimpleName() + ":" + value;
        }
        return value.getClass().getName() + ":" + value;
    }

    /**
     * 批内重复/外键/数据库冲突比较使用的规范键：数值归一化（1.20 与 1.2 等价），字符串区分大小写。
     */
    static String keyCanonical(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Byte || value instanceof Short
                || value instanceof Integer || value instanceof Long) {
            return "Integer:" + ((Number) value).longValue();
        }
        if (value instanceof BigInteger) {
            return "Integer:" + value;
        }
        if (value instanceof BigDecimal) {
            BigDecimal stripped = ((BigDecimal) value).stripTrailingZeros();
            if (stripped.compareTo(BigDecimal.ZERO) == 0) {
                return "BigDecimal:0";
            }
            return "BigDecimal:" + stripped.toPlainString();
        }
        if (value instanceof Float) {
            return "Floating:" + Float.toString((Float) value);
        }
        if (value instanceof Double) {
            return "Floating:" + Double.toString((Double) value);
        }
        if (value instanceof Boolean) {
            return "Boolean:" + value;
        }
        if (value instanceof String) {
            return "String:" + value;
        }
        if (value instanceof byte[]) {
            return "bytes:" + Base64.getEncoder().encodeToString((byte[]) value);
        }
        if (value instanceof LocalDate || value instanceof LocalTime || value instanceof LocalDateTime) {
            return value.getClass().getSimpleName() + ":" + value;
        }
        return checksumCanonical(value);
    }

    /**
     * 将 JDBC 查询返回的原始值按目标列类型归一化为与待插入值一致的绑定类型，再生成比较键。
     */
    static String dbValueKeyCanonical(ColumnModel column, Object dbValue) {
        if (dbValue == null) {
            return "null";
        }
        SqlType sqlType = column.getSqlType();
        Object normalized = dbValue;
        switch (sqlType) {
            case TINYINT:
                normalized = dbValue instanceof Boolean
                        ? (byte) (Boolean.TRUE.equals(dbValue) ? 1 : 0)
                        : ((Number) dbValue).byteValue();
                break;
            case SMALLINT:
                normalized = dbValue instanceof Boolean
                        ? (short) (Boolean.TRUE.equals(dbValue) ? 1 : 0)
                        : ((Number) dbValue).shortValue();
                break;
            case INT:
                if (dbValue instanceof Boolean) {
                    normalized = Boolean.TRUE.equals(dbValue) ? 1 : 0;
                } else {
                    normalized = ((Number) dbValue).intValue();
                }
                break;
            case BIGINT:
                if (dbValue instanceof Boolean) {
                    normalized = Boolean.TRUE.equals(dbValue) ? 1L : 0L;
                } else {
                    normalized = ((Number) dbValue).longValue();
                }
                break;
            case BOOLEAN:
                if (dbValue instanceof Boolean) {
                    normalized = dbValue;
                } else if (dbValue instanceof Number) {
                    normalized = ((Number) dbValue).intValue() != 0;
                } else {
                    normalized = Boolean.parseBoolean(String.valueOf(dbValue));
                }
                break;
            case FLOAT:
                normalized = dbValue instanceof Number ? ((Number) dbValue).floatValue() : dbValue;
                break;
            case DOUBLE:
                normalized = dbValue instanceof Number ? ((Number) dbValue).doubleValue() : dbValue;
                break;
            case DECIMAL:
                if (!(dbValue instanceof BigDecimal)) {
                    if (dbValue instanceof BigInteger) {
                        normalized = new BigDecimal((BigInteger) dbValue);
                    } else if (dbValue instanceof Float) {
                        normalized = new BigDecimal(Float.toString((Float) dbValue));
                    } else if (dbValue instanceof Double) {
                        normalized = BigDecimal.valueOf((Double) dbValue);
                    } else if (dbValue instanceof Number) {
                        normalized = BigDecimal.valueOf(((Number) dbValue).longValue());
                    } else {
                        normalized = new BigDecimal(String.valueOf(dbValue));
                    }
                }
                break;
            case CHAR:
            case VARCHAR:
            case TEXT:
            case MEDIUMTEXT:
            case LONGTEXT:
            case JSON:
                if (dbValue instanceof byte[]) {
                    normalized = new String((byte[]) dbValue, java.nio.charset.StandardCharsets.UTF_8);
                } else {
                    normalized = String.valueOf(dbValue);
                }
                break;
            case DATE:
                if (dbValue instanceof LocalDate) {
                    normalized = dbValue;
                } else if (dbValue instanceof java.sql.Date) {
                    normalized = ((java.sql.Date) dbValue).toLocalDate();
                } else if (dbValue instanceof java.sql.Timestamp) {
                    normalized = ((java.sql.Timestamp) dbValue).toLocalDateTime().toLocalDate();
                } else if (dbValue instanceof java.util.Date) {
                    normalized = LocalDateTime.ofInstant(((java.util.Date) dbValue).toInstant(), ZoneOffset.UTC)
                            .toLocalDate();
                }
                break;
            case TIME:
                if (dbValue instanceof LocalTime) {
                    normalized = dbValue;
                } else if (dbValue instanceof java.sql.Time) {
                    normalized = ((java.sql.Time) dbValue).toLocalTime();
                } else if (dbValue instanceof java.sql.Timestamp) {
                    normalized = ((java.sql.Timestamp) dbValue).toLocalDateTime().toLocalTime();
                }
                break;
            case DATETIME:
            case TIMESTAMP:
                if (dbValue instanceof LocalDateTime) {
                    normalized = dbValue;
                } else if (dbValue instanceof java.sql.Timestamp) {
                    normalized = ((java.sql.Timestamp) dbValue).toLocalDateTime();
                } else if (dbValue instanceof java.sql.Date) {
                    normalized = ((java.sql.Date) dbValue).toLocalDate().atStartOfDay();
                } else if (dbValue instanceof java.util.Date) {
                    normalized = LocalDateTime.ofInstant(((java.util.Date) dbValue).toInstant(), ZoneOffset.UTC);
                }
                break;
            case BINARY:
            case VARBINARY:
            case BLOB:
                // 驱动通常返回 byte[]；保留原值由 Base64 规范化
                break;
            default:
                break;
        }
        return keyCanonical(normalized);
    }

    private static String jsonReason(Throwable ex) {
        Throwable current = ex;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = current.getClass().getName();
        }
        return message.replace('\r', ' ').replace('\n', ' ').trim();
    }

    /**
     * Jackson 可选依赖的反射封装：类路径不存在时不静态链接 Jackson，保证给出明确中文提示。
     */
    private static final class JsonSupport {
        private static final Object MAPPER;
        private static final Method WRITE_VALUE_AS_STRING;
        private static final Method READ_TREE;
        private static final Throwable INIT_ERROR;

        static {
            Object mapper = null;
            Method write = null;
            Method read = null;
            Throwable error = null;
            try {
                Class<?> mapperClass = Class.forName("com.fasterxml.jackson.databind.ObjectMapper");
                mapper = mapperClass.getDeclaredConstructor().newInstance();
                try {
                    Class<?> featureClass = Class.forName(
                            "com.fasterxml.jackson.databind.DeserializationFeature");
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    Object failOnTrailing = Enum.valueOf((Class) featureClass, "FAIL_ON_TRAILING_TOKENS");
                    mapperClass.getMethod("enable", featureClass).invoke(mapper, failOnTrailing);
                } catch (Throwable ignored) {
                    // 旧版 Jackson 无该特性时保持默认行为
                }
                write = mapperClass.getMethod("writeValueAsString", Object.class);
                read = mapperClass.getMethod("readTree", String.class);
            } catch (Throwable ex) {
                error = ex;
                mapper = null;
            }
            MAPPER = mapper;
            WRITE_VALUE_AS_STRING = write;
            READ_TREE = read;
            INIT_ERROR = error;
        }

        static void ensureAvailable() {
            if (INIT_ERROR != null || MAPPER == null || WRITE_VALUE_AS_STRING == null || READ_TREE == null) {
                throw new ValueException("JSON 列需要类路径包含 jackson-databind");
            }
        }

        static String writeValue(Object value) {
            ensureAvailable();
            try {
                return (String) WRITE_VALUE_AS_STRING.invoke(MAPPER, value);
            } catch (InvocationTargetException ex) {
                throw new ValueException("JSON 列序列化失败：" + jsonReason(ex.getTargetException()));
            } catch (Throwable ex) {
                throw new ValueException("JSON 列序列化失败：" + jsonReason(ex));
            }
        }

        static void validateJson(String text) {
            ensureAvailable();
            try {
                Object node = READ_TREE.invoke(MAPPER, text);
                if (node == null) {
                    throw new ValueException("JSON 列的值不是合法 JSON：内容为空");
                }
            } catch (InvocationTargetException ex) {
                throw new ValueException("JSON 列的值不是合法 JSON：" + jsonReason(ex.getTargetException()));
            } catch (ValueException ex) {
                throw ex;
            } catch (Throwable ex) {
                throw new ValueException("JSON 列的值不是合法 JSON：" + jsonReason(ex));
            }
        }
    }
}
