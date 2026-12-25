package io.github.biglv666.mybatisschema.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注在实体字段上，表示该字段不映射数据库列。
 * 同时支持 JPA 的 @Transient 与 Java transient 关键字。
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Transient {
}
