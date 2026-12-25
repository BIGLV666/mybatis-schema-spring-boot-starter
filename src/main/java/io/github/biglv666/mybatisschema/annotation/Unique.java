package io.github.biglv666.mybatisschema.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注在字段上，为单列创建唯一索引；不会修改列本身的 nullable。
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Unique {

    /** 唯一索引名。留空时自动生成 uk_{表名}_{列名}。 */
    String name() default "";
}
