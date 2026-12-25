package io.github.biglv666.mybatisschema.data;

import static io.github.biglv666.mybatisschema.data.TestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.annotation.SeedData;
import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties;
import io.github.biglv666.mybatisschema.history.HistoryRecord;
import io.github.biglv666.mybatisschema.history.HistoryRepository;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class DataSynchronizerValidationTest {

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

    private static long dataHistoryCount(Connection connection, HistoryRepository repository)
            throws SQLException {
        return repository.readAll(connection).stream()
                .filter(record -> HistoryRecord.TYPE_DATA.equals(record.getType()))
                .count();
    }

    @Test
    void aggregatesRowAndBatchErrorsAndWritesNothing() throws Exception {
        RoleMigration1 v1 = new RoleMigration1(List.of(
                TestFixtures.role(1L, "ADMIN", "管理员"),
                TestFixtures.role(2L, "ADMIN", "重复唯一")));
        RoleMigration2 v2 = new RoleMigration2(List.of(
                TestFixtures.role(3L, "R3", "角色3"),
                TestFixtures.role(3L, "R4", null),
                TestFixtures.role(4L, "X".repeat(40), "角色4")));
        RoleMigration3 v3 = new RoleMigration3(List.of(
                TestFixtures.role(1L, "R5", "跨版本重复")));
        String s1 = "java:" + RoleMigration1.class.getName();
        String s2 = "java:" + RoleMigration2.class.getName();
        String s3 = "java:" + RoleMigration3.class.getName();
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(v1, v2, v3)) {
            TestFixtures.createRoleTable(connection, true);
            HistoryRepository repository = TestFixtures.historyRepository();
            DataSynchronizer synchronizer = synchronizer(TestFixtures.applyProperties(), context, repository);
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer.synchronize(connection,
                            List.of(TestFixtures.roleTable(true)), List.of()));
            String message = ex.getMessage();
            assertTrue(message.startsWith("[数据校验失败] 共发现 "), message);
            assertTrue(message.contains("未执行任何数据变更"), message);
            assertTrue(message.contains("版本 1 (" + s1 + ") 第 2 行 role.code：与第 1 行唯一索引 uk_role_code 重复 (code=ADMIN)"),
                    message);
            assertTrue(message.contains("版本 2 (" + s2 + ") 第 2 行 role.name：必填列"), message);
            assertTrue(message.contains("版本 2 (" + s2 + ") 第 2 行 role.id：与第 1 行主键重复 (id=3)"), message);
            assertTrue(message.contains("版本 2 (" + s2 + ") 第 3 行 role.code：长度 40 超过列限制 VARCHAR(32)"),
                    message);
            assertTrue(message.contains("版本 3 (" + s3 + ") 第 1 行 role.id：与版本 1 (" + s1
                    + ") 第 1 行主键重复 (id=1)"), message);
            assertEquals(0, count(connection, "role"));
            assertFalse(repository.exists(connection));
        }
    }

    @Test
    void databaseConflictPrecheckDetectsExistingPkUniqueAndMissingForeignKey() throws Exception {
        RoleMigration1 roles = new RoleMigration1(List.of(
                TestFixtures.role(1L, "NEW", "主键冲突"),
                TestFixtures.role(2L, "ADMIN", "唯一冲突")));
        UserMigration2 users = new UserMigration2(List.of(
                TestFixtures.user(10L, "u10", 99L),
                TestFixtures.user(11L, "u11", 1L)));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(roles, users)) {
            TestFixtures.createTenantTable(connection);
            TestFixtures.createRoleTable(connection, true);
            TestFixtures.createUserTable(connection);
            TestFixtures.execute(connection,
                    "INSERT INTO `tenant` (`id`, `code`) VALUES (1, 'T1')",
                    "INSERT INTO `role` (`id`, `code`, `name`, `status`) VALUES (1, 'ADMIN', '管理员', 1)");
            HistoryRepository repository = TestFixtures.historyRepository();
            DataSynchronizer synchronizer = synchronizer(TestFixtures.applyProperties(), context, repository);
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer.synchronize(connection,
                            List.of(TestFixtures.roleTable(true), TestFixtures.tenantTable(),
                                    TestFixtures.userTable(TestFixtures.tenantTable())),
                            repository.readAll(connection)));
            String message = ex.getMessage();
            assertTrue(message.contains("版本 1 (java:" + RoleMigration1.class.getName()
                    + ") 第 1 行 role.id：主键值已存在于数据库 (id=1)"), message);
            assertTrue(message.contains("版本 1 (java:" + RoleMigration1.class.getName()
                    + ") 第 2 行 role.code：唯一索引 uk_role_code 的值已存在于数据库 (code=ADMIN)"), message);
            assertTrue(message.contains("版本 2 (java:" + UserMigration2.class.getName()
                    + ") 第 1 行 user.tenantId：外键值 99 在 tenant.id 中不存在"), message);
            assertTrue(message.contains("调整版本号或数据顺序"), message);
            assertFalse(message.contains("外键值 1 在 tenant.id 中不存在"), message);
            assertEquals(1, count(connection, "role"));
            assertEquals(0, count(connection, "user"));
            assertEquals(0, dataHistoryCount(connection, repository));
        }
    }

    @Test
    void foreignKeyAcceptsSmallerVersionAndEarlierSameVersionRows() throws Exception {
        NodeMigration1 nodes = new NodeMigration1(List.of(
                TestFixtures.node(1L, null),
                TestFixtures.node(2L, 1L),
                TestFixtures.node(3L, 2L)));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(nodes)) {
            TestFixtures.createNodeTable(connection);
            MybatisSchemaProperties properties = TestFixtures.properties("dry-run", "", 500, true, true);
            HistoryRepository repository = TestFixtures.historyRepository();
            DataSyncResult result = synchronizer(properties, context, repository).synchronize(connection,
                    List.of(TestFixtures.nodeTable()), List.of());
            assertEquals(List.of(1), result.getPendingVersions());
            assertTrue(result.getAppliedVersions().isEmpty());
            assertTrue(result.getWarnings().stream().anyMatch(w -> w.contains("dry-run") && w.contains("版本 1")),
                    () -> result.getWarnings().toString());
            assertEquals(0, count(connection, "node"));
            assertFalse(repository.exists(connection));
        }

        NodeMigration1 validCrossVersion = new NodeMigration1(List.of(TestFixtures.node(10L, 20L)));
        TenantMigration2 laterTenant = new TenantMigration2(List.of(TestFixtures.tenant(20L, "T2")));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context =
                     TestFixtures.contextWith(validCrossVersion, laterTenant)) {
            TestFixtures.createNodeTable(connection);
            TestFixtures.createTenantTable(connection);
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.validateProperties(), context,
                            TestFixtures.historyRepository()).synchronize(connection,
                            List.of(TestFixtures.nodeTable(), TestFixtures.tenantTable()), List.of()));
            assertTrue(ex.getMessage().contains("外键值 20 在 node.id 中不存在"), ex.getMessage());
            assertTrue(ex.getMessage().contains("调整版本号或数据顺序"), ex.getMessage());
        }
    }

    @Test
    void foreignKeyRejectsLaterSameVersionRowAndSameRow() throws Exception {
        NodeMigration1 nodes = new NodeMigration1(List.of(
                TestFixtures.node(10L, 20L),
                TestFixtures.node(20L, null),
                TestFixtures.node(30L, 30L),
                TestFixtures.node(40L, 10L)));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(nodes)) {
            TestFixtures.createNodeTable(connection);
            HistoryRepository repository = TestFixtures.historyRepository();
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.applyProperties(), context, repository)
                            .synchronize(connection, List.of(TestFixtures.nodeTable()), List.of()));
            String message = ex.getMessage();
            assertTrue(message.contains("版本 1 (java:" + NodeMigration1.class.getName()
                    + ") 第 1 行 node.parentId：外键值 20 在 node.id 中不存在"), message);
            assertTrue(message.contains("第 3 行 node.parentId：外键值 30 在 node.id 中不存在"), message);
            assertFalse(message.contains("外键值 10 在"), message);
            assertEquals(0, count(connection, "node"));
        }
    }

    @Test
    void foreignKeyTargetInHigherVersionDoesNotSatisfy() throws Exception {
        UserMigration1 users = new UserMigration1(List.of(TestFixtures.user(10L, "u10", 5L)));
        TenantMigration2 tenants = new TenantMigration2(List.of(TestFixtures.tenant(5L, "T5")));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(users, tenants)) {
            TestFixtures.createTenantTable(connection);
            TestFixtures.createUserTable(connection);
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.validateProperties(), context,
                            TestFixtures.historyRepository()).synchronize(connection,
                            List.of(TestFixtures.tenantTable(), TestFixtures.userTable(TestFixtures.tenantTable())),
                            List.of()));
            String message = ex.getMessage();
            assertTrue(message.contains("版本 1 (java:" + UserMigration1.class.getName()
                    + ") 第 1 行 user.tenantId：外键值 5 在 tenant.id 中不存在"), message);
            assertFalse(message.contains("版本 2"), message);
        }
    }

    @Test
    void compositePrimaryKeyAndUniqueIndexConflictsInBatchAndDatabase() throws Exception {
        PairMigration1 pending = new PairMigration1(List.of(
                pair(1L, "A", "V1"),
                pair(1L, "A", "V2"),
                pair(1L, "B", "V1"),
                pair(1L, "C", null)));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(pending)) {
            TestFixtures.createPairTable(connection);
            TestFixtures.execute(connection,
                    "INSERT INTO `pair` (`tenant_id`, `code`, `value`) VALUES (2, 'X', 'VX')");
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.properties("apply", "", 2, true, true), context,
                            TestFixtures.historyRepository()).synchronize(connection,
                            List.of(TestFixtures.pairTable()), List.of()));
            String message = ex.getMessage();
            assertTrue(message.contains("版本 1 (java:" + PairMigration1.class.getName()
                    + ") 第 2 行 pair(tenantId, code)：与第 1 行主键重复 (tenant_id=1, code=A)"), message);
            assertTrue(message.contains("第 3 行 pair(tenantId, value)：与第 1 行唯一索引 uk_pair_tenant_value 重复"),
                    message);
            assertTrue(message.contains("tenant_id=1, value=V1"), message);
            assertFalse(message.contains("第 4 行"), message);
            assertEquals(1, count(connection, "pair"));
        }

        // 数据库已存在组合键/组合唯一键冲突
        PairMigration1 dbConflict = new PairMigration1(List.of(
                pair(2L, "X", "other"),
                pair(2L, "Y", "VX"),
                pair(3L, "A", "V1")));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(dbConflict)) {
            TestFixtures.createPairTable(connection);
            TestFixtures.execute(connection,
                    "INSERT INTO `pair` (`tenant_id`, `code`, `value`) VALUES (2, 'X', 'VX'), (3, 'Z', 'V1')");
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.properties("validate", "", 1, true, true), context,
                            TestFixtures.historyRepository()).synchronize(connection,
                            List.of(TestFixtures.pairTable()), List.of()));
            String message = ex.getMessage();
            assertTrue(message.contains("版本 1 (java:" + PairMigration1.class.getName()
                    + ") 第 1 行 pair(tenantId, code)：主键值已存在于数据库 (tenant_id=2, code=X)"), message);
            assertTrue(message.contains("第 2 行 pair(tenantId, value)：唯一索引 uk_pair_tenant_value 的值已存在于数据库 (tenant_id=2, value=VX)"),
                    message);
            assertTrue(message.contains("第 3 行 pair(tenantId, value)：唯一索引 uk_pair_tenant_value 的值已存在于数据库 (tenant_id=3, value=V1)"),
                    message);
        }
    }

    @Test
    void autoIncrementMixingAcrossVersionsIsRejected() throws Exception {
        AutoMigration1 v1 = new AutoMigration1(List.of(TestFixtures.auto(null, "a")));
        AutoMigration2 v2 = new AutoMigration2(List.of(TestFixtures.auto(5L, "b")));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(v1, v2)) {
            TestFixtures.execute(connection, "CREATE TABLE `auto_entity` ("
                    + "`id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "`name` VARCHAR(32) NOT NULL)");
            HistoryRepository repository = TestFixtures.historyRepository();
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.applyProperties(), context, repository)
                            .synchronize(connection, List.of(TestFixtures.autoTable()), List.of()));
            String message = ex.getMessage();
            assertTrue(message.contains("版本 2 (java:" + AutoMigration2.class.getName()
                    + ") 第 1 行 auto_entity.id：自增列在同一批待执行数据中不能部分为 null、部分为非 null"), message);
            assertTrue(message.contains("首次出现于版本 1"), message);
            assertEquals(0, count(connection, "auto_entity"));
            assertFalse(repository.exists(connection));
        }
    }

    @Test
    void autoIncrementValueMustBePositive() throws Exception {
        AutoMigration1 v1 = new AutoMigration1(List.of(
                TestFixtures.auto(0L, "zero"),
                TestFixtures.auto(-3L, "neg")));
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(v1)) {
            TestFixtures.execute(connection, "CREATE TABLE `auto_entity` ("
                    + "`id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "`name` VARCHAR(32) NOT NULL)");
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.validateProperties(), context,
                            TestFixtures.historyRepository()).synchronize(connection,
                            List.of(TestFixtures.autoTable()), List.of()));
            String message = ex.getMessage();
            assertTrue(message.contains("第 1 行 auto_entity.id：自增列值必须为正整数，当前为 0"), message);
            assertTrue(message.contains("第 2 行 auto_entity.id：自增列值必须为正整数，当前为 -3"), message);
        }
    }

    @Test
    void validateAndDryRunModesReportPendingWithoutExecuting() throws Exception {
        RoleMigration1 migration = new RoleMigration1(List.of(TestFixtures.role(1L, "ADMIN", "管理员")));
        String script = "java:" + RoleMigration1.class.getName();
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(migration)) {
            TestFixtures.createRoleTable(connection, false);
            HistoryRepository repository = TestFixtures.historyRepository();
            List<TableModel> tables = List.of(TestFixtures.roleTable(false));

            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.properties("validate", "", 500, true, true),
                            context, repository).synchronize(connection, tables, List.of()));
            String pendingMessage = ex.getMessage();
            assertTrue(pendingMessage.startsWith("[数据变更待执行]"), pendingMessage);
            assertTrue(pendingMessage.contains("版本 1 (" + script + ")"), pendingMessage);
            assertTrue(pendingMessage.contains("角色变更1"), pendingMessage);
            assertTrue(pendingMessage.contains("共 1 行"), pendingMessage);
            assertTrue(pendingMessage.contains("fail-on-pending"), pendingMessage);
            assertEquals(0, count(connection, "role"));
            assertFalse(repository.exists(connection));

            DataSyncResult tolerated = synchronizer(
                    TestFixtures.properties("validate", "", 500, false, true), context, repository)
                    .synchronize(connection, tables, List.of());
            assertEquals(List.of(1), tolerated.getPendingVersions());
            assertTrue(tolerated.getAppliedVersions().isEmpty());
            assertTrue(tolerated.getWarnings().stream()
                    .anyMatch(w -> w.contains("validate") && w.contains("版本 1") && w.contains(script)),
                    () -> tolerated.getWarnings().toString());

            DataSyncResult dryRun = synchronizer(
                    TestFixtures.properties("dry-run", "", 500, true, true), context, repository)
                    .synchronize(connection, tables, List.of());
            assertEquals(List.of(1), dryRun.getPendingVersions());
            assertTrue(dryRun.getAppliedVersions().isEmpty());
            assertTrue(dryRun.getWarnings().stream()
                    .anyMatch(w -> w.contains("dry-run") && w.contains("版本 1") && w.contains(script)),
                    () -> dryRun.getWarnings().toString());
            assertEquals(0, count(connection, "role"));
            assertFalse(repository.exists(connection));

            // data.mode 可单独覆盖 schema mode：schema 为 validate，数据为 apply
            DataSyncResult applied = synchronizer(
                    TestFixtures.properties("validate", "apply", 500, true, true), context, repository)
                    .synchronize(connection, tables, List.of());
            assertEquals(List.of(1), applied.getAppliedVersions());
            assertTrue(applied.getPendingVersions().isEmpty());
            assertEquals(1, count(connection, "role"));
            assertEquals(1, dataHistoryCount(connection, repository));

            // 关闭 data.enabled 直接返回空结果，不校验、不访问数据库
            MybatisSchemaProperties disabled = TestFixtures.applyProperties();
            disabled.getData().setEnabled(false);
            DataSyncResult empty = synchronizer(disabled, context, repository)
                    .synchronize(null, List.of(), List.of());
            assertTrue(empty.getAppliedVersions().isEmpty());
            assertTrue(empty.getPendingVersions().isEmpty());
            assertTrue(empty.getWarnings().isEmpty());
        }
    }

    @Configuration
    static class DuplicateSeedConfig {
        @Bean
        @SeedData(version = 2, description = "重复版本种子")
        List<TestFixtures.RoleEntity> dupSeeds() {
            return List.of();
        }
    }

    static class ZeroVersionMigration implements DataMigration<TestFixtures.RoleEntity> {
        @Override
        public int version() {
            return 0;
        }

        @Override
        public String description() {
            return "零版本";
        }

        @Override
        public List<TestFixtures.RoleEntity> data() {
            return List.of();
        }
    }

    static class BlankDescriptionMigration implements DataMigration<TestFixtures.RoleEntity> {
        @Override
        public int version() {
            return 4;
        }

        @Override
        public String description() {
            return "   ";
        }

        @Override
        public List<TestFixtures.RoleEntity> data() {
            return List.of();
        }
    }

    static class UnmanagedEntity {
        Long id;
    }

    static class UnmanagedMigration implements DataMigration<UnmanagedEntity> {
        @Override
        public int version() {
            return 5;
        }

        @Override
        public String description() {
            return "未受管实体";
        }

        @Override
        public List<UnmanagedEntity> data() {
            return List.of();
        }
    }

    @Test
    void definitionErrorsAreAggregatedAcrossMigrationAndSeed() throws Exception {
        TestFixtures.TenantMigration2 tenantV2 = new TestFixtures.TenantMigration2(List.of());
        TestFixtures.RoleMigration2 roleV2 = new TestFixtures.RoleMigration2(List.of());
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext(DuplicateSeedConfig.class)) {
            context.getBeanFactory().registerSingleton("zero", new ZeroVersionMigration());
            context.getBeanFactory().registerSingleton("blank", new BlankDescriptionMigration());
            context.getBeanFactory().registerSingleton("tenantV2", tenantV2);
            context.getBeanFactory().registerSingleton("roleV2", roleV2);
            context.getBeanFactory().registerSingleton("unmanaged", new UnmanagedMigration());
            TestFixtures.createRoleTable(connection, false);
            TestFixtures.createTenantTable(connection);
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.applyProperties(), context,
                            TestFixtures.historyRepository()).synchronize(connection,
                            List.of(TestFixtures.roleTable(false), TestFixtures.tenantTable()), List.of()));
            String message = ex.getMessage();
            assertTrue(message.contains("版本 0") && message.contains("必须 >= 1"), message);
            assertTrue(message.contains("版本 4") && message.contains("描述不能为空"), message);
            assertTrue(message.contains("版本 2 重复定义"), message);
            assertTrue(message.contains("seed:dupSeeds"), message);
            assertTrue(message.contains("java:" + tenantV2.getClass().getName()), message);
            assertTrue(message.contains("java:" + roleV2.getClass().getName()), message);
            assertTrue(message.contains(UnmanagedEntity.class.getName()) && message.contains("不是受管实体"), message);
            assertEquals(0, count(connection, "role"));
        }
    }

    @Test
    void appliedChecksumIsValidatedAndCanBeDisabled() throws Exception {
        AtomicReference<List<TestFixtures.RoleEntity>> rows = new AtomicReference<>(
                List.of(TestFixtures.role(1L, "A", "原始名称")));
        TestFixtures.RoleMigration1 migration = new TestFixtures.RoleMigration1(rows::get);
        String script = "java:" + migration.getClass().getName();
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith(migration)) {
            TestFixtures.createRoleTable(connection, false);
            HistoryRepository repository = TestFixtures.historyRepository();
            List<TableModel> tables = List.of(TestFixtures.roleTable(false));

            DataSyncResult first = synchronizer(TestFixtures.applyProperties(), context, repository)
                    .synchronize(connection, tables, List.of());
            assertEquals(List.of(1), first.getAppliedVersions());
            List<HistoryRecord> history = repository.readAll(connection);
            assertEquals(1, history.size());
            HistoryRecord record = history.get(0);
            assertEquals(HistoryRecord.TYPE_DATA, record.getType());
            assertEquals(1, record.getVersion());
            assertEquals(script, record.getScript());
            assertEquals("角色变更1", record.getDescription());
            assertTrue(record.isSuccess());
            assertEquals(64, record.getChecksum().length());

            // 重启跳过已执行版本
            DataSyncResult second = synchronizer(TestFixtures.applyProperties(), context, repository)
                    .synchronize(connection, tables, repository.readAll(connection));
            assertTrue(second.getAppliedVersions().isEmpty());
            assertTrue(second.getPendingVersions().isEmpty());
            assertEquals(1, count(connection, "role"));
            assertEquals(1, dataHistoryCount(connection, repository));

            // 修改已执行版本的数据 -> 校验和不一致
            rows.set(List.of(TestFixtures.role(1L, "A", "被修改的名称")));
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.validateProperties(), context, repository)
                            .synchronize(connection, tables, repository.readAll(connection)));
            assertTrue(ex.getMessage().contains("版本 1 (" + script + ") 已执行数据变更的内容校验和不一致"), ex.getMessage());
            assertTrue(ex.getMessage().contains("新增版本号"), ex.getMessage());
            assertEquals(1, count(connection, "role"));

            // 关闭校验和检查后可通过
            MybatisSchemaProperties noChecksum = TestFixtures.properties("validate", "", 500, true, false);
            DataSyncResult skipped = synchronizer(noChecksum, context, repository)
                    .synchronize(connection, tables, repository.readAll(connection));
            assertTrue(skipped.getPendingVersions().isEmpty());
        }
    }

    @Test
    void appliedScriptMismatchIsRejected() throws Exception {
        TestFixtures.RoleMigration1 original = new TestFixtures.RoleMigration1(
                List.of(TestFixtures.role(1L, "A", "a")));
        TestFixtures.RoleMigrationAlt alternative = new TestFixtures.RoleMigrationAlt(
                List.of(TestFixtures.role(1L, "A", "a")));
        try (Connection connection = TestFixtures.newConnection()) {
            TestFixtures.createRoleTable(connection, false);
            HistoryRepository repository = TestFixtures.historyRepository();
            List<TableModel> tables = List.of(TestFixtures.roleTable(false));
            try (AnnotationConfigApplicationContext originalContext =
                         TestFixtures.contextWith(original)) {
                synchronizer(TestFixtures.applyProperties(), originalContext, repository)
                        .synchronize(connection, tables, List.of());
            }
            try (AnnotationConfigApplicationContext alternativeContext =
                         TestFixtures.contextWith(alternative)) {
                MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                        () -> synchronizer(TestFixtures.validateProperties(), alternativeContext, repository)
                                .synchronize(connection, tables, repository.readAll(connection)));
                String message = ex.getMessage();
                assertTrue(message.contains("已执行的数据变更 script 不一致"), message);
                assertTrue(message.contains("java:" + original.getClass().getName()), message);
                assertTrue(message.contains("java:" + alternative.getClass().getName()), message);
                assertEquals(1, count(connection, "role"));
                assertEquals(1, dataHistoryCount(connection, repository));
            }
        }
    }

    @Test
    void failedHistoryRecordBlocksStartupAndMissingDefinitionOnlyWarns() throws Exception {
        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith()) {
            TestFixtures.createRoleTable(connection, false);
            HistoryRepository repository = TestFixtures.historyRepository();
            repository.ensureTable(connection);
            repository.insert(connection, new HistoryRecord(null, HistoryRecord.TYPE_DATA, 1, "失败变更",
                    "seed:bad", null, LocalDateTime.now(), 5, false, "数据库写入失败"));
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> synchronizer(TestFixtures.validateProperties(), context, repository)
                            .synchronize(connection, List.of(TestFixtures.roleTable(false)),
                                    repository.readAll(connection)));
            assertTrue(ex.getMessage().contains("失败记录"), ex.getMessage());
            assertTrue(ex.getMessage().contains("版本 1 (seed:bad)"), ex.getMessage());
            assertTrue(ex.getMessage().contains("人工确认"), ex.getMessage());
        }

        try (Connection connection = TestFixtures.newConnection();
             AnnotationConfigApplicationContext context = TestFixtures.contextWith()) {
            TestFixtures.createRoleTable(connection, false);
            HistoryRepository repository = TestFixtures.historyRepository();
            repository.ensureTable(connection);
            repository.insert(connection, new HistoryRecord(null, HistoryRecord.TYPE_DATA, 2, "已移除变更",
                    "seed:removed", "abc", LocalDateTime.now(), 3, true, null));
            DataSyncResult result = synchronizer(TestFixtures.validateProperties(), context, repository)
                    .synchronize(connection, List.of(TestFixtures.roleTable(false)),
                            repository.readAll(connection));
            assertTrue(result.getPendingVersions().isEmpty());
            assertTrue(result.getAppliedVersions().isEmpty());
            assertTrue(result.getWarnings().stream()
                            .anyMatch(w -> w.contains("版本 2") && w.contains("seed:removed")
                                    && w.contains("找不到对应定义")),
                    () -> result.getWarnings().toString());
        }
    }
}
