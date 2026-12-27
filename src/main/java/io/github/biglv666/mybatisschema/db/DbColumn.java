package io.github.biglv666.mybatisschema.db;

import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;

/**
 * 从数据库读取到的列结构（已由方言归一化为可比较形式）。
 */
public class DbColumn {

    private final String name;
    private final SqlType sqlType;
    private final int length;
    private final int precision;
    private final int scale;
    private final boolean nullable;
    private final boolean autoIncrement;
    /** 默认值字面量的规范化文本；无字面量默认值时为 null。 */
    private final String defaultValue;
    private final DefaultExpression defaultExpression;
    private final String comment;
    private final String rawType;
    private final boolean generated;
    private final String generationExpression;
    private final boolean storedGenerated;

    public DbColumn(String name,
                    SqlType sqlType,
                    int length,
                    int precision,
                    int scale,
                    boolean nullable,
                    boolean autoIncrement,
                    String defaultValue,
                    DefaultExpression defaultExpression,
                    String comment,
                    String rawType) {
        this(name, sqlType, length, precision, scale, nullable, autoIncrement,
                defaultValue, defaultExpression, comment, rawType,
                false, null, false);
    }

    public DbColumn(String name,
                    SqlType sqlType,
                    int length,
                    int precision,
                    int scale,
                    boolean nullable,
                    boolean autoIncrement,
                    String defaultValue,
                    DefaultExpression defaultExpression,
                    String comment,
                    String rawType,
                    boolean generated,
                    String generationExpression,
                    boolean storedGenerated) {
        this.name = name;
        this.sqlType = sqlType;
        this.length = length;
        this.precision = precision;
        this.scale = scale;
        this.nullable = nullable;
        this.autoIncrement = autoIncrement;
        this.defaultValue = defaultValue;
        this.defaultExpression = defaultExpression == null ? DefaultExpression.NONE : defaultExpression;
        this.comment = comment == null ? "" : comment;
        this.rawType = rawType == null ? "" : rawType;
        this.generated = generated;
        this.generationExpression = generationExpression == null || generationExpression.isEmpty()
                ? null : generationExpression;
        this.storedGenerated = storedGenerated;
    }

    public String getName() {
        return name;
    }

    public SqlType getSqlType() {
        return sqlType;
    }

    public int getLength() {
        return length;
    }

    public int getPrecision() {
        return precision;
    }

    public int getScale() {
        return scale;
    }

    public boolean isNullable() {
        return nullable;
    }

    public boolean isAutoIncrement() {
        return autoIncrement;
    }

    public String getDefaultValue() {
        return defaultValue;
    }

    public DefaultExpression getDefaultExpression() {
        return defaultExpression;
    }

    public String getComment() {
        return comment;
    }

    public String getRawType() {
        return rawType;
    }

    public boolean isGenerated() {
        return generated;
    }

    public String getGenerationExpression() {
        return generationExpression;
    }

    public boolean isStoredGenerated() {
        return storedGenerated;
    }
}
