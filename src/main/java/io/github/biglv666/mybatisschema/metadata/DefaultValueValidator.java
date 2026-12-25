package io.github.biglv666.mybatisschema.metadata;

import io.github.biglv666.mybatisschema.enums.SqlType;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;

/**
 * 默认值字面量按列类型严格校验，返回中文错误原因（合法返回 null）。不修改原始字面量。
 */
final class DefaultValueValidator {

    private static final BigInteger TINY_MIN = BigInteger.valueOf(Byte.MIN_VALUE);
    private static final BigInteger TINY_MAX = BigInteger.valueOf(Byte.MAX_VALUE);
    private static final BigInteger SMALL_MIN = BigInteger.valueOf(Short.MIN_VALUE);
    private static final BigInteger SMALL_MAX = BigInteger.valueOf(Short.MAX_VALUE);
    private static final BigInteger INT_MIN = BigInteger.valueOf(Integer.MIN_VALUE);
    private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);
    private static final BigInteger BIG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
    private static final BigInteger BIG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATETIME_SPACE_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);

    private DefaultValueValidator() {
    }

    /**
     * 校验默认值字面量。
     *
     * @return 错误原因；合法时返回 null
     */
    static String validateLiteral(String literal, SqlType sqlType, int length, int precision, int scale,
                                  Class<?> javaType) {
        if (literal == null) {
            return null;
        }
        if (javaType != null && javaType.isEnum()) {
            return validateEnumLiteral(literal, sqlType, length, javaType);
        }
        String trimmed = literal.trim();
        switch (sqlType) {
            case TINYINT:
                return validateInteger(trimmed, "TINYINT", TINY_MIN, TINY_MAX);
            case SMALLINT:
                return validateInteger(trimmed, "SMALLINT", SMALL_MIN, SMALL_MAX);
            case INT:
                return validateInteger(trimmed, "INT", INT_MIN, INT_MAX);
            case BIGINT:
                return validateInteger(trimmed, "BIGINT", BIG_MIN, BIG_MAX);
            case DECIMAL:
                return validateDecimal(trimmed, precision, scale);
            case FLOAT:
            case DOUBLE:
                return validateFloating(trimmed, sqlType.name());
            case BOOLEAN:
                return validateBoolean(trimmed);
            case CHAR:
            case VARCHAR:
                return validateStringLength(literal, sqlType, length);
            case TEXT:
            case MEDIUMTEXT:
            case LONGTEXT:
                return null;
            case DATE:
                return validateDate(trimmed);
            case TIME:
                return validateTime(trimmed);
            case DATETIME:
            case TIMESTAMP:
                return validateDateTime(trimmed);
            case BINARY:
            case VARBINARY:
                return validateStringLength(literal, sqlType, length);
            case BLOB:
                return null;
            case JSON:
                return JsonTextValidator.validate(trimmed);
            default:
                return "无法按列类型 " + sqlType + " 校验默认值字面量";
        }
    }

    private static String validateEnumLiteral(String literal, SqlType sqlType, int length, Class<?> javaType) {
        Object[] constants = javaType.getEnumConstants();
        List<String> names = new ArrayList<>();
        boolean hit = false;
        if (constants != null) {
            for (Object constant : constants) {
                String name = ((Enum<?>) constant).name();
                names.add(name);
                if (name.equals(literal)) {
                    hit = true;
                }
            }
        }
        if (!hit) {
            return "枚举字段默认值必须是枚举常量名（可选：" + String.join("、", names) + "），当前为 '" + literal + "'";
        }
        if (sqlType == SqlType.CHAR || sqlType == SqlType.VARCHAR) {
            return validateStringLength(literal, sqlType, length);
        }
        return null;
    }

    private static String validateInteger(String value, String typeName, BigInteger min, BigInteger max) {
        if (!value.matches("[+-]?\\d+")) {
            return "'" + value + "' 不是合法的 " + typeName + " 整数字面量";
        }
        BigInteger number;
        try {
            number = new BigInteger(stripPlus(value));
        } catch (NumberFormatException ex) {
            return "'" + value + "' 不是合法的 " + typeName + " 整数字面量";
        }
        if (number.compareTo(min) < 0 || number.compareTo(max) > 0) {
            return "整数 " + value + " 超出 " + typeName + " 范围（" + min + ".." + max + "）";
        }
        return null;
    }

    private static String validateDecimal(String value, int precision, int scale) {
        if (!value.matches("[+-]?\\d+(\\.\\d+)?")) {
            return "'" + value + "' 不是合法的 DECIMAL 字面量（不支持科学计数法，请使用普通小数）";
        }
        String unsigned = value;
        if (unsigned.startsWith("+") || unsigned.startsWith("-")) {
            unsigned = unsigned.substring(1);
        }
        int dot = unsigned.indexOf('.');
        String integerPart = dot < 0 ? unsigned : unsigned.substring(0, dot);
        String fractionPart = dot < 0 ? "" : unsigned.substring(dot + 1);
        if (fractionPart.length() > scale) {
            return "小数位 " + fractionPart.length() + " 超过 DECIMAL(" + precision + "," + scale
                    + ") 允许的 scale " + scale;
        }
        String strippedInt = integerPart.replaceFirst("^0+(?!$)", "");
        boolean zeroInteger = strippedInt.matches("0+");
        if (!zeroInteger && strippedInt.length() > precision - scale) {
            return "整数位 " + strippedInt.length() + " 超过 DECIMAL(" + precision + "," + scale
                    + ") 可表示的 " + (precision - scale) + " 位";
        }
        return null;
    }

    private static String validateFloating(String value, String typeName) {
        if (!value.matches("[+-]?((\\d+(\\.\\d*)?)|(\\.\\d+))([eE][+-]?\\d+)?")) {
            return "'" + value + "' 不是合法的 " + typeName + " 浮点字面量";
        }
        try {
            double parsed = Double.parseDouble(stripPlus(value));
            if (Double.isNaN(parsed) || Double.isInfinite(parsed)) {
                return "'" + value + "' 超出 " + typeName + " 可表示范围";
            }
        } catch (NumberFormatException ex) {
            return "'" + value + "' 不是合法的 " + typeName + " 浮点字面量";
        }
        return null;
    }

    private static String validateBoolean(String value) {
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        if ("true".equals(lower) || "false".equals(lower) || "1".equals(lower) || "0".equals(lower)) {
            return null;
        }
        return "布尔默认值必须是 true、false、1 或 0，当前为 '" + value + "'";
    }

    private static String validateStringLength(String value, SqlType sqlType, int length) {
        int count = value.codePointCount(0, value.length());
        if (count > length) {
            return "默认值长度 " + count + " 超过 " + sqlType + "(" + length + ") 限制";
        }
        return null;
    }

    private static String validateDate(String value) {
        if (!value.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return "日期默认值格式必须为 yyyy-MM-dd，当前为 '" + value + "'";
        }
        try {
            LocalDate.parse(value, DATE_FORMAT);
            return null;
        } catch (DateTimeParseException ex) {
            return "日期默认值 '" + value + "' 不是合法日期（格式 yyyy-MM-dd）";
        }
    }

    private static String validateTime(String value) {
        if (!value.matches("\\d{2}:\\d{2}:\\d{2}")) {
            return "时间默认值格式必须为 HH:mm:ss，当前为 '" + value + "'";
        }
        try {
            LocalTime.parse(value, TIME_FORMAT);
            return null;
        } catch (DateTimeParseException ex) {
            return "时间默认值 '" + value + "' 不是合法时间（格式 HH:mm:ss）";
        }
    }

    private static String validateDateTime(String value) {
        if (!value.matches("\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}")) {
            return "日期时间默认值格式必须为 yyyy-MM-dd HH:mm:ss 或 yyyy-MM-ddTHH:mm:ss，当前为 '" + value + "'";
        }
        int separator = value.indexOf('T') >= 0 ? value.indexOf('T') : value.indexOf(' ');
        String datePart = value.substring(0, separator);
        String timePart = value.substring(separator + 1);
        try {
            LocalDate date = LocalDate.parse(datePart, DATE_FORMAT);
            LocalTime time = LocalTime.parse(timePart, TIME_FORMAT);
            LocalDateTime.of(date, time);
            return null;
        } catch (DateTimeParseException ex) {
            return "日期时间默认值 '" + value + "' 不是合法日期时间（格式 yyyy-MM-dd HH:mm:ss 或 ISO T）";
        }
    }

    private static String stripPlus(String value) {
        return value.startsWith("+") ? value.substring(1) : value;
    }

    /**
     * 基础 JSON 字面量语法校验（不依赖 Jackson）。
     */
    static final class JsonTextValidator {

        private final String text;
        private int pos;

        private JsonTextValidator(String text) {
            this.text = text;
        }

        static String validate(String text) {
            if (text == null || text.isEmpty()) {
                return "JSON 默认值不能为空";
            }
            JsonTextValidator validator = new JsonTextValidator(text);
            try {
                validator.skipWhitespace();
                validator.parseValue();
                validator.skipWhitespace();
                if (validator.pos != text.length()) {
                    return "JSON 默认值在位置 " + validator.pos + " 后存在多余内容：" + text;
                }
                return null;
            } catch (IllegalArgumentException ex) {
                return "JSON 默认值不是合法 JSON：" + ex.getMessage();
            }
        }

        private void skipWhitespace() {
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private void parseValue() {
            skipWhitespace();
            if (pos >= text.length()) {
                throw new IllegalArgumentException("内容提前结束");
            }
            char c = text.charAt(pos);
            switch (c) {
                case '{':
                    parseObject();
                    break;
                case '[':
                    parseArray();
                    break;
                case '"':
                    parseString();
                    break;
                case 't':
                    parseLiteral("true");
                    break;
                case 'f':
                    parseLiteral("false");
                    break;
                case 'n':
                    parseLiteral("null");
                    break;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        parseNumber();
                    } else {
                        throw new IllegalArgumentException("位置 " + pos + " 出现意外字符 '" + c + "'");
                    }
            }
        }

        private void parseLiteral(String literal) {
            if (!text.startsWith(literal, pos)) {
                throw new IllegalArgumentException("位置 " + pos + " 不是合法字面量 " + literal);
            }
            pos += literal.length();
        }

        private void parseObject() {
            pos++;
            skipWhitespace();
            if (pos < text.length() && text.charAt(pos) == '}') {
                pos++;
                return;
            }
            while (true) {
                skipWhitespace();
                if (pos >= text.length() || text.charAt(pos) != '"') {
                    throw new IllegalArgumentException("位置 " + pos + " 期望字符串字段名");
                }
                parseString();
                skipWhitespace();
                if (pos >= text.length() || text.charAt(pos) != ':') {
                    throw new IllegalArgumentException("位置 " + pos + " 期望 ':'");
                }
                pos++;
                parseValue();
                skipWhitespace();
                if (pos >= text.length()) {
                    throw new IllegalArgumentException("对象未闭合");
                }
                char c = text.charAt(pos);
                if (c == ',') {
                    pos++;
                    continue;
                }
                if (c == '}') {
                    pos++;
                    return;
                }
                throw new IllegalArgumentException("位置 " + pos + " 期望 ',' 或 '}'");
            }
        }

        private void parseArray() {
            pos++;
            skipWhitespace();
            if (pos < text.length() && text.charAt(pos) == ']') {
                pos++;
                return;
            }
            while (true) {
                parseValue();
                skipWhitespace();
                if (pos >= text.length()) {
                    throw new IllegalArgumentException("数组未闭合");
                }
                char c = text.charAt(pos);
                if (c == ',') {
                    pos++;
                    continue;
                }
                if (c == ']') {
                    pos++;
                    return;
                }
                throw new IllegalArgumentException("位置 " + pos + " 期望 ',' 或 ']'");
            }
        }

        private void parseString() {
            pos++;
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c == '"') {
                    pos++;
                    return;
                }
                if (c < 0x20) {
                    throw new IllegalArgumentException("位置 " + pos + " 字符串内出现未转义控制字符");
                }
                if (c == '\\') {
                    pos++;
                    if (pos >= text.length()) {
                        throw new IllegalArgumentException("转义序列未结束");
                    }
                    char esc = text.charAt(pos);
                    if (esc == '"' || esc == '\\' || esc == '/' || esc == 'b' || esc == 'f'
                            || esc == 'n' || esc == 'r' || esc == 't') {
                        pos++;
                    } else if (esc == 'u') {
                        if (pos + 4 >= text.length()) {
                            throw new IllegalArgumentException("\\u 转义长度不足");
                        }
                        for (int i = 1; i <= 4; i++) {
                            char hex = text.charAt(pos + i);
                            if (!((hex >= '0' && hex <= '9') || (hex >= 'a' && hex <= 'f')
                                    || (hex >= 'A' && hex <= 'F'))) {
                                throw new IllegalArgumentException("\\u 转义包含非法十六进制字符");
                            }
                        }
                        pos += 5;
                    } else {
                        throw new IllegalArgumentException("位置 " + pos + " 出现非法转义字符 '" + esc + "'");
                    }
                } else {
                    pos++;
                }
            }
            throw new IllegalArgumentException("字符串未闭合");
        }

        private void parseNumber() {
            int start = pos;
            if (text.charAt(pos) == '-') {
                pos++;
            }
            if (pos >= text.length()) {
                throw new IllegalArgumentException("数字未结束");
            }
            if (text.charAt(pos) == '0') {
                pos++;
            } else if (text.charAt(pos) >= '1' && text.charAt(pos) <= '9') {
                pos++;
                while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') {
                    pos++;
                }
            } else {
                throw new IllegalArgumentException("位置 " + pos + " 数字格式非法");
            }
            if (pos < text.length() && text.charAt(pos) == '.') {
                pos++;
                int digitsStart = pos;
                while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') {
                    pos++;
                }
                if (pos == digitsStart) {
                    throw new IllegalArgumentException("位置 " + pos + " 小数点后缺少数字");
                }
            }
            if (pos < text.length() && (text.charAt(pos) == 'e' || text.charAt(pos) == 'E')) {
                pos++;
                if (pos < text.length() && (text.charAt(pos) == '+' || text.charAt(pos) == '-')) {
                    pos++;
                }
                int digitsStart = pos;
                while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') {
                    pos++;
                }
                if (pos == digitsStart) {
                    throw new IllegalArgumentException("指数部分缺少数字");
                }
            }
            if (pos == start) {
                throw new IllegalArgumentException("数字为空");
            }
        }
    }
}
