package io.github.biglv666.mybatisschema.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.history.HistoryRecord;
import io.github.biglv666.mybatisschema.history.HistoryRepository;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.ForeignKeyModel;
import io.github.biglv666.mybatisschema.metadata.IndexModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SchemaDifferH2Test extends H2TestSupport {

    @BeforeEach
    void setUp() throws SQLException {
        openDatabase();
    }

    @AfterEach
    void tearDown() throws SQLException {
        closeDatabase();
    }

    @Test
    void 空库建表按外键拓扑排序并二次对比无差异() throws SQLException {
        TableModel tenant = tenantModel();
        TableModel user = userModel(tenant);
        // 故意把引用方放在前面，验证按外键依赖排序。
        List<TableModel> models = List.of(user, tenant);

        DbSchema empty = read(models);
        assertTrue(empty.getTables().isEmpty());
        SchemaDiffResult first = differ.diff(models, empty, dialect, true, false, "mybatis_schema_history");

        assertTrue(first.hasChanges());
        assertTrue(first.getWarnings().isEmpty());
        assertEquals(3, first.getChanges().size(), "2 张建表 + 1 个外键");
        assertEquals(SchemaChange.Type.CREATE_TABLE, first.getChanges().get(0).getType());
        assertEquals("tenant", first.getChanges().get(0).getTableName());
        assertEquals(SchemaChange.Type.CREATE_TABLE, first.getChanges().get(1).getType());
        assertEquals("user", first.getChanges().get(1).getTableName());
        assertEquals(SchemaChange.Type.ADD_FOREIGN_KEY, first.getChanges().get(2).getType());
        assertTrue(first.getChanges().get(0).getSummary().startsWith("[新增表] tenant ("));
        assertTrue(first.getChanges().get(1).getSummary().contains("username VARCHAR(64)"));
        assertEquals("[新增外键] fk_user_tenant_id (tenant_id) -> tenant(id) ON DELETE CASCADE ON UPDATE RESTRICT",
                first.getChanges().get(2).getSummary());
        assertTrue(first.getChanges().get(0).getStatements().get(0).contains("UNIQUE KEY `uk_tenant_name`"));
        assertTrue(first.getChanges().get(1).getStatements().get(0).contains("UNIQUE KEY `uk_user_username`"));
        assertFalse(first.getChanges().get(0).getStatements().get(0).contains("FOREIGN KEY"));
        assertTrue(first.getChanges().get(1).getStatements().get(0).contains("COMMENT='用户表'"));
        assertTrue(first.getChanges().get(1).getStatements().get(0).contains("AUTO_INCREMENT"));

        executeAll(first);
        insertSampleRow();

        DbSchema after = read(models);
        assertNotNull(after.getTable("tenant"));
        assertNotNull(after.getTable("user"));
        assertEquals("租户表", after.getTable("tenant").getComment());
        assertEquals("用户表", after.getTable("user").getComment());
        DbColumn active = after.getTable("tenant").getColumn("active");
        assertEquals(SqlType.BOOLEAN, active.getSqlType());
        assertTrue(active.isAutoIncrement() == false);
        assertEquals("true", active.getDefaultValue());
        assertEquals(SqlType.DECIMAL, after.getTable("tenant").getColumn("balance").getSqlType());
        assertEquals("0.00", after.getTable("tenant").getColumn("balance").getDefaultValue());
        assertEquals(DefaultExpression.CURRENT_TIMESTAMP,
                after.getTable("tenant").getColumn("created_at").getDefaultExpression());
        assertEquals(SqlType.TEXT, after.getTable("tenant").getColumn("note").getSqlType());
        assertEquals(SqlType.JSON, after.getTable("tenant").getColumn("attrs").getSqlType());
        assertEquals(SqlType.BLOB, after.getTable("user").getColumn("avatar").getSqlType());
        assertTrue(after.getTable("user").getColumn("id").isAutoIncrement());
        assertEquals(2, after.getTable("user").getIndexes().size());
        assertEquals(1, after.getTable("user").getForeignKeys().size());

        SchemaDiffResult second = differ.diff(models, after, dialect, true, true, "mybatis_schema_history");
        assertTrue(second.getChanges().isEmpty(), "二次对比应无差异，实际：" + summaries(second));
        assertTrue(second.getWarnings().isEmpty());
    }

    @Test
    void 新增列与修改列并可幂等执行() throws SQLException {
        execute("CREATE TABLE `user` (`id` BIGINT NOT NULL COMMENT '主键',"
                + " `username` VARCHAR(32) NOT NULL DEFAULT 'a' COMMENT '旧注释', PRIMARY KEY (`id`))");
        TableModel model = TestModels.table("user", "用户", TestModels.columns(
                TestModels.col("id", SqlType.BIGINT).pk().comment("主键"),
                TestModels.col("username", SqlType.VARCHAR).length(64).notNull().defaultValue("a")
                        .comment("新注释"),
                TestModels.col("email", SqlType.VARCHAR).length(128).comment("邮箱"),
                TestModels.col("nickname", SqlType.VARCHAR).length(32).defaultValue("匿名"),
                TestModels.col("active", SqlType.BOOLEAN).notNull().defaultValue("true"),
                TestModels.col("created_at", SqlType.DATETIME)
                        .defaultValueExpression(DefaultExpression.CURRENT_TIMESTAMP),
                TestModels.col("balance", SqlType.DECIMAL).precisionScale(10, 2).defaultValue("0.00")
        ), List.of(), List.of());

        DbSchema before = read("user");
        SchemaDiffResult diff = differ.diff(List.of(model), before, dialect, true, false, "history");
        assertEquals(List.of(SchemaChange.Type.MODIFY_COLUMN, SchemaChange.Type.ADD_COLUMN,
                        SchemaChange.Type.ADD_COLUMN, SchemaChange.Type.ADD_COLUMN,
                        SchemaChange.Type.ADD_COLUMN, SchemaChange.Type.ADD_COLUMN),
                diff.getChanges().stream().map(SchemaChange::getType).toList());
        assertTrue(diff.getChanges().get(0).getSummary().startsWith("[修改列] user.username VARCHAR(64) NOT NULL"));
        assertTrue(diff.getChanges().get(1).getSummary().startsWith("[新增列] user.email VARCHAR(128) NULL"));
        assertTrue(diff.getChanges().get(1).getSummary().contains("COMMENT '邮箱'"));
        assertTrue(diff.getChanges().get(2).getSummary().contains("DEFAULT '匿名'"));
        assertTrue(diff.getChanges().get(3).getSummary().contains("DEFAULT TRUE"));
        assertTrue(diff.getChanges().get(4).getSummary().contains("DEFAULT CURRENT_TIMESTAMP"));
        assertTrue(diff.getChanges().get(5).getSummary().contains("DECIMAL(10,2)"));
        assertTrue(diff.getChanges().get(1).getStatements().get(0)
                .startsWith("ALTER TABLE `user` ADD COLUMN `email` VARCHAR(128) NULL"));

        executeAll(diff);
        assertClean(List.of(model), true);

        // 仅注释变化：syncComments=false 忽略，true 生成修改。
        TableModel commentOnly = TestModels.table("user", "用户", TestModels.columns(
                TestModels.col("id", SqlType.BIGINT).pk().comment("主键"),
                TestModels.col("username", SqlType.VARCHAR).length(64).notNull().defaultValue("a")
                        .comment("再次修改"),
                TestModels.col("email", SqlType.VARCHAR).length(128).comment("邮箱"),
                TestModels.col("nickname", SqlType.VARCHAR).length(32).defaultValue("匿名"),
                TestModels.col("active", SqlType.BOOLEAN).notNull().defaultValue("true"),
                TestModels.col("created_at", SqlType.DATETIME)
                        .defaultValueExpression(DefaultExpression.CURRENT_TIMESTAMP),
                TestModels.col("balance", SqlType.DECIMAL).precisionScale(10, 2).defaultValue("0.00")
        ), List.of(), List.of());
        SchemaDiffResult ignored = differ.diff(List.of(commentOnly), read("user"), dialect, false, false, "history");
        assertTrue(ignored.getChanges().isEmpty(), summaries(ignored));
        SchemaDiffResult withComments = differ.diff(List.of(commentOnly), read("user"), dialect, true, false, "history");
        assertEquals(1, withComments.getChanges().size());
        assertEquals(SchemaChange.Type.MODIFY_COLUMN, withComments.getChanges().get(0).getType());
        executeAll(withComments);
        assertClean(List.of(commentOnly), true);

        // 去掉默认值 -> MODIFY；加上就纳入 NOT NULL。
        TableModel dropDefault = TestModels.table("user", "用户", TestModels.columns(
                TestModels.col("id", SqlType.BIGINT).pk().comment("主键"),
                TestModels.col("username", SqlType.VARCHAR).length(64).notNull().comment("再次修改"),
                TestModels.col("email", SqlType.VARCHAR).length(128).notNull().defaultValue("none@example.com")
                        .comment("邮箱"),
                TestModels.col("nickname", SqlType.VARCHAR).length(32).defaultValue("匿名"),
                TestModels.col("active", SqlType.BOOLEAN).notNull().defaultValue("true"),
                TestModels.col("created_at", SqlType.DATETIME)
                        .defaultValueExpression(DefaultExpression.CURRENT_TIMESTAMP),
                TestModels.col("balance", SqlType.DECIMAL).precisionScale(10, 2).defaultValue("0.00")
        ), List.of(), List.of());
        SchemaDiffResult second = differ.diff(List.of(dropDefault), read("user"), dialect, true, false, "history");
        assertEquals(List.of(SchemaChange.Type.MODIFY_COLUMN, SchemaChange.Type.MODIFY_COLUMN),
                second.getChanges().stream().map(SchemaChange::getType).toList());
        assertTrue(second.getChanges().get(0).getSummary().contains("NOT NULL COMMENT"));
        assertTrue(second.getChanges().get(1).getSummary().contains("NOT NULL DEFAULT 'none@example.com'"));
        executeAll(second);
        assertClean(List.of(dropDefault), true);
    }

    @Test
    void 索引新增修改与破坏性删除() throws SQLException {
        execute("CREATE TABLE `t` (`id` BIGINT NOT NULL, `a` VARCHAR(32) NULL, `b` VARCHAR(32) NULL,"
                + " `c` VARCHAR(32) NULL, PRIMARY KEY (`id`),"
                + " KEY `idx_same` (`a`),"
                + " KEY `idx_change` (`a`, `b`),"
                + " KEY `idx_nu` (`a`),"
                + " UNIQUE KEY `uk_old` (`c`))");
        TableModel model = TestModels.table("t", "", TestModels.columns(
                TestModels.col("id", SqlType.BIGINT).pk(),
                TestModels.col("a", SqlType.VARCHAR).length(32),
                TestModels.col("b", SqlType.VARCHAR).length(32),
                TestModels.col("c", SqlType.VARCHAR).length(32)
        ), List.of(
                TestModels.index("idx_same", false, varcharColumn("a")),
                TestModels.index("idx_change", false, varcharColumn("b"), varcharColumn("a")),
                TestModels.index("idx_nu", true, varcharColumn("a")),
                TestModels.index("uk_new", true, varcharColumn("a"), varcharColumn("c"))
        ), List.of());

        SchemaDiffResult nonDestructive = differ.diff(List.of(model), read("t"), dialect, true, false, "history");
        assertEquals(List.of(SchemaChange.Type.MODIFY_INDEX, SchemaChange.Type.MODIFY_INDEX,
                        SchemaChange.Type.ADD_INDEX),
                nonDestructive.getChanges().stream().map(SchemaChange::getType).toList());
        assertEquals(1, nonDestructive.getWarnings().size());
        assertTrue(nonDestructive.getWarnings().get(0).contains("uk_old"));
        assertTrue(nonDestructive.getWarnings().get(0).contains("allow-destructive"));
        SchemaChange modifyChange = nonDestructive.getChanges().get(0);
        assertEquals(2, modifyChange.getStatements().size());
        assertTrue(modifyChange.getStatements().get(0).startsWith("ALTER TABLE `t` DROP INDEX `idx_change`"));
        assertTrue(modifyChange.getStatements().get(1).startsWith("ALTER TABLE `t` ADD INDEX `idx_change` (`b`, `a`)"));
        assertTrue(nonDestructive.getChanges().get(1).getSummary().contains("idx_nu (a) UNIQUE"));
        assertTrue(nonDestructive.getChanges().get(2).getSummary().contains("uk_new (a, c) UNIQUE"));

        executeAll(nonDestructive);
        SchemaDiffResult destructive = differ.diff(List.of(model), read("t"), dialect, true, true, "history");
        assertEquals(1, destructive.getChanges().size());
        assertEquals(SchemaChange.Type.DROP_INDEX, destructive.getChanges().get(0).getType());
        assertEquals("[删除索引] uk_old", destructive.getChanges().get(0).getSummary());
        executeAll(destructive);
        assertClean(List.of(model), true);

        DbTable table = read(model).getTable("t");
        assertEquals(4, table.getIndexes().size());
        assertTrue(table.getIndex("uk_new").isUnique());
        assertEquals(List.of("b", "a"), table.getIndex("idx_change").getColumns());
    }

    @Test
    void 外键新增修改与H2动作等价() throws SQLException {
        execute("CREATE TABLE `tenant` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        execute("CREATE TABLE `dept` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        execute("CREATE TABLE `user` (`id` BIGINT NOT NULL, `tenant_id` BIGINT NOT NULL,"
                + " `dept_id` BIGINT NOT NULL, PRIMARY KEY (`id`))");

        ColumnModel tenantId = TestModels.col("tenant_id", SqlType.BIGINT).notNull().build();
        ColumnModel deptId = TestModels.col("dept_id", SqlType.BIGINT).notNull().build();
        TableModel tenant = tenantBase();
        TableModel dept = deptBase();
        TableModel userV1 = TestModels.table("user", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build(), tenantId, deptId),
                List.of(),
                List.of(
                        TestModels.fk("fk_user_tenant_id", tenantId, tenant,
                                tenant.findColumnByName("id"), ReferentialAction.CASCADE, ReferentialAction.NO_ACTION),
                        TestModels.fk("fk_user_dept_id", deptId, dept,
                                dept.findColumnByName("id"), ReferentialAction.RESTRICT, ReferentialAction.RESTRICT)
                ));

        SchemaDiffResult add = differ.diff(List.of(tenant, dept, userV1), read(tenant, dept, userV1),
                dialect, true, false, "history");
        assertEquals(List.of(SchemaChange.Type.ADD_FOREIGN_KEY, SchemaChange.Type.ADD_FOREIGN_KEY),
                add.getChanges().stream().map(SchemaChange::getType).toList());
        assertEquals("[新增外键] fk_user_dept_id (dept_id) -> dept(id) ON DELETE RESTRICT ON UPDATE RESTRICT",
                add.getChanges().get(0).getSummary());
        assertEquals("[新增外键] fk_user_tenant_id (tenant_id) -> tenant(id) ON DELETE CASCADE ON UPDATE NO ACTION",
                add.getChanges().get(1).getSummary());
        executeAll(add);
        assertClean(List.of(tenant, dept, userV1), true);

        // H2 读回 NO ACTION 为 RESTRICT，仍应等价无差异；再改动作与目标表。
        TableModel userV2 = TestModels.table("user", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build(), tenantId, deptId),
                List.of(),
                List.of(
                        TestModels.fk("fk_user_tenant_id", tenantId, tenant,
                                tenant.findColumnByName("id"), ReferentialAction.RESTRICT, ReferentialAction.RESTRICT),
                        TestModels.fk("fk_user_dept_id", deptId, tenant,
                                tenant.findColumnByName("id"), ReferentialAction.CASCADE, ReferentialAction.RESTRICT)
                ));
        SchemaDiffResult modify = differ.diff(List.of(tenant, dept, userV2), read(tenant, dept, userV2),
                dialect, true, false, "history");
        assertEquals(List.of(SchemaChange.Type.MODIFY_FOREIGN_KEY, SchemaChange.Type.MODIFY_FOREIGN_KEY),
                modify.getChanges().stream().map(SchemaChange::getType).toList());
        assertEquals("user", modify.getChanges().get(0).getTableName());
        assertTrue(modify.getChanges().get(0).getSummary()
                .startsWith("[修改外键] fk_user_dept_id (dept_id) -> tenant(id) ON DELETE CASCADE"));
        assertEquals(2, modify.getChanges().get(0).getStatements().size());
        assertTrue(modify.getChanges().get(0).getStatements().get(0).startsWith("ALTER TABLE `user` DROP FOREIGN KEY"));
        assertTrue(modify.getChanges().get(0).getStatements().get(1).startsWith("ALTER TABLE `user` ADD CONSTRAINT"));
        executeAll(modify);
        assertClean(List.of(tenant, dept, userV2), true);

        DbTable user = read(userV2).getTable("user");
        assertEquals(2, user.getForeignKeys().size());
        assertEquals("tenant", user.getForeignKey("fk_user_dept_id").getReferencedTable());
        assertEquals(ReferentialAction.RESTRICT, user.getForeignKey("fk_user_tenant_id").getOnDelete());
        assertTrue(user.getIndexes().isEmpty(), "外键支持索引不应被读取为普通索引");
    }

    @Test
    void 非破坏性仅告警且不处理未声明其他表() throws SQLException {
        execute("CREATE TABLE `tenant` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        execute("CREATE TABLE `user` (`id` BIGINT NOT NULL, `name` VARCHAR(32) NULL,"
                + " `legacy_note` VARCHAR(16) NULL, `legacy_tenant_id` BIGINT NULL,"
                + " PRIMARY KEY (`id`),"
                + " KEY `idx_user_legacy` (`legacy_note`),"
                + " CONSTRAINT `fk_user_legacy` FOREIGN KEY (`legacy_tenant_id`) REFERENCES `tenant` (`id`))");
        execute("CREATE TABLE `legacy_table` (`id` INT NOT NULL, PRIMARY KEY (`id`))");

        TableModel tenant = TestModels.table("tenant", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build()), List.of(), List.of());
        TableModel user = TestModels.table("user", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build(),
                TestModels.col("name", SqlType.VARCHAR).length(32).build()), List.of(), List.of());

        SchemaDiffResult result = differ.diff(List.of(tenant, user), read(tenant, user),
                dialect, true, false, "history");
        assertTrue(result.getChanges().isEmpty());
        assertEquals(4, result.getWarnings().size(), result.getWarnings().toString());
        assertEquals("[外键告警] 表 user 存在未声明的外键 fk_user_legacy (legacy_tenant_id) -> tenant(id)，"
                + "未开启 allow-destructive，已跳过", result.getWarnings().get(0));
        assertEquals("[索引告警] 表 user 存在未声明的索引 idx_user_legacy (legacy_note)，"
                + "未开启 allow-destructive，已跳过", result.getWarnings().get(1));
        assertTrue(result.getWarnings().get(2).startsWith("[列告警] 表 user 存在未声明的列 legacy_note VARCHAR(16)"));
        assertTrue(result.getWarnings().get(3).startsWith("[列告警] 表 user 存在未声明的列 legacy_tenant_id BIGINT"));
        for (String warning : result.getWarnings()) {
            assertFalse(warning.contains("legacy_table"), "非破坏性模式不应告警未声明其他表");
        }

        // 数据库原样保留
        DbTable userTable = read(user).getTable("user");
        assertEquals(4, userTable.getColumns().size());
        assertEquals(1, userTable.getForeignKeys().size());
        assertEquals(1, userTable.getIndexes().size());
    }

    @Test
    void 破坏性模式删除多余列索引外键与未声明表() throws SQLException {
        execute("CREATE TABLE `tenant` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        execute("CREATE TABLE `user` (`id` BIGINT NOT NULL, `name` VARCHAR(32) NULL,"
                + " `legacy_note` VARCHAR(16) NULL, `legacy_tenant_id` BIGINT NULL,"
                + " PRIMARY KEY (`id`),"
                + " KEY `idx_user_legacy` (`legacy_note`),"
                + " CONSTRAINT `fk_user_legacy` FOREIGN KEY (`legacy_tenant_id`) REFERENCES `tenant` (`id`))");
        execute("CREATE TABLE `legacy_table` (`id` INT NOT NULL, PRIMARY KEY (`id`))");

        TableModel tenant = TestModels.table("tenant", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build()), List.of(), List.of());
        TableModel user = TestModels.table("user", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build(),
                TestModels.col("name", SqlType.VARCHAR).length(32).build()), List.of(), List.of());

        SchemaDiffResult result = differ.diff(List.of(tenant, user), read(tenant, user),
                dialect, true, true, "history");
        assertTrue(result.getWarnings().isEmpty());
        assertEquals(List.of(SchemaChange.Type.DROP_FOREIGN_KEY, SchemaChange.Type.DROP_INDEX,
                        SchemaChange.Type.DROP_COLUMN, SchemaChange.Type.DROP_COLUMN,
                        SchemaChange.Type.DROP_TABLE),
                result.getChanges().stream().map(SchemaChange::getType).toList());
        assertEquals("[删除外键] fk_user_legacy", result.getChanges().get(0).getSummary());
        assertEquals("[删除索引] idx_user_legacy", result.getChanges().get(1).getSummary());
        assertEquals("[删除列] user.legacy_note VARCHAR(16)", result.getChanges().get(2).getSummary());
        assertEquals("[删除列] user.legacy_tenant_id BIGINT", result.getChanges().get(3).getSummary());
        assertEquals("[删除表] legacy_table", result.getChanges().get(4).getSummary());

        executeAll(result);
        assertClean(List.of(tenant, user), true);
        DbTable userTable = read(user).getTable("user");
        assertEquals(2, userTable.getColumns().size());
        assertTrue(userTable.getIndexes().isEmpty());
        assertTrue(userTable.getForeignKeys().isEmpty());
        assertTrue(read(tenant, user).getOtherTables().isEmpty());
    }

    @Test
    void 破坏性删除其他表按外键逆序并排除历史表() throws SQLException {
        execute("CREATE TABLE `user` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        execute(dialect.createHistoryTableSql("mybatis_schema_history"));
        execute("CREATE TABLE `z_parent` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");
        execute("CREATE TABLE `a_child` (`id` BIGINT NOT NULL, `parent_id` BIGINT NULL,"
                + " PRIMARY KEY (`id`),"
                + " CONSTRAINT `fk_a_parent` FOREIGN KEY (`parent_id`) REFERENCES `z_parent` (`id`))");
        execute("CREATE TABLE `b_child` (`id` BIGINT NOT NULL, `parent_id` BIGINT NULL,"
                + " PRIMARY KEY (`id`),"
                + " CONSTRAINT `fk_b_parent` FOREIGN KEY (`parent_id`) REFERENCES `z_parent` (`id`))");
        execute("CREATE TABLE `c_child` (`id` BIGINT NOT NULL, `a_id` BIGINT NULL,"
                + " PRIMARY KEY (`id`),"
                + " CONSTRAINT `fk_c_a` FOREIGN KEY (`a_id`) REFERENCES `a_child` (`id`))");
        execute("CREATE TABLE `alpha_alone` (`id` BIGINT NOT NULL, PRIMARY KEY (`id`))");

        TableModel user = TestModels.table("user", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build()), List.of(), List.of());
        SchemaDiffResult result = differ.diff(List.of(user), read(user), dialect, true, true,
                "mybatis_schema_history");
        List<String> dropped = new ArrayList<>();
        for (SchemaChange change : result.getChanges()) {
            assertEquals(SchemaChange.Type.DROP_TABLE, change.getType());
            dropped.add(change.getTableName());
            assertTrue(change.getSummary().startsWith("[删除表] "));
        }
        assertFalse(dropped.contains("mybatis_schema_history"), "历史表不得删除：" + dropped);
        assertEquals(5, dropped.size(), dropped.toString());
        assertTrue(dropped.indexOf("c_child") < dropped.indexOf("a_child"));
        assertTrue(dropped.indexOf("a_child") < dropped.indexOf("z_parent"));
        assertTrue(dropped.indexOf("b_child") < dropped.indexOf("z_parent"));
        // 无依赖关系的就绪节点按表名稳定排序：b_child 与 c_child、alpha_alone 均按字母序。
        assertTrue(dropped.indexOf("alpha_alone") < dropped.indexOf("z_parent"));

        executeAll(result);
        DbSchema after = read(user);
        assertTrue(after.getOtherTables().equals(Set.of("mybatis_schema_history")),
                "仅历史表应保留，其他表已删除：" + after.getOtherTables());
    }

    @Test
    void 无依赖信息的其他表按表名稳定删除() {
        DbSchema schema = new DbSchema(java.util.Map.of(), java.util.Set.of("zeta", "alpha", "mybatis_schema_history"));
        SchemaDiffResult result = differ.diff(List.of(), schema, dialect, true, true, "mybatis_schema_history");
        assertEquals(List.of("alpha", "zeta"),
                result.getChanges().stream().map(SchemaChange::getTableName).toList());
    }

    @Test
    void 主键修改与删除新增() throws SQLException {
        execute("CREATE TABLE `t` (`id` BIGINT NOT NULL, `code` VARCHAR(16) NOT NULL, PRIMARY KEY (`id`))");
        TableModel composite = TestModels.table("t", "", TestModels.columns(
                TestModels.col("id", SqlType.BIGINT).pk(),
                TestModels.col("code", SqlType.VARCHAR).length(16).pk()
        ), List.of(), List.of());
        SchemaDiffResult modify = differ.diff(List.of(composite), read("t"), dialect, true, false, "history");
        assertEquals(1, modify.getChanges().size());
        SchemaChange change = modify.getChanges().get(0);
        assertEquals(SchemaChange.Type.MODIFY_PRIMARY_KEY, change.getType());
        assertEquals("[修改主键] t (id, code)", change.getSummary());
        assertEquals(2, change.getStatements().size());
        assertTrue(change.getStatements().get(0).startsWith("ALTER TABLE `t` DROP CONSTRAINT \""));
        assertEquals("ALTER TABLE `t` ADD PRIMARY KEY (`id`, `code`);", change.getStatements().get(1));
        executeAll(modify);
        assertClean(List.of(composite), true);
        assertEquals(List.of("id", "code"), read("t").getTable("t").getPrimaryKeyColumns());

        // 模型不再要求主键 -> 删除主键
        TableModel noPk = TestModels.table("t", "", TestModels.columns(
                TestModels.col("id", SqlType.BIGINT).notNull(),
                TestModels.col("code", SqlType.VARCHAR).length(16).notNull()
        ), List.of(), List.of());
        SchemaDiffResult drop = differ.diff(List.of(noPk), read("t"), dialect, true, false, "history");
        assertEquals(1, drop.getChanges().size());
        assertEquals(SchemaChange.Type.DROP_PRIMARY_KEY, drop.getChanges().get(0).getType());
        assertEquals("[删除主键] t (id, code)", drop.getChanges().get(0).getSummary());
        executeAll(drop);
        assertClean(List.of(noPk), true);

        // 再重新加回主键
        SchemaDiffResult add = differ.diff(List.of(composite), read("t"), dialect, true, false, "history");
        assertEquals(1, add.getChanges().size());
        assertEquals(SchemaChange.Type.ADD_PRIMARY_KEY, add.getChanges().get(0).getType());
        assertEquals("[新增主键] t (id, code)", add.getChanges().get(0).getSummary());
        executeAll(add);
        assertClean(List.of(composite), true);
    }

    @Test
    void 删除主键且列放宽为可空时先删主键再改列和删主键列() throws SQLException {
        execute("CREATE TABLE `t` (`id` BIGINT NOT NULL, `extra_pk` VARCHAR(8) NOT NULL,"
                + " PRIMARY KEY (`id`, `extra_pk`))");
        TableModel model = TestModels.table("t", "", List.of(
                TestModels.col("id", SqlType.BIGINT).nullable(true).build()
        ), List.of(), List.of());
        SchemaDiffResult diff = differ.diff(List.of(model), read("t"), dialect, true, true, "history");
        assertTrue(diff.getWarnings().isEmpty());
        assertEquals(List.of(SchemaChange.Type.DROP_PRIMARY_KEY, SchemaChange.Type.DROP_COLUMN,
                        SchemaChange.Type.MODIFY_COLUMN),
                diff.getChanges().stream().map(SchemaChange::getType).toList());
        assertEquals("[删除主键] t (id, extra_pk)", diff.getChanges().get(0).getSummary());
        assertEquals("[删除列] t.extra_pk VARCHAR(8)", diff.getChanges().get(1).getSummary());
        assertTrue(diff.getChanges().get(2).getSummary().startsWith("[修改列] t.id BIGINT NULL"));
        executeAll(diff);
        assertClean(List.of(model), true);
        DbTable table = read("t").getTable("t");
        assertTrue(table.getPrimaryKeyColumns().isEmpty());
        assertTrue(table.getColumn("id").isNullable());
    }

    @Test
    void 替换主键时先放宽旧主键列可空() throws SQLException {
        execute("CREATE TABLE `t` (`id` BIGINT NOT NULL, `code` VARCHAR(16) NOT NULL,"
                + " PRIMARY KEY (`id`))");
        TableModel model = TestModels.table("t", "", TestModels.columns(
                TestModels.col("id", SqlType.BIGINT),
                TestModels.col("code", SqlType.VARCHAR).length(16).pk()
        ), List.of(), List.of());
        SchemaDiffResult diff = differ.diff(List.of(model), read("t"), dialect, true, false, "history");
        assertEquals(List.of(SchemaChange.Type.MODIFY_PRIMARY_KEY, SchemaChange.Type.MODIFY_COLUMN),
                diff.getChanges().stream().map(SchemaChange::getType).toList());
        assertEquals("[修改主键] t (code)", diff.getChanges().get(0).getSummary());
        assertTrue(diff.getChanges().get(1).getSummary().startsWith("[修改列] t.id BIGINT NULL"));
        executeAll(diff);
        assertClean(List.of(model), true);
        DbTable table = read("t").getTable("t");
        assertEquals(List.of("code"), table.getPrimaryKeyColumns());
        assertTrue(table.getColumn("id").isNullable());
    }

    @Test
    void H2历史表可被HistoryRepository读写() throws SQLException {
        HistoryRepository repository = new HistoryRepository(dialect, "mybatis_schema_history");
        assertFalse(repository.exists(connection));
        repository.ensureTable(connection);
        assertTrue(repository.exists(connection));
        LocalDateTime now = LocalDateTime.of(2026, 12, 25, 10, 30, 0);
        repository.insert(connection, new HistoryRecord(null, HistoryRecord.TYPE_SCHEMA, 1,
                "初始化", "V1__init.sql", "checksum-1", now, 12L, true, null));
        List<HistoryRecord> records = repository.readAll(connection);
        assertEquals(1, records.size());
        HistoryRecord record = records.get(0);
        assertEquals(HistoryRecord.TYPE_SCHEMA, record.getType());
        assertEquals(1, record.getVersion());
        assertEquals("初始化", record.getDescription());
        assertEquals("V1__init.sql", record.getScript());
        assertEquals("checksum-1", record.getChecksum());
        assertTrue(record.isSuccess());
        assertNotNull(record.getInstalledOn());
    }

    @Test
    void 默认值布尔数字表达式与注释比较语义() throws SQLException {
        execute("CREATE TABLE `t` (`id` BIGINT NOT NULL, `flag` BOOLEAN NOT NULL DEFAULT TRUE,"
                + " `amount` DECIMAL(10,2) NULL DEFAULT 0.00,"
                + " `ts` DATETIME NULL DEFAULT CURRENT_TIMESTAMP,"
                + " `literal_text` VARCHAR(32) NULL DEFAULT 'CURRENT_TIMESTAMP',"
                + " `num_int` INT NULL DEFAULT 5,"
                + " `has_default` VARCHAR(8) NULL DEFAULT 'x',"
                + " `need_default` INT NULL,"
                + " `comment_col` VARCHAR(16) NULL COMMENT '旧',"
                + " `ts2` DATETIME NULL DEFAULT '2026-01-01 00:00:00',"
                + " `flag2` BOOLEAN NOT NULL DEFAULT TRUE,"
                + " `amount2` DECIMAL(10,2) NULL DEFAULT 0.00,"
                + " PRIMARY KEY (`id`))");

        TableModel model = TestModels.table("t", "", TestModels.columns(
                TestModels.col("id", SqlType.BIGINT).pk(),
                TestModels.col("flag", SqlType.BOOLEAN).notNull().defaultValue("1"),
                TestModels.col("amount", SqlType.DECIMAL).precisionScale(10, 2).defaultValue("0"),
                TestModels.col("ts", SqlType.DATETIME)
                        .defaultValueExpression(DefaultExpression.CURRENT_TIMESTAMP),
                TestModels.col("literal_text", SqlType.VARCHAR).length(32).defaultValue("CURRENT_TIMESTAMP"),
                TestModels.col("num_int", SqlType.INT).defaultValue("5"),
                TestModels.col("has_default", SqlType.VARCHAR).length(8),
                TestModels.col("need_default", SqlType.INT).defaultValue("7"),
                TestModels.col("comment_col", SqlType.VARCHAR).length(16).comment("新"),
                TestModels.col("ts2", SqlType.DATETIME)
                        .defaultValueExpression(DefaultExpression.CURRENT_TIMESTAMP),
                TestModels.col("flag2", SqlType.BOOLEAN).notNull().defaultValue("false"),
                TestModels.col("amount2", SqlType.DECIMAL).precisionScale(10, 2).defaultValue("1")
        ), List.of(), List.of());

        SchemaDiffResult ignoredComments = differ.diff(List.of(model), read("t"), dialect, false, false, "history");
        assertTrue(ignoredComments.getWarnings().isEmpty());
        assertEquals(List.of("has_default", "need_default", "ts2", "flag2", "amount2"),
                ignoredComments.getChanges().stream()
                        .map(change -> change.getSummary().replaceFirst("^\\[[^]]+]\\s+t\\.", "")
                                .split(" ")[0])
                        .toList());
        assertEquals(List.of(SchemaChange.Type.MODIFY_COLUMN, SchemaChange.Type.MODIFY_COLUMN,
                        SchemaChange.Type.MODIFY_COLUMN, SchemaChange.Type.MODIFY_COLUMN,
                        SchemaChange.Type.MODIFY_COLUMN),
                ignoredComments.getChanges().stream().map(SchemaChange::getType).toList());

        SchemaDiffResult withComments = differ.diff(List.of(model), read("t"), dialect, true, false, "history");
        assertEquals(6, withComments.getChanges().size());
        SchemaChange commentChange = withComments.getChanges().stream()
                .filter(change -> change.getSummary().startsWith("[修改列] t.comment_col "))
                .findFirst().orElseThrow();
        assertEquals(SchemaChange.Type.MODIFY_COLUMN, commentChange.getType());
        assertTrue(commentChange.getSummary().startsWith("[修改列] t.comment_col VARCHAR(16) NULL COMMENT '新'"));
        executeAll(withComments);

        executeAll(ignoredComments);
        assertClean(List.of(model), true);

        DbTable table = read("t").getTable("t");
        assertNull(table.getColumn("has_default").getDefaultValue());
        assertEquals("7", table.getColumn("need_default").getDefaultValue());
        assertEquals("false", table.getColumn("flag2").getDefaultValue());
        assertEquals(DefaultExpression.CURRENT_TIMESTAMP, table.getColumn("ts2").getDefaultExpression());
        assertEquals("CURRENT_TIMESTAMP", table.getColumn("literal_text").getDefaultValue());
        assertEquals(DefaultExpression.NONE, table.getColumn("literal_text").getDefaultExpression());
    }

    @Test
    void 新表统一在建表后新增外键且支持已有表引用新表() throws SQLException {
        execute("CREATE TABLE `existing_child` (`id` BIGINT NOT NULL, `parent_id` BIGINT NULL,"
                + " PRIMARY KEY (`id`))");
        TableModel parent = TestModels.table("parent", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build()),
                List.of(), List.of());
        TableModel childBase = TestModels.table("child", "", List.of(
                        TestModels.col("id", SqlType.BIGINT).pk().build(),
                        TestModels.col("parent_id", SqlType.BIGINT).notNull().build()),
                List.of(), List.of());
        TableModel childWithFk = TestModels.table("child", "", List.of(
                        TestModels.col("id", SqlType.BIGINT).pk().build(),
                        TestModels.col("parent_id", SqlType.BIGINT).notNull().build()),
                List.of(), List.of(TestModels.fk("fk_child_parent", childBase.findColumnByName("parent_id"),
                parent, parent.findColumnByName("id"), ReferentialAction.CASCADE, ReferentialAction.RESTRICT)));
        TableModel grandchildBase = TestModels.table("grandchild", "", List.of(
                        TestModels.col("id", SqlType.BIGINT).pk().build(),
                        TestModels.col("child_id", SqlType.BIGINT).notNull().build()),
                List.of(), List.of());
        TableModel grandchildWithFk = TestModels.table("grandchild", "", List.of(
                        TestModels.col("id", SqlType.BIGINT).pk().build(),
                        TestModels.col("child_id", SqlType.BIGINT).notNull().build()),
                List.of(), List.of(TestModels.fk("fk_grandchild_child", grandchildBase.findColumnByName("child_id"),
                childWithFk, childWithFk.findColumnByName("id"), ReferentialAction.RESTRICT, ReferentialAction.RESTRICT)));
        TableModel existing = TestModels.table("existing_child", "", List.of(
                        TestModels.col("id", SqlType.BIGINT).pk().build(),
                        TestModels.col("parent_id", SqlType.BIGINT).build()),
                List.of(), List.of(TestModels.fk("fk_existing_parent", existingChildColumn("parent_id"),
                parent, parent.findColumnByName("id"), ReferentialAction.SET_NULL, ReferentialAction.RESTRICT)));

        List<TableModel> models = List.of(grandchildWithFk, childWithFk, existing, parent);
        SchemaDiffResult result = differ.diff(models, read(models), dialect, true, false, "history");
        List<SchemaChange.Type> types = result.getChanges().stream().map(SchemaChange::getType).toList();
        List<String> createTables = result.getChanges().stream()
                .filter(change -> change.getType() == SchemaChange.Type.CREATE_TABLE)
                .map(SchemaChange::getTableName).toList();
        assertEquals(List.of("parent", "child", "grandchild"), createTables);
        assertEquals(3, createTables.size());
        List<String> fkTables = result.getChanges().stream()
                .filter(change -> change.getType() == SchemaChange.Type.ADD_FOREIGN_KEY)
                .map(SchemaChange::getTableName).toList();
        assertEquals(List.of("child", "existing_child", "grandchild"), fkTables);
        assertEquals(6, result.getChanges().size(), types.toString());

        executeAll(result);
        assertClean(models, true);
        assertTrue(read(models).getTable("existing_child").getForeignKeys()
                .containsKey("fk_existing_parent"));
    }

    @Test
    void MySQL历史表DDL可在H2执行且H2历史表DDL可执行() throws SQLException {
        execute(new io.github.biglv666.mybatisschema.dialect.MySqlDialect()
                .createHistoryTableSql("mybatis_schema_history"));
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM `mybatis_schema_history`")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
        execute("DROP TABLE `mybatis_schema_history`");
        execute(dialect.createHistoryTableSql("h2_history"));
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM `h2_history`")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }

    private void assertClean(List<TableModel> models, boolean destructive) throws SQLException {
        SchemaDiffResult check = differ.diff(models, read(models.toArray(new TableModel[0])),
                dialect, true, destructive, "mybatis_schema_history");
        assertTrue(check.getChanges().isEmpty(), "期望无差异，实际变更：" + summaries(check));
        assertTrue(check.getWarnings().isEmpty(), "期望无告警，实际：" + check.getWarnings());
    }

    private String summaries(SchemaDiffResult result) {
        List<String> parts = new ArrayList<>();
        for (SchemaChange change : result.getChanges()) {
            parts.add(change.getType() + ":" + change.getSummary());
        }
        return parts.toString();
    }

    private TableModel tenantModel() {
        ColumnModel id = TestModels.col("id", SqlType.BIGINT).pk().comment("主键").build();
        ColumnModel name = TestModels.col("name", SqlType.VARCHAR).length(64).notNull()
                .comment("名称").build();
        ColumnModel active = TestModels.col("active", SqlType.BOOLEAN).notNull()
                .defaultValue("true").comment("启用").build();
        ColumnModel balance = TestModels.col("balance", SqlType.DECIMAL).precisionScale(10, 2)
                .defaultValue("0.00").comment("余额").build();
        ColumnModel createdAt = TestModels.col("created_at", SqlType.DATETIME)
                .defaultValueExpression(DefaultExpression.CURRENT_TIMESTAMP).comment("创建时间").build();
        ColumnModel note = TestModels.col("note", SqlType.TEXT).comment("备注").build();
        ColumnModel attrs = TestModels.col("attrs", SqlType.JSON).comment("扩展").build();
        ColumnModel code = TestModels.col("code", SqlType.CHAR).length(8)
                .defaultValue("NONE").comment("编码").build();
        return TestModels.table("tenant", "租户表",
                List.of(id, name, active, balance, createdAt, note, attrs, code),
                List.of(TestModels.index("uk_tenant_name", true, name),
                        TestModels.index("idx_tenant_active", false, active)),
                List.of());
    }

    private TableModel userModel(TableModel tenant) {
        ColumnModel id = TestModels.col("id", SqlType.BIGINT).autoIncrement().comment("主键").build();
        ColumnModel tenantId = TestModels.col("tenant_id", SqlType.BIGINT).notNull()
                .comment("租户ID").build();
        ColumnModel username = TestModels.col("username", SqlType.VARCHAR).length(64).notNull()
                .comment("用户名").build();
        ColumnModel email = TestModels.col("email", SqlType.VARCHAR).length(128)
                .comment("邮箱").build();
        ColumnModel score = TestModels.col("score", SqlType.DOUBLE).defaultValue("1.5").build();
        ColumnModel born = TestModels.col("born", SqlType.DATE).defaultValue("2026-01-01").build();
        ColumnModel avatar = TestModels.col("avatar", SqlType.BLOB).build();
        ColumnModel raw = TestModels.col("raw", SqlType.VARBINARY).length(16).build();
        ForeignKeyModel fk = TestModels.fk("fk_user_tenant_id", tenantId, tenant,
                tenant.findColumnByName("id"), ReferentialAction.CASCADE, ReferentialAction.RESTRICT);
        return TestModels.table("user", "用户表",
                List.of(id, tenantId, username, email, score, born, avatar, raw),
                List.of(TestModels.index("uk_user_username", true, username),
                        TestModels.index("idx_user_email", false, email)),
                List.of(fk));
    }

    private TableModel tenantBase() {
        return TestModels.table("tenant", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build()), List.of(), List.of());
    }

    private TableModel deptBase() {
        return TestModels.table("dept", "", List.of(
                TestModels.col("id", SqlType.BIGINT).pk().build()), List.of(), List.of());
    }

    private ColumnModel varcharColumn(String name) {
        return TestModels.col(name, SqlType.VARCHAR).length(32).build();
    }

    private ColumnModel existingChildColumn(String name) {
        return TestModels.col(name, SqlType.BIGINT).build();
    }

    private void insertSampleRow() throws SQLException {
        execute("INSERT INTO `tenant` (`id`, `name`, `active`, `balance`, `note`, `attrs`, `code`) "
                + "VALUES (1, 't1', TRUE, 1.50, 'ok', '{\"a\":1}', 'A1')");
    }
}
