package io.github.biglv666.mybatisschema.metadata;

import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 表元模型严格校验器：校验命名、主键/自增、索引、外键与循环依赖，
 * 并解析填充外键的目标表、目标列与最终约束名。
 * <p>所有错误收集为中文消息，不中途抛出异常。</p>
 */
public class MetadataValidator {

    private static final Set<SqlType> INTEGER_TYPES = Set.of(
            SqlType.TINYINT, SqlType.SMALLINT, SqlType.INT, SqlType.BIGINT);

    /**
     * 校验表模型列表，同时解析并填充外键模型的目标表、目标列与最终名称。
     *
     * @param tables 表模型列表
     * @return 全部错误消息；无错误返回空列表
     */
    public List<String> validate(List<TableModel> tables) {
        List<String> errors = new ArrayList<>();
        if (tables == null || tables.isEmpty()) {
            return errors;
        }
        List<TableModel> validTables = new ArrayList<>();
        Map<String, TableModel> tablesByName = new LinkedHashMap<>();
        Map<Class<?>, TableModel> tablesByClass = new LinkedHashMap<>();
        for (TableModel table : tables) {
            if (table == null) {
                continue;
            }
            validTables.add(table);
            if (table.getEntityClass() != null) {
                tablesByClass.putIfAbsent(table.getEntityClass(), table);
            }
        }
        for (TableModel table : validTables) {
            validateTableBasics(table, tablesByName, errors);
        }
        Map<String, String> foreignKeyNames = new LinkedHashMap<>();
        for (TableModel table : validTables) {
            validateForeignKeys(table, tablesByClass, foreignKeyNames, errors);
        }
        detectForeignKeyCycles(validTables, errors);
        return errors;
    }

    private void validateTableBasics(TableModel table, Map<String, TableModel> tablesByName, List<String> errors) {
        String prefix = prefix(table);
        String tableName = table.getTableName();
        validateIdentifier(tableName, prefix + "表名", "请修改 @Table(name = ...) 或类名", errors);
        if (tableName != null && !tableName.isEmpty()) {
            TableModel previous = tablesByName.putIfAbsent(tableName, table);
            if (previous != null && previous != table) {
                errors.add(prefix + "表名 '" + tableName + "' 重复（已由实体 " + entityName(previous)
                        + " 使用）；请修改 @Table(name) 确保表名唯一");
            }
        }
        validateColumns(table, prefix, errors);
        validateIndexes(table, prefix, errors);
    }

    private void validateColumns(TableModel table, String prefix, List<String> errors) {
        Map<String, ColumnModel> byNormalizedColumnName = new LinkedHashMap<>();
        Map<String, ColumnModel> byFieldName = new LinkedHashMap<>();
        List<ColumnModel> primaryKeys = table.getPrimaryKeyColumns();
        for (ColumnModel column : table.getColumns()) {
            if (column == null) {
                continue;
            }
            String columnPrefix = prefix + "字段 " + column.getFieldName() + "：";
            validateIdentifier(column.getColumnName(), columnPrefix + "列名",
                    "请修改 @Column(name = ...) 或字段名", errors);
            String normalized = NamingStrategies.normalizeReference(column.getColumnName());
            ColumnModel previousColumn = byNormalizedColumnName.putIfAbsent(normalized, column);
            if (previousColumn != null && previousColumn != column) {
                errors.add(columnPrefix + "列名与字段 " + previousColumn.getFieldName() + " 冲突：两者归一化后均为 '"
                        + normalized + "'（列名分别为 '" + previousColumn.getColumnName() + "' 与 '"
                        + column.getColumnName() + "'）；同一实体列名不能重复，请修改 @Column(name) 或重命名字段");
            }
            if (column.getFieldName() != null) {
                ColumnModel previousField = byFieldName.putIfAbsent(column.getFieldName(), column);
                if (previousField != null && previousField != column) {
                    errors.add(columnPrefix + "字段名重复（已由列 '" + previousField.getColumnName()
                            + "' 使用）；父子类或模型不允许同名字段，请重命名");
                }
            }
            if (column.isAutoIncrement()) {
                if (!column.isPrimaryKey()) {
                    errors.add(columnPrefix + "标注了 autoIncrement=true，但该列不是主键；"
                            + "自增列必须是主键列，请同时设置 primaryKey=true 或取消 autoIncrement");
                } else {
                    if (primaryKeys.size() > 1) {
                        errors.add(columnPrefix + "标注了 autoIncrement=true，但表存在复合主键（"
                                + primaryKeyNames(primaryKeys) + "）；autoIncrement 仅支持单列主键，请改为单列主键");
                    }
                    if (!INTEGER_TYPES.contains(column.getSqlType())) {
                        errors.add(columnPrefix + "标注了 autoIncrement=true，但列类型为 " + column.getSqlType()
                                + "；自增列仅支持 TINYINT/SMALLINT/INT/BIGINT 整数类型");
                    }
                    if (column.hasAnyDefault()) {
                        errors.add(columnPrefix + "是自增列，不能设置默认值（defaultValue/defaultValueExpression）；"
                                + "请移除默认值配置");
                    }
                }
            }
        }
    }

    private void validateIndexes(TableModel table, String prefix, List<String> errors) {
        Map<String, IndexModel> byName = new LinkedHashMap<>();
        Map<String, IndexModel> byColumnSet = new LinkedHashMap<>();
        for (IndexModel index : table.getIndexes()) {
            if (index == null) {
                continue;
            }
            String source = index.getSource() == null || index.getSource().isEmpty() ? "索引" : index.getSource();
            String indexPrefix = prefix + source + "：";
            String name = index.getName();
            validateIndexName(name, indexPrefix, errors);
            List<ColumnModel> columns = index.getColumns();
            if (columns == null || columns.isEmpty()) {
                errors.add(indexPrefix + "索引未包含任何列；请至少指定一个列");
                continue;
            }
            List<String> normalizedColumns = new ArrayList<>();
            Set<String> seenColumns = new LinkedHashSet<>();
            boolean columnsValid = true;
            for (ColumnModel column : columns) {
                if (column == null) {
                    errors.add(indexPrefix + "索引包含空列模型；请检查索引定义");
                    columnsValid = false;
                    continue;
                }
                if (!containsColumn(table, column)) {
                    errors.add(indexPrefix + "引用的列 '" + column.getColumnName() + "'（字段 "
                            + column.getFieldName() + "）不属于当前表；请检查索引定义");
                    columnsValid = false;
                    continue;
                }
                if (!table.isIndexableType(column.getSqlType())) {
                    errors.add(indexPrefix + "列 '" + column.getColumnName() + "' 的类型 " + column.getSqlType()
                            + " 不允许建索引（BLOB/TEXT/JSON 不支持）；请改用 VARCHAR 等可索引类型");
                    columnsValid = false;
                }
                String normalized = NamingStrategies.normalizeReference(column.getColumnName());
                if (!seenColumns.add(normalized)) {
                    errors.add(indexPrefix + "索引列重复：列 '" + column.getColumnName()
                            + "' 出现多次；请删除重复列");
                    columnsValid = false;
                }
                normalizedColumns.add(normalized);
            }
            String setKey = null;
            if (columnsValid) {
                List<String> sorted = new ArrayList<>(normalizedColumns);
                Collections.sort(sorted);
                setKey = String.join("\u0000", sorted);
                IndexModel previousSet = byColumnSet.putIfAbsent(setKey, index);
                if (previousSet != null && previousSet != index) {
                    errors.add(indexPrefix + "同一列集合重复定义（与 " + describeIndex(previousSet)
                            + " 重复，列：" + columnList(columns)
                            + "）；请删除重复的 @Index/@Unique/@TableIndex 定义");
                }
            }
            if (name != null && !name.isEmpty()) {
                IndexModel previousName = byName.putIfAbsent(name, index);
                if (previousName != null && previousName != index) {
                    String previousKey = columnSetKey(previousName);
                    if (setKey == null || !setKey.equals(previousKey)) {
                        errors.add(indexPrefix + "索引名 '" + name + "' 重复（已由 " + describeIndex(previousName)
                                + " 使用）；请显式指定不同的 name（@Index/@Unique/@TableIndex(name = ...)）");
                    }
                }
            }
        }
    }

    private void validateIndexName(String name, String indexPrefix, List<String> errors) {
        if (name == null || name.isEmpty()) {
            errors.add(indexPrefix + "索引名为空；请显式指定 name 或修正自动命名");
            return;
        }
        if (name.length() > 64) {
            errors.add(indexPrefix + "索引名 '" + name + "' 超过 64 字符；若为自动生成名，请显式指定更短的 name"
                    + "（@Index/@Unique/@TableIndex(name = ...)）");
            return;
        }
        if (!NamingStrategies.isValidIdentifier(name)) {
            errors.add(indexPrefix + "索引名 '" + name
                    + "' 非法；必须匹配 ^[a-zA-Z_][a-zA-Z0-9_]*$ 且不超过 64 字符，请显式指定合法的 name");
        }
    }

    private void validateForeignKeys(TableModel table, Map<Class<?>, TableModel> tablesByClass,
                                     Map<String, String> foreignKeyNames, List<String> errors) {
        String prefix = prefix(table);
        Set<String> seenSourceFields = new LinkedHashSet<>();
        for (ForeignKeyModel foreignKey : table.getForeignKeys()) {
            if (foreignKey == null) {
                continue;
            }
            ColumnModel sourceColumn = foreignKey.getColumn();
            String sourceFieldName = foreignKey.getSourceFieldName() != null
                    ? foreignKey.getSourceFieldName()
                    : (sourceColumn == null ? "" : sourceColumn.getFieldName());
            String usage = foreignKeyUsage(foreignKey, sourceFieldName);
            String fkPrefix = prefix + "字段 " + sourceFieldName + " 的 " + usage + "：";
            if (!seenSourceFields.add(sourceFieldName)) {
                errors.add(fkPrefix + "同一字段标注了多个 @ForeignKey；每个字段最多只能声明一个单列外键");
            }
            if (sourceColumn == null) {
                errors.add(fkPrefix + "缺少外键源列模型；请检查字段映射");
                continue;
            }
            if (!containsColumn(table, sourceColumn)) {
                errors.add(fkPrefix + "外键源列 '" + sourceColumn.getColumnName() + "' 不属于当前表；请检查模型");
            }
            if (!table.isIndexableType(sourceColumn.getSqlType())) {
                errors.add(fkPrefix + "外键源列 '" + sourceColumn.getColumnName() + "' 的类型 "
                        + sourceColumn.getSqlType() + " 不允许作为外键（BLOB/TEXT/JSON 不支持）；"
                        + "请改用 VARCHAR/整数等类型");
            }
            if (sourceColumn.isAutoIncrement()) {
                errors.add(fkPrefix + "自增列 '" + sourceColumn.getColumnName()
                        + "' 不能作为外键；请移除 @ForeignKey 或取消 autoIncrement");
            }
            if (sourceColumn.isGenerated()) {
                errors.add(fkPrefix + "生成列 '" + sourceColumn.getColumnName()
                        + "' 不能作为外键；请移除 @ForeignKey 或改为普通列");
            }
            ReferentialAction onDelete = foreignKey.getOnDelete();
            ReferentialAction onUpdate = foreignKey.getOnUpdate();
            if ((onDelete == ReferentialAction.SET_NULL || onUpdate == ReferentialAction.SET_NULL)
                    && !sourceColumn.isNullable()) {
                errors.add(fkPrefix + "动作 SET_NULL 要求源列 '" + sourceColumn.getColumnName()
                        + "' 允许为 NULL（nullable = true）；请调整 @Column(nullable) 或改用其他动作");
            }
            if ((onDelete == ReferentialAction.SET_DEFAULT || onUpdate == ReferentialAction.SET_DEFAULT)
                    && !sourceColumn.hasAnyDefault()) {
                errors.add(fkPrefix + "动作 SET_DEFAULT 要求源列 '" + sourceColumn.getColumnName()
                        + "' 配置默认值；请添加 defaultValue/defaultValueExpression 或改用其他动作");
            }

            TableModel targetTable = null;
            ColumnModel targetColumn = null;
            Class<?> targetClass = foreignKey.getTargetEntityClass();
            if (targetClass == null) {
                errors.add(fkPrefix + "未指定外键目标实体（target）；请在 @ForeignKey(target = ...) 中指定受管实体类");
            } else {
                targetTable = tablesByClass.get(targetClass);
                if (targetTable == null && table.getEntityClass() != null
                        && targetClass == table.getEntityClass()) {
                    targetTable = table;
                }
                if (targetTable == null) {
                    errors.add(fkPrefix + "目标实体 " + targetClass.getName()
                            + " 未被扫描或不是受管实体；请确认目标类位于扫描包内并标注 @Table 或 JPA @Entity");
                } else {
                    targetColumn = resolveTargetColumn(foreignKey, targetTable, fkPrefix, errors);
                }
            }
            if (targetTable != null && targetColumn != null) {
                validateForeignKeyTarget(table, sourceColumn, targetTable, targetColumn, fkPrefix, errors);
            }

            String finalName = resolveForeignKeyName(table, sourceColumn, sourceFieldName, foreignKey,
                    fkPrefix, errors);
            foreignKey.resolve(finalName, targetTable, targetColumn);
            if (finalName != null && !finalName.isEmpty()) {
                String owner = table.getTableName() + "." + sourceColumn.getColumnName();
                String previousOwner = foreignKeyNames.putIfAbsent(finalName, owner);
                if (previousOwner != null) {
                    errors.add(fkPrefix + "外键约束名 '" + finalName + "' 与 " + previousOwner
                            + " 重复（外键约束名在 schema 内需唯一）；请显式指定不同的 name"
                            + "（@ForeignKey(name = ...)）");
                }
            }
        }
    }

    private ColumnModel resolveTargetColumn(ForeignKeyModel foreignKey, TableModel targetTable,
                                            String fkPrefix, List<String> errors) {
        String raw = foreignKey.getTargetFieldRaw();
        String targetEntity = targetTable.getEntityClass() == null
                ? targetTable.getTableName() : targetTable.getEntityClass().getName();
        if (raw == null || raw.trim().isEmpty()) {
            List<ColumnModel> primaryKeys = targetTable.getPrimaryKeyColumns();
            if (primaryKeys.size() == 1) {
                return primaryKeys.get(0);
            }
            if (primaryKeys.isEmpty()) {
                errors.add(fkPrefix + "目标表 " + targetTable.getTableName() + "（实体 " + targetEntity
                        + "）没有主键列，无法默认引用主键；请显式指定 targetField，或为目标实体设置主键");
            } else {
                errors.add(fkPrefix + "目标表 " + targetTable.getTableName() + "（实体 " + targetEntity
                        + "）存在复合主键（" + primaryKeyNames(primaryKeys)
                        + "），无法默认引用主键；请显式指定 targetField");
            }
            return null;
        }
        ReferenceResolver.Match match = ReferenceResolver.resolve(targetTable.getColumns(), raw);
        if (match.isUnique()) {
            return match.column();
        }
        String usage = "@ForeignKey(target = " + targetEntity + ".class, targetField = \"" + raw + "\")";
        if (match.isMissing()) {
            errors.add(fkPrefix + usage + "：目标字段引用 '" + raw + "' 归一化为 '" + match.normalized()
                    + "' 后在目标实体中找不到匹配列（候选：" + match.candidateText()
                    + "）；请检查 targetField 写法（兼容 Java 字段名驼峰与数据库列名蛇形）");
        } else {
            errors.add(fkPrefix + usage + "：目标字段引用 '" + raw + "' 归一化为 '" + match.normalized()
                    + "' 后在目标实体中命中多个列（" + match.matchedText() + "，候选：" + match.candidateText()
                    + "）；请改用能唯一命中的 targetField 写法或消除重复列名");
        }
        return null;
    }

    private void validateForeignKeyTarget(TableModel sourceTable, ColumnModel sourceColumn,
                                          TableModel targetTable, ColumnModel targetColumn,
                                          String fkPrefix, List<String> errors) {
        boolean targetIsKey = targetColumn.isPrimaryKey() || targetTable.isColumnUnique(targetColumn);
        if (targetColumn.isGenerated()) {
            errors.add(fkPrefix + "目标列 '" + targetTable.getTableName() + "." + targetColumn.getColumnName()
                    + "' 是生成列，不能作为外键目标；请改用普通主键/唯一列");
        }
        if (!targetIsKey) {
            errors.add(fkPrefix + "目标列 '" + targetTable.getTableName() + "." + targetColumn.getColumnName()
                    + "'（字段 " + targetColumn.getFieldName()
                    + "）必须是主键或单列唯一列（@Unique / JPA unique=true / 单列唯一 @TableIndex）；"
                    + "复合唯一索引不能作为外键目标，请添加单列唯一约束或改选主键列");
        }
        if (!sameColumnType(sourceColumn, targetColumn)) {
            errors.add(fkPrefix + "外键列类型不一致：源列 '" + sourceTable.getTableName() + "."
                    + sourceColumn.getColumnName() + "' 为 " + describeColumnType(sourceColumn)
                    + "，目标列 '" + targetTable.getTableName() + "." + targetColumn.getColumnName()
                    + "' 为 " + describeColumnType(targetColumn)
                    + "；两边的 SQL 类型、长度/精度/小数位必须完全一致");
        }
    }

    private String resolveForeignKeyName(TableModel table, ColumnModel sourceColumn, String sourceFieldName,
                                         ForeignKeyModel foreignKey, String fkPrefix, List<String> errors) {
        if (foreignKey.isNameExplicit()) {
            String name = foreignKey.getName();
            if (name == null || name.isEmpty()) {
                errors.add(fkPrefix + "显式外键名为空；请填写合法的 @ForeignKey(name = ...) 或留空使用自动命名");
                return "";
            }
            if (name.length() > 64) {
                errors.add(fkPrefix + "外键名 '" + name + "' 超过 64 字符；请显式指定不超过 64 字符的 name");
            } else if (!NamingStrategies.isValidIdentifier(name)) {
                errors.add(fkPrefix + "外键名 '" + name
                        + "' 非法；必须匹配 ^[a-zA-Z_][a-zA-Z0-9_]*$ 且不超过 64 字符，请显式指定合法的 name");
            }
            return name;
        }
        String autoName = "fk_" + NamingStrategies.toSnakeCase(table.getTableName()) + "_"
                + NamingStrategies.toSnakeCase(sourceColumn.getColumnName());
        if (autoName.length() > 64) {
            errors.add(fkPrefix + "自动生成的外键名 '" + autoName + "' 超过 64 字符；请显式指定更短的 name"
                    + "（@ForeignKey(name = ...)）");
        }
        return autoName;
    }

    private void detectForeignKeyCycles(List<TableModel> tables, List<String> errors) {
        Map<TableModel, Integer> color = new IdentityHashMap<>();
        List<TableModel> stack = new ArrayList<>();
        List<ForeignKeyModel> edgeStack = new ArrayList<>();
        Set<String> reported = new LinkedHashSet<>();
        for (TableModel table : tables) {
            if (color.getOrDefault(table, 0) == 0) {
                dfsCycle(table, color, stack, edgeStack, reported, errors);
            }
        }
    }

    private void dfsCycle(TableModel current, Map<TableModel, Integer> color, List<TableModel> stack,
                          List<ForeignKeyModel> edgeStack, Set<String> reported, List<String> errors) {
        color.put(current, 1);
        stack.add(current);
        for (ForeignKeyModel foreignKey : current.getForeignKeys()) {
            if (foreignKey == null) {
                continue;
            }
            TableModel target = foreignKey.getTargetTable();
            if (target == null || target == current) {
                continue;
            }
            int targetColor = color.getOrDefault(target, 0);
            if (targetColor == 0) {
                edgeStack.add(foreignKey);
                dfsCycle(target, color, stack, edgeStack, reported, errors);
                edgeStack.remove(edgeStack.size() - 1);
            } else if (targetColor == 1) {
                int startIndex = stack.indexOf(target);
                if (startIndex < 0) {
                    continue;
                }
                List<TableModel> cycleTables = new ArrayList<>(stack.subList(startIndex, stack.size()));
                List<ForeignKeyModel> cycleEdges = new ArrayList<>();
                for (int i = startIndex; i < edgeStack.size(); i++) {
                    cycleEdges.add(edgeStack.get(i));
                }
                cycleEdges.add(foreignKey);
                List<String> pathNames = new ArrayList<>();
                for (TableModel cycleTable : cycleTables) {
                    pathNames.add(cycleTable.getTableName());
                }
                pathNames.add(target.getTableName());
                String canonical = canonicalCycle(cycleTables);
                if (reported.add(canonical)) {
                    List<String> edgeDescriptions = new ArrayList<>();
                    for (int i = 0; i < cycleEdges.size(); i++) {
                        ForeignKeyModel edge = cycleEdges.get(i);
                        TableModel from = cycleTables.get(i);
                        TableModel to = i + 1 < cycleTables.size() ? cycleTables.get(i + 1) : target;
                        String sourceCol = edge.getColumn() == null ? "?" : edge.getColumn().getColumnName();
                        String targetCol = edge.getTargetColumn() == null
                                ? "(未解析)" : edge.getTargetColumn().getColumnName();
                        edgeDescriptions.add(from.getTableName() + "." + sourceCol + " -> "
                                + to.getTableName() + "." + targetCol);
                    }
                    List<String> entityPath = new ArrayList<>();
                    List<String> classNames = new ArrayList<>();
                    for (TableModel cycleTable : cycleTables) {
                        names(cycleTable, classNames);
                    }
                    classNames.add(target.getEntityClass() == null
                            ? target.getTableName() : target.getEntityClass().getName());
                    entityPath.addAll(classNames);
                    errors.add("[模型校验失败] 外键循环依赖：" + String.join(" -> ", pathNames)
                            + "（实体类：" + String.join(" -> ", entityPath)
                            + "；涉及外键：" + String.join("，", edgeDescriptions)
                            + "）；v1 不支持不同表之间的循环外键，请移除其中一条外键或调整实体关系");
                }
            }
        }
        stack.remove(stack.size() - 1);
        color.put(current, 2);
    }


    private void names(TableModel table, List<String> classNames) {
        classNames.add(table.getEntityClass() == null
                ? table.getTableName() : table.getEntityClass().getName());
    }

    private String canonicalCycle(List<TableModel> cycleTables) {
        List<String> names = new ArrayList<>();
        for (TableModel table : cycleTables) {
            names.add(table.getTableName());
        }
        String best = null;
        for (int i = 0; i < names.size(); i++) {
            List<String> rotated = new ArrayList<>();
            for (int j = 0; j < names.size(); j++) {
                rotated.add(names.get((i + j) % names.size()));
            }
            String joined = String.join("\u0000", rotated);
            if (best == null || joined.compareTo(best) < 0) {
                best = joined;
            }
        }
        return best == null ? "" : best;
    }

    private String foreignKeyUsage(ForeignKeyModel foreignKey, String sourceFieldName) {
        StringBuilder sb = new StringBuilder("@ForeignKey(target = ");
        Class<?> target = foreignKey.getTargetEntityClass();
        sb.append(target == null ? "null" : target.getName() + ".class");
        if (foreignKey.getTargetFieldRaw() != null && !foreignKey.getTargetFieldRaw().isEmpty()) {
            sb.append(", targetField = \"").append(foreignKey.getTargetFieldRaw()).append('"');
        }
        sb.append(')');
        return sb.toString();
    }

    private boolean sameColumnType(ColumnModel source, ColumnModel target) {
        return source.getSqlType() == target.getSqlType()
                && source.getLength() == target.getLength()
                && source.getPrecision() == target.getPrecision()
                && source.getScale() == target.getScale();
    }

    private String describeColumnType(ColumnModel column) {
        SqlType type = column.getSqlType();
        switch (type) {
            case CHAR:
            case VARCHAR:
            case BINARY:
            case VARBINARY:
                return type + "(" + column.getLength() + ")";
            case DECIMAL:
                return type + "(" + column.getPrecision() + "," + column.getScale() + ")";
            default:
                return String.valueOf(type);
        }
    }

    private boolean containsColumn(TableModel table, ColumnModel column) {
        for (ColumnModel candidate : table.getColumns()) {
            if (candidate == column) {
                return true;
            }
            if (candidate != null && column != null
                    && java.util.Objects.equals(candidate.getColumnName(), column.getColumnName())
                    && java.util.Objects.equals(candidate.getFieldName(), column.getFieldName())) {
                return true;
            }
        }
        return false;
    }

    private String columnSetKey(IndexModel index) {
        if (index.getColumns() == null || index.getColumns().isEmpty()) {
            return null;
        }
        List<String> normalized = new ArrayList<>();
        for (ColumnModel column : index.getColumns()) {
            if (column == null) {
                return null;
            }
            normalized.add(NamingStrategies.normalizeReference(column.getColumnName()));
        }
        Collections.sort(normalized);
        return String.join("\u0000", normalized);
    }

    private String describeIndex(IndexModel index) {
        return (index.getSource() == null || index.getSource().isEmpty() ? "索引" : index.getSource())
                + " '" + index.getName() + "'";
    }

    private String columnList(List<ColumnModel> columns) {
        List<String> names = new ArrayList<>();
        for (ColumnModel column : columns) {
            names.add(column == null ? "null" : column.getColumnName());
        }
        return String.join(", ", names);
    }

    private String primaryKeyNames(List<ColumnModel> primaryKeys) {
        List<String> names = new ArrayList<>();
        for (ColumnModel column : primaryKeys) {
            names.add(column.getColumnName());
        }
        return String.join(", ", names);
    }

    private void validateIdentifier(String value, String label, String suggestion, List<String> errors) {
        if (value == null || value.isEmpty()) {
            errors.add(label + "为空；" + suggestion);
            return;
        }
        if (value.length() > 64) {
            errors.add(label + " '" + value + "' 超过 64 字符；" + suggestion);
            return;
        }
        if (!NamingStrategies.isValidIdentifier(value)) {
            errors.add(label + " '" + value + "' 非法，必须匹配 ^[a-zA-Z_][a-zA-Z0-9_]*$ 且不超过 64 字符；"
                    + suggestion);
        }
    }

    private String prefix(TableModel table) {
        return "[模型校验失败] 实体 " + entityName(table) + " ";
    }

    private String entityName(TableModel table) {
        if (table.getEntityClass() != null) {
            return table.getEntityClass().getName();
        }
        return table.getTableName() == null ? "<未知实体>" : table.getTableName();
    }
}
