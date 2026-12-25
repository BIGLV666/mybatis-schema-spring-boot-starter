package io.github.biglv666.mybatisschema.db;

import java.util.List;

/**
 * 从数据库读取到的索引结构（不含主键索引）。
 */
public class DbIndex {

    private final String name;
    private final List<String> columns;
    private final boolean unique;

    public DbIndex(String name, List<String> columns, boolean unique) {
        this.name = name;
        this.columns = List.copyOf(columns);
        this.unique = unique;
    }

    public String getName() {
        return name;
    }

    public List<String> getColumns() {
        return columns;
    }

    public boolean isUnique() {
        return unique;
    }
}
