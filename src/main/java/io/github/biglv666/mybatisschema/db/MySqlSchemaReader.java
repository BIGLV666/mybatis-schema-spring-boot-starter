package io.github.biglv666.mybatisschema.db;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MySQL 8 数据库结构读取器，通过 information_schema 读取表、列、主键、索引与外键。
 */
public class MySqlSchemaReader implements SchemaReader {

    private static final Pattern TYPE_PATTERN =
            Pattern.compile("^([a-z]+(?: precision)?)\\s*(?:\\(([^)]*)\\))?$");
    private static final Pattern EXPRESSION_PATTERN =
            Pattern.compile("^(current_timestamp|now|localtimestamp|current_date|curdate|current_time|curtime)"
                    + "(\\s*\\([^)]*\\))?$");

    public MySqlSchemaReader() {
    }

    @Override
    public DbSchema read(Connection connection, Collection<String> managedTableNames) throws SQLException {
        if (connection == null) {
            throw new MybatisSchemaException("[数据库读取失败] 数据库连接不能为空");
        }
        String catalog = connection.getCatalog();
        if (catalog == null || catalog.isBlank()) {
            throw new MybatisSchemaException(
                    "[数据库读取失败] 无法获取当前数据库名（Connection.getCatalog() 为空），请在 JDBC URL 中指定数据库名。");
        }

        Map<String, TableInfo> allTablesByLower = readAllTables(connection, catalog);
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
            managedTables.put(canonical, readTable(connection, catalog, info, canonicalManaged));
        }

        Map<String, Set<String>> dependencies = readAllForeignKeyDependencies(connection, catalog);
        return new ExtendedDbSchema(managedTables, otherTables, dependencies);
    }

    private Map<String, TableInfo> readAllTables(Connection connection, String catalog) throws SQLException {
        String sql = "SELECT TABLE_NAME, TABLE_COMMENT, ENGINE, TABLE_COLLATION "
                + "FROM information_schema.TABLES "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_TYPE = 'BASE TABLE'";
        Map<String, TableInfo> tables = new LinkedHashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, catalog);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String name = rs.getString("TABLE_NAME");
                    if (name == null || name.isEmpty()) {
                        continue;
                    }
                    String comment = rs.getString("TABLE_COMMENT");
                    String engine = rs.getString("ENGINE");
                    String collation = rs.getString("TABLE_COLLATION");
                    String charset = "";
                    if (collation != null && !collation.isEmpty()) {
                        int idx = collation.indexOf('_');
                        charset = idx > 0 ? collation.substring(0, idx) : collation;
                    }
                    tables.putIfAbsent(lower(name), new TableInfo(name,
                            comment == null ? "" : comment,
                            engine == null ? "" : engine,
                            charset,
                            collation == null ? "" : collation));
                }
            }
        }
        return tables;
    }

    private DbTable readTable(Connection connection,
                              String catalog,
                              TableInfo info,
                              Map<String, String> canonicalManaged) throws SQLException {
        Map<String, DbColumn> columns = readColumns(connection, catalog, info.name);
        List<String> primaryKeyColumns = readPrimaryKeyColumns(connection, catalog, info.name);
        String pkConstraintName = primaryKeyColumns.isEmpty() ? null : "PRIMARY";
        Map<String, DbForeignKey> foreignKeys = readForeignKeys(connection, catalog, info.name, canonicalManaged);
        Map<String, DbIndex> indexes = readIndexes(connection, catalog, info.name, foreignKeys.keySet());
        return new DbTable(info.name, info.comment, info.engine, info.charset, info.collation,
                columns, indexes, foreignKeys, primaryKeyColumns, pkConstraintName);
    }

    private Map<String, DbColumn> readColumns(Connection connection, String catalog, String tableName)
            throws SQLException {
        String sql = "SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA, "
                + "GENERATION_EXPRESSION, COLUMN_COMMENT, ORDINAL_POSITION "
                + "FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? "
                + "ORDER BY ORDINAL_POSITION";
        Map<String, DbColumn> columns = new LinkedHashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, catalog);
            ps.setString(2, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String columnName = rs.getString("COLUMN_NAME");
                    String columnType = rs.getString("COLUMN_TYPE");
                    ParsedType type = parseMySqlType(columnType, tableName, columnName);
                    boolean nullable = "YES".equalsIgnoreCase(rs.getString("IS_NULLABLE"));
                    String columnDefault = rs.getString("COLUMN_DEFAULT");
                    String extra = rs.getString("EXTRA");
                    String comment = rs.getString("COLUMN_COMMENT");
                    ParsedDefault parsedDefault = parseMySqlDefault(columnDefault, extra, type,
                            tableName, columnName);
                    boolean autoIncrement = extra != null
                            && extra.toLowerCase(Locale.ROOT).contains("auto_increment");
                    String extraLower = extra == null ? "" : extra.toLowerCase(Locale.ROOT);
                    boolean generated = extraLower.contains("virtual generated")
                            || extraLower.contains("stored generated");
                    boolean storedGenerated = extraLower.contains("stored generated");
                    String generationExpression = generated ? rs.getString("GENERATION_EXPRESSION") : null;
                    DbColumn column = new DbColumn(columnName, type.sqlType, type.length, type.precision, type.scale,
                            nullable, autoIncrement, parsedDefault.literal, parsedDefault.expression,
                            comment == null ? "" : comment, columnType == null ? "" : columnType,
                            generated, generationExpression, storedGenerated);
                    columns.put(columnName, column);
                }
            }
        }
        return columns;
    }

    private List<String> readPrimaryKeyColumns(Connection connection, String catalog, String tableName)
            throws SQLException {
        String sql = "SELECT COLUMN_NAME FROM information_schema.STATISTICS "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? AND INDEX_NAME = 'PRIMARY' "
                + "ORDER BY SEQ_IN_INDEX";
        List<String> columns = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, catalog);
            ps.setString(2, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    columns.add(rs.getString("COLUMN_NAME"));
                }
            }
        }
        return columns;
    }

    private Map<String, DbForeignKey> readForeignKeys(Connection connection,
                                                      String catalog,
                                                      String tableName,
                                                      Map<String, String> canonicalManaged) throws SQLException {
        String sql = "SELECT k.CONSTRAINT_NAME, k.COLUMN_NAME, k.REFERENCED_TABLE_NAME, "
                + "k.REFERENCED_COLUMN_NAME, r.DELETE_RULE, r.UPDATE_RULE "
                + "FROM information_schema.KEY_COLUMN_USAGE k "
                + "JOIN information_schema.REFERENTIAL_CONSTRAINTS r "
                + "  ON r.CONSTRAINT_SCHEMA = k.CONSTRAINT_SCHEMA "
                + " AND r.CONSTRAINT_NAME = k.CONSTRAINT_NAME "
                + " AND r.TABLE_NAME = k.TABLE_NAME "
                + "WHERE k.TABLE_SCHEMA = ? AND k.TABLE_NAME = ? AND k.REFERENCED_TABLE_NAME IS NOT NULL "
                + "ORDER BY k.CONSTRAINT_NAME, k.ORDINAL_POSITION";
        List<FkRow> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, catalog);
            ps.setString(2, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    FkRow row = new FkRow();
                    row.name = rs.getString("CONSTRAINT_NAME");
                    row.column = rs.getString("COLUMN_NAME");
                    row.referencedTable = rs.getString("REFERENCED_TABLE_NAME");
                    row.referencedColumn = rs.getString("REFERENCED_COLUMN_NAME");
                    row.deleteRule = rs.getString("DELETE_RULE");
                    row.updateRule = rs.getString("UPDATE_RULE");
                    rows.add(row);
                }
            }
        }
        Map<String, DbForeignKey> foreignKeys = new LinkedHashMap<>();
        int index = 0;
        while (index < rows.size()) {
            FkRow first = rows.get(index);
            int end = index + 1;
            while (end < rows.size() && first.name.equals(rows.get(end).name)) {
                end++;
            }
            if (end - index > 1) {
                throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 的外键 " + first.name
                        + " 为复合外键，v1 仅支持单列外键，请调整数据库结构或改用单列外键声明。");
            }
            String referencedTable = canonicalManaged.getOrDefault(lower(first.referencedTable),
                    first.referencedTable);
            DbForeignKey foreignKey = new DbForeignKey(first.name, first.column, referencedTable,
                    first.referencedColumn,
                    parseRule(first.deleteRule, tableName, first.name, "DELETE_RULE"),
                    parseRule(first.updateRule, tableName, first.name, "UPDATE_RULE"));
            foreignKeys.put(fkKey(first.name), foreignKey);
            index = end;
        }
        return foreignKeys;
    }

    private Map<String, DbIndex> readIndexes(Connection connection,
                                             String catalog,
                                             String tableName,
                                             Set<String> foreignKeyNames) throws SQLException {
        String sql = "SELECT INDEX_NAME, NON_UNIQUE, COLUMN_NAME, SEQ_IN_INDEX "
                + "FROM information_schema.STATISTICS "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? "
                + "ORDER BY INDEX_NAME, SEQ_IN_INDEX";
        Set<String> fkLower = new LinkedHashSet<>();
        for (String fkName : foreignKeyNames) {
            fkLower.add(lower(fkName));
        }
        Map<String, IndexBuilder> builders = new LinkedHashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, catalog);
            ps.setString(2, tableName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String indexName = rs.getString("INDEX_NAME");
                    if (indexName == null || "PRIMARY".equalsIgnoreCase(indexName)) {
                        continue;
                    }
                    String columnName = rs.getString("COLUMN_NAME");
                    if (columnName == null || columnName.isEmpty()) {
                        throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 的索引 " + indexName
                                + " 使用了函数/表达式索引，v1 不支持，请改为普通列索引。");
                    }
                    if (fkLower.contains(lower(indexName))) {
                        // MySQL 为外键自动创建、且与约束同名的支持索引，不作为独立索引参与 Diff。
                        continue;
                    }
                    String key = lower(indexName);
                    IndexBuilder builder = builders.computeIfAbsent(key, k -> new IndexBuilder(indexName));
                    builder.unique = rs.getInt("NON_UNIQUE") == 0;
                    builder.columns.add(columnName);
                }
            }
        }
        Map<String, DbIndex> indexes = new LinkedHashMap<>();
        for (Map.Entry<String, IndexBuilder> entry : builders.entrySet()) {
            IndexBuilder builder = entry.getValue();
            indexes.put(builder.name, new DbIndex(builder.name, builder.columns, builder.unique));
        }
        return indexes;
    }

    private Map<String, Set<String>> readAllForeignKeyDependencies(Connection connection, String catalog)
            throws SQLException {
        String sql = "SELECT TABLE_NAME, REFERENCED_TABLE_NAME FROM information_schema.KEY_COLUMN_USAGE "
                + "WHERE TABLE_SCHEMA = ? AND REFERENCED_TABLE_NAME IS NOT NULL";
        Map<String, Set<String>> dependencies = new LinkedHashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, catalog);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String table = rs.getString("TABLE_NAME");
                    String referenced = rs.getString("REFERENCED_TABLE_NAME");
                    if (table != null && referenced != null && !table.equalsIgnoreCase(referenced)) {
                        dependencies.computeIfAbsent(table, k -> new LinkedHashSet<>()).add(referenced);
                    }
                }
            }
        }
        return dependencies;
    }

    private ReferentialAction parseRule(String rule, String tableName, String fkName, String columnLabel) {
        if (rule == null) {
            throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 的外键 " + fkName
                    + " 缺少 " + columnLabel + " 元数据。");
        }
        switch (rule.trim().toUpperCase(Locale.ROOT)) {
            case "CASCADE":
                return ReferentialAction.CASCADE;
            case "RESTRICT":
                return ReferentialAction.RESTRICT;
            case "SET NULL":
                return ReferentialAction.SET_NULL;
            case "NO ACTION":
                return ReferentialAction.NO_ACTION;
            case "SET DEFAULT":
                return ReferentialAction.SET_DEFAULT;
            default:
                throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 的外键 " + fkName
                        + " 使用了不受支持的 " + columnLabel + " 动作：" + rule);
        }
    }

    /**
     * 解析 MySQL {@code COLUMN_TYPE}（如 {@code tinyint(1)}、{@code decimal(10,2)}、{@code datetime(3)}）。
     */
    static ParsedType parseMySqlType(String columnType, String tableName, String columnName) {
        if (columnType == null || columnType.isBlank()) {
            throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 列 " + columnName
                    + " 缺少 COLUMN_TYPE 元数据，无法解析列类型。");
        }
        String original = columnType.trim();
        String lower = original.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        if (lower.contains(" unsigned") || lower.endsWith(" unsigned") || lower.contains(" zerofill")) {
            throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 列 " + columnName
                    + " 使用了无符号/zerofill 类型 \"" + original + "\"，v1 仅支持有符号类型。");
        }
        Matcher matcher = TYPE_PATTERN.matcher(lower);
        if (!matcher.matches()) {
            throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 列 " + columnName
                    + " 的列类型 \"" + original + "\" 无法解析，v1 仅支持 MySQL 8 常用类型。");
        }
        String base = matcher.group(1);
        String args = matcher.group(2);
        switch (base) {
            case "tinyint":
                if (args != null && "1".equals(args.trim())) {
                    return new ParsedType(SqlType.BOOLEAN, 0, 0, 0, original);
                }
                return new ParsedType(SqlType.TINYINT, 0, 0, 0, original);
            case "bool":
            case "boolean":
                return new ParsedType(SqlType.BOOLEAN, 0, 0, 0, original);
            case "smallint":
                return new ParsedType(SqlType.SMALLINT, 0, 0, 0, original);
            case "mediumint":
                throw unsupportedType(original, tableName, columnName);
            case "int":
            case "integer":
                return new ParsedType(SqlType.INT, 0, 0, 0, original);
            case "bigint":
                return new ParsedType(SqlType.BIGINT, 0, 0, 0, original);
            case "float":
                return new ParsedType(SqlType.FLOAT, 0, 0, 0, original);
            case "double":
            case "double precision":
            case "real":
                return new ParsedType(SqlType.DOUBLE, 0, 0, 0, original);
            case "decimal":
            case "numeric":
            case "dec":
            case "fixed": {
                int precision = 10;
                int scale = 0;
                if (args != null && !args.isBlank()) {
                    String[] parts = args.split(",");
                    if (parts.length < 1 || parts.length > 2) {
                        throw unsupportedType(original, tableName, columnName);
                    }
                    precision = parsePositiveInt(parts[0].trim(), original, tableName, columnName);
                    if (parts.length == 2) {
                        scale = parseNonNegativeInt(parts[1].trim(), original, tableName, columnName);
                    }
                }
                return new ParsedType(SqlType.DECIMAL, 0, precision, scale, original);
            }
            case "char":
                return new ParsedType(SqlType.CHAR, args == null || args.isBlank() ? 1
                        : parsePositiveInt(args.trim(), original, tableName, columnName), 0, 0, original);
            case "varchar": {
                if (args == null || args.isBlank()) {
                    throw unsupportedType(original, tableName, columnName);
                }
                return new ParsedType(SqlType.VARCHAR,
                        parsePositiveInt(args.trim(), original, tableName, columnName), 0, 0, original);
            }
            case "tinytext":
                throw unsupportedType(original, tableName, columnName);
            case "text":
                return new ParsedType(SqlType.TEXT, 0, 0, 0, original);
            case "mediumtext":
                return new ParsedType(SqlType.MEDIUMTEXT, 0, 0, 0, original);
            case "longtext":
                return new ParsedType(SqlType.LONGTEXT, 0, 0, 0, original);
            case "binary":
                return new ParsedType(SqlType.BINARY, args == null || args.isBlank() ? 1
                        : parsePositiveInt(args.trim(), original, tableName, columnName), 0, 0, original);
            case "varbinary": {
                if (args == null || args.isBlank()) {
                    throw unsupportedType(original, tableName, columnName);
                }
                return new ParsedType(SqlType.VARBINARY,
                        parsePositiveInt(args.trim(), original, tableName, columnName), 0, 0, original);
            }
            case "blob":
                return new ParsedType(SqlType.BLOB, 0, 0, 0, original);
            case "tinyblob":
            case "mediumblob":
            case "longblob":
                throw unsupportedType(original, tableName, columnName);
            case "json":
                return new ParsedType(SqlType.JSON, 0, 0, 0, original);
            case "date":
                return new ParsedType(SqlType.DATE, 0, 0, 0, original);
            case "time":
                return new ParsedType(SqlType.TIME, 0, parseFractionalSeconds(args, original, tableName, columnName),
                        0, original);
            case "datetime":
                return new ParsedType(SqlType.DATETIME, 0,
                        parseFractionalSeconds(args, original, tableName, columnName), 0, original);
            case "timestamp":
                return new ParsedType(SqlType.TIMESTAMP, 0,
                        parseFractionalSeconds(args, original, tableName, columnName), 0, original);
            default:
                throw unsupportedType(original, tableName, columnName);
        }
    }

    /**
     * 解析 MySQL 列默认值与 EXTRA 标记。
     */
    static ParsedDefault parseMySqlDefault(String rawDefault,
                                           String extra,
                                           ParsedType type,
                                           String tableName,
                                           String columnName) {
        if (rawDefault == null) {
            return new ParsedDefault(null, DefaultExpression.NONE);
        }
        boolean defaultGenerated = extra != null
                && extra.toLowerCase(Locale.ROOT).contains("default_generated");
        if (defaultGenerated) {
            DefaultExpression expression = detectExpression(rawDefault);
            if (expression == null) {
                throw new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 列 " + columnName
                        + " 的默认值表达式 \"" + rawDefault + "\" 不受支持，仅支持 CURRENT_TIMESTAMP / "
                        + "CURRENT_DATE / CURRENT_TIME。");
            }
            return new ParsedDefault(null, expression);
        }
        if (isTemporal(type.sqlType)) {
            DefaultExpression expression = detectExpression(rawDefault);
            if (expression != null) {
                return new ParsedDefault(null, expression);
            }
        }
        if (type.sqlType == SqlType.BOOLEAN) {
            String lower = rawDefault.trim().toLowerCase(Locale.ROOT);
            if ("1".equals(lower) || "true".equals(lower)) {
                return new ParsedDefault("true", DefaultExpression.NONE);
            }
            if ("0".equals(lower) || "false".equals(lower)) {
                return new ParsedDefault("false", DefaultExpression.NONE);
            }
        }
        return new ParsedDefault(rawDefault, DefaultExpression.NONE);
    }

    private static boolean isTemporal(SqlType type) {
        return type == SqlType.DATE || type == SqlType.TIME
                || type == SqlType.DATETIME || type == SqlType.TIMESTAMP;
    }

    private static DefaultExpression detectExpression(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        Matcher matcher = EXPRESSION_PATTERN.matcher(normalized);
        if (!matcher.matches()) {
            return null;
        }
        String name = matcher.group(1);
        switch (name) {
            case "current_timestamp":
            case "now":
            case "localtimestamp":
                return DefaultExpression.CURRENT_TIMESTAMP;
            case "current_date":
            case "curdate":
                return DefaultExpression.CURRENT_DATE;
            case "current_time":
            case "curtime":
                return DefaultExpression.CURRENT_TIME;
            default:
                return null;
        }
    }

    private static int parsePositiveInt(String text, String rawType, String tableName, String columnName) {
        int value = parseNonNegativeInt(text, rawType, tableName, columnName);
        if (value <= 0) {
            throw unsupportedType(rawType, tableName, columnName);
        }
        return value;
    }

    private static int parseFractionalSeconds(String args, String rawType, String tableName, String columnName) {
        if (args == null || args.isBlank()) {
            return 0;
        }
        int value = parseNonNegativeInt(args.trim(), rawType, tableName, columnName);
        if (value > 6) {
            throw unsupportedType(rawType, tableName, columnName);
        }
        return value;
    }

    private static int parseNonNegativeInt(String text, String rawType, String tableName, String columnName) {
        try {
            int value = Integer.parseInt(text);
            if (value < 0) {
                throw unsupportedType(rawType, tableName, columnName);
            }
            return value;
        } catch (NumberFormatException ex) {
            throw unsupportedType(rawType, tableName, columnName);
        }
    }

    private static MybatisSchemaException unsupportedType(String rawType, String tableName, String columnName) {
        return new MybatisSchemaException("[数据库读取失败] 表 " + tableName + " 列 " + columnName
                + " 的列类型 \"" + rawType + "\" 不受支持或格式非法，v1 仅支持 MySQL 8 常用有符号类型。");
    }

    private String fkKey(String name) {
        return name == null ? "" : name;
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private static final class TableInfo {
        final String name;
        final String comment;
        final String engine;
        final String charset;
        final String collation;

        TableInfo(String name, String comment, String engine, String charset, String collation) {
            this.name = name;
            this.comment = comment;
            this.engine = engine;
            this.charset = charset;
            this.collation = collation;
        }
    }

    private static final class FkRow {
        String name;
        String column;
        String referencedTable;
        String referencedColumn;
        String deleteRule;
        String updateRule;
    }

    private static final class IndexBuilder {
        final String name;
        boolean unique;
        final List<String> columns = new ArrayList<>();

        IndexBuilder(String name) {
            this.name = name;
        }
    }

    /** 解析后的列类型信息（包内可见，便于单测）。 */
    static final class ParsedType {
        final SqlType sqlType;
        final int length;
        final int precision;
        final int scale;
        final String rawType;

        ParsedType(SqlType sqlType, int length, int precision, int scale, String rawType) {
            this.sqlType = sqlType;
            this.length = length;
            this.precision = precision;
            this.scale = scale;
            this.rawType = rawType;
        }
    }

    /** 解析后的默认值信息（包内可见，便于单测）。 */
    static final class ParsedDefault {
        final String literal;
        final DefaultExpression expression;

        ParsedDefault(String literal, DefaultExpression expression) {
            this.literal = literal;
            this.expression = expression == null ? DefaultExpression.NONE : expression;
        }
    }
}
