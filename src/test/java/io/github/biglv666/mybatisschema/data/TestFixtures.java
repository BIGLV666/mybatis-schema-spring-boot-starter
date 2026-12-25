package io.github.biglv666.mybatisschema.data;

import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.history.HistoryRepository;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.ForeignKeyModel;
import io.github.biglv666.mybatisschema.metadata.IndexModel;
import io.github.biglv666.mybatisschema.metadata.NamingStrategies;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

final class TestFixtures {

    private TestFixtures() {
    }

    /** 仅实现数据阶段所需方法的测试方言（H2 MySQL 兼容模式）。 */
    static final class StubDialect implements SqlDialect {
        @Override
        public String name() {
            return "h2-stub";
        }

        @Override
        public boolean isMySql() {
            return false;
        }

        @Override
        public boolean isH2() {
            return true;
        }

        @Override
        public String quoteIdentifier(String identifier) {
            return "`" + identifier + "`";
        }

        @Override
        public String escapeStringLiteral(String value) {
            return value == null ? "" : value.replace("'", "''");
        }

        @Override
        public String parameterPlaceholder(ColumnModel column) {
            return "?";
        }

        @Override
        public String createHistoryTableSql(String historyTableName) {
            String table = quoteIdentifier(historyTableName);
            return "CREATE TABLE IF NOT EXISTS " + table + " ("
                    + "`installed_rank` INT NOT NULL AUTO_INCREMENT,"
                    + "`type` VARCHAR(16) NOT NULL,"
                    + "`version` INT NOT NULL,"
                    + "`description` VARCHAR(255) NOT NULL,"
                    + "`script` VARCHAR(512) NOT NULL,"
                    + "`checksum` VARCHAR(64),"
                    + "`installed_on` TIMESTAMP NOT NULL,"
                    + "`execution_time_ms` BIGINT NOT NULL,"
                    + "`success` INT NOT NULL,"
                    + "`error_message` VARCHAR(2000),"
                    + "PRIMARY KEY (`installed_rank`),"
                    + "UNIQUE KEY `uk_type_version` (`type`, `version`)"
                    + ")";
        }

        @Override
        public String renderCreateTable(TableModel table) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderAddColumn(TableModel table, ColumnModel column) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderModifyColumn(TableModel table, ColumnModel column) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderDropColumn(TableModel table, String columnName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderAddIndex(TableModel table, IndexModel index) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderDropIndex(TableModel table, String indexName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderAddForeignKey(TableModel table, ForeignKeyModel foreignKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderDropForeignKey(TableModel table, String foreignKeyName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderDropPrimaryKey(TableModel table, String existingConstraintName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderAddPrimaryKey(TableModel table, List<ColumnModel> columns) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String renderDropTable(String tableName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SqlType normalizeModelType(SqlType modelType) {
            return modelType;
        }

        @Override
        public SqlType normalizeDbType(SqlType dbType) {
            return dbType;
        }

        @Override
        public boolean referentialActionsEqual(ReferentialAction modelAction, ReferentialAction dbAction) {
            return modelAction == dbAction;
        }
    }

    static final StubDialect DIALECT = new StubDialect();

    static MybatisSchemaProperties properties(String schemaMode, String dataMode, int batchSize,
                                             boolean failOnPending, boolean validateChecksum) {
        MybatisSchemaProperties properties = new MybatisSchemaProperties();
        properties.setMode(schemaMode);
        properties.getData().setMode(dataMode);
        properties.getData().setBatchSize(batchSize);
        properties.getData().setFailOnPending(failOnPending);
        properties.getData().setValidateAppliedChecksum(validateChecksum);
        return properties;
    }

    static MybatisSchemaProperties validateProperties() {
        return properties("validate", "", 500, true, true);
    }

    static MybatisSchemaProperties applyProperties() {
        return properties("apply", "", 500, true, true);
    }

    static HistoryRepository historyRepository() {
        return new HistoryRepository(DIALECT, "mybatis_schema_history");
    }

    static Connection newConnection() throws SQLException {
        String name = "test_" + UUID.randomUUID().toString().replace("-", "");
        return DriverManager.getConnection("jdbc:h2:mem:" + name + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    }

    static void execute(Connection connection, String... sqls) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String sql : sqls) {
                statement.execute(sql);
            }
        }
    }

    static Field field(Class<?> type, String name) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static ColumnModel column(Field field, SqlType type) {
        return column(field, type, 0, 0, 0, true, false, false, null, DefaultExpression.NONE);
    }

    static ColumnModel column(Field field, SqlType type, int length, boolean nullable) {
        return column(field, type, length, 0, 0, nullable, false, false, null, DefaultExpression.NONE);
    }

    static ColumnModel column(Field field, SqlType type, int length, int precision, int scale,
                              boolean nullable, boolean primaryKey, boolean autoIncrement,
                              String defaultValue, DefaultExpression expression) {
        return plainColumn(field.getName(), NamingStrategies.toSnakeCase(field.getName()), field.getType(),
                type, length, precision, scale, nullable, primaryKey, autoIncrement, defaultValue, expression, field);
    }

    static ColumnModel plainColumn(String fieldName, String columnName, Class<?> javaType, SqlType type,
                                   int length, int precision, int scale, boolean nullable,
                                   boolean primaryKey, boolean autoIncrement,
                                   String defaultValue, DefaultExpression expression, Field field) {
        return new ColumnModel(field, fieldName, columnName, javaType, type, length, precision, scale,
                nullable, primaryKey, autoIncrement, defaultValue,
                expression == null ? DefaultExpression.NONE : expression, "");
    }

    /** 无字段引用的列定义，便于单独测试值转换。 */
    static ColumnModel plain(String fieldName, String columnName, Class<?> javaType, SqlType type,
                             int length, int precision, int scale, boolean nullable) {
        return plainColumn(fieldName, columnName, javaType, type, length, precision, scale,
                nullable, false, false, null, DefaultExpression.NONE, null);
    }

    static ColumnModel varchar(String name, int length) {
        return plain(name, name, String.class, SqlType.VARCHAR, length, 0, 0, true);
    }

    static TableModel table(Class<?> entityClass, String tableName, List<ColumnModel> columns,
                            List<IndexModel> indexes, List<ForeignKeyModel> foreignKeys) {
        return new TableModel(entityClass, tableName, "", "InnoDB", "utf8mb4", "",
                columns, indexes, foreignKeys);
    }

    static TableModel table(Class<?> entityClass, String tableName, List<ColumnModel> columns) {
        return table(entityClass, tableName, columns, List.of(), List.of());
    }

    // ------------------------------------------------------------------
    // 测试实体
    // ------------------------------------------------------------------

    enum Status {
        ACTIVE, DISABLED
    }

    static class TenantEntity {
        Long id;
        String code;

        TenantEntity() {
        }

        TenantEntity(Long id, String code) {
            this.id = id;
            this.code = code;
        }
    }

    static class RoleEntity {
        Long id;
        String code;
        String name;
        Integer status;

        RoleEntity() {
        }

        RoleEntity(Long id, String code, String name) {
            this.id = id;
            this.code = code;
            this.name = name;
        }

        RoleEntity(Long id, String code, String name, Integer status) {
            this.id = id;
            this.code = code;
            this.name = name;
            this.status = status;
        }
    }

    static class UserEntity {
        Long id;
        String username;
        Long tenantId;

        UserEntity() {
        }

        UserEntity(Long id, String username, Long tenantId) {
            this.id = id;
            this.username = username;
            this.tenantId = tenantId;
        }
    }

    static class AllTypesEntity {
        Long id;
        String code;
        Integer status;
        Boolean active;
        BigDecimal amount;
        LocalDate day;
        LocalTime clock;
        LocalDateTime moment;
        byte[] payload;
        Status state;
        String json;
        Long tenantId;
        String nullableText;
        String defaultText;
        Status enumByName;
        LocalDateTime expressionText;
        LocalDateTime createdAt;
    }

    static class NodeEntity {
        Long id;
        Long parentId;

        NodeEntity() {
        }

        NodeEntity(Long id, Long parentId) {
            this.id = id;
            this.parentId = parentId;
        }
    }

    static class PairEntity {
        Long tenantId;
        String code;
        String value;

        PairEntity() {
        }

        PairEntity(Long tenantId, String code, String value) {
            this.tenantId = tenantId;
            this.code = code;
            this.value = value;
        }
    }

    static class AutoEntity {
        Long id;
        String name;
    }

    static class BadRowEntity {
        Long id;
        String code;
    }

    static TableModel tenantTable() {
        List<ColumnModel> cols = List.of(
                column(field(TenantEntity.class, "id"), SqlType.BIGINT, 0, 0, 0, false, true, false, null, DefaultExpression.NONE),
                column(field(TenantEntity.class, "code"), SqlType.VARCHAR, 32, true));
        return table(TenantEntity.class, "tenant", cols);
    }

    static TableModel roleTable(boolean uniqueCode) {
        ColumnModel id = column(field(RoleEntity.class, "id"), SqlType.BIGINT, 0, 0, 0,
                false, true, false, null, DefaultExpression.NONE);
        ColumnModel code = column(field(RoleEntity.class, "code"), SqlType.VARCHAR, 32, 0, 0,
                false, false, false, null, DefaultExpression.NONE);
        ColumnModel name = column(field(RoleEntity.class, "name"), SqlType.VARCHAR, 64, 0, 0,
                false, false, false, null, DefaultExpression.NONE);
        ColumnModel status = column(field(RoleEntity.class, "status"), SqlType.INT, 0, 0, 0,
                true, false, false, null, DefaultExpression.NONE);
        List<IndexModel> indexes = uniqueCode
                ? List.of(new IndexModel("uk_role_code", List.of(code), true, "@Unique"))
                : List.of();
        return table(RoleEntity.class, "role", List.of(id, code, name, status), indexes, List.of());
    }

    static TableModel userTable(TableModel tenantTable) {
        ColumnModel id = column(field(UserEntity.class, "id"), SqlType.BIGINT, 0, 0, 0,
                false, true, false, null, DefaultExpression.NONE);
        ColumnModel username = column(field(UserEntity.class, "username"), SqlType.VARCHAR, 64, 0, 0,
                false, false, false, null, DefaultExpression.NONE);
        ColumnModel tenantId = column(field(UserEntity.class, "tenantId"), SqlType.BIGINT, 0, 0, 0,
                false, false, false, null, DefaultExpression.NONE);
        ForeignKeyModel fk = new ForeignKeyModel(tenantId, "tenantId", TenantEntity.class, "",
                ReferentialAction.RESTRICT, ReferentialAction.RESTRICT, "fk_user_tenant_id");
        ColumnModel tenantPk = tenantTable.findColumnByName("id");
        fk.resolve("fk_user_tenant_id", tenantTable, tenantPk);
        return table(UserEntity.class, "user", List.of(id, username, tenantId), List.of(), List.of(fk));
    }

    static void createRoleTable(Connection connection, boolean uniqueCode) throws SQLException {
        execute(connection, "CREATE TABLE `role` ("
                + "`id` BIGINT NOT NULL PRIMARY KEY,"
                + "`code` VARCHAR(32) NOT NULL" + (uniqueCode ? " UNIQUE" : "") + ","
                + "`name` VARCHAR(64) NOT NULL,"
                + "`status` INT"
                + ")");
    }

    static void createTenantTable(Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE `tenant` ("
                + "`id` BIGINT NOT NULL PRIMARY KEY,"
                + "`code` VARCHAR(32)"
                + ")");
    }

    static void createUserTable(Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE `user` ("
                + "`id` BIGINT NOT NULL PRIMARY KEY,"
                + "`username` VARCHAR(64) NOT NULL,"
                + "`tenant_id` BIGINT NOT NULL,"
                + "CONSTRAINT `fk_user_tenant_id` FOREIGN KEY (`tenant_id`) REFERENCES `tenant`(`id`)"
                + ")");
    }

    static TableModel autoTable() {
        ColumnModel id = column(field(AutoEntity.class, "id"), SqlType.BIGINT, 0, 0, 0,
                false, true, true, null, DefaultExpression.NONE);
        ColumnModel name = column(field(AutoEntity.class, "name"), SqlType.VARCHAR, 32, 0, 0,
                false, false, false, null, DefaultExpression.NONE);
        return table(AutoEntity.class, "auto_entity", List.of(id, name));
    }

    static class RoleMigration implements DataMigration<RoleEntity> {
        private final int version;
        private final String description;
        private final java.util.function.Supplier<List<RoleEntity>> supplier;

        RoleMigration(int version, List<RoleEntity> rows) {
            this(version, "角色变更" + version, () -> rows);
        }

        RoleMigration(int version, String description,
                      java.util.function.Supplier<List<RoleEntity>> supplier) {
            this.version = version;
            this.description = description;
            this.supplier = supplier;
        }

        @Override
        public int version() {
            return version;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public List<RoleEntity> data() {
            return supplier.get();
        }
    }

    static class RoleMigration1 extends RoleMigration {
        RoleMigration1(List<RoleEntity> rows) {
            super(1, rows);
        }

        RoleMigration1(java.util.function.Supplier<List<RoleEntity>> supplier) {
            super(1, "角色变更1", supplier);
        }
    }

    static class RoleMigration2 extends RoleMigration {
        RoleMigration2(List<RoleEntity> rows) {
            super(2, rows);
        }

        RoleMigration2(java.util.function.Supplier<List<RoleEntity>> supplier) {
            super(2, "角色变更2", supplier);
        }
    }

    static class RoleMigration3 extends RoleMigration {
        RoleMigration3(List<RoleEntity> rows) {
            super(3, rows);
        }
    }

    static class RoleMigrationAlt extends RoleMigration {
        RoleMigrationAlt(List<RoleEntity> rows) {
            super(1, "角色变更替代实现", () -> rows);
        }
    }

    static class TenantMigration implements DataMigration<TenantEntity> {
        private final int version;
        private final String description;
        private final java.util.function.Supplier<List<TenantEntity>> supplier;

        TenantMigration(int version, List<TenantEntity> rows) {
            this(version, "租户变更" + version, () -> rows);
        }

        TenantMigration(int version, String description,
                        java.util.function.Supplier<List<TenantEntity>> supplier) {
            this.version = version;
            this.description = description;
            this.supplier = supplier;
        }

        @Override
        public int version() {
            return version;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public List<TenantEntity> data() {
            return supplier.get();
        }
    }

    static class TenantMigration1 extends TenantMigration {
        TenantMigration1(List<TenantEntity> rows) {
            super(1, rows);
        }
    }

    static class TenantMigration2 extends TenantMigration {
        TenantMigration2(List<TenantEntity> rows) {
            super(2, rows);
        }
    }

    static class UserMigration implements DataMigration<UserEntity> {
        private final int version;
        private final String description;
        private final java.util.function.Supplier<List<UserEntity>> supplier;

        UserMigration(int version, List<UserEntity> rows) {
            this(version, "用户变更" + version, () -> rows);
        }

        UserMigration(int version, String description,
                      java.util.function.Supplier<List<UserEntity>> supplier) {
            this.version = version;
            this.description = description;
            this.supplier = supplier;
        }

        @Override
        public int version() {
            return version;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public List<UserEntity> data() {
            return supplier.get();
        }
    }

    static class UserMigration1 extends UserMigration {
        UserMigration1(List<UserEntity> rows) {
            super(1, rows);
        }
    }

    static class UserMigration2 extends UserMigration {
        UserMigration2(List<UserEntity> rows) {
            super(2, rows);
        }
    }

    static class AutoMigration implements DataMigration<AutoEntity> {
        private final int version;
        private final List<AutoEntity> rows;

        AutoMigration(int version, List<AutoEntity> rows) {
            this.version = version;
            this.rows = rows;
        }

        @Override
        public int version() {
            return version;
        }

        @Override
        public String description() {
            return "自增数据" + version;
        }

        @Override
        public List<AutoEntity> data() {
            return rows;
        }
    }

    static class AutoMigration1 extends AutoMigration {
        AutoMigration1(List<AutoEntity> rows) {
            super(1, rows);
        }
    }

    static class AutoMigration2 extends AutoMigration {
        AutoMigration2(List<AutoEntity> rows) {
            super(2, rows);
        }
    }

    static class AllTypesMigration implements DataMigration<AllTypesEntity> {
        private final int version;
        private final List<AllTypesEntity> rows;

        AllTypesMigration(int version, List<AllTypesEntity> rows) {
            this.version = version;
            this.rows = rows;
        }

        @Override
        public int version() {
            return version;
        }

        @Override
        public String description() {
            return "全类型数据" + version;
        }

        @Override
        public List<AllTypesEntity> data() {
            return rows;
        }
    }

    static class AllTypesMigration1 extends AllTypesMigration {
        AllTypesMigration1(List<AllTypesEntity> rows) {
            super(1, rows);
        }
    }

    static class NodeMigration implements DataMigration<NodeEntity> {
        private final int version;
        private final List<NodeEntity> rows;

        NodeMigration(int version, List<NodeEntity> rows) {
            this.version = version;
            this.rows = rows;
        }

        @Override
        public int version() {
            return version;
        }

        @Override
        public String description() {
            return "节点数据" + version;
        }

        @Override
        public List<NodeEntity> data() {
            return rows;
        }
    }

    static class NodeMigration1 extends NodeMigration {
        NodeMigration1(List<NodeEntity> rows) {
            super(1, rows);
        }
    }

    static class NodeMigration2 extends NodeMigration {
        NodeMigration2(List<NodeEntity> rows) {
            super(2, rows);
        }
    }

    static TableModel nodeTable() {
        ColumnModel id = column(field(NodeEntity.class, "id"), SqlType.BIGINT, 0, 0, 0,
                false, true, false, null, DefaultExpression.NONE);
        ColumnModel parentId = column(field(NodeEntity.class, "parentId"), SqlType.BIGINT, 0, 0, 0,
                true, false, false, null, DefaultExpression.NONE);
        ForeignKeyModel fk = new ForeignKeyModel(parentId, "parentId", NodeEntity.class, "",
                ReferentialAction.RESTRICT, ReferentialAction.RESTRICT, "fk_node_parent");
        TableModel table = table(NodeEntity.class, "node", List.of(id, parentId), List.of(), List.of(fk));
        fk.resolve("fk_node_parent", table, id);
        return table;
    }

    static void createNodeTable(Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE `node` ("
                + "`id` BIGINT NOT NULL PRIMARY KEY,"
                + "`parent_id` BIGINT,"
                + "CONSTRAINT `fk_node_parent` FOREIGN KEY (`parent_id`) REFERENCES `node`(`id`)"
                + ")");
    }

    static TableModel allTypesTable() {
        List<ColumnModel> cols = List.of(
                column(field(AllTypesEntity.class, "id"), SqlType.BIGINT, 0, 0, 0, false, true, true, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "code"), SqlType.VARCHAR, 16, 0, 0, false, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "status"), SqlType.INT, 0, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "active"), SqlType.BOOLEAN, 0, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "amount"), SqlType.DECIMAL, 0, 10, 2, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "day"), SqlType.DATE, 0, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "clock"), SqlType.TIME, 0, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "moment"), SqlType.DATETIME, 0, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "payload"), SqlType.VARBINARY, 16, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "state"), SqlType.VARCHAR, 16, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "json"), SqlType.JSON, 0, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "nullableText"), SqlType.VARCHAR, 10, 0, 0, true, false, false, null, DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "defaultText"), SqlType.VARCHAR, 16, 0, 0, false, false, false, "默认", DefaultExpression.NONE),
                column(field(AllTypesEntity.class, "expressionText"), SqlType.DATETIME, 0, 0, 0, false, false, false, null, DefaultExpression.CURRENT_TIMESTAMP),
                column(field(AllTypesEntity.class, "createdAt"), SqlType.DATETIME, 0, 0, 0, false, false, false, null, DefaultExpression.CURRENT_TIMESTAMP));
        return table(AllTypesEntity.class, "all_types", cols);
    }

    static void createAllTypesTable(Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE `all_types` ("
                + "`id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "`code` VARCHAR(16) NOT NULL,"
                + "`status` INT,"
                + "`active` BOOLEAN,"
                + "`amount` DECIMAL(10,2),"
                + "`day` DATE,"
                + "`clock` TIME,"
                + "`moment` DATETIME,"
                + "`payload` VARBINARY(16),"
                + "`state` VARCHAR(16),"
                + "`json` VARCHAR(100),"
                + "`nullable_text` VARCHAR(10),"
                + "`default_text` VARCHAR(16) NOT NULL DEFAULT '默认',"
                + "`expression_text` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "`created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP"
                + ")");
    }

    static class PairMigration implements DataMigration<PairEntity> {
        private final int version;
        private final List<PairEntity> rows;

        PairMigration(int version, List<PairEntity> rows) {
            this.version = version;
            this.rows = rows;
        }

        @Override
        public int version() {
            return version;
        }

        @Override
        public String description() {
            return "组合键数据" + version;
        }

        @Override
        public List<PairEntity> data() {
            return rows;
        }
    }

    static class PairMigration1 extends PairMigration {
        PairMigration1(List<PairEntity> rows) {
            super(1, rows);
        }
    }

    static PairEntity pair(Long tenantId, String code, String value) {
        return new PairEntity(tenantId, code, value);
    }

    static TableModel pairTable() {
        ColumnModel tenantId = column(field(PairEntity.class, "tenantId"), SqlType.BIGINT, 0, 0, 0,
                false, true, false, null, DefaultExpression.NONE);
        ColumnModel code = column(field(PairEntity.class, "code"), SqlType.VARCHAR, 16, 0, 0,
                false, true, false, null, DefaultExpression.NONE);
        ColumnModel value = column(field(PairEntity.class, "value"), SqlType.VARCHAR, 16, 0, 0,
                true, false, false, null, DefaultExpression.NONE);
        IndexModel unique = new IndexModel("uk_pair_tenant_value", List.of(tenantId, value), true,
                "@TableIndex");
        return table(PairEntity.class, "pair", List.of(tenantId, code, value), List.of(unique), List.of());
    }

    static void createPairTable(Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE `pair` ("
                + "`tenant_id` BIGINT NOT NULL,"
                + "`code` VARCHAR(16) NOT NULL,"
                + "`value` VARCHAR(16),"
                + "PRIMARY KEY (`tenant_id`, `code`),"
                + "UNIQUE KEY `uk_pair_tenant_value` (`tenant_id`, `value`)"
                + ")");
    }

    static AutoEntity auto(Long id, String name) {
        AutoEntity entity = new AutoEntity();
        entity.id = id;
        entity.name = name;
        return entity;
    }

    static RoleEntity role(Long id, String code, String name) {
        return new RoleEntity(id, code, name);
    }

    static TenantEntity tenant(Long id, String code) {
        return new TenantEntity(id, code);
    }

    static UserEntity user(Long id, String username, Long tenantId) {
        return new UserEntity(id, username, tenantId);
    }

    static NodeEntity node(Long id, Long parentId) {
        return new NodeEntity(id, parentId);
    }

    static AnnotationConfigApplicationContext contextWith(Object... beans) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.refresh();
        for (int i = 0; i < beans.length; i++) {
            Object bean = beans[i];
            String name = "bean" + i + "_" + bean.getClass().getSimpleName();
            context.getBeanFactory().registerSingleton(name, bean);
        }
        return context;
    }
}
