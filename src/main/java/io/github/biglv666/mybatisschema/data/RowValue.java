package io.github.biglv666.mybatisschema.data;

import java.util.Objects;

/**
 * 校验并转换后的单元格值。
 *
 * <p>区分三种语义：具体值、SQL NULL、以及使用列默认值（SQL {@code DEFAULT} 关键字）。</p>
 */
public final class RowValue {

    /** 单元格值类别。 */
    public enum Kind {
        /** 具体参数值，可能为 null 时表示 SQL NULL 参数。 */
        VALUE,
        /** 显式绑定 SQL NULL。 */
        NULL,
        /** 生成 SQL DEFAULT 关键字，不绑定参数。 */
        DEFAULT
    }

    private static final RowValue NULL_VALUE = new RowValue(Kind.NULL, null);
    private static final RowValue DEFAULT_VALUE = new RowValue(Kind.DEFAULT, null);

    private final Kind kind;
    private final Object value;

    private RowValue(Kind kind, Object value) {
        this.kind = kind;
        this.value = value;
    }

    /** 返回 SQL NULL 单元格。 */
    public static RowValue nullValue() {
        return NULL_VALUE;
    }

    /** 返回 SQL DEFAULT 单元格（不绑定参数）。 */
    public static RowValue defaultValue() {
        return DEFAULT_VALUE;
    }

    /** 构造具体值单元格；值为 null 时等价于 {@link #nullValue()}。 */
    public static RowValue of(Object value) {
        return value == null ? NULL_VALUE : new RowValue(Kind.VALUE, value);
    }

    public Kind getKind() {
        return kind;
    }

    /** 具体值；NULL/DEFAULT 单元格返回 null。 */
    public Object getValue() {
        return value;
    }

    public boolean isNull() {
        return kind == Kind.NULL;
    }

    public boolean isDefault() {
        return kind == Kind.DEFAULT;
    }

    public boolean isValue() {
        return kind == Kind.VALUE;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RowValue)) {
            return false;
        }
        RowValue other = (RowValue) o;
        return kind == other.kind && Objects.equals(value, other.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, value);
    }

    @Override
    public String toString() {
        switch (kind) {
            case NULL:
                return "NULL";
            case DEFAULT:
                return "DEFAULT";
            default:
                return String.valueOf(value);
        }
    }
}
