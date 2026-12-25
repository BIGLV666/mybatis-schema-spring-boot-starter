package io.github.biglv666.mybatisschema.db;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * H2（MySQL 兼容模式）数据库结构读取器，基于 JDBC {@link DatabaseMetaData}。
 * <p>
 * H2 元数据存在以下特性，读取时统一归一化：
 * <ul>
 *     <li>{@code FLOAT}/{@code DOUBLE} 都报告为 {@code DOUBLE PRECISION}，统一为 DOUBLE；</li>
 *     <li>{@code DATETIME}/{@code TIMESTAMP} 都报告为 {@code TIMESTAMP}，统一为 DATETIME；</li>
 *     <li>{@code TEXT}/{@code MEDIUMTEXT}/{@code LONGTEXT} 都报告为长度为 10 亿的 {@code CHARACTER VARYING}，统一为 TEXT；</li>
 *     <li>唯一索引/唯一约束的元数据索引名带 {@code _INDEX_<base36>} 后缀，读取时剥离；</li>
 *     <li>主键索引 {@code PRIMARY_KEY_*} 与 H2 为外键自动创建的支持索引会被过滤；</li>
 *     <li>{@code NO ACTION} 被报告为 {@code RESTRICT}，由 {@link io.github.biglv666.mybatisschema.dialect.H2Dialect} 做等价比较。</li>
 * </ul>
 */
public class H2SchemaReader implements SchemaReader {

    private static final Pattern H2_INDEX_SUFFIX = Pattern.compile("_INDEX_[0-9A-Z]+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMERIC_LITERAL =
            Pattern.compile("^[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?$");
    private static final long H2_CLOB_SIZE = 1_000_000_000L;

    public H2SchemaReader() {
    }

    @Override
    public DbSchema read(Connection connection, Collection<String> managedTableNames) throws SQLException {
        if (connection == null) {
            throw new MybatisSchemaException("[数据库读取失败] 数据库连接不能为空");
        }
        String catalog = connection.getCatalog();
        String schema = connection.getSchema();
        DatabaseMetaData metaData = connection.getMetaData();

        Map<String, TableInfo> allTablesByLower = new LinkedHashMap<>();
        try (ResultSet rs = metaData.getTables(catalog, schema, "%", new String[]{"TABLE"})) {
            while (rs.next()) {
                String tableSchem = rs.getString("TABLE_SCHEM");
                if (tableSchem != null && "INFORMATION_SCHEMA".equalsIgnoreCase(tableSchem)) {
                    continue;
                }
                if (schema != null && tableSchem != null && !schema.equalsIgnoreCase(tableSchem)) {
                    continue;
                }
                String tableType = rs.getString("TABLE_TYPE");
                if (tableType != null && !"BASE TABLE".equalsIgnoreCase(tableType)
                        && !"TABLE".equalsIgnoreCase(tableType)) {
                    continue;
                }
                String tableName = rs.getString("TABLE_NAME");
                if (tableName == null || tableName.isEmpty()) {
                    continue;
                }
                String remarks = rs.getString("REMARKS");
                allTablesByLower.putIfAbsent(lower(tableName),
                        new TableInfo(tableName, remarks == null ? "" : remarks));
            }
        }

        Map<String, String> canonicalManaged = new LinkedHashMap<>();
        for (String managed : managedTableNames) {
            canonicalManaged.putIfAbsent(lower(managed), managed);
        }

        Map<String, DbTable> managedTables = new LinkedHashMap<>();
        Set<String> otherTables = new LinkedHashSet<>();
        for (TableInfo info : allTablesByLower.values()) {
            String canonical = canonicalManaged.get(lower(info.name));
            if (canonical == null) {
                otherTables.add(info.name);
                continue;
            }
            managedTables.put(canonical, readTable(connection, metaData, catalog, schema, info, canonicalManaged));
        }

        Map<String, Set<String>> dependencies = readOtherTableDependencies(
                metaData, catalog, schema, allTablesByLower.values(), otherTables);
        return new ExtendedDbSchema(managedTables, otherTables, dependencies);
    }

    private DbTable readTable(Connection connection,
                              DatabaseMetaData metaData,
                              String catalog,
                              String schema,
                              TableInfo info,
                              Map<String, String> canonicalManaged) throws SQLException {
        String tableName = info.name;
        Map<String, DbColumn> columns = readColumns(metaData, catalog, schema, tableName);
        List<String> primaryKeyColumns = new ArrayList<>();
        String primaryKeyName = readPrimaryKey(metaData, catalog, schema, tableName, primaryKeyColumns);
        Map<String, DbForeignKey> foreignKeys = readForeignKeys(metaData, catalog, schema, tableName, canonicalManaged);
        Map<String, DbIndex> indexes = readIndexes(metaData, catalog, schema, tableName,
                foreignKeys.keySet(), primaryKeyName);
        return new DbTable(tableName, info.comment, "", "", "",
                columns, indexes, foreignKeys, primaryKeyColumns, primaryKeyName);
    }

    private Map<String, DbColumn> readColumns(DatabaseMetaData metaData,
                                              String catalog,
                                              String schema,
                                              String tableName) throws SQLException {
        List<ColumnRow> rows = new ArrayList<>();
        try (ResultSet rs = metaData.getColumns(catalog, schema, tableName, "%")) {
            while (rs.next()) {
                ColumnRow row = new ColumnRow();
                row.ordinal = rs.getInt("ORDINAL_POSITION");
                row.name = rs.getString("COLUMN_NAME");
                row.typeName = rs.getString("TYPE_NAME");
                row.size = rs.getInt("COLUMN_SIZE");
                row.decimalDigits = rs.getInt("DECIMAL_DIGITS");
                row.nullable = "YES".equalsIgnoreCase(rs.getString("IS_NULLABLE"));
                row.autoIncrement = "YES".equalsIgnoreCase(rs.getString("IS_AUTOINCREMENT"));
                String remarks = rs.getString("REMARKS");
                row.comment = remarks == null ? "" : remarks;
                row.columnDef = rs.getString("COLUMN_DEF");
                if (row.name != null) {
                    rows.add(row);
                }
            }
        }
        rows.sort(Comparator.comparingInt(row -> row.ordinal));
        Map<String, DbColumn> columns = new LinkedHashMap<>();
        for (ColumnRow row : rows) {
            TypeInfo type = parseH2Type(row.typeName, row.size, row.decimalDigits, tableName, row.name);
            DefaultInfo defaultInfo = parseH2Default(row.columnDef, type.sqlType, tableName, row.name);
            DbColumn column = new DbColumn(row.name, type.sqlType, type.length, type.precision, type.scale,
                    row.nullable, row.autoIncrement, defaultInfo.literal, defaultInfo.expression,
                    row.comment, row.typeName == null ? "" : row.typeName);
            columns.put(row.name, column);
        }
        return columns;
    }

    private String readPrimaryKey(DatabaseMetaData metaData,
                                  String catalog,
                                  String schema,
                                  String tableName,
                                  List<String> primaryKeyColumns) throws SQLException {
        List<PkRow> rows = new ArrayList<>();
        try (ResultSet rs = metaData.getPrimaryKeys(catalog, schema, tableName)) {
            while (rs.next()) {
                PkRow row = new PkRow();
                row.column = rs.getString("COLUMN_NAME");
                row.seq = rs.getShort("KEY_SEQ");
                row.pkName = rs.getString("PK_NAME");
                if (row.column != null) {
                    rows.add(row);
                }
            }
        }
        rows.sort(Comparator.comparingInt(row -> row.seq));
        String pkName = null;
        for (PkRow row : rows) {
            primaryKeyColumns.add(row.column);
            if (pkName == null && row.pkName != null && !row.pkName.isEmpty()) {
                pkName = row.pkName;
            }
        }
        return pkName;
    }

    private Map<String, DbForeignKey> readForeignKeys(DatabaseMetaData metaData,
                                                      String catalog,
                                                      String schema,
                                                      String tableName,
                                                      Map<String, String> canonicalManaged) throws SQLException {
        List<FkRow> rows = new ArrayList<>();
        try (ResultSet rs = metaData.getImportedKeys(catalog, schema, tableName)) {
            while (rs.next()) {
                FkRow row = new FkRow();
                row.fkName = rs.getString("FK_NAME");
                row.fkColumn = rs.getString("FKCOLUMN_NAME");
                row.pkTable = rs.getString("PKTABLE_NAME");
                row.pkColumn = rs.getString("PKCOLUMN_NAME");
                row.keySeq = rs.getShort("KEY_SEQ");
                row.deleteRule = rs.getInt("DELETE_RULE");
                row.updateRule = rs.getInt("UPDATE_RULE");
                if (row.fkName != null && row.fkColumn != null) {
                    rows.add(row);
                }
            }
        }
        rows.sort(Comparator.comparing((FkRow row) -> row.fkName)
                .thenComparingInt(row -> row.keySeq));
        Map<String, DbForeignKey> foreignKeys = new LinkedHashMap<>();
        int index = 0;
        while (index < rows.size()) {
            FkRow first = rows.get(index);
            int end = index + 1;
            while (end < rows.size() && first.fkName.equals(rows.get(end).fkName)) {
                end++;
            }
            if (end - index > 1) {
                throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 的外键 " + first.fkName
                        + " 为复合外键，v1 仅支持单列外键，请调整数据库结构或改用单列外键声明。");
            }
            String referencedTable = canonicalManaged.getOrDefault(lower(first.pkTable), first.pkTable);
            DbForeignKey foreignKey = new DbForeignKey(first.fkName, first.fkColumn, referencedTable,
                    first.pkColumn, parseRule(first.deleteRule, tableName, first.fkName, "删除"),
                    parseRule(first.updateRule, tableName, first.fkName, "更新"));
            foreignKeys.put(foreignKey.getName(), foreignKey);
            index = end;
        }
        return foreignKeys;
    }

    private ReferentialAction parseRule(int rule, String tableName, String fkName, String actionLabel) {
        switch (rule) {
            case DatabaseMetaData.importedKeyCascade:
                return ReferentialAction.CASCADE;
            case DatabaseMetaData.importedKeyRestrict:
                return ReferentialAction.RESTRICT;
            case DatabaseMetaData.importedKeySetNull:
                return ReferentialAction.SET_NULL;
            case DatabaseMetaData.importedKeyNoAction:
                return ReferentialAction.NO_ACTION;
            case DatabaseMetaData.importedKeySetDefault:
                return ReferentialAction.SET_DEFAULT;
            default:
                throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 的外键 " + fkName
                        + " 使用了不受支持的" + actionLabel + "动作编码：" + rule);
        }
    }

    private Map<String, DbIndex> readIndexes(DatabaseMetaData metaData,
                                             String catalog,
                                             String schema,
                                             String tableName,
                                             Set<String> foreignKeyNames,
                                             String primaryKeyName) throws SQLException {
        List<IndexRow> rows = new ArrayList<>();
        try (ResultSet rs = metaData.getIndexInfo(catalog, schema, tableName, false, false)) {
            while (rs.next()) {
                String indexName = rs.getString("INDEX_NAME");
                String columnName = rs.getString("COLUMN_NAME");
                if (indexName == null || columnName == null) {
                    continue;
                }
                IndexRow row = new IndexRow();
                row.indexName = indexName;
                row.columnName = columnName;
                row.ordinal = rs.getInt("ORDINAL_POSITION");
                row.nonUnique = rs.getBoolean("NON_UNIQUE");
                rows.add(row);
            }
        }
        Map<String, IndexBuilder> builders = new LinkedHashMap<>();
        Set<String> fkLower = new LinkedHashSet<>();
        for (String fk : foreignKeyNames) {
            fkLower.add(lower(fk));
        }
        for (IndexRow row : rows) {
            if (isPrimaryKeyIndex(row.indexName)) {
                continue;
            }
            String baseName = stripH2IndexSuffix(row.indexName);
            if (primaryKeyName != null && (lower(baseName).equals(lower(primaryKeyName))
                    || lower(row.indexName).startsWith(lower(primaryKeyName) + "_index_"))) {
                continue;
            }
            if (fkLower.contains(lower(baseName))
                    || isForeignKeySupportIndex(row.indexName, fkLower)) {
                continue;
            }
            IndexBuilder builder = builders.computeIfAbsent(baseName, IndexBuilder::new);
            builder.unique = !row.nonUnique;
            builder.rows.add(row);
        }
        Map<String, DbIndex> indexes = new LinkedHashMap<>();
        for (IndexBuilder builder : builders.values()) {
            builder.rows.sort(Comparator.comparingInt(row -> row.ordinal));
            List<String> columns = new ArrayList<>(builder.rows.size());
            for (IndexRow row : builder.rows) {
                columns.add(row.columnName);
            }
            indexes.put(builder.name, new DbIndex(builder.name, columns, builder.unique));
        }
        return indexes;
    }

    private boolean isPrimaryKeyIndex(String indexName) {
        String upper = indexName.toUpperCase(Locale.ROOT);
        return upper.equals("PRIMARY") || upper.startsWith("PRIMARY_KEY");
    }

    private boolean isForeignKeySupportIndex(String rawIndexName, Set<String> fkLower) {
        String lower = lower(rawIndexName);
        for (String fk : fkLower) {
            if (lower.equals(fk) || lower.startsWith(fk + "_index_")) {
                return true;
            }
        }
        return false;
    }

    static String stripH2IndexSuffix(String indexName) {
        Matcher matcher = H2_INDEX_SUFFIX.matcher(indexName);
        return matcher.find() ? indexName.substring(0, matcher.start()) : indexName;
    }

    private Map<String, Set<String>> readOtherTableDependencies(DatabaseMetaData metaData,
                                                                String catalog,
                                                                String schema,
                                                                Collection<TableInfo> allTables,
                                                                Set<String> otherTables) throws SQLException {
        Map<String, Set<String>> dependencies = new LinkedHashMap<>();
        if (otherTables.isEmpty()) {
            return dependencies;
        }
        for (TableInfo info : allTables) {
            if (!otherTables.contains(info.name)) {
                continue;
            }
            Set<String> referenced = new LinkedHashSet<>();
            try (ResultSet rs = metaData.getImportedKeys(catalog, schema, info.name)) {
                while (rs.next()) {
                    String pkTable = rs.getString("PKTABLE_NAME");
                    if (pkTable != null && !pkTable.equalsIgnoreCase(info.name)) {
                        referenced.add(pkTable);
                    }
                }
            }
            if (!referenced.isEmpty()) {
                dependencies.put(info.name, referenced);
            }
        }
        return dependencies;
    }

    private TypeInfo parseH2Type(String typeName, int size, int decimalDigits, String tableName, String columnName) {
        if (typeName == null) {
            throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 列 " + columnName
                    + " 缺少类型元数据，无法解析列类型。");
        }
        String upper = typeName.trim().toUpperCase(Locale.ROOT);
        switch (upper) {
            case "BIGINT":
                return new TypeInfo(SqlType.BIGINT);
            case "INTEGER":
            case "INT":
                return new TypeInfo(SqlType.INT);
            case "SMALLINT":
                return new TypeInfo(SqlType.SMALLINT);
            case "TINYINT":
                return new TypeInfo(SqlType.TINYINT);
            case "DOUBLE":
            case "DOUBLE PRECISION":
            case "FLOAT":
            case "REAL":
                // H2 中 FLOAT 与 DOUBLE 都报告为 DOUBLE PRECISION，统一按 DOUBLE 处理。
                return new TypeInfo(SqlType.DOUBLE);
            case "DECIMAL":
            case "NUMERIC": {
                int precision = size > 0 ? size : 10;
                int scale = Math.max(decimalDigits, 0);
                return new TypeInfo(SqlType.DECIMAL, 0, precision, scale);
            }
            case "BOOLEAN":
            case "BOOL":
                return new TypeInfo(SqlType.BOOLEAN);
            case "CHARACTER VARYING":
            case "VARCHAR": {
                if (size >= H2_CLOB_SIZE) {
                    // TEXT / MEDIUMTEXT / LONGTEXT 在 H2 中都是 CHARACTER VARYING(1000000000)。
                    return new TypeInfo(SqlType.TEXT);
                }
                return new TypeInfo(SqlType.VARCHAR, size > 0 ? size : 255, 0, 0);
            }
            case "CHARACTER":
            case "CHAR":
                return new TypeInfo(SqlType.CHAR, size > 0 ? size : 1, 0, 0);
            case "CHARACTER LARGE OBJECT":
            case "CLOB":
                return new TypeInfo(SqlType.TEXT);
            case "DATE":
                return new TypeInfo(SqlType.DATE);
            case "TIME":
            case "TIME WITHOUT TIME ZONE":
                return new TypeInfo(SqlType.TIME);
            case "TIMESTAMP":
            case "TIMESTAMP WITHOUT TIME ZONE":
                // H2 中 DATETIME 与 TIMESTAMP 都报告为 TIMESTAMP，统一为 DATETIME。
                return new TypeInfo(SqlType.DATETIME);
            case "BINARY":
                return new TypeInfo(SqlType.BINARY, size > 0 ? size : 1, 0, 0);
            case "BINARY VARYING":
            case "VARBINARY":
                return new TypeInfo(SqlType.VARBINARY, size > 0 ? size : 255, 0, 0);
            case "BINARY LARGE OBJECT":
            case "BLOB":
                return new TypeInfo(SqlType.BLOB);
            case "JSON":
                return new TypeInfo(SqlType.JSON);
            default:
                throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 列 " + columnName
                        + " 的类型 " + typeName + " 不受支持，v1 支持 MySQL 8 常用类型（整数、浮点、DECIMAL、"
                        + "BOOLEAN、CHAR、VARCHAR、TEXT 系列、日期时间、二进制、BLOB、JSON）。");
        }
    }

    private DefaultInfo parseH2Default(String raw, SqlType sqlType, String tableName, String columnName) {
        if (raw == null) {
            return DefaultInfo.none();
        }
        String original = raw.trim();
        if (original.isEmpty() || original.equalsIgnoreCase("NULL")) {
            return DefaultInfo.none();
        }
        String value = stripOuterParentheses(original);
        DefaultExpression expression = detectExpression(value);
        if (expression != null) {
            return new DefaultInfo(null, expression);
        }
        // H2 对非 ASCII 字符串默认值会输出 Unicode 转义字面量，如 U&'\533f\540d'。
        if (isH2UnicodeLiteral(value)) {
            String content = decodeH2UnicodeLiteral(value.substring(3, value.length() - 1));
            return new DefaultInfo(normalizeBooleanLiteralIfNeeded(content, sqlType), DefaultExpression.NONE);
        }
        // H2 字符串/日期字面量在 COLUMN_DEF 中带单引号，内部单引号双写转义。
        if (value.length() >= 2 && value.charAt(0) == '\'' && value.charAt(value.length() - 1) == '\'') {
            String content = value.substring(1, value.length() - 1).replace("''", "'");
            return new DefaultInfo(normalizeBooleanLiteralIfNeeded(content, sqlType), DefaultExpression.NONE);
        }
        Matcher prefixed = Pattern.compile("(?is)^(DATE|TIME|TIMESTAMP)\\s+'(.*)'$").matcher(value);
        if (prefixed.matches()) {
            String content = prefixed.group(2).replace("''", "'");
            return new DefaultInfo(content, DefaultExpression.NONE);
        }
        if (sqlType == SqlType.BOOLEAN) {
            String lower = value.toLowerCase(Locale.ROOT);
            if ("true".equals(lower) || "1".equals(lower)) {
                return new DefaultInfo("true", DefaultExpression.NONE);
            }
            if ("false".equals(lower) || "0".equals(lower)) {
                return new DefaultInfo("false", DefaultExpression.NONE);
            }
        }
        if (NUMERIC_LITERAL.matcher(value).matches()) {
            return new DefaultInfo(value, DefaultExpression.NONE);
        }
        if (value.length() >= 3 && (value.charAt(0) == 'X' || value.charAt(0) == 'x') && value.charAt(1) == '\'') {
            return new DefaultInfo(value, DefaultExpression.NONE);
        }
        throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 列 " + columnName
                + " 的默认值表达式 \"" + original + "\" 不受支持，仅支持 CURRENT_TIMESTAMP / CURRENT_DATE / CURRENT_TIME "
                + "以及字面量默认值。");
    }

    private boolean isH2UnicodeLiteral(String value) {
        return value.length() >= 4 && (value.charAt(0) == 'U' || value.charAt(0) == 'u')
                && value.charAt(1) == '&' && value.charAt(2) == '\'' && value.endsWith("'");
    }

    /**
     * 解码 H2 的 Unicode 字符串字面量内容（已去掉 {@code U&'} 与结尾引号）：
     * 双写单引号表示单引号，{@code \+XXXXXX} 为 6 位十六进制码点，{@code \XXXX} 为 4 位码点，{@code \\} 为反斜杠。
     */
    private String decodeH2UnicodeLiteral(String content) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < content.length()) {
            char ch = content.charAt(i);
            if (ch == '\'' && i + 1 < content.length() && content.charAt(i + 1) == '\'') {
                sb.append('\'');
                i += 2;
                continue;
            }
            if (ch == '\\' && i + 1 < content.length()) {
                char next = content.charAt(i + 1);
                if (next == '\\') {
                    sb.append('\\');
                    i += 2;
                    continue;
                }
                if (next == '+' && i + 8 <= content.length()) {
                    String hex = content.substring(i + 2, i + 8);
                    Integer codePoint = parseHex(hex);
                    if (codePoint != null) {
                        sb.appendCodePoint(codePoint);
                        i += 8;
                        continue;
                    }
                }
                if (i + 5 <= content.length()) {
                    String hex = content.substring(i + 1, i + 5);
                    Integer codePoint = parseHex(hex);
                    if (codePoint != null) {
                        sb.appendCodePoint(codePoint);
                        i += 5;
                        continue;
                    }
                }
                sb.append(next);
                i += 2;
                continue;
            }
            sb.append(ch);
            i++;
        }
        return sb.toString();
    }

    private Integer parseHex(String hex) {
        try {
            return Integer.parseInt(hex, 16);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String normalizeBooleanLiteralIfNeeded(String content, SqlType sqlType) {
        if (sqlType != SqlType.BOOLEAN) {
            return content;
        }
        String lower = content.toLowerCase(Locale.ROOT);
        if ("1".equals(lower) || "true".equals(lower)) {
            return "true";
        }
        if ("0".equals(lower) || "false".equals(lower)) {
            return "false";
        }
        return content;
    }

    private DefaultExpression detectExpression(String value) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.matches("^(current_timestamp|now|localtimestamp)(\\s*\\(.*\\))?$")) {
            return DefaultExpression.CURRENT_TIMESTAMP;
        }
        if (normalized.matches("^(current_date|curdate)(\\s*\\(\\))?$")) {
            return DefaultExpression.CURRENT_DATE;
        }
        if (normalized.matches("^(current_time|curtime)(\\s*\\(.*\\))?$")) {
            return DefaultExpression.CURRENT_TIME;
        }
        return null;
    }

    private String stripOuterParentheses(String value) {
        String current = value.trim();
        while (current.length() >= 2 && current.charAt(0) == '(' && current.charAt(current.length() - 1) == ')') {
            int depth = 0;
            boolean wrapsAll = true;
            for (int i = 0; i < current.length(); i++) {
                char ch = current.charAt(i);
                if (ch == '(') {
                    depth++;
                } else if (ch == ')') {
                    depth--;
                    if (depth == 0 && i < current.length() - 1) {
                        wrapsAll = false;
                        break;
                    }
                    if (depth < 0) {
                        wrapsAll = false;
                        break;
                    }
                }
            }
            if (!wrapsAll || depth != 0) {
                break;
            }
            current = current.substring(1, current.length() - 1).trim();
        }
        return current;
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private static final class TableInfo {
        final String name;
        final String comment;

        TableInfo(String name, String comment) {
            this.name = name;
            this.comment = comment;
        }
    }

    private static final class ColumnRow {
        int ordinal;
        String name;
        String typeName;
        int size;
        int decimalDigits;
        boolean nullable;
        boolean autoIncrement;
        String comment;
        String columnDef;
    }

    private static final class PkRow {
        String column;
        int seq;
        String pkName;
    }

    private static final class FkRow {
        String fkName;
        String fkColumn;
        String pkTable;
        String pkColumn;
        int keySeq;
        int deleteRule;
        int updateRule;
    }

    private static final class IndexRow {
        String indexName;
        String columnName;
        int ordinal;
        boolean nonUnique;
    }

    private static final class IndexBuilder {
        final String name;
        boolean unique;
        final List<IndexRow> rows = new ArrayList<>();

        IndexBuilder(String name) {
            this.name = name;
        }
    }

    private static final class TypeInfo {
        final SqlType sqlType;
        final int length;
        final int precision;
        final int scale;

        TypeInfo(SqlType sqlType) {
            this(sqlType, 0, 0, 0);
        }

        TypeInfo(SqlType sqlType, int length, int precision, int scale) {
            this.sqlType = sqlType;
            this.length = length;
            this.precision = precision;
            this.scale = scale;
        }
    }

    private static final class DefaultInfo {
        final String literal;
        final DefaultExpression expression;

        DefaultInfo(String literal, DefaultExpression expression) {
            this.literal = literal;
            this.expression = expression == null ? DefaultExpression.NONE : expression;
        }

        static DefaultInfo none() {
            return new DefaultInfo(null, DefaultExpression.NONE);
        }
    }
}
