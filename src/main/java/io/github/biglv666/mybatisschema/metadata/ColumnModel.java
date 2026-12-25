package io.github.biglv666.mybatisschema.metadata;

import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.lang.reflect.Field;

/**
 * 列元模型（已完成类型推断与属性归一化）。
 */
public class ColumnModel {

    private final Field field;
    private final String fieldName;
    private final String columnName;
    private final Class<?> javaType;
    private final SqlType sqlType;
    private final int length;
    private final int precision;
    private final int scale;
    private final boolean nullable;
    private final boolean primaryKey;
    private final boolean autoIncrement;
    private final String defaultValue;
    private final DefaultExpression defaultValueExpression;
    private final String comment;
    private final boolean enumType;

    public ColumnModel(Field field,
                       String fieldName,
                       String columnName,
                       Class<?> javaType,
                       SqlType sqlType,
                       int length,
                       int precision,
                       int scale,
                       boolean nullable,
                       boolean primaryKey,
                       boolean autoIncrement,
                       String defaultValue,
                       DefaultExpression defaultValueExpression,
                       String comment) {
        this.field = field;
        this.fieldName = fieldName;
        this.columnName = columnName;
        this.javaType = javaType;
        this.sqlType = sqlType;
        this.length = length;
        this.precision = precision;
        this.scale = scale;
        this.nullable = nullable;
        this.primaryKey = primaryKey;
        this.autoIncrement = autoIncrement;
        this.defaultValue = defaultValue;
        this.defaultValueExpression = defaultValueExpression == null ? DefaultExpression.NONE : defaultValueExpression;
        this.comment = comment == null ? "" : comment;
        this.enumType = javaType != null && javaType.isEnum();
    }

    public Field getField() {
        return field;
    }

    public String getFieldName() {
        return fieldName;
    }

    public String getColumnName() {
        return columnName;
    }

    public Class<?> getJavaType() {
        return javaType;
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

    public boolean isPrimaryKey() {
        return primaryKey;
    }

    public boolean isAutoIncrement() {
        return autoIncrement;
    }

    /** 默认值字面量；无默认值时为 null。 */
    public String getDefaultValue() {
        return defaultValue;
    }

    public DefaultExpression getDefaultValueExpression() {
        return defaultValueExpression;
    }

    public String getComment() {
        return comment;
    }

    public boolean isEnumType() {
        return enumType;
    }

    public boolean hasDefaultValue() {
        return defaultValue != null;
    }

    public boolean hasDefaultExpression() {
        return defaultValueExpression != null && defaultValueExpression != DefaultExpression.NONE;
    }

    public boolean hasAnyDefault() {
        return hasDefaultValue() || hasDefaultExpression();
    }

    /** 是否允许建立普通/唯一索引。BLOB/TEXT/JSON 不允许。 */
    public boolean isIndexable() {
        switch (sqlType) {
            case TEXT:
            case MEDIUMTEXT:
            case LONGTEXT:
            case BLOB:
            case JSON:
                return false;
            default:
                return true;
        }
    }

    /** 读取实体实例上该字段的值。 */
    public Object readValue(Object instance) throws IllegalAccessException {
        if (field == null) {
            throw new IllegalAccessException("字段元数据缺失");
        }
        if (!field.canAccess(instance)) {
            field.setAccessible(true);
        }
        return field.get(instance);
    }

    @Override
    public String toString() {
        return columnName;
    }
}
