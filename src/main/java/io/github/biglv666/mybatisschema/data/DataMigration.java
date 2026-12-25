package io.github.biglv666.mybatisschema.data;

import java.util.List;

/**
 * 代码式数据变更。
 *
 * @param <T> 返回的实体类型，必须是受管实体（标有 @Table 或 JPA @Entity/@Table）
 */
public interface DataMigration<T> {

    /** 变更版本号，全局唯一（与 @SeedData 共用命名空间），从 1 开始递增。 */
    int version();

    /** 变更描述，用于日志和 history 表，不能为空。 */
    String description();

    /** 返回本次要插入的数据。只做数据构建，不要在这里操作数据库。 */
    List<T> data();
}
