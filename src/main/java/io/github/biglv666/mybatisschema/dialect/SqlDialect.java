package io.github.biglv666.mybatisschema.dialect;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.ForeignKeyModel;
import io.github.biglv666.mybatisschema.metadata.IndexModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.util.List;

/**
 * SQL 方言抽象。v1 支持 MySQL 8（生产目标）与 H2 MySQL 兼容模式（测试）。
 */
public interface SqlDialect {

    /** 方言标识：mysql / h2。 */
    String name();

    boolean isMySql();

    boolean isH2();

    /** 标识符加引号（MySQL 使用反引号，H2 使用反引号/双引号均可）。 */
    String quoteIdentifier(String identifier);

    /** 转义字符串字面量内容（不包含两侧单引号）。 */
    String escapeStringLiteral(String value);

    /** 生成带单引号的字符串字面量。 */
    default String stringLiteral(String value) {
        return "'" + escapeStringLiteral(value) + "'";
    }

    /** 参数占位符（通常为 ?）。 */
    String parameterPlaceholder(ColumnModel column);

    /** 创建 history 表的 SQL；historyTableName 为未加引号的表名。 */
    String createHistoryTableSql(String historyTableName);

    /** 渲染 CREATE TABLE 语句（包含列、主键、索引、注释；不含外键）。 */
    String renderCreateTable(TableModel table);

    String renderAddColumn(TableModel table, ColumnModel column);

    String renderModifyColumn(TableModel table, ColumnModel column);

    String renderDropColumn(TableModel table, String columnName);

    String renderAddIndex(TableModel table, IndexModel index);

    String renderDropIndex(TableModel table, String indexName);

    String renderAddForeignKey(TableModel table, ForeignKeyModel foreignKey);

    String renderDropForeignKey(TableModel table, String foreignKeyName);

    /** 删除主键；H2 需要现有主键约束名，MySQL 忽略该参数。 */
    String renderDropPrimaryKey(TableModel table, String existingConstraintName);

    String renderAddPrimaryKey(TableModel table, List<ColumnModel> columns);

    String renderDropTable(String tableName);

    /** 比较前统一模型侧类型（H2 会把 TIMESTAMP/MEDIUMTEXT 等归一化）。 */
    SqlType normalizeModelType(SqlType modelType);

    /** 比较前统一数据库侧类型。 */
    SqlType normalizeDbType(SqlType dbType);

    /** 比较外键动作是否等价（H2 下 RESTRICT 与 NO ACTION 等价）。 */
    boolean referentialActionsEqual(ReferentialAction modelAction, ReferentialAction dbAction);

    /**
     * 布尔类型 SQL 片段。MySQL 渲染为 TINYINT(1)，H2 渲染为 BOOLEAN。
     */
    default String renderBooleanType() {
        return "TINYINT(1)";
    }

    /**
     * 布尔默认值字面量。MySQL 渲染为 1/0，H2 渲染为 TRUE/FALSE。
     */
    default String renderBooleanDefault(boolean value) {
        return value ? "1" : "0";
    }

    /**
     * 表级选项（存放引擎、字符集等），置于 CREATE TABLE 右括号之后。默认无。
     */
    default String renderTableOptions(TableModel table) {
        return "";
    }

    /**
     * 表注释子句（如 {@code  COMMENT='用户表'}），注释为空时返回空字符串。
     */
    default String renderTableCommentSuffix(TableModel table) {
        String comment = table.getComment();
        if (comment == null || comment.isEmpty()) {
            return "";
        }
        return " COMMENT=" + stringLiteral(comment);
    }

    /**
     * 渲染列类型 SQL 片段（如 VARCHAR(64)、DECIMAL(10,2)）。
     */
    default String renderColumnType(ColumnModel column) {
        if (column == null) {
            return renderSqlType(null, 0, 0, 0);
        }
        if (column.getFractionalSeconds() > 0
                && (column.getSqlType() == SqlType.DATETIME
                || column.getSqlType() == SqlType.TIMESTAMP
                || column.getSqlType() == SqlType.TIME)) {
            String base;
            switch (column.getSqlType()) {
                case DATETIME:
                    base = "DATETIME";
                    break;
                case TIMESTAMP:
                    base = "TIMESTAMP";
                    break;
                default:
                    base = "TIME";
                    break;
            }
            return base + "(" + column.getFractionalSeconds() + ")";
        }
        return renderSqlType(column.getSqlType(), column.getLength(), column.getPrecision(), column.getScale());
    }

    /**
     * 渲染 SQL 类型片段。未推断完成的 AUTO 会抛出中文异常。
     */
    default String renderSqlType(SqlType sqlType, int length, int precision, int scale) {
        if (sqlType == null || sqlType == SqlType.AUTO) {
            throw new MybatisSchemaException("[SQL 生成失败] 列类型 AUTO 未完成推断，无法渲染 SQL 类型");
        }
        switch (sqlType) {
            case TINYINT:
                return "TINYINT";
            case SMALLINT:
                return "SMALLINT";
            case INT:
                return "INT";
            case BIGINT:
                return "BIGINT";
            case FLOAT:
                return "FLOAT";
            case DOUBLE:
                return "DOUBLE";
            case DECIMAL: {
                int p;
                int s;
                if (precision > 0) {
                    p = precision;
                    s = scale;
                } else {
                    p = 10;
                    s = scale > 0 ? scale : 2;
                }
                return "DECIMAL(" + p + "," + s + ")";
            }
            case BOOLEAN:
                return renderBooleanType();
            case CHAR:
                return "CHAR(" + (length > 0 ? length : 1) + ")";
            case VARCHAR:
                return "VARCHAR(" + (length > 0 ? length : 255) + ")";
            case TEXT:
                return "TEXT";
            case MEDIUMTEXT:
                return "MEDIUMTEXT";
            case LONGTEXT:
                return "LONGTEXT";
            case DATE:
                return "DATE";
            case TIME:
                return "TIME";
            case DATETIME:
                return "DATETIME";
            case TIMESTAMP:
                return "TIMESTAMP";
            case BINARY:
                return "BINARY(" + (length > 0 ? length : 1) + ")";
            case VARBINARY:
                return "VARBINARY(" + (length > 0 ? length : 255) + ")";
            case BLOB:
                return "BLOB";
            case JSON:
                return "JSON";
            default:
                throw new MybatisSchemaException("[SQL 生成失败] 不支持的列类型：" + sqlType);
        }
    }

    /**
     * 渲染默认值子句（如 {@code DEFAULT 'abc'}、{@code DEFAULT CURRENT_TIMESTAMP}）。
     * 无默认值时返回空字符串。
     */
    default String renderDefaultClause(ColumnModel column) {
        if (column.hasDefaultExpression()) {
            return "DEFAULT " + renderDefaultExpression(column.getDefaultValueExpression());
        }
        if (column.hasDefaultValue()) {
            return "DEFAULT " + renderDefaultLiteral(column.getSqlType(), column.getDefaultValue());
        }
        return "";
    }

    /**
     * 渲染默认值表达式。
     */
    default String renderDefaultExpression(DefaultExpression expression) {
        if (expression == null) {
            throw new MybatisSchemaException("[SQL 生成失败] 默认值表达式为空");
        }
        switch (expression) {
            case CURRENT_TIMESTAMP:
                return "CURRENT_TIMESTAMP";
            case CURRENT_DATE:
                return "CURRENT_DATE";
            case CURRENT_TIME:
                return "CURRENT_TIME";
            case NONE:
            default:
                throw new MybatisSchemaException("[SQL 生成失败] 不支持的默认值表达式：" + expression);
        }
    }

    /**
     * 按列类型渲染默认值字面量：数字不加引号，布尔按方言渲染，字符串/日期时间等加单引号并转义。
     */
    default String renderDefaultLiteral(SqlType sqlType, String value) {
        if (value == null) {
            throw new MybatisSchemaException("[SQL 生成失败] 默认值字面量为空");
        }
        if (sqlType == null) {
            throw new MybatisSchemaException("[SQL 生成失败] 无法渲染默认值，列类型为空");
        }
        switch (sqlType) {
            case TINYINT:
            case SMALLINT:
            case INT:
            case BIGINT:
            case FLOAT:
            case DOUBLE:
            case DECIMAL:
                return value.trim();
            case BOOLEAN: {
                String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
                if ("true".equals(normalized) || "1".equals(normalized)) {
                    return renderBooleanDefault(true);
                }
                if ("false".equals(normalized) || "0".equals(normalized)) {
                    return renderBooleanDefault(false);
                }
                throw new MybatisSchemaException(
                        "[SQL 生成失败] 布尔列默认值非法：" + value + "，仅支持 true / false / 1 / 0");
            }
            default:
                return stringLiteral(value);
        }
    }

    /**
     * 渲染外键引用动作的 SQL 文本（如 CASCADE、SET NULL、NO ACTION）。
     */
    default String renderReferentialAction(ReferentialAction action) {
        if (action == null) {
            return "RESTRICT";
        }
        switch (action) {
            case CASCADE:
                return "CASCADE";
            case RESTRICT:
                return "RESTRICT";
            case SET_NULL:
                return "SET NULL";
            case NO_ACTION:
                return "NO ACTION";
            case SET_DEFAULT:
                return "SET DEFAULT";
            default:
                throw new MybatisSchemaException("[SQL 生成失败] 不支持的外键动作：" + action);
        }
    }

    /**
     * 渲染完整列定义：{@code `col` TYPE NULL DEFAULT ... AUTO_INCREMENT COMMENT '...'}。
     */
    default String renderColumnDefinition(ColumnModel column) {
        StringBuilder sb = new StringBuilder();
        sb.append(quoteIdentifier(column.getColumnName())).append(' ');
        sb.append(renderColumnType(column));
        if (column.isGenerated()) {
            sb.append(" GENERATED ALWAYS AS (").append(column.getGeneratedExpression()).append(") ");
            sb.append(column.isStored() ? "STORED" : "VIRTUAL");
            if (!column.isNullable()) {
                sb.append(" NOT NULL");
            }
            if (column.getComment() != null && !column.getComment().isEmpty()) {
                sb.append(" COMMENT ").append(stringLiteral(column.getComment()));
            }
            return sb.toString();
        }
        sb.append(column.isNullable() ? " NULL" : " NOT NULL");
        String defaultClause = renderDefaultClause(column);
        if (!defaultClause.isEmpty()) {
            sb.append(' ').append(defaultClause);
        }
        if (column.isAutoIncrement()) {
            sb.append(" AUTO_INCREMENT");
        }
        if (column.getComment() != null && !column.getComment().isEmpty()) {
            sb.append(" COMMENT ").append(stringLiteral(column.getComment()));
        }
        return sb.toString();
    }
}
