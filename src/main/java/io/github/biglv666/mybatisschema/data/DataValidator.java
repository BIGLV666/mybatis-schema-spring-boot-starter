package io.github.biglv666.mybatisschema.data;

import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties;
import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.history.HistoryRecord;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.ForeignKeyModel;
import io.github.biglv666.mybatisschema.metadata.IndexModel;
import io.github.biglv666.mybatisschema.metadata.NamingStrategies;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 数据变更严格校验：定义校验、已执行历史校验、行级校验、批内冲突校验与数据库冲突预检。
 *
 * <p>所有问题汇总在返回结果中，不抛出数据库异常；调用方（{@link DataSynchronizer}）统一格式化抛出。</p>
 */
public class DataValidator {

    private final SqlDialect dialect;

    public DataValidator(SqlDialect dialect) {
        this.dialect = dialect;
    }

    /** 校验结果。 */
    public static class Result {
        private final List<String> errors = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();
        private final List<DataChangeDefinition> pending = new ArrayList<>();
        private final Map<DataChangeDefinition, ValidatedRows> validatedRows = new LinkedHashMap<>();

        public List<String> getErrors() {
            return Collections.unmodifiableList(new ArrayList<>(errors));
        }

        public List<String> getWarnings() {
            return Collections.unmodifiableList(new ArrayList<>(warnings));
        }

        /** 待执行的数据变更定义（按版本升序），即使校验有错也尽量列出。 */
        public List<DataChangeDefinition> getPending() {
            return Collections.unmodifiableList(new ArrayList<>(pending));
        }

        public Map<DataChangeDefinition, ValidatedRows> getValidatedRows() {
            return Collections.unmodifiableMap(new LinkedHashMap<>(validatedRows));
        }

        public ValidatedRows getValidatedRows(DataChangeDefinition definition) {
            return validatedRows.get(definition);
        }
    }

    private static final class DefState {
        final DataChangeDefinition definition;
        final TableModel table;
        List<?> rawRows = List.of();
        final List<Map<String, RowValue>> fullCells = new ArrayList<>();
        final List<Boolean> rowValid = new ArrayList<>();
        final Map<String, List<Boolean>> autoNonNull = new LinkedHashMap<>();
        ValidatedRows validated;
        final Map<String, Integer> insertIndex = new HashMap<>();

        DefState(DataChangeDefinition definition, TableModel table) {
            this.definition = definition;
            this.table = table;
        }
    }

    private static final class KeyRef {
        final DefState state;
        final int rowIndex;

        KeyRef(DefState state, int rowIndex) {
            this.state = state;
            this.rowIndex = rowIndex;
        }
    }

    private static final class KeyCandidate {
        final DefState state;
        final int rowIndex;
        final List<String> canonicalKey;
        final List<Object> sqlValues;
        final String display;
        final String location;

        KeyCandidate(DefState state, int rowIndex, List<String> canonicalKey,
                     List<Object> sqlValues, String display, String location) {
            this.state = state;
            this.rowIndex = rowIndex;
            this.canonicalKey = canonicalKey;
            this.sqlValues = sqlValues;
            this.display = display;
            this.location = location;
        }
    }

    private static final class FkRef {
        final DefState state;
        final int rowIndex;
        final ColumnModel sourceColumn;
        final RowValue cell;
        final TableModel targetTable;
        final ColumnModel targetColumn;

        FkRef(DefState state, int rowIndex, ColumnModel sourceColumn, RowValue cell,
              TableModel targetTable, ColumnModel targetColumn) {
            this.state = state;
            this.rowIndex = rowIndex;
            this.sourceColumn = sourceColumn;
            this.cell = cell;
            this.targetTable = targetTable;
            this.targetColumn = targetColumn;
        }
    }

    private static final class FkTargetGroup {
        final TableModel targetTable;
        final ColumnModel targetColumn;
        final Map<String, List<FkRef>> refsByKey = new LinkedHashMap<>();
        final Map<String, RowValue> valueByKey = new HashMap<>();

        FkTargetGroup(TableModel targetTable, ColumnModel targetColumn) {
            this.targetTable = targetTable;
            this.targetColumn = targetColumn;
        }

        void add(String canonicalKey, RowValue cell, FkRef ref) {
            refsByKey.computeIfAbsent(canonicalKey, k -> new ArrayList<>()).add(ref);
            valueByKey.putIfAbsent(canonicalKey, cell);
        }
    }

    private static final class FkResolution {
        final ResolvedFk resolved;
        final String error;

        private FkResolution(ResolvedFk resolved, String error) {
            this.resolved = resolved;
            this.error = error;
        }

        static FkResolution ok(ResolvedFk resolved) {
            return new FkResolution(resolved, null);
        }

        static FkResolution error(String message) {
            return new FkResolution(null, message);
        }
    }

    private static final class ResolvedFk {
        final ForeignKeyModel fk;
        final TableModel targetTable;
        final ColumnModel targetColumn;

        ResolvedFk(ForeignKeyModel fk, TableModel targetTable, ColumnModel targetColumn) {
            this.fk = fk;
            this.targetTable = targetTable;
            this.targetColumn = targetColumn;
        }
    }

    /**
     * 执行全部只读校验与（连接可用时的）数据库冲突预检。
     */
    public Result validate(Connection connection,
                           List<TableModel> tables,
                           List<DataChangeDefinition> definitions,
                           List<HistoryRecord> historyRecords,
                           MybatisSchemaProperties properties) {
        Result result = new Result();
        List<TableModel> tableList = new ArrayList<>();
        if (tables != null) {
            for (TableModel table : tables) {
                if (table != null) {
                    tableList.add(table);
                }
            }
        }
        Map<Class<?>, TableModel> tableByEntity = new LinkedHashMap<>();
        for (TableModel table : tableList) {
            if (table.getEntityClass() != null) {
                tableByEntity.putIfAbsent(table.getEntityClass(), table);
            }
        }
        List<DataChangeDefinition> defs = new ArrayList<>();
        if (definitions != null) {
            for (DataChangeDefinition definition : definitions) {
                if (definition != null) {
                    defs.add(definition);
                }
            }
        }
        defs.sort(Comparator
                .comparingInt(DataChangeDefinition::getVersion)
                .thenComparing(def -> def.getScript() == null ? "" : def.getScript())
                .thenComparing(def -> def.getEntityClass() == null ? "" : def.getEntityClass().getName()));

        // 1. 定义基础校验与版本号唯一性
        Map<Integer, List<DataChangeDefinition>> defsByVersion = new LinkedHashMap<>();
        for (DataChangeDefinition definition : defs) {
            defsByVersion.computeIfAbsent(definition.getVersion(), k -> new ArrayList<>()).add(definition);
            if (definition.getVersion() < 1) {
                result.errors.add("版本 " + definition.getVersion() + " (" + definition.getScript()
                        + ")：数据变更版本号必须 >= 1");
            }
            if (definition.getDescription() == null || definition.getDescription().trim().isEmpty()) {
                result.errors.add("版本 " + definition.getVersion() + " (" + definition.getScript()
                        + ")：数据变更描述不能为空");
            }
            if (definition.getScript() == null || definition.getScript().trim().isEmpty()) {
                result.errors.add("版本 " + definition.getVersion()
                        + "：数据变更 script 标识不能为空");
            }
            if (definition.getEntityClass() == null) {
                result.errors.add("版本 " + definition.getVersion() + " (" + definition.getScript()
                        + ")：无法解析数据变更的实体类型 T，请明确泛型或改用 @SeedData");
            } else if (!tableByEntity.containsKey(definition.getEntityClass())) {
                result.errors.add("版本 " + definition.getVersion() + " (" + definition.getScript()
                        + ")：实体类型 " + definition.getEntityClass().getName()
                        + " 不是受管实体（未在传入的表模型中找到）；请确认实体已标注 @Table/@Entity 且在扫描包内");
            }
        }
        for (Map.Entry<Integer, List<DataChangeDefinition>> entry : defsByVersion.entrySet()) {
            if (entry.getValue().size() <= 1) {
                continue;
            }
            StringBuilder sources = new StringBuilder();
            for (DataChangeDefinition def : entry.getValue()) {
                if (sources.length() > 0) {
                    sources.append("、");
                }
                sources.append(def.getScript() == null || def.getScript().isEmpty()
                        ? "未知来源" : def.getScript());
                sources.append("（实体 ")
                        .append(def.getEntityClass() == null ? "未知" : def.getEntityClass().getName())
                        .append("）");
            }
            result.errors.add("版本 " + entry.getKey() + " 重复定义：" + sources
                    + "；版本号必须全局唯一（DataMigration 与 @SeedData 共用版本号空间）");
        }

        // 2. 历史记录校验
        List<HistoryRecord> dataHistory = new ArrayList<>();
        if (historyRecords != null) {
            for (HistoryRecord record : historyRecords) {
                if (record != null && HistoryRecord.TYPE_DATA.equals(record.getType())) {
                    dataHistory.add(record);
                }
            }
        }
        dataHistory.sort(Comparator
                .comparingInt(HistoryRecord::getVersion)
                .thenComparing(record -> record.getInstalledRank() == null ? Integer.MAX_VALUE
                        : record.getInstalledRank()));
        Map<Integer, HistoryRecord> appliedByVersion = new LinkedHashMap<>();
        for (HistoryRecord record : dataHistory) {
            if (!record.isSuccess()) {
                result.errors.add("已执行数据变更历史存在失败记录：版本 " + record.getVersion()
                        + " (" + valueOrUnknown(record.getScript()) + ")，失败原因："
                        + valueOrUnknown(record.getErrorMessage())
                        + "；请人工确认数据库状态并处理该 history 记录后再启动");
                continue;
            }
            if (appliedByVersion.containsKey(record.getVersion())) {
                result.errors.add("已执行数据变更历史中版本 " + record.getVersion()
                        + " 存在多条成功 DATA 记录，请人工核对 history 表");
                continue;
            }
            appliedByVersion.put(record.getVersion(), record);
        }
        Set<Integer> definitionVersions = defsByVersion.keySet();
        for (Map.Entry<Integer, HistoryRecord> entry : appliedByVersion.entrySet()) {
            if (!definitionVersions.contains(entry.getKey())) {
                result.warnings.add("历史中存在已执行的数据变更版本 " + entry.getKey() + " ("
                        + valueOrUnknown(entry.getValue().getScript())
                        + ")，但当前代码中找不到对应定义；已执行的旧变更允许移除，如为误删请恢复原定义");
            }
        }

        boolean validateAppliedChecksum = properties != null && properties.getData() != null
                && properties.getData().isValidateAppliedChecksum();
        int batchSize = properties != null && properties.getData() != null
                ? Math.max(1, properties.getData().getBatchSize()) : 500;

        Map<DataChangeDefinition, DefState> pendingStates = new LinkedHashMap<>();
        for (DataChangeDefinition definition : defs) {
            TableModel table = definition.getEntityClass() == null
                    ? null : tableByEntity.get(definition.getEntityClass());
            if (table == null) {
                continue;
            }
            HistoryRecord applied = appliedByVersion.get(definition.getVersion());
            if (applied != null) {
                if (!Objects.equals(definition.getScript(), applied.getScript())) {
                    result.errors.add("版本 " + definition.getVersion()
                            + " 已执行的数据变更 script 不一致：history 记录为 '"
                            + valueOrUnknown(applied.getScript()) + "'，当前定义为 '"
                            + valueOrUnknown(definition.getScript())
                            + "'；已执行版本不能更换来源或实现类，请使用新版本号");
                }
                if (validateAppliedChecksum) {
                    int errorsBefore = result.errors.size();
                    DefState state = validateRows(definition, table, result.errors);
                    if (state != null) {
                        result.validatedRows.put(definition, state.validated);
                        if (result.errors.size() == errorsBefore) {
                            String checksum = InsertSqlBuilder.checksum(state.validated);
                            if (!Objects.equals(checksum, applied.getChecksum())) {
                                result.errors.add("版本 " + definition.getVersion() + " ("
                                        + definition.getScript()
                                        + ") 已执行数据变更的内容校验和不一致：history 记录为 "
                                        + valueOrUnknown(applied.getChecksum()) + "，当前计算为 " + checksum
                                        + "；已执行的变更不允许修改，请恢复原数据或新增版本号");
                            }
                        }
                    }
                }
            } else {
                result.pending.add(definition);
                DefState state = validateRows(definition, table, result.errors);
                if (state != null) {
                    pendingStates.put(definition, state);
                    result.validatedRows.put(definition, state.validated);
                }
            }
        }

        // 3. 批内检查（全部待执行行，不依赖数据库）
        if (!pendingStates.isEmpty()) {
            List<DefState> pendingList = new ArrayList<>(pendingStates.values());
            checkAutoIncrementMixing(pendingList, result.errors);
            checkPrimaryKeyDuplicates(pendingList, result.errors);
            checkUniqueDuplicates(pendingList, result.errors);
            checkForeignKeys(connection, pendingList, tableList, batchSize, result.errors);

            // 4. 数据库冲突预检
            boolean hasPendingRows = false;
            for (DefState state : pendingList) {
                if (state.validated != null && state.validated.getRowCount() > 0) {
                    hasPendingRows = true;
                    break;
                }
            }
            if (connection == null) {
                if (hasPendingRows) {
                    StringBuilder pendingRefs = new StringBuilder();
                    for (DataChangeDefinition pending : result.pending) {
                        if (pendingRefs.length() > 0) {
                            pendingRefs.append("、");
                        }
                        pendingRefs.append("版本 ").append(pending.getVersion())
                                .append(" (").append(pending.getScript()).append(")");
                    }
                    result.errors.add("存在待执行数据变更，但未提供数据库连接，无法执行数据库冲突预检（主键/唯一索引/外键）；待执行版本："
                            + pendingRefs);
                }
            } else {
                checkDatabasePrimaryKeyConflicts(connection, pendingList, batchSize, result.errors);
                checkDatabaseUniqueConflicts(connection, pendingList, batchSize, result.errors);
            }
        }
        return result;
    }

    private DefState validateRows(DataChangeDefinition definition, TableModel table, List<String> errors) {
        List<?> rawRows;
        try {
            rawRows = definition.rows();
        } catch (RuntimeException ex) {
            errors.add("版本 " + definition.getVersion() + " (" + definition.getScript()
                    + ") 获取数据行失败：" + SeedDataResolver.rootMessage(ex));
            return null;
        }
        DefState state = new DefState(definition, table);
        state.rawRows = rawRows == null ? List.of() : rawRows;
        List<ColumnModel> columns = table.getColumns();
        for (ColumnModel column : columns) {
            if (column.isAutoIncrement()) {
                state.autoNonNull.put(column.getColumnName(), new ArrayList<>());
            }
        }
        for (int rowIndex = 0; rowIndex < state.rawRows.size(); rowIndex++) {
            Object row = state.rawRows.get(rowIndex);
            Map<String, RowValue> cells = new LinkedHashMap<>();
            state.fullCells.add(cells);
            boolean valid = true;
            int rowNumber = rowIndex + 1;
            if (row == null) {
                errors.add(formatLocation(definition, rowNumber, null) + "：数据行不能为 null");
                fillNullCells(cells, columns);
                appendAutoPresence(state, null);
                state.rowValid.add(false);
                continue;
            }
            if (row.getClass() != table.getEntityClass()) {
                errors.add(formatLocation(definition, rowNumber, null)
                        + "：数据行实际类型 " + row.getClass().getName()
                        + " 与声明的实体类型 " + (table.getEntityClass() == null
                        ? "null" : table.getEntityClass().getName()) + " 不一致");
                fillNullCells(cells, columns);
                appendAutoPresence(state, null);
                state.rowValid.add(false);
                continue;
            }
            Map<String, Boolean> rowAutoPresence = new HashMap<>();
            for (ColumnModel column : columns) {
                if (column.isGenerated()) {
                    // 生成列由数据库按表达式计算，不读取实体值、不参与 INSERT。
                    cells.put(column.getColumnName(), RowValue.nullValue());
                    continue;
                }
                Object raw;
                try {
                    raw = column.readValue(row);
                } catch (Exception ex) {
                    errors.add(formatFieldError(definition, rowNumber, table, column,
                            "读取字段值失败：" + SeedDataResolver.rootMessage(ex)));
                    cells.put(column.getColumnName(), RowValue.nullValue());
                    valid = false;
                    continue;
                }
                if (column.isAutoIncrement()) {
                    rowAutoPresence.put(column.getColumnName(), raw != null);
                }
                DataValueConverter.Result converted = DataValueConverter.convert(column, raw);
                if (converted.hasError()) {
                    errors.add(formatFieldError(definition, rowNumber, table, column, converted.getError()));
                    cells.put(column.getColumnName(), RowValue.nullValue());
                    valid = false;
                    continue;
                }
                RowValue value = converted.getValue();
                if (column.isAutoIncrement() && !value.isNull() && !value.isDefault()) {
                    Object bound = value.getValue();
                    if (!(bound instanceof Byte || bound instanceof Short
                            || bound instanceof Integer || bound instanceof Long)
                            || ((Number) bound).longValue() <= 0) {
                        errors.add(formatFieldError(definition, rowNumber, table, column,
                                "自增列值必须为正整数，当前为 " + DataValueConverter.displayValue(bound)));
                        cells.put(column.getColumnName(), RowValue.nullValue());
                        valid = false;
                        continue;
                    }
                }
                cells.put(column.getColumnName(), value);
            }
            for (String autoColumn : state.autoNonNull.keySet()) {
                state.autoNonNull.get(autoColumn).add(rowAutoPresence.get(autoColumn));
            }
            state.rowValid.add(valid);
        }

        List<ColumnModel> insertColumns = new ArrayList<>();
        for (ColumnModel column : columns) {
            if (column.isGenerated()) {
                continue;
            }
            if (column.isAutoIncrement()) {
                boolean anyNonNull = false;
                for (Map<String, RowValue> cells : state.fullCells) {
                    RowValue value = cells.get(column.getColumnName());
                    if (value != null && !value.isNull()) {
                        anyNonNull = true;
                        break;
                    }
                }
                if (!anyNonNull) {
                    continue;
                }
            }
            insertColumns.add(column);
        }
        List<List<RowValue>> rows = new ArrayList<>(state.fullCells.size());
        for (Map<String, RowValue> cells : state.fullCells) {
            List<RowValue> rowValues = new ArrayList<>(insertColumns.size());
            for (ColumnModel column : insertColumns) {
                RowValue value = cells.get(column.getColumnName());
                rowValues.add(value == null ? RowValue.nullValue() : value);
            }
            rows.add(rowValues);
        }
        state.validated = new ValidatedRows(definition, table, insertColumns, rows, state.rowValid);
        state.insertIndex.clear();
        for (int i = 0; i < insertColumns.size(); i++) {
            state.insertIndex.put(insertColumns.get(i).getColumnName(), i);
        }
        return state;
    }

    private static void fillNullCells(Map<String, RowValue> cells, List<ColumnModel> columns) {
        for (ColumnModel column : columns) {
            cells.put(column.getColumnName(), RowValue.nullValue());
        }
    }

    private static void appendAutoPresence(DefState state, Boolean presence) {
        for (List<Boolean> values : state.autoNonNull.values()) {
            values.add(presence);
        }
    }

    private static RowValue insertedCell(DefState state, int rowIndex, String columnName) {
        if (state.validated == null || rowIndex < 0 || rowIndex >= state.validated.getRowCount()) {
            return null;
        }
        Integer index = state.insertIndex.get(columnName);
        if (index == null) {
            return null;
        }
        return state.validated.getRows().get(rowIndex).get(index);
    }

    // ------------------------------------------------------------------
    // 批内检查
    // ------------------------------------------------------------------

    private static final class AutoFirst {
        final DefState state;
        final int rowIndex;
        final boolean isNull;

        AutoFirst(DefState state, int rowIndex, boolean isNull) {
            this.state = state;
            this.rowIndex = rowIndex;
            this.isNull = isNull;
        }
    }

    private void checkAutoIncrementMixing(List<DefState> pendingStates, List<String> errors) {
        Map<String, AutoFirst> firstByColumn = new LinkedHashMap<>();
        for (DefState state : pendingStates) {
            if (state.validated == null) {
                continue;
            }
            for (ColumnModel column : state.table.getColumns()) {
                if (!column.isAutoIncrement()) {
                    continue;
                }
                String key = state.table.getTableName() + "\u0000" + column.getColumnName();
                List<Boolean> presenceList = state.autoNonNull.get(column.getColumnName());
                if (presenceList == null) {
                    continue;
                }
                for (int rowIndex = 0; rowIndex < presenceList.size(); rowIndex++) {
                    Boolean nonNull = presenceList.get(rowIndex);
                    if (nonNull == null) {
                        continue;
                    }
                    boolean isNull = !nonNull;
                    AutoFirst first = firstByColumn.get(key);
                    if (first == null) {
                        firstByColumn.put(key, new AutoFirst(state, rowIndex, isNull));
                    } else if (first.isNull != isNull) {
                        errors.add(formatFieldError(state.definition, rowIndex + 1, state.table, column,
                                "自增列在同一批待执行数据中不能部分为 null、部分为非 null（首次出现于"
                                        + firstRef(first.state, first.rowIndex,
                                        state.definition.getVersion())
                                        + "）；请全部留空由数据库生成或全部显式指定正整数"));
                    }
                }
            }
        }
    }

    private void checkPrimaryKeyDuplicates(List<DefState> pendingStates, List<String> errors) {
        Map<String, List<DefState>> groups = groupByTableName(pendingStates);
        for (Map.Entry<String, List<DefState>> entry : groups.entrySet()) {
            List<DefState> states = entry.getValue();
            TableModel table = states.get(0).table;
            List<ColumnModel> pkColumns = table.getPrimaryKeyColumns();
            if (pkColumns == null || pkColumns.isEmpty()) {
                continue;
            }
            Map<List<String>, KeyRef> seen = new LinkedHashMap<>();
            for (DefState state : states) {
                if (state.validated == null) {
                    continue;
                }
                for (int rowIndex = 0; rowIndex < state.validated.getRowCount(); rowIndex++) {
                    List<String> key = new ArrayList<>(pkColumns.size());
                    List<RowValue> cells = new ArrayList<>(pkColumns.size());
                    boolean skip = false;
                    for (ColumnModel column : pkColumns) {
                        RowValue cell = insertedCell(state, rowIndex, column.getColumnName());
                        if (cell == null || cell.isNull() || cell.isDefault()) {
                            skip = true;
                            break;
                        }
                        key.add(DataValueConverter.keyCanonical(cell.getValue()));
                        cells.add(cell);
                    }
                    if (skip) {
                        continue;
                    }
                    KeyRef first = seen.get(key);
                    if (first == null) {
                        seen.put(key, new KeyRef(state, rowIndex));
                        continue;
                    }
                    String location = pkColumns.size() == 1
                            ? tableFieldName(table, pkColumns.get(0))
                            : table.getTableName() + "(" + joinFieldNames(pkColumns) + ")";
                    errors.add(formatLocation(state.definition, rowIndex + 1, location)
                            + "：与" + firstRef(first.state, first.rowIndex, state.definition.getVersion())
                            + "主键重复 (" + displayPairs(pkColumns, cells) + ")");
                }
            }
        }
    }

    private void checkUniqueDuplicates(List<DefState> pendingStates, List<String> errors) {
        Map<String, List<DefState>> groups = groupByTableName(pendingStates);
        for (Map.Entry<String, List<DefState>> entry : groups.entrySet()) {
            List<DefState> states = entry.getValue();
            TableModel table = states.get(0).table;
            for (IndexModel index : table.getIndexes()) {
                if (index == null || !index.isUnique()) {
                    continue;
                }
                List<ColumnModel> columns = index.getColumns();
                if (columns == null || columns.isEmpty()) {
                    continue;
                }
                if (containsGeneratedColumn(columns)) {
                    // 生成列值由数据库计算，批内无法推导，交由执行阶段数据库唯一约束兜底。
                    continue;
                }
                String indexName = index.getName() == null || index.getName().isEmpty()
                        ? null : index.getName();
                String location = columns.size() == 1
                        ? tableFieldName(table, columns.get(0))
                        : table.getTableName() + "(" + joinFieldNames(columns) + ")";
                Map<List<String>, KeyRef> seen = new LinkedHashMap<>();
                for (DefState state : states) {
                    if (state.validated == null) {
                        continue;
                    }
                    for (int rowIndex = 0; rowIndex < state.validated.getRowCount(); rowIndex++) {
                        List<String> key = new ArrayList<>(columns.size());
                        List<RowValue> cells = new ArrayList<>(columns.size());
                        boolean skip = false;
                        for (ColumnModel column : columns) {
                            RowValue cell = insertedCell(state, rowIndex, column.getColumnName());
                            if (cell == null || cell.isNull()) {
                                skip = true;
                                break;
                            }
                            key.add(cell.isDefault() ? "DEFAULT"
                                    : DataValueConverter.keyCanonical(cell.getValue()));
                            cells.add(cell);
                        }
                        if (skip) {
                            continue;
                        }
                        KeyRef first = seen.get(key);
                        if (first == null) {
                            seen.put(key, new KeyRef(state, rowIndex));
                            continue;
                        }
                        String indexDesc = indexName != null ? indexName : "(" + joinFieldNames(columns) + ")";
                        errors.add(formatLocation(state.definition, rowIndex + 1, location)
                                + "：与" + firstRef(first.state, first.rowIndex, state.definition.getVersion())
                                + "唯一索引 " + indexDesc + " 重复 (" + displayPairs(columns, cells) + ")");
                    }
                }
            }
        }
    }

    private void checkForeignKeys(Connection connection,
                                  List<DefState> pendingStates,
                                  List<TableModel> allTables,
                                  int batchSize,
                                  List<String> errors) {
        Map<String, Set<String>> pendingValues = new HashMap<>();
        Map<String, FkTargetGroup> groups = new LinkedHashMap<>();
        Map<ForeignKeyModel, FkResolution> resolutionCache = new IdentityHashMap<>();
        Set<String> unresolvedReported = new HashSet<>();
        for (DefState state : pendingStates) {
            if (state.validated == null) {
                continue;
            }
            List<ResolvedFk> resolvedFks = new ArrayList<>();
            for (ForeignKeyModel fk : state.table.getForeignKeys()) {
                if (fk == null) {
                    continue;
                }
                FkResolution resolution = resolutionCache.computeIfAbsent(fk,
                        key -> resolveFk(key, allTables));
                if (resolution.resolved == null) {
                    String reportKey = state.definition.getVersion() + "\u0000" + state.table.getTableName()
                            + "\u0000" + (fk.getColumn() == null ? "" : fk.getColumn().getColumnName());
                    if (unresolvedReported.add(reportKey)) {
                        errors.add("版本 " + state.definition.getVersion() + " ("
                                + state.definition.getScript() + ") 表 " + state.table.getTableName()
                                + "：" + (fk.getColumn() == null ? "外键" : tableFieldName(state.table, fk.getColumn()))
                                + " 无法解析外键目标：" + resolution.error);
                    }
                    continue;
                }
                resolvedFks.add(resolution.resolved);
            }
            for (int rowIndex = 0; rowIndex < state.validated.getRowCount(); rowIndex++) {
                for (ResolvedFk resolved : resolvedFks) {
                    ColumnModel sourceColumn = resolved.fk.getColumn();
                    if (sourceColumn == null) {
                        continue;
                    }
                    RowValue cell = insertedCell(state, rowIndex, sourceColumn.getColumnName());
                    if (cell == null || cell.isNull() || cell.isDefault()) {
                        continue;
                    }
                    String canonical = DataValueConverter.keyCanonical(cell.getValue());
                    String targetKey = tableColumnKey(resolved.targetTable, resolved.targetColumn);
                    Set<String> available = pendingValues.get(targetKey);
                    if (available != null && available.contains(canonical)) {
                        continue;
                    }
                    FkTargetGroup group = groups.computeIfAbsent(targetKey,
                            k -> new FkTargetGroup(resolved.targetTable, resolved.targetColumn));
                    group.add(canonical, cell, new FkRef(state, rowIndex, sourceColumn, cell,
                            resolved.targetTable, resolved.targetColumn));
                }
                if (!state.validated.isRowValid(rowIndex)) {
                    continue;
                }
                // 本行校验完后再加入可用目标值：同行不算、同版本后行不算、更小版本/同版本前行算
                List<ColumnModel> columns = state.validated.getColumns();
                List<RowValue> rowValues = state.validated.getRows().get(rowIndex);
                for (int i = 0; i < columns.size(); i++) {
                    RowValue cell = rowValues.get(i);
                    if (cell == null || cell.isNull() || cell.isDefault()) {
                        continue;
                    }
                    String key = tableColumnKey(state.table, columns.get(i));
                    pendingValues.computeIfAbsent(key, k -> new HashSet<>())
                            .add(DataValueConverter.keyCanonical(cell.getValue()));
                }
            }
        }
        if (connection == null) {
            return;
        }
        for (FkTargetGroup group : groups.values()) {
            queryForeignKeyTargets(connection, group, batchSize, errors);
        }
    }

    private FkResolution resolveFk(ForeignKeyModel fk, List<TableModel> allTables) {
        if (fk == null) {
            return FkResolution.error("外键模型为空");
        }
        if (fk.getColumn() == null) {
            return FkResolution.error("外键缺少源列");
        }
        TableModel targetTable = fk.getTargetTable();
        if (targetTable == null) {
            Class<?> targetEntity = fk.getTargetEntityClass();
            if (targetEntity != null) {
                for (TableModel table : allTables) {
                    if (table.getEntityClass() == targetEntity) {
                        targetTable = table;
                        break;
                    }
                }
            }
        }
        if (targetTable == null) {
            return FkResolution.error("目标实体 "
                    + (fk.getTargetEntityClass() == null ? "未知" : fk.getTargetEntityClass().getName())
                    + " 不在已扫描的受管表中");
        }
        ColumnModel targetColumn = fk.getTargetColumn();
        if (targetColumn == null) {
            String raw = fk.getTargetFieldRaw() == null ? "" : fk.getTargetFieldRaw().trim();
            if (raw.isEmpty()) {
                targetColumn = targetTable.getSinglePrimaryKey();
                if (targetColumn == null) {
                    return FkResolution.error("目标表 " + targetTable.getTableName()
                            + " 没有单列主键，必须显式指定 targetField");
                }
            } else {
                String normalized = NamingStrategies.normalizeReference(raw);
                Map<String, ColumnModel> matches = new LinkedHashMap<>();
                for (ColumnModel column : targetTable.getColumns()) {
                    boolean match = raw.equals(column.getFieldName())
                            || raw.equals(column.getColumnName())
                            || normalized.equals(column.getColumnName())
                            || (column.getFieldName() != null && normalized.equals(
                            NamingStrategies.normalizeReference(column.getFieldName())));
                    if (match) {
                        matches.put(column.getColumnName(), column);
                    }
                }
                if (matches.isEmpty()) {
                    return FkResolution.error("目标字段 '" + raw + "' 在目标表 "
                            + targetTable.getTableName() + " 中找不到匹配列");
                }
                if (matches.size() > 1) {
                    return FkResolution.error("目标字段 '" + raw + "' 在目标表 "
                            + targetTable.getTableName() + " 中匹配到多个列：" + matches.keySet());
                }
                targetColumn = matches.values().iterator().next();
            }
        }
        return FkResolution.ok(new ResolvedFk(fk, targetTable, targetColumn));
    }

    private void queryForeignKeyTargets(Connection connection,
                                        FkTargetGroup group,
                                        int batchSize,
                                        List<String> errors) {
        List<String> allKeys = new ArrayList<>(group.refsByKey.keySet());
        int chunkSize = Math.max(1, batchSize);
        String quotedTable = dialect.quoteIdentifier(group.targetTable.getTableName());
        String quotedColumn = dialect.quoteIdentifier(group.targetColumn.getColumnName());
        Set<String> found = new HashSet<>();
        for (int start = 0; start < allKeys.size(); start += chunkSize) {
            int end = Math.min(start + chunkSize, allKeys.size());
            List<String> chunk = allKeys.subList(start, end);
            StringBuilder sql = new StringBuilder("SELECT ").append(quotedColumn)
                    .append(" FROM ").append(quotedTable).append(" WHERE ").append(quotedColumn)
                    .append(" IN (");
            for (int i = 0; i < chunk.size(); i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                sql.append('?');
            }
            sql.append(')');
            FkRef firstRef = group.refsByKey.get(chunk.get(0)).get(0);
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                for (int i = 0; i < chunk.size(); i++) {
                    RowValue cell = group.valueByKey.get(chunk.get(i));
                    ps.setObject(i + 1, cell == null ? null : cell.getValue());
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Object raw = rs.getObject(1);
                        String dbKey = DataValueConverter.dbValueKeyCanonical(group.targetColumn, raw);
                        found.add(dbKey);
                        found.add(ciMatchKey(group.targetColumn, dbKey));
                    }
                }
            } catch (SQLException ex) {
                errors.add(formatLocation(firstRef.state.definition, firstRef.rowIndex + 1,
                        tableFieldName(firstRef.state.table, firstRef.sourceColumn))
                        + "：查询外键目标 " + group.targetTable.getTableName() + "."
                        + group.targetColumn.getColumnName() + " 失败：" + dbReason(ex));
                return;
            }
            for (String canonical : chunk) {
                if (found.contains(canonical)
                        || found.contains(ciMatchKey(group.targetColumn, canonical))) {
                    continue;
                }
                for (FkRef ref : group.refsByKey.get(canonical)) {
                    String targetDisplay = group.targetTable.getTableName() + "."
                            + group.targetColumn.getColumnName();
                    errors.add(formatLocation(ref.state.definition, ref.rowIndex + 1,
                            tableFieldName(ref.state.table, ref.sourceColumn))
                            + "：外键值 " + DataValueConverter.displayRowValue(ref.cell)
                            + " 在 " + targetDisplay
                            + " 中不存在；请调整版本号或数据顺序，使目标行先于当前行插入，或确认数据库目标数据已存在");
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 数据库冲突预检
    // ------------------------------------------------------------------

    private void checkDatabasePrimaryKeyConflicts(Connection connection,
                                                  List<DefState> pendingStates,
                                                  int batchSize,
                                                  List<String> errors) {
        Map<String, List<DefState>> groups = groupByTableName(pendingStates);
        for (Map.Entry<String, List<DefState>> entry : groups.entrySet()) {
            List<DefState> states = entry.getValue();
            TableModel table = states.get(0).table;
            List<ColumnModel> pkColumns = table.getPrimaryKeyColumns();
            if (pkColumns == null || pkColumns.isEmpty()) {
                continue;
            }
            String location = pkColumns.size() == 1
                    ? tableFieldName(table, pkColumns.get(0))
                    : table.getTableName() + "(" + joinFieldNames(pkColumns) + ")";
            List<KeyCandidate> candidates = new ArrayList<>();
            for (DefState state : states) {
                if (state.validated == null) {
                    continue;
                }
                for (int rowIndex = 0; rowIndex < state.validated.getRowCount(); rowIndex++) {
                    List<String> canonical = new ArrayList<>(pkColumns.size());
                    List<Object> sqlValues = new ArrayList<>(pkColumns.size());
                    List<RowValue> cells = new ArrayList<>(pkColumns.size());
                    boolean skip = false;
                    for (ColumnModel column : pkColumns) {
                        RowValue cell = insertedCell(state, rowIndex, column.getColumnName());
                        if (cell == null || cell.isNull() || cell.isDefault()) {
                            skip = true;
                            break;
                        }
                        canonical.add(DataValueConverter.keyCanonical(cell.getValue()));
                        sqlValues.add(cell.getValue());
                        cells.add(cell);
                    }
                    if (skip) {
                        continue;
                    }
                    candidates.add(new KeyCandidate(state, rowIndex, canonical, sqlValues,
                            displayPairs(pkColumns, cells), location));
                }
            }
            Set<KeyCandidate> existing = findExistingKeys(connection, table.getTableName(),
                    pkColumns, candidates, batchSize, errors);
            for (KeyCandidate candidate : candidates) {
                if (existing.contains(candidate)) {
                    errors.add(formatLocation(candidate.state.definition, candidate.rowIndex + 1,
                            candidate.location) + "：主键值已存在于数据库 (" + candidate.display + ")");
                }
            }
        }
    }

    private void checkDatabaseUniqueConflicts(Connection connection,
                                              List<DefState> pendingStates,
                                              int batchSize,
                                              List<String> errors) {
        Map<String, List<DefState>> groups = groupByTableName(pendingStates);
        for (Map.Entry<String, List<DefState>> entry : groups.entrySet()) {
            List<DefState> states = entry.getValue();
            TableModel table = states.get(0).table;
            for (IndexModel index : table.getIndexes()) {
                if (index == null || !index.isUnique()) {
                    continue;
                }
                List<ColumnModel> columns = index.getColumns();
                if (columns == null || columns.isEmpty()) {
                    continue;
                }
                if (containsGeneratedColumn(columns)) {
                    // 生成列不参与 INSERT，无法按声明值预检数据库冲突；执行时由唯一索引兜底。
                    continue;
                }
                String indexName = index.getName() == null || index.getName().isEmpty()
                        ? null : index.getName();
                String indexDesc = indexName != null ? indexName : "(" + joinFieldNames(columns) + ")";
                String location = columns.size() == 1
                        ? tableFieldName(table, columns.get(0))
                        : table.getTableName() + "(" + joinFieldNames(columns) + ")";
                List<KeyCandidate> candidates = new ArrayList<>();
                for (DefState state : states) {
                    if (state.validated == null) {
                        continue;
                    }
                    for (int rowIndex = 0; rowIndex < state.validated.getRowCount(); rowIndex++) {
                        List<String> canonical = new ArrayList<>(columns.size());
                        List<Object> sqlValues = new ArrayList<>(columns.size());
                        List<RowValue> cells = new ArrayList<>(columns.size());
                        boolean skip = false;
                        for (ColumnModel column : columns) {
                            RowValue cell = insertedCell(state, rowIndex, column.getColumnName());
                            if (cell == null || cell.isNull() || cell.isDefault()) {
                                skip = true;
                                break;
                            }
                            canonical.add(DataValueConverter.keyCanonical(cell.getValue()));
                            sqlValues.add(cell.getValue());
                            cells.add(cell);
                        }
                        if (skip) {
                            continue;
                        }
                        candidates.add(new KeyCandidate(state, rowIndex, canonical, sqlValues,
                                displayPairs(columns, cells), location));
                    }
                }
                Set<KeyCandidate> existing = findExistingKeys(connection, table.getTableName(),
                        columns, candidates, batchSize, errors);
                for (KeyCandidate candidate : candidates) {
                    if (existing.contains(candidate)) {
                        errors.add(formatLocation(candidate.state.definition, candidate.rowIndex + 1,
                                candidate.location) + "：唯一索引 " + indexDesc
                                + " 的值已存在于数据库 (" + candidate.display + ")");
                    }
                }
            }
        }
    }

    /**
     * 分块查询目标表中已存在的键组合，返回命中的候选；查询异常以中文错误写入 errors。
     */
    private Set<KeyCandidate> findExistingKeys(Connection connection,
                                               String targetTableName,
                                               List<ColumnModel> keyColumns,
                                               List<KeyCandidate> candidates,
                                               int batchSize,
                                               List<String> errors) {
        Set<KeyCandidate> matched = Collections.newSetFromMap(new IdentityHashMap<>());
        if (candidates.isEmpty() || keyColumns.isEmpty()) {
            return matched;
        }
        int chunkSize = Math.max(1, batchSize / keyColumns.size());
        String quotedTable = dialect.quoteIdentifier(targetTableName);
        StringBuilder selectColumns = new StringBuilder();
        for (int i = 0; i < keyColumns.size(); i++) {
            if (i > 0) {
                selectColumns.append(", ");
            }
            selectColumns.append(dialect.quoteIdentifier(keyColumns.get(i).getColumnName()));
        }
        for (int start = 0; start < candidates.size(); start += chunkSize) {
            int end = Math.min(start + chunkSize, candidates.size());
            List<KeyCandidate> chunk = candidates.subList(start, end);
            StringBuilder sql = new StringBuilder("SELECT ").append(selectColumns)
                    .append(" FROM ").append(quotedTable).append(" WHERE ");
            if (keyColumns.size() == 1) {
                String col = dialect.quoteIdentifier(keyColumns.get(0).getColumnName());
                sql.append(col).append(" IN (");
                for (int i = 0; i < chunk.size(); i++) {
                    if (i > 0) {
                        sql.append(", ");
                    }
                    sql.append('?');
                }
                sql.append(')');
            } else {
                for (int row = 0; row < chunk.size(); row++) {
                    if (row > 0) {
                        sql.append(" OR ");
                    }
                    sql.append('(');
                    for (int c = 0; c < keyColumns.size(); c++) {
                        if (c > 0) {
                            sql.append(" AND ");
                        }
                        sql.append(dialect.quoteIdentifier(keyColumns.get(c).getColumnName()))
                                .append(" = ?");
                    }
                    sql.append(')');
                }
            }
            Map<List<String>, List<KeyCandidate>> exactMap = new LinkedHashMap<>();
            Map<List<String>, List<KeyCandidate>> ciMap = new LinkedHashMap<>();
            for (KeyCandidate candidate : chunk) {
                exactMap.computeIfAbsent(candidate.canonicalKey, k -> new ArrayList<>()).add(candidate);
                List<String> ciKey = new ArrayList<>(candidate.canonicalKey.size());
                for (int c = 0; c < keyColumns.size(); c++) {
                    ciKey.add(ciMatchKey(keyColumns.get(c), candidate.canonicalKey.get(c)));
                }
                ciMap.computeIfAbsent(ciKey, k -> new ArrayList<>()).add(candidate);
            }
            try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
                int index = 1;
                for (KeyCandidate candidate : chunk) {
                    for (Object value : candidate.sqlValues) {
                        ps.setObject(index++, value);
                    }
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        List<String> dbKey = new ArrayList<>(keyColumns.size());
                        List<String> dbCiKey = new ArrayList<>(keyColumns.size());
                        for (int c = 0; c < keyColumns.size(); c++) {
                            Object raw = rs.getObject(c + 1);
                            String part = DataValueConverter.dbValueKeyCanonical(keyColumns.get(c), raw);
                            dbKey.add(part);
                            dbCiKey.add(ciMatchKey(keyColumns.get(c), part));
                        }
                        List<KeyCandidate> exact = exactMap.get(dbKey);
                        if (exact != null) {
                            matched.addAll(exact);
                        }
                        List<KeyCandidate> ci = ciMap.get(dbCiKey);
                        if (ci != null) {
                            matched.addAll(ci);
                        }
                    }
                }
            } catch (SQLException ex) {
                KeyCandidate first = chunk.get(0);
                errors.add(formatLocation(first.state.definition, first.rowIndex + 1, first.location)
                        + "：查询表 " + targetTableName + " 的数据库冲突失败：" + dbReason(ex));
                return matched;
            }
        }
        return matched;
    }

    private static String ciMatchKey(ColumnModel column, String canonical) {
        if (column == null || canonical == null) {
            return canonical;
        }
        SqlType sqlType = column.getSqlType();
        boolean stringType = sqlType == SqlType.CHAR || sqlType == SqlType.VARCHAR
                || sqlType == SqlType.TEXT || sqlType == SqlType.MEDIUMTEXT
                || sqlType == SqlType.LONGTEXT || sqlType == SqlType.JSON;
        if (stringType && canonical.startsWith("String:")) {
            return "String:" + canonical.substring("String:".length()).toLowerCase(Locale.ROOT);
        }
        return canonical;
    }

    // ------------------------------------------------------------------
    // 格式化辅助
    // ------------------------------------------------------------------

    private static boolean containsGeneratedColumn(List<ColumnModel> columns) {
        for (ColumnModel column : columns) {
            if (column != null && column.isGenerated()) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, List<DefState>> groupByTableName(List<DefState> states) {
        Map<String, List<DefState>> groups = new LinkedHashMap<>();
        for (DefState state : states) {
            groups.computeIfAbsent(state.table.getTableName(), k -> new ArrayList<>()).add(state);
        }
        return groups;
    }

    private static String tableFieldName(TableModel table, ColumnModel column) {
        String field = column.getFieldName() != null && !column.getFieldName().isEmpty()
                ? column.getFieldName() : column.getColumnName();
        return table.getTableName() + "." + field;
    }

    private static String joinFieldNames(List<ColumnModel> columns) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            ColumnModel column = columns.get(i);
            sb.append(column.getFieldName() != null && !column.getFieldName().isEmpty()
                    ? column.getFieldName() : column.getColumnName());
        }
        return sb.toString();
    }

    private static String displayPairs(List<ColumnModel> columns, List<RowValue> cells) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(columns.get(i).getColumnName()).append('=')
                    .append(DataValueConverter.displayRowValue(cells.get(i)));
        }
        return sb.toString();
    }

    private static String tableColumnKey(TableModel table, ColumnModel column) {
        return table.getTableName() + "\u0000" + column.getColumnName();
    }

    private static String formatLocation(DataChangeDefinition definition, int rowNumber, String location) {
        StringBuilder sb = new StringBuilder();
        sb.append("版本 ").append(definition.getVersion())
                .append(" (").append(definition.getScript()).append(") 第 ")
                .append(rowNumber).append(" 行");
        if (location != null && !location.isEmpty()) {
            sb.append(' ').append(location);
        }
        return sb.toString();
    }

    private static String formatFieldError(DataChangeDefinition definition, int rowNumber,
                                           TableModel table, ColumnModel column, String reason) {
        return formatLocation(definition, rowNumber, tableFieldName(table, column)) + "：" + reason;
    }

    private static String firstRef(DefState first, int rowIndex, int currentVersion) {
        if (first.definition.getVersion() == currentVersion) {
            return "第 " + (rowIndex + 1) + " 行";
        }
        return "版本 " + first.definition.getVersion() + " (" + first.definition.getScript()
                + ") 第 " + (rowIndex + 1) + " 行";
    }

    private static String valueOrUnknown(String value) {
        return value == null || value.isEmpty() ? "未知" : value;
    }

    static String dbReason(Throwable ex) {
        String message = ex.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = ex.getClass().getName();
        }
        message = message.replace('\r', ' ').replace('\n', ' ').trim();
        if (ex instanceof SQLException) {
            SQLException sql = (SQLException) ex;
            return message + "（SQLState=" + sql.getSQLState() + "，错误码=" + sql.getErrorCode() + "）";
        }
        return message;
    }
}
