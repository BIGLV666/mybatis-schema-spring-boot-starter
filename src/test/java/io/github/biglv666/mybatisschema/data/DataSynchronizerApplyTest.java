package io.github.biglv666.mybatisschema.data;

import static io.github.biglv666.mybatisschema.data.TestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties;
import io.github.biglv666.mybatisschema.history.HistoryRecord;
import io.github.biglv666.mybatisschema.history.HistoryRepository;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class DataSynchronizerApplyTest {

    private static DataSynchronizer synchronizer(MybatisSchemaProperties properties,
                                                 AnnotationConfigApplicationContext context,
                                                 HistoryRepository historyRepository) {
        return new DataSynchronizer(properties, TestFixtures.DIALECT, historyRepository,
                context.getBeanFactory(), List.of());
    }

    private static int count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM `" + table + "`")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void applyInsertsAllTypesWithAutoIncrementDefaultsAndChecksumIndependentOfBatchSize() throws Exception {
        AllTypesEntity row1 = new AllTypesEntity();
        row1.code = "c1";
        row1.status = 1;
        row1.active = Boolean.TRUE;
        row1.amount = new BigDecimal("12.30");
        row1.day = LocalDate.of(2026, 1, 2);
        row1.clock = LocalTime.of(3, 4, 5);
        row1.moment = LocalDateTime.of(2026, 1, 2, 3, 4, 5);
        row1.payload = "abc".getBytes(StandardCharsets.UTF_8);
        row1.state = Status.ACTIVE;
        row1.json = "{\"a\":1}";
        row1.nullableText = null;
        row1.defaultText = null;
        row1.expressionText = null;
        row1.createdAt = null;

        AllTypesEntity row2 = new AllTypesEntity();
        row2.code = "c2";
        row2.status = 2;
        row2.active = Boolean.FALSE;
        row2.amount = new BigDecimal("0.50");
        row2.day = LocalDate.of(2026, 2, 3);
        row2.clock = LocalTime.of(4, 5, 6);
        row2.moment = LocalDateTime.of(2026, 2, 3, 4, 5, 6);
        row2.payload = new byte[]{1, 2, 3};
        row2.state = Status.DISABLED;
        row2.json = "{\"b\":2}";
        row2.nullableText = "显式空外";
        row2.defaultText = "显式默认";
        row2.expressionText = LocalDateTime.of(2026, 3, 4, 5, 6, 7);
        row2.createdAt = LocalDateTime.of(2026, 3, 4, 5, 6, 7);

        AllTypesMigration1 migration = new AllTypesMigration1(List.of(row1, row2));
        String script = "java:" + migration.getClass().getName();
        try (Connection connection = newConnection();
             AnnotationConfigApplicationContext context = contextWith(migration)) {
            createAllTypesTable(connection);
            HistoryRepository repository = historyRepository();
            List<TableModel> tables = List.of(allTypesTable());

            // batch-size=1 分块执行两条 INSERT
            DataSyncResult first = synchronizer(
                    properties("apply", "", 1, true, true), context, repository)
                    .synchronize(connection, tables, List.of());
            assertEquals(List.of(1), first.getAppliedVersions());
            assertTrue(first.getPendingVersions().isEmpty());
            assertTrue(connection.getAutoCommit());
            assertEquals(2, count(connection, "all_types"));

            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery(
                         "SELECT * FROM `all_types` ORDER BY `id`")) {
                assertTrue(rs.next());
                assertEquals(1L, rs.getLong("id"));
                assertEquals("c1", rs.getString("code"));
                assertEquals(Boolean.TRUE, rs.getBoolean("active"));
                assertEquals(0, new BigDecimal("12.30").compareTo(rs.getBigDecimal("amount")));
                assertEquals(LocalDate.of(2026, 1, 2), rs.getDate("day").toLocalDate());
                assertEquals(LocalTime.of(3, 4, 5), rs.getTime("clock").toLocalTime());
                assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5),
                        rs.getTimestamp("moment").toLocalDateTime());
                assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8), rs.getBytes("payload"));
                assertEquals("ACTIVE", rs.getString("state"));
                assertEquals("{\"a\":1}", rs.getString("json"));
                assertNull(rs.getString("nullable_text"));
                assertEquals("默认", rs.getString("default_text"));
                assertNotNull(rs.getTimestamp("expression_text"));
                assertNotNull(rs.getTimestamp("created_at"));

                assertTrue(rs.next());
                assertEquals(2L, rs.getLong("id"));
                assertEquals("c2", rs.getString("code"));
                assertEquals(Boolean.FALSE, rs.getBoolean("active"));
                assertEquals("DISABLED", rs.getString("state"));
                assertEquals("显式空外", rs.getString("nullable_text"));
                assertEquals("显式默认", rs.getString("default_text"));
                assertEquals(Timestamp.valueOf(LocalDateTime.of(2026, 3, 4, 5, 6, 7)),
                        rs.getTimestamp("expression_text"));
                assertEquals(Timestamp.valueOf(LocalDateTime.of(2026, 3, 4, 5, 6, 7)),
                        rs.getTimestamp("created_at"));
                assertFalse(rs.next());
            }

            List<HistoryRecord> history = repository.readAll(connection);
            assertEquals(1, history.size());
            HistoryRecord record = history.get(0);
            assertEquals(HistoryRecord.TYPE_DATA, record.getType());
            assertEquals(1, record.getVersion());
            assertEquals("全类型数据1", record.getDescription());
            assertEquals(script, record.getScript());
            assertTrue(record.isSuccess());
            assertEquals(64, record.getChecksum().length());
            assertNotNull(record.getInstalledOn());
            assertTrue(record.getExecutionTimeMs() >= 0);

            // 以不同 batch-size 重启：跳过已执行版本并校验 checksum 一致
            DataSyncResult restart = synchronizer(
                    properties("apply", "", 500, true, true), context, repository)
                    .synchronize(connection, tables, repository.readAll(connection));
            assertTrue(restart.getAppliedVersions().isEmpty());
            assertTrue(restart.getPendingVersions().isEmpty());
            assertEquals(2, count(connection, "all_types"));
            assertEquals(1, repository.readAll(connection).size());
            assertTrue(connection.getAutoCommit());
        }
    }

    @Test
    void applyExecutesVersionsInOrderForCrossVersionForeignKey() throws Exception {
        TenantMigration1 tenants = new TenantMigration1(List.of(tenant(1L, "T1")));
        UserMigration2 users = new UserMigration2(List.of(user(10L, "u10", 1L)));
        try (Connection connection = newConnection();
             AnnotationConfigApplicationContext context = contextWith(tenants, users)) {
            createTenantTable(connection);
            createUserTable(connection);
            HistoryRepository repository = historyRepository();
            List<TableModel> tables = List.of(tenantTable(), userTable(tenantTable()));
            DataSyncResult result = synchronizer(properties("apply", "", 500, true, true),
                    context, repository).synchronize(connection, tables, List.of());
            assertEquals(List.of(1, 2), result.getAppliedVersions());
            assertEquals(1, count(connection, "tenant"));
            assertEquals(1, count(connection, "user"));
            List<HistoryRecord> history = repository.readAll(connection);
            assertEquals(List.of(1, 2),
                    history.stream().filter(r -> HistoryRecord.TYPE_DATA.equals(r.getType()))
                            .map(HistoryRecord::getVersion).toList());
            assertEquals("java:" + TenantMigration1.class.getName(), history.get(0).getScript());
            assertEquals("java:" + UserMigration2.class.getName(), history.get(1).getScript());
        }
    }

    @Test
    void autoIncrementAllNullAndExplicitPositiveValues() throws Exception {
        // 全部为 null：省略自增列由数据库生成
        AutoMigration1 nullV1 = new AutoMigration1(List.of(auto(null, "a")));
        AutoMigration2 nullV2 = new AutoMigration2(List.of(auto(null, "b")));
        try (Connection connection = newConnection();
             AnnotationConfigApplicationContext context = contextWith(nullV1, nullV2)) {
            execute(connection, "CREATE TABLE `auto_entity` ("
                    + "`id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "`name` VARCHAR(32) NOT NULL)");
            HistoryRepository repository = historyRepository();
            DataSyncResult result = synchronizer(properties("apply", "", 500, true, true),
                    context, repository).synchronize(connection, List.of(autoTable()), List.of());
            assertEquals(List.of(1, 2), result.getAppliedVersions());
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("SELECT `id`, `name` FROM `auto_entity` ORDER BY `id`")) {
                assertTrue(rs.next());
                assertEquals(1L, rs.getLong(1));
                assertEquals("a", rs.getString(2));
                assertTrue(rs.next());
                assertEquals(2L, rs.getLong(1));
                assertEquals("b", rs.getString(2));
                assertFalse(rs.next());
            }
        }

        // 全部为非 null 正整数：显式插入
        AutoMigration1 explicit = new AutoMigration1(List.of(auto(5L, "five"), auto(7L, "seven")));
        try (Connection connection = newConnection();
             AnnotationConfigApplicationContext context = contextWith(explicit)) {
            execute(connection, "CREATE TABLE `auto_entity` ("
                    + "`id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "`name` VARCHAR(32) NOT NULL)");
            HistoryRepository repository = historyRepository();
            DataSyncResult result = synchronizer(properties("apply", "", 500, true, true),
                    context, repository).synchronize(connection, List.of(autoTable()), List.of());
            assertEquals(List.of(1), result.getAppliedVersions());
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("SELECT `id` FROM `auto_entity` ORDER BY `id`")) {
                assertTrue(rs.next());
                assertEquals(5L, rs.getLong(1));
                assertTrue(rs.next());
                assertEquals(7L, rs.getLong(1));
                assertFalse(rs.next());
            }
        }
    }

    @Test
    void databaseFailureRollsBackAllVersionsAndWritesNoHistoryThenRetrySucceeds() throws Exception {
        AtomicReference<List<RoleEntity>> v2Rows = new AtomicReference<>(
                List.of(new RoleEntity(2L, "B", "角色B", 50)));
        RoleMigration1 v1 = new RoleMigration1(List.of(new RoleEntity(1L, "A", "角色A", 1)));
        RoleMigration2 v2 = new RoleMigration2(v2Rows::get);
        try (Connection connection = newConnection();
             AnnotationConfigApplicationContext context = contextWith(v1, v2)) {
            // 用 CHECK 约束制造应用层校验无法发现的数据库写入失败
            execute(connection, "CREATE TABLE `role` ("
                    + "`id` BIGINT NOT NULL PRIMARY KEY,"
                    + "`code` VARCHAR(32) NOT NULL,"
                    + "`name` VARCHAR(64) NOT NULL,"
                    + "`status` INT,"
                    + "CONSTRAINT `chk_role_status` CHECK (`status` IS NULL OR `status` < 10))");
            HistoryRepository repository = historyRepository();
            List<TableModel> tables = List.of(roleTable(false));
            MybatisSchemaProperties properties = properties("apply", "", 500, true, true);
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(properties, context, repository)
                            .synchronize(connection, tables, List.of()));
            String message = ex.getMessage();
            assertTrue(message.startsWith("[数据执行失败]"), message);
            assertTrue(message.contains("版本 2 (java:" + RoleMigration2.class.getName()
                    + ") 执行数据变更失败"), message);
            assertTrue(message.contains("本次全部待执行数据变更已回滚，修复后可直接重启重试"), message);
            assertTrue(message.contains("DDL"), message);
            assertTrue(message.contains("CHECK") || message.toUpperCase().contains("CONSTRAINT"),
                    message);
            assertEquals(0, count(connection, "role"));
            assertTrue(repository.exists(connection));
            assertTrue(repository.readAll(connection).stream()
                    .noneMatch(record -> HistoryRecord.TYPE_DATA.equals(record.getType())));
            assertTrue(connection.getAutoCommit());

            // 修复数据后直接重试：两个版本均成功
            v2Rows.set(List.of(new RoleEntity(2L, "B", "角色B", 5)));
            DataSyncResult retry = synchronizer(properties, context, repository)
                    .synchronize(connection, tables, repository.readAll(connection));
            assertEquals(List.of(1, 2), retry.getAppliedVersions());
            assertEquals(2, count(connection, "role"));
            List<HistoryRecord> history = repository.readAll(connection);
            assertEquals(2, history.size());
            assertEquals(List.of(1, 2), history.stream().map(HistoryRecord::getVersion).toList());
            assertTrue(history.stream().allMatch(r -> r.isSuccess() && r.getChecksum() != null));
            assertTrue(connection.getAutoCommit());
        }
    }

    @Test
    void emptyPendingDoesNotCreateHistoryTableAndEmptyVersionRecordsHistory() throws Exception {
        try (Connection connection = newConnection();
             AnnotationConfigApplicationContext context = contextWith()) {
            createTenantTable(connection);
            HistoryRepository repository = historyRepository();
            List<TableModel> tables = List.of(tenantTable());
            DataSyncResult result = synchronizer(properties("apply", "", 500, true, true),
                    context, repository).synchronize(connection, tables, List.of());
            assertTrue(result.getAppliedVersions().isEmpty());
            assertTrue(result.getPendingVersions().isEmpty());
            assertFalse(repository.exists(connection));
        }

        TenantMigration1 emptyVersion = new TenantMigration1(List.of());
        try (Connection connection = newConnection();
             AnnotationConfigApplicationContext context = contextWith(emptyVersion)) {
            createTenantTable(connection);
            HistoryRepository repository = historyRepository();
            List<TableModel> tables = List.of(tenantTable());
            DataSyncResult result = synchronizer(properties("apply", "", 500, true, true),
                    context, repository).synchronize(connection, tables, List.of());
            assertEquals(List.of(1), result.getAppliedVersions());
            assertEquals(0, count(connection, "tenant"));
            List<HistoryRecord> history = repository.readAll(connection);
            assertEquals(1, history.size());
            assertEquals(64, history.get(0).getChecksum().length());
            assertTrue(history.get(0).isSuccess());
        }
    }
}
