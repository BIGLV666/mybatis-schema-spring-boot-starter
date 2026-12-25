package io.github.biglv666.mybatisschema.db;

import java.util.List;

/**
 * 一项结构差异及对应的 SQL 语句与中文摘要。
 */
public class SchemaChange {

    public enum Type {
        CREATE_TABLE,
        ADD_COLUMN,
        MODIFY_COLUMN,
        DROP_COLUMN,
        ADD_INDEX,
        MODIFY_INDEX,
        DROP_INDEX,
        ADD_FOREIGN_KEY,
        MODIFY_FOREIGN_KEY,
        DROP_FOREIGN_KEY,
        ADD_PRIMARY_KEY,
        MODIFY_PRIMARY_KEY,
        DROP_PRIMARY_KEY,
        DROP_TABLE
    }

    private final Type type;
    private final String tableName;
    private final List<String> statements;
    private final String summary;

    public SchemaChange(Type type, String tableName, List<String> statements, String summary) {
        this.type = type;
        this.tableName = tableName;
        this.statements = List.copyOf(statements);
        this.summary = summary;
    }

    public Type getType() {
        return type;
    }

    public String getTableName() {
        return tableName;
    }

    public List<String> getStatements() {
        return statements;
    }

    /** 变更摘要（中文），例如 [新增列] user.email VARCHAR(128) NULL COMMENT '邮箱'。 */
    public String getSummary() {
        return summary;
    }
}
