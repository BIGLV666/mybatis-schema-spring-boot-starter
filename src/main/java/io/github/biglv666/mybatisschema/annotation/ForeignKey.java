package io.github.biglv666.mybatisschema.annotation;

import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注在外键字段上，声明单列外键；默认引用目标实体的单列主键。
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ForeignKey {

    /** 目标实体类，必须在扫描范围内且由 starter 管理。 */
    Class<?> target();

    /**
     * 目标字段。同时兼容 Java 字段名（驼峰）与数据库列名（蛇形）。
     * 留空时默认引用目标实体的单列主键；目标为复合主键时必须显式指定。
     */
    String targetField() default "";

    /** 删除时动作，默认 RESTRICT。 */
    ReferentialAction onDelete() default ReferentialAction.RESTRICT;

    /** 更新时动作，默认 RESTRICT。 */
    ReferentialAction onUpdate() default ReferentialAction.RESTRICT;

    /** 外键约束名，留空时自动生成 fk_{表名}_{列名}。 */
    String name() default "";
}
