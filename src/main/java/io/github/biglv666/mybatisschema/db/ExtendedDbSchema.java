package io.github.biglv666.mybatisschema.db;

import java.util.Map;
import java.util.Set;

/**
 * 带其他表外键依赖信息的 {@link DbSchema} 扩展，供 {@link SchemaDiffer} 对额外表按引用关系排序删除。
 * 仅在同包内部由结构读取器构造使用。
 */
final class ExtendedDbSchema extends DbSchema {

    /** key 为引用方表名，value 为其引用的表名集合。 */
    private final Map<String, Set<String>> foreignKeyDependencies;

    ExtendedDbSchema(Map<String, DbTable> tables,
                     Set<String> otherTables,
                     Map<String, Set<String>> foreignKeyDependencies) {
        super(tables, otherTables);
        this.foreignKeyDependencies = foreignKeyDependencies == null ? Map.of() : Map.copyOf(foreignKeyDependencies);
    }

    Map<String, Set<String>> getForeignKeyDependencies() {
        return foreignKeyDependencies;
    }
}
