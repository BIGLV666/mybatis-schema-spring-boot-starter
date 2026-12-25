package io.github.biglv666.mybatisschema.history;

import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * history 表读写。表不存在时只读查询视为空；apply 需要写入时再创建。
 */
public class HistoryRepository {

    private final SqlDialect dialect;
    private final String tableName;
    private final String quotedTable;

    public HistoryRepository(SqlDialect dialect, String historyTableName) {
        this.dialect = dialect;
        this.tableName = historyTableName;
        this.quotedTable = dialect.quoteIdentifier(historyTableName);
    }

    public String getTableName() {
        return tableName;
    }

    public void ensureTable(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(dialect.createHistoryTableSql(tableName));
        }
    }

    public boolean exists(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeQuery("SELECT 1 FROM " + quotedTable + " WHERE 1 = 0").close();
            return true;
        } catch (SQLException ex) {
            if (isTableNotFound(ex)) {
                return false;
            }
            throw ex;
        }
    }

    private boolean isTableNotFound(SQLException ex) {
        String state = ex.getSQLState();
        int code = ex.getErrorCode();
        if ("42S02".equals(state) || "42P01".equals(state) || "HY000".equals(state) && code == 1146) {
            return true;
        }
        if (code == 42102 || code == 42104 || code == 1146) {
            return true;
        }
        return false;
    }

    public List<HistoryRecord> readAll(Connection connection) throws SQLException {
        if (!exists(connection)) {
            return List.of();
        }
        String sql = "SELECT "
                + dialect.quoteIdentifier("installed_rank") + ", "
                + dialect.quoteIdentifier("type") + ", "
                + dialect.quoteIdentifier("version") + ", "
                + dialect.quoteIdentifier("description") + ", "
                + dialect.quoteIdentifier("script") + ", "
                + dialect.quoteIdentifier("checksum") + ", "
                + dialect.quoteIdentifier("installed_on") + ", "
                + dialect.quoteIdentifier("execution_time_ms") + ", "
                + dialect.quoteIdentifier("success") + ", "
                + dialect.quoteIdentifier("error_message")
                + " FROM " + quotedTable
                + " ORDER BY " + dialect.quoteIdentifier("installed_rank");
        List<HistoryRecord> records = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                int rank = rs.getInt(1);
                String type = rs.getString(2);
                int version = rs.getInt(3);
                String description = rs.getString(4);
                String script = rs.getString(5);
                String checksum = rs.getString(6);
                Timestamp installedOn = rs.getTimestamp(7);
                long executionTimeMs = rs.getLong(8);
                boolean success = rs.getInt(9) != 0;
                String errorMessage = rs.getString(10);
                records.add(new HistoryRecord(rank, type, version, description, script, checksum,
                        installedOn == null ? null : installedOn.toLocalDateTime(),
                        executionTimeMs, success, errorMessage));
            }
        }
        return records;
    }

    public void insert(Connection connection, HistoryRecord record) throws SQLException {
        String sql = "INSERT INTO " + quotedTable + " ("
                + dialect.quoteIdentifier("type") + ", "
                + dialect.quoteIdentifier("version") + ", "
                + dialect.quoteIdentifier("description") + ", "
                + dialect.quoteIdentifier("script") + ", "
                + dialect.quoteIdentifier("checksum") + ", "
                + dialect.quoteIdentifier("installed_on") + ", "
                + dialect.quoteIdentifier("execution_time_ms") + ", "
                + dialect.quoteIdentifier("success") + ", "
                + dialect.quoteIdentifier("error_message")
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            LocalDateTime installedOn = record.getInstalledOn() == null
                    ? LocalDateTime.now() : record.getInstalledOn();
            ps.setString(1, record.getType());
            ps.setInt(2, record.getVersion());
            ps.setString(3, record.getDescription());
            ps.setString(4, record.getScript());
            ps.setString(5, record.getChecksum());
            ps.setTimestamp(6, Timestamp.valueOf(installedOn));
            ps.setLong(7, record.getExecutionTimeMs());
            ps.setInt(8, record.isSuccess() ? 1 : 0);
            String error = record.getErrorMessage();
            if (error != null && error.length() > 2000) {
                error = error.substring(0, 2000);
            }
            ps.setString(9, error);
            ps.executeUpdate();
        }
    }
}
