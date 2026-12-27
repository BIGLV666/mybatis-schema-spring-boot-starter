package io.github.biglv666.mybatisschema.db;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.ForeignKeyModel;
import io.github.biglv666.mybatisschema.metadata.IndexModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * 对比实体元模型与数据库真实结构，产出待执行的 DDL 变更与中文告警。
 * <p>
 * 生成的变更顺序保证可直接执行：
 * <ol>
 *     <li>缺失表按外键依赖拓扑顺序 CREATE TABLE（含主键与索引，不含外键）；</li>
 *     <li>已有表：删除多余外键/索引/列（仅 allow-destructive）→ 新增/修改列 → 新增/修改索引 → 主键变更；</li>
 *     <li>统一新增/修改所有表的外键（按表名、外键名稳定排序）；</li>
 *     <li>删除数据库中未声明的其他表（仅 allow-destructive，排除 history 表，按外键反向依赖删除）。</li>
 * </ol>
 */
public class SchemaDiffer {

    /**
     * 计算实体元模型与数据库真实结构之间的差异。
     *
     * @param modelTables        受管实体对应的表元模型
     * @param dbSchema           当前数据库结构读取结果
     * @param dialect            SQL 方言
     * @param syncComments       是否将注释差异纳入变更比较
     * @param allowDestructive   是否允许生成删除列/索引/外键/表的破坏性语句
     * @param historyTableName   history 表名，删除其他表时排除
     * @return 待执行变更与中文告警
     */
    public SchemaDiffResult diff(List<TableModel> modelTables,
                                 DbSchema dbSchema,
                                 SqlDialect dialect,
                                 boolean syncComments,
                                 boolean allowDestructive,
                                 String historyTableName) {
        if (modelTables == null) {
            throw new MybatisSchemaException("[差异计算失败] 模型表列表不能为空");
        }
        if (dbSchema == null) {
            throw new MybatisSchemaException("[差异计算失败] 数据库结构读取结果不能为空");
        }
        if (dialect == null) {
            throw new MybatisSchemaException("[差异计算失败] SQL 方言不能为空");
        }

        List<SchemaChange> changes = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        // 属于数据库主键且即将退出主键的列，其删除/修改延后到主键变更之后执行，
        // 避免先改列为可空或直接删主键列导致数据库拒绝。
        List<DeferredColumnChange> deferredColumnChanges = new ArrayList<>();
        Map<String, TableModel> modelByName = new LinkedHashMap<>();
        for (TableModel table : modelTables) {
            if (table == null) {
                throw new MybatisSchemaException("[差异计算失败] 模型表不能为 null");
            }
            if (modelByName.putIfAbsent(table.getTableName(), table) != null) {
                throw new MybatisSchemaException("[差异计算失败] 模型表名重复："
                        + table.getTableName() + "，请检查实体 @Table 配置。");
            }
        }

        Map<String, DbTable> dbTables = resolveDbTables(modelTables, dbSchema);
        Map<String, DbTable> existing = new LinkedHashMap<>();
        Set<String> missingNames = new LinkedHashSet<>();
        for (TableModel model : modelTables) {
            DbTable dbTable = dbTables.get(model.getTableName());
            if (dbTable == null) {
                missingNames.add(model.getTableName());
            } else {
                existing.put(model.getTableName(), dbTable);
            }
        }

        // 1) 缺失表：按外键依赖拓扑顺序建表（被引用表在前）。
        for (TableModel table : sortMissingTables(modelTables, modelByName, missingNames)) {
            changes.add(new SchemaChange(SchemaChange.Type.CREATE_TABLE, table.getTableName(),
                    List.of(dialect.renderCreateTable(table)),
                    "[新增表] " + table.getTableName() + " (" + columnTypeList(table, dialect) + ")"));
        }

        // 2) 已有表：多余外键/索引/列（仅破坏性）→ 列 → 索引 → 主键。
        // 2a 多余外键先于任何列/索引删除，避免外键依赖阻塞。
        for (TableModel table : modelTables) {
            DbTable dbTable = existing.get(table.getTableName());
            if (dbTable == null) {
                continue;
            }
            Map<String, ForeignKeyModel> modelFks = indexModelForeignKeys(table);
            List<DbForeignKey> extraFks = new ArrayList<>();
            for (DbForeignKey dbFk : dbTable.getForeignKeys().values()) {
                if (!modelFks.containsKey(dbFk.getName())) {
                    extraFks.add(dbFk);
                }
            }
            extraFks.sort(Comparator.comparing(DbForeignKey::getName));
            for (DbForeignKey dbFk : extraFks) {
                if (allowDestructive) {
                    changes.add(new SchemaChange(SchemaChange.Type.DROP_FOREIGN_KEY, table.getTableName(),
                            List.of(dialect.renderDropForeignKey(table, dbFk.getName())),
                            "[删除外键] " + dbFk.getName()));
                } else {
                    warnings.add("[外键告警] 表 " + table.getTableName() + " 存在未声明的外键 "
                            + dbFk.getName() + " (" + dbFk.getColumn() + ") -> "
                            + dbFk.getReferencedTable() + "(" + dbFk.getReferencedColumn()
                            + ")，未开启 allow-destructive，已跳过");
                }
            }
        }

        // 2b 多余索引。
        for (TableModel table : modelTables) {
            DbTable dbTable = existing.get(table.getTableName());
            if (dbTable == null) {
                continue;
            }
            Map<String, IndexModel> modelIndexes = indexModelIndexes(table);
            List<DbIndex> extraIndexes = new ArrayList<>();
            for (DbIndex dbIndex : dbTable.getIndexes().values()) {
                if (!modelIndexes.containsKey(dbIndex.getName())) {
                    extraIndexes.add(dbIndex);
                }
            }
            extraIndexes.sort(Comparator.comparing(DbIndex::getName));
            for (DbIndex dbIndex : extraIndexes) {
                if (allowDestructive) {
                    changes.add(new SchemaChange(SchemaChange.Type.DROP_INDEX, table.getTableName(),
                            List.of(dialect.renderDropIndex(table, dbIndex.getName())),
                            "[删除索引] " + dbIndex.getName()));
                } else {
                    warnings.add("[索引告警] 表 " + table.getTableName() + " 存在未声明的索引 "
                            + indexText(dbIndex) + "，未开启 allow-destructive，已跳过");
                }
            }
        }

        // 2c 多余列。
        for (TableModel table : modelTables) {
            DbTable dbTable = existing.get(table.getTableName());
            if (dbTable == null) {
                continue;
            }
            Map<String, ColumnModel> modelColumns = new LinkedHashMap<>();
            for (ColumnModel column : table.getColumns()) {
                modelColumns.putIfAbsent(column.getColumnName(), column);
            }
            List<DbColumn> extraColumns = new ArrayList<>();
            for (DbColumn dbColumn : dbTable.getColumns().values()) {
                if (!modelColumns.containsKey(dbColumn.getName())) {
                    extraColumns.add(dbColumn);
                }
            }
            extraColumns.sort(Comparator.comparing(DbColumn::getName));
            for (DbColumn dbColumn : extraColumns) {
                String detail = dbColumnText(dbColumn, dialect);
                if (allowDestructive) {
                    if (shouldDeferColumn(table, dbTable, dbColumn.getName())) {
                        deferredColumnChanges.add(DeferredColumnChange.drop(table, dbColumn.getName(), detail));
                    } else {
                        changes.add(new SchemaChange(SchemaChange.Type.DROP_COLUMN, table.getTableName(),
                                List.of(dialect.renderDropColumn(table, dbColumn.getName())),
                                "[删除列] " + table.getTableName() + "." + detail));
                    }
                } else {
                    warnings.add("[列告警] 表 " + table.getTableName() + " 存在未声明的列 "
                            + detail + "，未开启 allow-destructive，已跳过");
                }
            }
        }

        // 2d 列新增/修改（按模型列顺序）。
        for (TableModel table : modelTables) {
            DbTable dbTable = existing.get(table.getTableName());
            if (dbTable == null) {
                continue;
            }
            for (ColumnModel column : table.getColumns()) {
                DbColumn dbColumn = dbTable.getColumn(column.getColumnName());
                if (dbColumn == null) {
                    changes.add(new SchemaChange(SchemaChange.Type.ADD_COLUMN, table.getTableName(),
                            List.of(dialect.renderAddColumn(table, column)),
                            "[新增列] " + table.getTableName() + "." + columnSummary(column, dialect)));
                } else if (!columnEquals(column, dbColumn, dialect, syncComments)) {
                    if (shouldDeferColumn(table, dbTable, column.getColumnName())) {
                        deferredColumnChanges.add(DeferredColumnChange.modify(table, column));
                    } else {
                        changes.add(new SchemaChange(SchemaChange.Type.MODIFY_COLUMN, table.getTableName(),
                                List.of(dialect.renderModifyColumn(table, column)),
                                "[修改列] " + table.getTableName() + "." + columnSummary(column, dialect)));
                    }
                }
            }
        }

        // 2e 索引新增/修改（按模型索引顺序）。
        for (TableModel table : modelTables) {
            DbTable dbTable = existing.get(table.getTableName());
            if (dbTable == null) {
                continue;
            }
            for (IndexModel index : table.getIndexes()) {
                DbIndex dbIndex = dbTable.getIndex(index.getName());
                if (dbIndex == null) {
                    changes.add(new SchemaChange(SchemaChange.Type.ADD_INDEX, table.getTableName(),
                            List.of(dialect.renderAddIndex(table, index)),
                            "[新增索引] " + indexText(index)));
                } else if (!indexEquals(index, dbIndex)) {
                    changes.add(new SchemaChange(SchemaChange.Type.MODIFY_INDEX, table.getTableName(),
                            List.of(dialect.renderDropIndex(table, dbIndex.getName()),
                                    dialect.renderAddIndex(table, index)),
                            "[修改索引] " + indexText(index)));
                }
            }
        }

        // 2f 主键变更。
        for (TableModel table : modelTables) {
            DbTable dbTable = existing.get(table.getTableName());
            if (dbTable == null) {
                continue;
            }
            List<String> modelPk = columnNames(table.getPrimaryKeyColumns());
            List<String> dbPk = dbTable.getPrimaryKeyColumns();
            if (modelPk.equals(dbPk)) {
                continue;
            }
            boolean dbHasPk = !dbPk.isEmpty();
            boolean modelHasPk = !modelPk.isEmpty();
            if (dbHasPk && modelHasPk) {
                changes.add(new SchemaChange(SchemaChange.Type.MODIFY_PRIMARY_KEY, table.getTableName(),
                        List.of(dialect.renderDropPrimaryKey(table, dbTable.getPrimaryKeyConstraintName()),
                                dialect.renderAddPrimaryKey(table, table.getPrimaryKeyColumns())),
                        "[修改主键] " + table.getTableName() + " (" + String.join(", ", modelPk) + ")"));
            } else if (dbHasPk) {
                changes.add(new SchemaChange(SchemaChange.Type.DROP_PRIMARY_KEY, table.getTableName(),
                        List.of(dialect.renderDropPrimaryKey(table, dbTable.getPrimaryKeyConstraintName())),
                        "[删除主键] " + table.getTableName() + " (" + String.join(", ", dbPk) + ")"));
            } else {
                changes.add(new SchemaChange(SchemaChange.Type.ADD_PRIMARY_KEY, table.getTableName(),
                        List.of(dialect.renderAddPrimaryKey(table, table.getPrimaryKeyColumns())),
                        "[新增主键] " + table.getTableName() + " (" + String.join(", ", modelPk) + ")"));
            }
        }

        // 2g 主键变更之后再执行依赖主键移除的列删除/修改。
        for (DeferredColumnChange deferred : deferredColumnChanges) {
            if (deferred.dropColumn) {
                changes.add(new SchemaChange(SchemaChange.Type.DROP_COLUMN, deferred.table.getTableName(),
                        List.of(dialect.renderDropColumn(deferred.table, deferred.columnName)),
                        "[删除列] " + deferred.table.getTableName() + "." + deferred.detail));
            } else {
                changes.add(new SchemaChange(SchemaChange.Type.MODIFY_COLUMN, deferred.table.getTableName(),
                        List.of(dialect.renderModifyColumn(deferred.table, deferred.column)),
                        "[修改列] " + deferred.table.getTableName() + "."
                                + columnSummary(deferred.column, dialect)));
            }
        }

        // 3) 统一新增/修改外键（含新表与已有表），按表名、外键名稳定排序。
        List<ForeignKeyEntry> fkEntries = new ArrayList<>();
        for (TableModel table : modelTables) {
            for (ForeignKeyModel fk : table.getForeignKeys()) {
                if (fk.getName() == null || fk.getName().isEmpty()) {
                    throw new MybatisSchemaException("[差异计算失败] 表 " + table.getTableName()
                            + " 存在未解析名称的外键，请先完成模型校验。");
                }
                if (fk.getTargetTable() == null || fk.getTargetColumn() == null) {
                    throw new MybatisSchemaException("[差异计算失败] 表 " + table.getTableName()
                            + " 的外键 " + fk.getName() + " 目标表或目标列未解析，请先完成模型校验。");
                }
                fkEntries.add(new ForeignKeyEntry(table, fk));
            }
        }
        fkEntries.sort(Comparator.comparing((ForeignKeyEntry entry) -> entry.table.getTableName())
                .thenComparing(entry -> entry.foreignKey.getName()));
        for (ForeignKeyEntry entry : fkEntries) {
            TableModel table = entry.table;
            ForeignKeyModel fk = entry.foreignKey;
            DbTable dbTable = existing.get(table.getTableName());
            DbForeignKey dbFk = dbTable == null ? null : dbTable.getForeignKey(fk.getName());
            if (dbFk == null) {
                changes.add(new SchemaChange(SchemaChange.Type.ADD_FOREIGN_KEY, table.getTableName(),
                        List.of(dialect.renderAddForeignKey(table, fk)),
                        "[新增外键] " + foreignKeyText(fk, dialect)));
            } else if (!foreignKeyEquals(fk, dbFk, dialect)) {
                changes.add(new SchemaChange(SchemaChange.Type.MODIFY_FOREIGN_KEY, table.getTableName(),
                        List.of(dialect.renderDropForeignKey(table, dbFk.getName()),
                                dialect.renderAddForeignKey(table, fk)),
                        "[修改外键] " + foreignKeyText(fk, dialect)));
            }
        }

        // 4) 删除未声明的其他表（仅破坏性，排除 history 表；按引用方先删的逆依赖顺序）。
        if (allowDestructive) {
            for (String otherTable : orderOtherTablesForDrop(dbSchema, modelByName.keySet(), historyTableName)) {
                changes.add(new SchemaChange(SchemaChange.Type.DROP_TABLE, otherTable,
                        List.of(dialect.renderDropTable(otherTable)),
                        "[删除表] " + otherTable));
            }
        }

        return new SchemaDiffResult(changes, warnings);
    }

    private Map<String, DbTable> resolveDbTables(List<TableModel> modelTables, DbSchema dbSchema) {
        Map<String, DbTable> result = new LinkedHashMap<>();
        Map<String, DbTable> provided = dbSchema.getTables();
        Map<String, DbTable> lowerLookup = new HashMap<>();
        for (Map.Entry<String, DbTable> entry : provided.entrySet()) {
            lowerLookup.putIfAbsent(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
        }
        for (TableModel model : modelTables) {
            String name = model.getTableName();
            DbTable dbTable = provided.get(name);
            if (dbTable == null) {
                dbTable = lowerLookup.get(name.toLowerCase(Locale.ROOT));
            }
            if (dbTable != null) {
                result.put(name, dbTable);
            }
        }
        return result;
    }

    private List<TableModel> sortMissingTables(List<TableModel> modelTables,
                                               Map<String, TableModel> modelByName,
                                               Set<String> missingNames) {
        List<TableModel> ordered = new ArrayList<>();
        Map<String, Integer> state = new HashMap<>();
        List<String> stack = new ArrayList<>();
        for (TableModel table : modelTables) {
            visitForCreate(table, modelByName, missingNames, state, stack, ordered);
        }
        return ordered;
    }

    private void visitForCreate(TableModel table,
                                Map<String, TableModel> modelByName,
                                Set<String> missingNames,
                                Map<String, Integer> state,
                                List<String> stack,
                                List<TableModel> ordered) {
        String name = table.getTableName();
        Integer current = state.get(name);
        if (current != null) {
            if (current == 2) {
                return;
            }
            int start = stack.indexOf(name);
            List<String> cycle = new ArrayList<>(stack.subList(Math.max(start, 0), stack.size()));
            cycle.add(name);
            throw new MybatisSchemaException("[差异计算失败] 表外键存在循环依赖，无法确定建表顺序："
                    + String.join(" -> ", cycle));
        }
        state.put(name, 1);
        stack.add(name);
        for (ForeignKeyModel fk : table.getForeignKeys()) {
            TableModel target = resolveTargetTable(table, fk, modelByName, null);
            if (target != null && target != table && modelByName.containsKey(target.getTableName())) {
                visitForCreate(target, modelByName, missingNames, state, stack, ordered);
            }
        }
        stack.remove(stack.size() - 1);
        state.put(name, 2);
        if (missingNames.contains(name)) {
            ordered.add(table);
        }
    }

    private TableModel resolveTargetTable(TableModel sourceTable,
                                          ForeignKeyModel fk,
                                          Map<String, TableModel> modelByName,
                                          TableModel unused) {
        TableModel target = fk.getTargetTable();
        if (target == null) {
            Class<?> targetClass = fk.getTargetEntityClass();
            if (targetClass != null) {
                for (TableModel candidate : modelByName.values()) {
                    if (candidate.getEntityClass() == targetClass) {
                        target = candidate;
                        break;
                    }
                }
            }
        }
        if (target != null) {
            return target;
        }
        throw new MybatisSchemaException("[差异计算失败] 表 " + sourceTable.getTableName()
                + " 的外键 " + (fk.getName() == null ? "(未命名)" : fk.getName())
                + " 目标表未解析，请先完成模型校验。");
    }

    /**
     * 列是否属于当前数据库主键但不在实体声明的主键中。此类列的删除/可空放宽必须在主键变更后执行。
     */
    private boolean shouldDeferColumn(TableModel table, DbTable dbTable, String columnName) {
        List<String> dbPk = dbTable.getPrimaryKeyColumns();
        if (dbPk.isEmpty() || !dbPk.contains(columnName)) {
            return false;
        }
        List<String> modelPk = columnNames(table.getPrimaryKeyColumns());
        return !modelPk.contains(columnName);
    }

    private boolean columnEquals(ColumnModel model,
                                 DbColumn db,
                                 SqlDialect dialect,
                                 boolean syncComments) {
        SqlType modelType = dialect.normalizeModelType(model.getSqlType());
        SqlType dbType = dialect.normalizeDbType(db.getSqlType());
        if (modelType != dbType) {
            return false;
        }
        switch (modelType) {
            case VARCHAR:
            case CHAR:
            case BINARY:
            case VARBINARY:
                if (effectiveLength(model) != db.getLength()) {
                    return false;
                }
                break;
            case DECIMAL:
                if (effectivePrecision(model) != db.getPrecision()
                        || effectiveScale(model) != db.getScale()) {
                    return false;
                }
                break;
            case DATETIME:
            case TIMESTAMP:
            case TIME:
                if (dialect.isMySql() && model.getFractionalSeconds() != db.getPrecision()) {
                    return false;
                }
                break;
            default:
                break;
        }
        if (model.isNullable() != db.isNullable()) {
            return false;
        }
        if (model.isAutoIncrement() != db.isAutoIncrement()) {
            return false;
        }
        if (model.isGenerated() != db.isGenerated()) {
            return false;
        }
        if (model.isGenerated()) {
            if (model.isStored() != db.isStoredGenerated()) {
                return false;
            }
            String modelExpr = normalizeGeneratedExpression(model.getGeneratedExpression());
            String dbExpr = normalizeGeneratedExpression(db.getGenerationExpression());
            if (!modelExpr.equals(dbExpr)) {
                return false;
            }
        } else if (!defaultEquals(model, db, modelType, dialect)) {
            return false;
        }
        if (syncComments) {
            String modelComment = model.getComment() == null ? "" : model.getComment();
            String dbComment = db.getComment() == null ? "" : db.getComment();
            if (!modelComment.equals(dbComment)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 归一化 MySQL 生成列表达式用于比较：MySQL 会回写反引号、补括号、把字符串字面量改写为
     * {@code _latin1'...'} 形式。这里忽略大小写、空白、反引号、括号及字符集前缀差异。
     */
    static String normalizeGeneratedExpression(String expression) {
        if (expression == null) {
            return "";
        }
        String normalized = expression.trim().toLowerCase(Locale.ROOT);
        normalized = normalized.replace("\\'", "'");
        normalized = normalized.replace("`", "");
        normalized = normalized.replaceAll("\\s+", "");
        normalized = normalized.replace("(", "").replace(")", "");
        normalized = normalized.replaceAll("_[a-z0-9]+'", "'");
        return normalized;
    }

    private boolean defaultEquals(ColumnModel model,
                                  DbColumn db,
                                  SqlType normalizedType,
                                  SqlDialect dialect) {
        boolean modelHasExpression = model.hasDefaultExpression();
        boolean dbHasExpression = db.getDefaultExpression() != null
                && db.getDefaultExpression() != DefaultExpression.NONE;
        if (modelHasExpression || dbHasExpression) {
            return modelHasExpression && dbHasExpression
                    && model.getDefaultValueExpression() == db.getDefaultExpression();
        }
        boolean modelHasLiteral = model.hasDefaultValue();
        boolean dbHasLiteral = db.getDefaultValue() != null;
        if (!modelHasLiteral && !dbHasLiteral) {
            return true;
        }
        if (modelHasLiteral != dbHasLiteral) {
            return false;
        }
        return literalEquals(model.getDefaultValue(), db.getDefaultValue(), normalizedType);
    }

    private boolean literalEquals(String modelValue, String dbValue, SqlType normalizedType) {
        if (modelValue == null || dbValue == null) {
            return modelValue == dbValue;
        }
        switch (normalizedType) {
            case BOOLEAN:
                return normalizeBoolean(modelValue).equals(normalizeBoolean(dbValue));
            case TINYINT:
            case SMALLINT:
            case INT:
            case BIGINT:
            case FLOAT:
            case DOUBLE:
            case DECIMAL:
                try {
                    return new BigDecimal(modelValue.trim()).compareTo(new BigDecimal(dbValue.trim())) == 0;
                } catch (NumberFormatException ex) {
                    return modelValue.equals(dbValue);
                }
            default:
                return modelValue.equals(dbValue);
        }
    }

    private String normalizeBoolean(String value) {
        String lower = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(lower) || "1".equals(lower)) {
            return "true";
        }
        if ("false".equals(lower) || "0".equals(lower)) {
            return "false";
        }
        return lower;
    }

    private boolean indexEquals(IndexModel model, DbIndex db) {
        if (model.isUnique() != db.isUnique()) {
            return false;
        }
        List<String> modelColumns = new ArrayList<>();
        for (ColumnModel column : model.getColumns()) {
            modelColumns.add(column.getColumnName());
        }
        return modelColumns.equals(db.getColumns());
    }

    private boolean foreignKeyEquals(ForeignKeyModel model, DbForeignKey db, SqlDialect dialect) {
        return model.getColumn().getColumnName().equals(db.getColumn())
                && model.getTargetTable().getTableName().equals(db.getReferencedTable())
                && model.getTargetColumn().getColumnName().equals(db.getReferencedColumn())
                && dialect.referentialActionsEqual(model.getOnDelete(), db.getOnDelete())
                && dialect.referentialActionsEqual(model.getOnUpdate(), db.getOnUpdate());
    }

    private Map<String, ForeignKeyModel> indexModelForeignKeys(TableModel table) {
        Map<String, ForeignKeyModel> result = new LinkedHashMap<>();
        for (ForeignKeyModel fk : table.getForeignKeys()) {
            if (fk.getName() == null || fk.getName().isEmpty()) {
                throw new MybatisSchemaException("[差异计算失败] 表 " + table.getTableName()
                        + " 存在未解析名称的外键，请先完成模型校验。");
            }
            result.put(fk.getName(), fk);
        }
        return result;
    }

    private Map<String, IndexModel> indexModelIndexes(TableModel table) {
        Map<String, IndexModel> result = new LinkedHashMap<>();
        for (IndexModel index : table.getIndexes()) {
            result.put(index.getName(), index);
        }
        return result;
    }

    private int effectiveLength(ColumnModel column) {
        if (column.getLength() > 0) {
            return column.getLength();
        }
        switch (column.getSqlType()) {
            case CHAR:
            case BINARY:
                return 1;
            case VARCHAR:
            case VARBINARY:
                return 255;
            default:
                return column.getLength();
        }
    }

    private int effectivePrecision(ColumnModel column) {
        return column.getPrecision() > 0 ? column.getPrecision() : 10;
    }

    private int effectiveScale(ColumnModel column) {
        if (column.getPrecision() > 0) {
            return column.getScale();
        }
        return column.getScale() > 0 ? column.getScale() : 2;
    }

    private List<String> columnNames(List<ColumnModel> columns) {
        List<String> names = new ArrayList<>(columns.size());
        for (ColumnModel column : columns) {
            names.add(column.getColumnName());
        }
        return names;
    }

    private String columnTypeList(TableModel table, SqlDialect dialect) {
        List<String> parts = new ArrayList<>();
        for (ColumnModel column : table.getColumns()) {
            parts.add(column.getColumnName() + " " + dialect.renderColumnType(column));
        }
        return String.join(", ", parts);
    }

    private String columnSummary(ColumnModel column, SqlDialect dialect) {
        StringBuilder sb = new StringBuilder();
        sb.append(column.getColumnName()).append(' ').append(dialect.renderColumnType(column));
        if (column.isGenerated()) {
            sb.append(" GENERATED ALWAYS AS (").append(column.getGeneratedExpression()).append(") ")
                    .append(column.isStored() ? "STORED" : "VIRTUAL");
            if (!column.isNullable()) {
                sb.append(" NOT NULL");
            }
        } else {
            sb.append(column.isNullable() ? " NULL" : " NOT NULL");
            String defaultClause = dialect.renderDefaultClause(column);
            if (!defaultClause.isEmpty()) {
                sb.append(' ').append(defaultClause);
            }
            if (column.isAutoIncrement()) {
                sb.append(" AUTO_INCREMENT");
            }
        }
        if (column.getComment() != null && !column.getComment().isEmpty()) {
            sb.append(" COMMENT ").append(dialect.stringLiteral(column.getComment()));
        }
        return sb.toString();
    }

    private String dbColumnText(DbColumn dbColumn, SqlDialect dialect) {
        String typeText;
        try {
            SqlType normalized = dialect.normalizeDbType(dbColumn.getSqlType());
            typeText = dialect.renderSqlType(normalized, dbColumn.getLength(),
                    dbColumn.getPrecision(), dbColumn.getScale());
        } catch (RuntimeException ex) {
            typeText = dbColumn.getRawType();
        }
        return dbColumn.getName() + (typeText.isEmpty() ? "" : " " + typeText);
    }

    private String indexText(IndexModel index) {
        return index.getName() + " (" + String.join(", ", columnNames(index.getColumns())) + ")"
                + (index.isUnique() ? " UNIQUE" : "");
    }

    private String indexText(DbIndex index) {
        return index.getName() + " (" + String.join(", ", index.getColumns()) + ")"
                + (index.isUnique() ? " UNIQUE" : "");
    }

    private String foreignKeyText(ForeignKeyModel fk, SqlDialect dialect) {
        return fk.getName() + " (" + fk.getColumn().getColumnName() + ") -> "
                + fk.getTargetTable().getTableName() + "(" + fk.getTargetColumn().getColumnName() + ")"
                + " ON DELETE " + dialect.renderReferentialAction(fk.getOnDelete())
                + " ON UPDATE " + dialect.renderReferentialAction(fk.getOnUpdate());
    }

    private List<String> orderOtherTablesForDrop(DbSchema dbSchema,
                                                 Set<String> managedTableNames,
                                                 String historyTableName) {
        Set<String> managedLower = new HashSet<>();
        for (String managed : managedTableNames) {
            managedLower.add(managed.toLowerCase(Locale.ROOT));
        }
        Map<String, String> candidatesByLower = new LinkedHashMap<>();
        for (String name : dbSchema.getOtherTables()) {
            if (name == null || name.isEmpty()) {
                continue;
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (managedLower.contains(lower)) {
                continue;
            }
            if (historyTableName != null && historyTableName.equalsIgnoreCase(name)) {
                continue;
            }
            candidatesByLower.putIfAbsent(lower, name);
        }
        if (candidatesByLower.isEmpty()) {
            return List.of();
        }
        Map<String, Set<String>> dependencies = Map.of();
        Map<String, Set<String>> dependencyLookup = new HashMap<>();
        if (dbSchema instanceof ExtendedDbSchema) {
            dependencies = ((ExtendedDbSchema) dbSchema).getForeignKeyDependencies();
            for (Map.Entry<String, Set<String>> entry : dependencies.entrySet()) {
                dependencyLookup.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
            }
        }
        // 边 A -> B 表示 A 引用 B，删除时 A 必须先于 B。
        Map<String, Set<String>> edges = new LinkedHashMap<>();
        Map<String, Integer> indegree = new LinkedHashMap<>();
        for (String actual : candidatesByLower.values()) {
            edges.put(actual, new LinkedHashSet<>());
            indegree.put(actual, 0);
        }
        for (String actual : candidatesByLower.values()) {
            Set<String> refs = dependencyLookup.get(actual.toLowerCase(Locale.ROOT));
            if (refs == null) {
                continue;
            }
            for (String ref : refs) {
                if (ref == null) {
                    continue;
                }
                String target = candidatesByLower.get(ref.toLowerCase(Locale.ROOT));
                if (target == null || target.equals(actual)) {
                    continue;
                }
                if (edges.get(actual).add(target)) {
                    indegree.put(target, indegree.get(target) + 1);
                }
            }
        }
        PriorityQueue<String> ready = new PriorityQueue<>();
        for (Map.Entry<String, Integer> entry : indegree.entrySet()) {
            if (entry.getValue() == 0) {
                ready.add(entry.getKey());
            }
        }
        List<String> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            String current = ready.poll();
            ordered.add(current);
            for (String referenced : edges.get(current)) {
                int remaining = indegree.get(referenced) - 1;
                indegree.put(referenced, remaining);
                if (remaining == 0) {
                    ready.add(referenced);
                }
            }
        }
        if (ordered.size() < candidatesByLower.size()) {
            // 存在循环外键时稳定兜底：剩余表按表名排序追加。
            List<String> remaining = new ArrayList<>();
            for (String actual : candidatesByLower.values()) {
                if (!ordered.contains(actual)) {
                    remaining.add(actual);
                }
            }
            remaining.sort(Comparator.naturalOrder());
            ordered.addAll(remaining);
        }
        return ordered;
    }

    private static final class DeferredColumnChange {
        final boolean dropColumn;
        final TableModel table;
        final String columnName;
        final String detail;
        final ColumnModel column;

        private DeferredColumnChange(boolean dropColumn, TableModel table, String columnName,
                                     String detail, ColumnModel column) {
            this.dropColumn = dropColumn;
            this.table = table;
            this.columnName = columnName;
            this.detail = detail;
            this.column = column;
        }

        static DeferredColumnChange drop(TableModel table, String columnName, String detail) {
            return new DeferredColumnChange(true, table, columnName, detail, null);
        }

        static DeferredColumnChange modify(TableModel table, ColumnModel column) {
            return new DeferredColumnChange(false, table, column.getColumnName(), "", column);
        }
    }

    private static final class ForeignKeyEntry {
        final TableModel table;
        final ForeignKeyModel foreignKey;

        ForeignKeyEntry(TableModel table, ForeignKeyModel foreignKey) {
            this.table = table;
            this.foreignKey = foreignKey;
        }
    }
}
