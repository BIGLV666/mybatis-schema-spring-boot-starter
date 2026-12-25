package io.github.biglv666.mybatisschema.db;

import io.github.biglv666.mybatisschema.dialect.H2Dialect;
import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * H2 集成测试基类：每个测试使用独立内存库（MySQL 兼容模式 + 小写标识符）。
 */
public abstract class H2TestSupport {

    protected Connection connection;
    protected final SqlDialect dialect = new H2Dialect();
    protected final SchemaDiffer differ = new SchemaDiffer();
    protected final H2SchemaReader reader = new H2SchemaReader();

    protected void openDatabase() throws SQLException {
        String dbName = "test_" + UUID.randomUUID().toString().replace("-", "");
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:" + dbName + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa", "");
    }

    protected void closeDatabase() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    protected void execute(String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    protected void executeAll(SchemaDiffResult result) throws SQLException {
        for (String sql : result.allStatements()) {
            execute(sql);
        }
    }

    protected DbSchema read(Collection<String> managedTableNames) throws SQLException {
        return reader.read(connection, managedTableNames);
    }

    protected DbSchema read(TableModel... tables) throws SQLException {
        List<String> names = new ArrayList<>();
        for (TableModel table : tables) {
            names.add(table.getTableName());
        }
        return reader.read(connection, names);
    }

    protected DbSchema read(String... tableNames) throws SQLException {
        return reader.read(connection, List.of(tableNames));
    }

    protected DbSchema read(List<TableModel> tables) throws SQLException {
        List<String> names = new ArrayList<>();
        for (TableModel table : tables) {
            names.add(table.getTableName());
        }
        return reader.read(connection, names);
    }

    protected List<String> tableNames(TableModel... tables) {
        List<String> names = new ArrayList<>();
        for (TableModel table : tables) {
            names.add(table.getTableName());
        }
        return names;
    }
}
