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
 * H2（MySQL 兼容模式）方言实现。DDL 保持 MySQL 风格以便在 H2 的 MODE=MySQL 下直接执行，
 * 但省略 ENGINE / CHARSET / COLLATE 等 H2 无意义选项；布尔渲染为 {@code BOOLEAN}。
 */
public class H2Dialect implements SqlDialect {

    public H2Dialect() {
    }

    @Override
    public String name() {
        return "h2";
    }

    @Override
    public boolean isMySql() {
        return false;
    }

    @Override
    public boolean isH2() {
        return true;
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
        // H2 在 MySQL 模式下不把反斜杠作为字符串转义符，只需双写单引号。
        return value.replace("'", "''");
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
                + ") COMMENT='mybatis-schema 历史记录';";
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
        String prefix = "ALTER TABLE " + quoteIdentifier(table.getTableName()) + " DROP ";
        if (existingConstraintName != null && !existingConstraintName.isBlank()) {
            // H2 的约束名由系统生成（如 CONSTRAINT_C），且 MySQL 模式的反引号会被 DATABASE_TO_LOWER 小写化，
            // 这里使用双引号保留原始大小写。
            return prefix + "CONSTRAINT \"" + existingConstraintName.replace("\"", "\"\"") + "\";";
        }
        return prefix + "PRIMARY KEY;";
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
    public String renderBooleanType() {
        return "BOOLEAN";
    }

    @Override
    public String renderBooleanDefault(boolean value) {
        return value ? "TRUE" : "FALSE";
    }

    @Override
    public SqlType normalizeModelType(SqlType modelType) {
        if (modelType == null) {
            return null;
        }
        switch (modelType) {
            case FLOAT:
            case DOUBLE:
                return SqlType.DOUBLE;
            case TIMESTAMP:
            case DATETIME:
                return SqlType.DATETIME;
            case TEXT:
            case MEDIUMTEXT:
            case LONGTEXT:
                return SqlType.TEXT;
            default:
                return modelType;
        }
    }

    @Override
    public SqlType normalizeDbType(SqlType dbType) {
        return normalizeModelType(dbType);
    }

    @Override
    public boolean referentialActionsEqual(ReferentialAction modelAction, ReferentialAction dbAction) {
        ReferentialAction left = normalizeAction(modelAction);
        ReferentialAction right = normalizeAction(dbAction);
        return left == right;
    }

    /** H2 把 NO ACTION 报成 RESTRICT，比较前统一归一化。 */
    private ReferentialAction normalizeAction(ReferentialAction action) {
        if (action == ReferentialAction.NO_ACTION || action == ReferentialAction.RESTRICT) {
            return ReferentialAction.RESTRICT;
        }
        return action;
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
