package io.github.biglv666.mybatisschema.data;

import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import io.github.biglv666.mybatisschema.script.Checksum;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 生成参数化批量 INSERT 语句，并计算与 batch-size、数据库和运行时间无关的内容校验和。
 *
 * <p>只生成 {@code INSERT INTO ... VALUES (...)}，不生成 UPDATE / ON DUPLICATE KEY / IGNORE。
 * 所有非 DEFAULT 单元格均使用参数占位符绑定，DEFAULT 单元格渲染为 SQL {@code DEFAULT} 关键字。</p>
 */
public class InsertSqlBuilder {

    private final SqlDialect dialect;

    public InsertSqlBuilder(SqlDialect dialect) {
        this.dialect = Objects.requireNonNull(dialect, "dialect 不能为空");
    }

    /**
     * 单条批量 INSERT 语句及其参数。
     */
    public static final class InsertBatch {
        private final String sql;
        private final List<Object> parameters;
        private final int rowCount;
        private final int startRowIndex;

        public InsertBatch(String sql, List<Object> parameters, int rowCount, int startRowIndex) {
            this.sql = sql;
            this.parameters = Collections.unmodifiableList(new ArrayList<>(parameters));
            this.rowCount = rowCount;
            this.startRowIndex = startRowIndex;
        }

        public String getSql() {
            return sql;
        }

        /** 参数值，顺序与 SQL 中占位符一致；null 元素表示绑定 SQL NULL。 */
        public List<Object> getParameters() {
            return parameters;
        }

        public int getRowCount() {
            return rowCount;
        }

        /** 该批第一行在版本数据中的 0 基下标。 */
        public int getStartRowIndex() {
            return startRowIndex;
        }
    }

    public List<InsertBatch> build(ValidatedRows validated, int batchSize) {
        return build(validated.getTable(), validated.getColumns(), validated.getRows(), batchSize);
    }

    public List<InsertBatch> build(TableModel table,
                                   List<ColumnModel> columns,
                                   List<List<RowValue>> rows,
                                   int batchSize) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batch-size 必须为正整数，当前为：" + batchSize);
        }
        if (table == null || table.getTableName() == null || table.getTableName().isEmpty()) {
            throw new IllegalArgumentException("表名不能为空，无法生成 INSERT");
        }
        List<ColumnModel> cols = columns == null ? List.of() : columns;
        List<List<RowValue>> allRows = rows == null ? List.of() : rows;
        if (allRows.isEmpty()) {
            return List.of();
        }
        for (int i = 0; i < allRows.size(); i++) {
            List<RowValue> row = allRows.get(i);
            if (row == null || row.size() != cols.size()) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 行列数("
                        + (row == null ? 0 : row.size()) + ")与插入列数(" + cols.size() + ")不一致");
            }
        }
        String tableSql = dialect.quoteIdentifier(table.getTableName());
        StringBuilder columnSql = new StringBuilder();
        for (int i = 0; i < cols.size(); i++) {
            if (i > 0) {
                columnSql.append(", ");
            }
            columnSql.append(dialect.quoteIdentifier(cols.get(i).getColumnName()));
        }
        List<InsertBatch> batches = new ArrayList<>();
        for (int start = 0; start < allRows.size(); start += batchSize) {
            int end = Math.min(start + batchSize, allRows.size());
            List<Object> parameters = new ArrayList<>();
            StringBuilder sql = new StringBuilder();
            sql.append("INSERT INTO ").append(tableSql).append(" (").append(columnSql).append(") VALUES ");
            for (int rowIndex = start; rowIndex < end; rowIndex++) {
                if (rowIndex > start) {
                    sql.append(", ");
                }
                List<RowValue> row = allRows.get(rowIndex);
                sql.append('(');
                for (int colIndex = 0; colIndex < cols.size(); colIndex++) {
                    if (colIndex > 0) {
                        sql.append(", ");
                    }
                    RowValue cell = row.get(colIndex);
                    if (cell == null) {
                        cell = RowValue.nullValue();
                    }
                    if (cell.isDefault()) {
                        sql.append("DEFAULT");
                    } else {
                        sql.append(dialect.parameterPlaceholder(cols.get(colIndex)));
                        parameters.add(cell.isNull() ? null : cell.getValue());
                    }
                }
                sql.append(')');
            }
            batches.add(new InsertBatch(sql.toString(), parameters, end - start, start));
        }
        return batches;
    }

    /**
     * 计算校验和：规范化「表名 + 插入列清单 + 每行 VALUES 模板（含 DEFAULT 标记）+ 类型化参数值」后做 SHA-256。
     *
     * <p>逐行生成，不包含分块方式，因此与 batch-size、数据库方言、运行时间无关。</p>
     */
    public static String checksum(ValidatedRows validated) {
        return checksum(validated.getTable(), validated.getColumns(), validated.getRows());
    }

    public static String checksum(TableModel table,
                                  List<ColumnModel> columns,
                                  List<List<RowValue>> rows) {
        if (table == null) {
            throw new IllegalArgumentException("table 不能为空");
        }
        List<ColumnModel> cols = columns == null ? List.of() : columns;
        List<List<RowValue>> allRows = rows == null ? List.of() : rows;
        StringBuilder sb = new StringBuilder();
        appendField(sb, "TABLE", table.getTableName());
        appendField(sb, "COLUMNS", String.valueOf(cols.size()));
        for (ColumnModel column : cols) {
            appendField(sb, "COLUMN", column.getColumnName());
        }
        appendField(sb, "ROWS", String.valueOf(allRows.size()));
        for (int rowIndex = 0; rowIndex < allRows.size(); rowIndex++) {
            List<RowValue> row = allRows.get(rowIndex);
            if (row == null || row.size() != cols.size()) {
                throw new IllegalArgumentException("第 " + (rowIndex + 1) + " 行列数与插入列数不一致，无法计算校验和");
            }
            StringBuilder template = new StringBuilder();
            for (int colIndex = 0; colIndex < cols.size(); colIndex++) {
                if (colIndex > 0) {
                    template.append(',');
                }
                RowValue cell = row.get(colIndex);
                if (cell != null && cell.isDefault()) {
                    template.append("DEFAULT");
                } else {
                    template.append('?');
                }
            }
            appendField(sb, "ROW", template.toString());
            for (RowValue cell : row) {
                if (cell != null && cell.isDefault()) {
                    continue;
                }
                Object value = cell == null || cell.isNull() ? null : cell.getValue();
                appendField(sb, "PARAM", DataValueConverter.checksumCanonical(value));
            }
        }
        return Checksum.sha256(sb.toString());
    }

    private static void appendField(StringBuilder sb, String tag, String value) {
        sb.append(tag).append('|').append(value.length()).append(':').append(value).append('\n');
    }
}
