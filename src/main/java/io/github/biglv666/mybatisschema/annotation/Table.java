package io.github.biglv666.mybatisschema.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注在实体类上，表示该类由 starter 管理表结构。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Table {

    /** 表名。留空时按类名转蛇形，例如 UserOrder -> user_order。 */
    String name() default "";

    /** 表注释（中文优先）。 */
    String comment() default "";

    /** 存储引擎，仅 MySQL 生效。默认 InnoDB。 */
    String engine() default "InnoDB";

    /** 字符集，仅 MySQL 生效。默认 utf8mb4。 */
    String charset() default "utf8mb4";

    /** 字符集排序规则，可选。例如 utf8mb4_general_ci。 */
    String collate() default "";
}
