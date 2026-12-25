package io.github.biglv666.mybatisschema.db;

import java.util.List;
import java.util.Map;

/**
 * 从数据库读取到的表结构。
 */
public class DbTable {

    private final String name;
    private final String comment;
    private final String engine;
    private final String charset;
    private final String collate;
    private final Map<String, DbColumn> columns;
    private final Map<String, DbIndex> indexes;
    private final Map<String, DbForeignKey> foreignKeys;
    private final List<String> primaryKeyColumns;
    private final String primaryKeyConstraintName;

    public DbTable(String name,
                   String comment,
                   String engine,
                   String charset,
                   String collate,
                   Map<String, DbColumn> columns,
                   Map<String, DbIndex> indexes,
                   Map<String, DbForeignKey> foreignKeys,
                   List<String> primaryKeyColumns,
                   String primaryKeyConstraintName) {
        this.name = name;
        this.comment = comment == null ? "" : comment;
        this.engine = engine == null ? "" : engine;
        this.charset = charset == null ? "" : charset;
        this.collate = collate == null ? "" : collate;
        this.columns = Map.copyOf(columns);
        this.indexes = Map.copyOf(indexes);
        this.foreignKeys = Map.copyOf(foreignKeys);
        this.primaryKeyColumns = primaryKeyColumns == null ? List.of() : List.copyOf(primaryKeyColumns);
        this.primaryKeyConstraintName = primaryKeyConstraintName;
    }

    public String getName() {
        return name;
    }

    public String getComment() {
        return comment;
    }

    public String getEngine() {
        return engine;
    }

    public String getCharset() {
        return charset;
    }

    public String getCollate() {
        return collate;
    }

    public Map<String, DbColumn> getColumns() {
        return columns;
    }

    public DbColumn getColumn(String columnName) {
        return columns.get(columnName);
    }

    public Map<String, DbIndex> getIndexes() {
        return indexes;
    }

    public DbIndex getIndex(String indexName) {
        return indexes.get(indexName);
    }

    public Map<String, DbForeignKey> getForeignKeys() {
        return foreignKeys;
    }

    public DbForeignKey getForeignKey(String fkName) {
        return foreignKeys.get(fkName);
    }

    public List<String> getPrimaryKeyColumns() {
        return primaryKeyColumns;
    }

    public String getPrimaryKeyConstraintName() {
        return primaryKeyConstraintName;
    }
}
