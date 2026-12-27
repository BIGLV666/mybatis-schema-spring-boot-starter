package io.github.biglv666.mybatisschema.annotation;

import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注在实体字段上，声明该字段映射的数据库列。
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Column {

    /** 列名。留空时按字段名转蛇形，例如 tenantId -> tenant_id。 */
    String name() default "";

    /** 列类型。默认 AUTO，根据 Java 字段类型自动推断。 */
    SqlType type() default SqlType.AUTO;

    /** 字符串/二进制长度。VARCHAR 默认 255，CHAR 默认 1；其他类型不允许设置。 */
    int length() default 0;

    /** DECIMAL 精度。默认 10。 */
    int precision() default 0;

    /** DECIMAL 小数位。默认 2（precision 显式指定而未指定 scale 时默认为 0）。 */
    int scale() default 0;

    /** 是否允许为 NULL，默认 true。主键列会自动归一化为非空。 */
    boolean nullable() default true;

    /** 是否为主键，默认 false。 */
    boolean primaryKey() default false;

    /** 是否自增，默认 false。仅允许单个整数主键列使用。 */
    boolean autoIncrement() default false;

    /** 默认值字面量，例如 "0" / "abc" / "2026-01-01"。字符串内容会按列类型校验并安全转义。 */
    String defaultValue() default "";

    /** 默认值表达式，适合 CURRENT_TIMESTAMP 等；与 defaultValue 互斥。 */
    DefaultExpression defaultValueExpression() default DefaultExpression.NONE;

    /**
     * 生成列表达式（MySQL {@code GENERATED ALWAYS AS (expr)} 中括号内的内容）。
     * 非空时该列为数据库生成列：不允许同时设置默认值、主键或自增，也不会参与数据变更 INSERT。
     */
    String generatedExpression() default "";

    /** 生成列存储方式：true=STORED，false=VIRTUAL；仅在 generatedExpression 非空时生效。 */
    boolean stored() default true;

    /**
     * 时间类型（DATETIME / TIMESTAMP / TIME）的小数秒精度（0..6）。
     * 为 0 时不带括号；例如 3 生成 {@code DATETIME(3)}。其他列类型不允许设置。
     */
    int fractionalSeconds() default 0;

    /** 列注释（中文优先）。 */
    String comment() default "";
}
