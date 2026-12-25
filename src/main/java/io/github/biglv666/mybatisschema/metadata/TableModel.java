package io.github.biglv666.mybatisschema.metadata;

import io.github.biglv666.mybatisschema.enums.SqlType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 表元模型。
 */
public class TableModel {

    private final Class<?> entityClass;
    private final String tableName;
    private final String comment;
    private final String engine;
    private final String charset;
    private final String collate;
    private final List<ColumnModel> columns;
    private final List<IndexModel> indexes;
    private final List<ForeignKeyModel> foreignKeys;
    private final Map<String, ColumnModel> columnsByFieldName;

    public TableModel(Class<?> entityClass,
                      String tableName,
                      String comment,
                      String engine,
                      String charset,
                      String collate,
                      List<ColumnModel> columns,
                      List<IndexModel> indexes,
                      List<ForeignKeyModel> foreignKeys) {
        this.entityClass = entityClass;
        this.tableName = tableName;
        this.comment = comment == null ? "" : comment;
        this.engine = engine == null || engine.isEmpty() ? "InnoDB" : engine;
        this.charset = charset == null || charset.isEmpty() ? "utf8mb4" : charset;
        this.collate = collate == null ? "" : collate;
        this.columns = Collections.unmodifiableList(new ArrayList<>(columns));
        this.indexes = Collections.unmodifiableList(new ArrayList<>(indexes));
        this.foreignKeys = Collections.unmodifiableList(new ArrayList<>(foreignKeys));
        Map<String, ColumnModel> byField = new LinkedHashMap<>();
        for (ColumnModel column : this.columns) {
            byField.put(column.getFieldName(), column);
        }
        this.columnsByFieldName = Collections.unmodifiableMap(byField);
    }

    public Class<?> getEntityClass() {
        return entityClass;
    }

    public String getTableName() {
        return tableName;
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

    public List<ColumnModel> getColumns() {
        return columns;
    }

    public List<IndexModel> getIndexes() {
        return indexes;
    }

    public List<ForeignKeyModel> getForeignKeys() {
        return foreignKeys;
    }

    public ColumnModel getColumnByFieldName(String fieldName) {
        return columnsByFieldName.get(fieldName);
    }

    public ColumnModel findColumnByName(String columnName) {
        for (ColumnModel column : columns) {
            if (column.getColumnName().equals(columnName)) {
                return column;
            }
        }
        return null;
    }

    public List<ColumnModel> getPrimaryKeyColumns() {
        List<ColumnModel> result = new ArrayList<>();
        for (ColumnModel column : columns) {
            if (column.isPrimaryKey()) {
                result.add(column);
            }
        }
        return result;
    }

    public boolean isColumnUnique(ColumnModel column) {
        for (IndexModel index : indexes) {
            if (index.isUnique() && index.getColumns().size() == 1
                    && index.getColumns().get(0).getColumnName().equals(column.getColumnName())) {
                return true;
            }
        }
        return false;
    }

    public ColumnModel getSinglePrimaryKey() {
        List<ColumnModel> pk = getPrimaryKeyColumns();
        return pk.size() == 1 ? pk.get(0) : null;
    }

    public boolean isIndexableType(SqlType sqlType) {
        return sqlType != SqlType.TEXT && sqlType != SqlType.MEDIUMTEXT && sqlType != SqlType.LONGTEXT
                && sqlType != SqlType.BLOB && sqlType != SqlType.JSON;
    }

    @Override
    public String toString() {
        return tableName;
    }
}
