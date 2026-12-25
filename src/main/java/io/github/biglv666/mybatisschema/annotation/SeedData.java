package io.github.biglv666.mybatisschema.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注在 @Bean 方法上，声明式地提供一批数据初始化/新增变更。
 * 方法返回 List&lt;T&gt;、Collection&lt;T&gt; 或 T[]，T 必须是受管实体。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface SeedData {

    /** 变更版本号，全局唯一（与 DataMigration 共用命名空间）。 */
    int version();

    /** 变更描述。 */
    String description();
}
