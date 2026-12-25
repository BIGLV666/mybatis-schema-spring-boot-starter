package io.github.biglv666.mybatisschema.data;

import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 单个数据变更版本校验后的结果。
 *
 * <p>{@link #getColumns()} 为实际生成 INSERT 的列（自增列全为 null 时已省略），
 * {@link #getRows()} 与每一行一一对应，单元格与列顺序对齐。</p>
 */
public class ValidatedRows {

    private final DataChangeDefinition definition;
    private final TableModel table;
    private final List<ColumnModel> columns;
    private final List<List<RowValue>> rows;
    private final List<Boolean> rowValid;

    public ValidatedRows(DataChangeDefinition definition,
                         TableModel table,
                         List<ColumnModel> columns,
                         List<List<RowValue>> rows,
                         List<Boolean> rowValid) {
        this.definition = definition;
        this.table = table;
        this.columns = Collections.unmodifiableList(new ArrayList<>(columns));
        List<List<RowValue>> copyRows = new ArrayList<>(rows.size());
        for (List<RowValue> row : rows) {
            copyRows.add(Collections.unmodifiableList(new ArrayList<>(row)));
        }
        this.rows = Collections.unmodifiableList(copyRows);
        if (rowValid == null) {
            List<Boolean> allTrue = new ArrayList<>(rows.size());
            for (int i = 0; i < rows.size(); i++) {
                allTrue.add(Boolean.TRUE);
            }
            this.rowValid = Collections.unmodifiableList(allTrue);
        } else {
            this.rowValid = Collections.unmodifiableList(new ArrayList<>(rowValid));
        }
    }

    public DataChangeDefinition getDefinition() {
        return definition;
    }

    public TableModel getTable() {
        return table;
    }

    /** 实际插入的列（已按表列顺序排列，省略全为 null 的自增列）。 */
    public List<ColumnModel> getColumns() {
        return columns;
    }

    public List<List<RowValue>> getRows() {
        return rows;
    }

    public int getRowCount() {
        return rows.size();
    }

    public boolean isRowValid(int rowIndex) {
        return rowIndex >= 0 && rowIndex < rowValid.size() && Boolean.TRUE.equals(rowValid.get(rowIndex));
    }

    public List<Boolean> getRowValidFlags() {
        return rowValid;
    }

    /** 按列名查找插入列中的值；列被省略时返回 null。 */
    public RowValue getCell(int rowIndex, String columnName) {
        if (rowIndex < 0 || rowIndex >= rows.size()) {
            return null;
        }
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).getColumnName().equals(columnName)) {
                return rows.get(rowIndex).get(i);
            }
        }
        return null;
    }
}
