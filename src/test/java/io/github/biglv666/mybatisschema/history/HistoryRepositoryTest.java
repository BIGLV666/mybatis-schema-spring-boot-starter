package io.github.biglv666.mybatisschema.history;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.dialect.H2Dialect;
import io.github.biglv666.mybatisschema.dialect.MySqlDialect;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HistoryRepositoryTest {

    @TempDir
    Path tempDir;

    private Connection newConnection(String name) throws Exception {
        String url = "jdbc:h2:mem:" + name + "_" + System.nanoTime()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        return DriverManager.getConnection(url, "sa", "");
    }

    @Test
    void missingTableIsTreatedAsEmptyAndApplyCreatesIt() throws Exception {
        try (Connection connection = newConnection("hist_h2")) {
            HistoryRepository repository = new HistoryRepository(new H2Dialect(), "mybatis_schema_history");
            assertThat(repository.exists(connection)).isFalse();
            assertThat(repository.readAll(connection)).isEmpty();
            repository.ensureTable(connection);
            assertThat(repository.exists(connection)).isTrue();
            repository.ensureTable(connection);
            assertThat(repository.readAll(connection)).isEmpty();
        }
    }

    @Test
    void insertAndReadRecordsWithH2Dialect() throws Exception {
        try (Connection connection = newConnection("hist_insert")) {
            HistoryRepository repository = new HistoryRepository(new H2Dialect(), "mybatis_schema_history");
            repository.ensureTable(connection);
            repository.insert(connection, new HistoryRecord(null, HistoryRecord.TYPE_SCHEMA, 1, "init",
                    "V1__init.sql", "abc123", LocalDateTime.of(2026, 1, 1, 10, 0), 15, true, null));
            repository.insert(connection, new HistoryRecord(null, HistoryRecord.TYPE_DATA, 2, "seed",
                    "seed:roles", "def456", LocalDateTime.of(2026, 1, 1, 10, 1), 8, true, null));
            List<HistoryRecord> records = repository.readAll(connection);
            assertThat(records).hasSize(2);
            HistoryRecord first = records.get(0);
            assertThat(first.getInstalledRank()).isEqualTo(1);
            assertThat(first.getType()).isEqualTo("SCHEMA");
            assertThat(first.getVersion()).isEqualTo(1);
            assertThat(first.getDescription()).isEqualTo("init");
            assertThat(first.getScript()).isEqualTo("V1__init.sql");
            assertThat(first.getChecksum()).isEqualTo("abc123");
            assertThat(first.getInstalledOn()).isEqualTo(LocalDateTime.of(2026, 1, 1, 10, 0));
            assertThat(first.getExecutionTimeMs()).isEqualTo(15);
            assertThat(first.isSuccess()).isTrue();
            assertThat(first.getErrorMessage()).isNull();
            assertThat(records.get(1).getVersion()).isEqualTo(2);
        }
    }

    @Test
    void mysqlHistoryDdlAndErrorTruncationWorkOnH2MysqlMode() throws Exception {
        try (Connection connection = newConnection("hist_mysql_ddl")) {
            HistoryRepository repository = new HistoryRepository(new MySqlDialect(), "mybatis_schema_history");
            repository.ensureTable(connection);
            String longError = "错".repeat(3000);
            repository.insert(connection, new HistoryRecord(null, HistoryRecord.TYPE_SCHEMA, 3, "fail",
                    "V3__bad.sql", null, LocalDateTime.of(2026, 2, 2, 2, 2), 3, false, longError));
            List<HistoryRecord> records = repository.readAll(connection);
            assertThat(records).hasSize(1);
            assertThat(records.get(0).isSuccess()).isFalse();
            assertThat(records.get(0).getErrorMessage()).hasSize(2000);
            assertThat(records.get(0).getChecksum()).isNull();
        }
    }
}
