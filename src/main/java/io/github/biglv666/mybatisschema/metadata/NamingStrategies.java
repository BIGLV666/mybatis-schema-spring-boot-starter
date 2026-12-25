package io.github.biglv666.mybatisschema.metadata;

import java.util.Locale;

/**
 * 命名策略与标识符校验工具（当前仅 snake_case）。
 */
public final class NamingStrategies {

    public static final String SNAKE_CASE = "snake_case";
    private static final int MAX_IDENTIFIER_LENGTH = 64;

    private NamingStrategies() {
    }

    /**
     * 将 Java 字段名/类名转为蛇形命名。例如 tenantId -> tenant_id，UserOrder -> user_order。
     * 已是蛇形或含下划线的输入保持小写下划线形式。
     */
    public static String toSnakeCase(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String step1 = input.replaceAll("([A-Z]+)([A-Z][a-z])", "$1_$2");
        String step2 = step1.replaceAll("([a-z0-9])([A-Z])", "$1_$2");
        return step2.replace('-', '_').toLowerCase(Locale.ROOT);
    }

    /**
     * 将字段引用（驼峰字段名或蛇形列名）按命名策略归一化为列名。
     */
    public static String normalizeReference(String raw) {
        if (raw == null) {
            return "";
        }
        return toSnakeCase(raw.trim());
    }

    /**
     * 校验显式标识符：字母/下划线开头，仅包含字母、数字、下划线，且不超过 64 字符。
     */
    public static boolean isValidIdentifier(String name) {
        return name != null && name.length() > 0 && name.length() <= MAX_IDENTIFIER_LENGTH
                && name.matches("^[a-zA-Z_][a-zA-Z0-9_]*$");
    }

    public static boolean isValidNameLength(String name) {
        return name != null && name.length() <= MAX_IDENTIFIER_LENGTH;
    }
}
