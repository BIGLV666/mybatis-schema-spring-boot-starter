package io.github.biglv666.mybatisschema.db;

import io.github.biglv666.mybatisschema.enums.ReferentialAction;

/**
 * 从数据库读取到的单列外键结构。
 */
public class DbForeignKey {

    private final String name;
    private final String column;
    private final String referencedTable;
    private final String referencedColumn;
    private final ReferentialAction onDelete;
    private final ReferentialAction onUpdate;

    public DbForeignKey(String name,
                        String column,
                        String referencedTable,
                        String referencedColumn,
                        ReferentialAction onDelete,
                        ReferentialAction onUpdate) {
        this.name = name;
        this.column = column;
        this.referencedTable = referencedTable;
        this.referencedColumn = referencedColumn;
        this.onDelete = onDelete;
        this.onUpdate = onUpdate;
    }

    public String getName() {
        return name;
    }

    public String getColumn() {
        return column;
    }

    public String getReferencedTable() {
        return referencedTable;
    }

    public String getReferencedColumn() {
        return referencedColumn;
    }

    public ReferentialAction getOnDelete() {
        return onDelete;
    }

    public ReferentialAction getOnUpdate() {
        return onUpdate;
    }
}
