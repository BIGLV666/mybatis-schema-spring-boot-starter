package io.github.biglv666.mybatisschema.dialect;

import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.ForeignKeyModel;
import io.github.biglv666.mybatisschema.metadata.IndexModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.util.ArrayList;
import java.util.List;

/**
 * MySQL 8 方言实现：反引号标识符、反斜杠 + 单引号转义、InnoDB/utf8mb4 表选项、
 * 布尔类型渲染为 {@code TINYINT(1)}。
 */
public class MySqlDialect implements SqlDialect {

    public MySqlDialect() {
    }

    @Override
    public String name() {
        return "mysql";
    }

    @Override
    public boolean isMySql() {
        return true;
    }

    @Override
    public boolean isH2() {
        return false;
    }

    @Override
    public String quoteIdentifier(String identifier) {
        if (identifier == null) {
            return "``";
        }
        return "`" + identifier.replace("`", "``") + "`";
    }

    @Override
    public String escapeStringLiteral(String value) {
        if (value == null) {
            return "";
        }
        // MySQL 默认模式下反斜杠是转义符；单引号使用标准的双写转义，兼容 NO_BACKSLASH_ESCAPES 关闭时的常规 SQL。
        return value.replace("\\", "\\\\").replace("'", "''");
    }

    @Override
    public String parameterPlaceholder(ColumnModel column) {
        return "?";
    }

    @Override
    public String createHistoryTableSql(String historyTableName) {
        String table = quoteIdentifier(historyTableName);
        return "CREATE TABLE IF NOT EXISTS " + table + " (\n"
                + "    `installed_rank` INT NOT NULL AUTO_INCREMENT COMMENT '执行序号',\n"
                + "    `type` VARCHAR(16) NOT NULL COMMENT 'SCHEMA / DATA',\n"
                + "    `version` INT NOT NULL COMMENT '版本号',\n"
                + "    `description` VARCHAR(255) NOT NULL COMMENT '描述',\n"
                + "    `script` VARCHAR(512) NOT NULL COMMENT '脚本文件或变更来源',\n"
                + "    `checksum` VARCHAR(64) NULL COMMENT 'SHA-256 校验和',\n"
                + "    `installed_on` DATETIME(3) NOT NULL COMMENT '执行时间',\n"
                + "    `execution_time_ms` BIGINT NOT NULL COMMENT '耗时（毫秒）',\n"
                + "    `success` TINYINT(1) NOT NULL COMMENT '是否成功',\n"
                + "    `error_message` VARCHAR(2000) NULL COMMENT '失败原因',\n"
                + "    PRIMARY KEY (`installed_rank`),\n"
                + "    UNIQUE KEY `uk_type_version` (`type`, `version`)\n"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='mybatis-schema 历史记录';";
    }

    @Override
    public String renderCreateTable(TableModel table) {
        StringBuilder sb = new StringBuilder();
        sb.append("CREATE TABLE ").append(quoteIdentifier(table.getTableName())).append(" (\n");
        List<String> lines = new ArrayList<>();
        for (ColumnModel column : table.getColumns()) {
            lines.add("    " + renderColumnDefinition(column));
        }
        List<ColumnModel> primaryKey = table.getPrimaryKeyColumns();
        if (!primaryKey.isEmpty()) {
            lines.add("    PRIMARY KEY (" + columnNames(primaryKey) + ")");
        }
        for (IndexModel index : table.getIndexes()) {
            lines.add("    " + (index.isUnique() ? "UNIQUE KEY " : "KEY ")
                    + quoteIdentifier(index.getName()) + " (" + indexColumnNames(index) + ")");
        }
        sb.append(String.join(",\n", lines));
        sb.append("\n)").append(renderTableOptions(table)).append(renderTableCommentSuffix(table)).append(';');
        return sb.toString();
    }

    @Override
    public String renderAddColumn(TableModel table, ColumnModel column) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName())
                + " ADD COLUMN " + renderColumnDefinition(column) + ";";
    }

    @Override
    public String renderModifyColumn(TableModel table, ColumnModel column) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName())
                + " MODIFY COLUMN " + renderColumnDefinition(column) + ";";
    }

    @Override
    public String renderDropColumn(TableModel table, String columnName) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName())
                + " DROP COLUMN " + quoteIdentifier(columnName) + ";";
    }

    @Override
    public String renderAddIndex(TableModel table, IndexModel index) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName())
                + " ADD " + (index.isUnique() ? "UNIQUE " : "") + "INDEX "
                + quoteIdentifier(index.getName()) + " (" + indexColumnNames(index) + ");";
    }

    @Override
    public String renderDropIndex(TableModel table, String indexName) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName())
                + " DROP INDEX " + quoteIdentifier(indexName) + ";";
    }

    @Override
    public String renderAddForeignKey(TableModel table, ForeignKeyModel foreignKey) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName())
                + " ADD CONSTRAINT " + quoteIdentifier(foreignKey.getName())
                + " FOREIGN KEY (" + quoteIdentifier(foreignKey.getColumn().getColumnName()) + ")"
                + " REFERENCES " + quoteIdentifier(foreignKey.getTargetTable().getTableName())
                + " (" + quoteIdentifier(foreignKey.getTargetColumn().getColumnName()) + ")"
                + " ON DELETE " + renderReferentialAction(foreignKey.getOnDelete())
                + " ON UPDATE " + renderReferentialAction(foreignKey.getOnUpdate()) + ";";
    }

    @Override
    public String renderDropForeignKey(TableModel table, String foreignKeyName) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName())
                + " DROP FOREIGN KEY " + quoteIdentifier(foreignKeyName) + ";";
    }

    @Override
    public String renderDropPrimaryKey(TableModel table, String existingConstraintName) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName()) + " DROP PRIMARY KEY;";
    }

    @Override
    public String renderAddPrimaryKey(TableModel table, List<ColumnModel> columns) {
        return "ALTER TABLE " + quoteIdentifier(table.getTableName())
                + " ADD PRIMARY KEY (" + columnNames(columns) + ");";
    }

    @Override
    public String renderDropTable(String tableName) {
        return "DROP TABLE " + quoteIdentifier(tableName) + ";";
    }

    @Override
    public String renderTableOptions(TableModel table) {
        StringBuilder sb = new StringBuilder();
        sb.append(" ENGINE=").append(table.getEngine());
        sb.append(" DEFAULT CHARSET=").append(table.getCharset());
        if (table.getCollate() != null && !table.getCollate().isEmpty()) {
            sb.append(" COLLATE=").append(table.getCollate());
        }
        return sb.toString();
    }

    @Override
    public SqlType normalizeModelType(SqlType modelType) {
        return modelType;
    }

    @Override
    public SqlType normalizeDbType(SqlType dbType) {
        return dbType;
    }

    @Override
    public boolean referentialActionsEqual(ReferentialAction modelAction, ReferentialAction dbAction) {
        return modelAction == dbAction;
    }

    private String columnNames(List<ColumnModel> columns) {
        List<String> names = new ArrayList<>(columns.size());
        for (ColumnModel column : columns) {
            names.add(quoteIdentifier(column.getColumnName()));
        }
        return String.join(", ", names);
    }

    private String indexColumnNames(IndexModel index) {
        List<String> names = new ArrayList<>(index.getColumns().size());
        for (ColumnModel column : index.getColumns()) {
            names.add(quoteIdentifier(column.getColumnName()));
        }
        return String.join(", ", names);
    }
}
