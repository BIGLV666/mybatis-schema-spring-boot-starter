package io.github.biglv666.mybatisschema.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注在实体类上，声明复合索引或复合唯一索引；可重复标注。
 * columns 同时兼容 Java 字段名（驼峰）与数据库列名（蛇形）。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(TableIndexes.class)
public @interface TableIndex {

    /** 组成索引的字段/列名，按顺序排列。 */
    String[] columns();

    /** 是否唯一索引，默认 false。 */
    boolean unique() default false;

    /** 索引名。留空时自动生成 idx_{表名}_{列名...} 或 uk_{表名}_{列名...}。 */
    String name() default "";
}
