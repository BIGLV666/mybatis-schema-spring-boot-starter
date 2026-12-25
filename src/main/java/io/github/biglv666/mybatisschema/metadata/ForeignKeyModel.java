package io.github.biglv666.mybatisschema.metadata;

import io.github.biglv666.mybatisschema.enums.ReferentialAction;

/**
 * 单列外键元模型。目标表/列可由 MetadataValidator 在跨实体校验时解析填充。
 */
public class ForeignKeyModel {

    private final ColumnModel column;
    private final String sourceFieldName;
    private final Class<?> targetEntityClass;
    private final String targetFieldRaw;
    private final ReferentialAction onDelete;
    private final ReferentialAction onUpdate;
    private String name;
    private boolean nameExplicit;
    private TableModel targetTable;
    private ColumnModel targetColumn;

    public ForeignKeyModel(ColumnModel column,
                           String sourceFieldName,
                           Class<?> targetEntityClass,
                           String targetFieldRaw,
                           ReferentialAction onDelete,
                           ReferentialAction onUpdate,
                           String explicitName) {
        this.column = column;
        this.sourceFieldName = sourceFieldName;
        this.targetEntityClass = targetEntityClass;
        this.targetFieldRaw = targetFieldRaw == null ? "" : targetFieldRaw;
        this.onDelete = onDelete == null ? ReferentialAction.RESTRICT : onDelete;
        this.onUpdate = onUpdate == null ? ReferentialAction.RESTRICT : onUpdate;
        this.name = explicitName == null || explicitName.isEmpty() ? null : explicitName;
        this.nameExplicit = explicitName != null && !explicitName.isEmpty();
        this.nameExplicit = nameExplicit;
    }

    public ColumnModel getColumn() {
        return column;
    }

    public String getSourceFieldName() {
        return sourceFieldName;
    }

    public Class<?> getTargetEntityClass() {
        return targetEntityClass;
    }

    public String getTargetFieldRaw() {
        return targetFieldRaw;
    }

    public ReferentialAction getOnDelete() {
        return onDelete;
    }

    public ReferentialAction getOnUpdate() {
        return onUpdate;
    }

    public String getName() {
        return name;
    }

    public boolean isNameExplicit() {
        return nameExplicit;
    }

    public TableModel getTargetTable() {
        return targetTable;
    }

    public ColumnModel getTargetColumn() {
        return targetColumn;
    }

    public boolean isResolved() {
        return targetTable != null && targetColumn != null && name != null;
    }

    public void resolve(String resolvedName, TableModel targetTable, ColumnModel targetColumn) {
        this.name = resolvedName;
        this.targetTable = targetTable;
        this.targetColumn = targetColumn;
    }

    @Override
    public String toString() {
        return name == null ? "fk?" : name;
    }
}
