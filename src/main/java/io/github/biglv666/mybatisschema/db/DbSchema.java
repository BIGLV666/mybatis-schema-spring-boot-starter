package io.github.biglv666.mybatisschema.db;

import java.util.Map;
import java.util.Set;

/**
 * 数据库当前结构读取结果：仅包含受管实体的表结构，以及当前 schema 中其他表名（供破坏性删除使用）。
 */
public class DbSchema {

    private final Map<String, DbTable> tables;
    private final Set<String> otherTables;

    public DbSchema(Map<String, DbTable> tables, Set<String> otherTables) {
        this.tables = Map.copyOf(tables);
        this.otherTables = Set.copyOf(otherTables);
    }

    /** 受管实体对应的、数据库中真实存在的表，key 为表名。 */
    public Map<String, DbTable> getTables() {
        return tables;
    }

    public DbTable getTable(String tableName) {
        return tables.get(tableName);
    }

    /** 当前数据库中不属于受管实体的其他表名。 */
    public Set<String> getOtherTables() {
        return otherTables;
    }
}
