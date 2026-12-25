package io.github.biglv666.mybatisschema.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.util.List;
import org.junit.jupiter.api.Test;

class JpaCompatibilityTest {

    enum Kind {
        PERSON, COMPANY
    }

    @jakarta.persistence.Entity
    @jakarta.persistence.Table(name = "jpa_account",
            uniqueConstraints = @jakarta.persistence.UniqueConstraint(columnNames = {"email"}))
    static class JakartaAccount {
        @jakarta.persistence.Id
        @jakarta.persistence.GeneratedValue(strategy = jakarta.persistence.GenerationType.IDENTITY)
        @jakarta.persistence.Column(name = "account_id")
        private Long id;

        @jakarta.persistence.Column(length = 64, nullable = false)
        private String accountName;

        @jakarta.persistence.Column(length = 128, nullable = false)
        private String email;

        @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
        @jakarta.persistence.Column(length = 16)
        private Kind kind;

        @jakarta.persistence.Column(columnDefinition = "VARCHAR(20)")
        private String note;

        @jakarta.persistence.Transient
        private String cache;
    }

    @Test
    void readsJakartaEntityWithTableColumnsUniqueConstraintsAndTransient() {
        TestPipeline pipeline = TestPipeline.run(JakartaAccount.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertEquals("jpa_account", table.getTableName());
        assertEquals(List.of("account_id", "account_name", "email", "kind", "note"),
                table.getColumns().stream().map(ColumnModel::getColumnName).toList());
        ColumnModel id = table.getColumnByFieldName("id");
        assertTrue(id.isPrimaryKey());
        assertTrue(id.isAutoIncrement());
        assertFalse(id.isNullable());
        assertEquals(SqlType.BIGINT, id.getSqlType());
        ColumnModel name = table.getColumnByFieldName("accountName");
        assertEquals(64, name.getLength());
        assertFalse(name.isNullable());
        ColumnModel email = table.getColumnByFieldName("email");
        assertEquals(128, email.getLength());
        assertEquals(1, table.getIndexes().size());
        assertEquals("uk_jpa_account_email", table.getIndexes().get(0).getName());
        assertTrue(table.getIndexes().get(0).isUnique());
        ColumnModel kind = table.getColumnByFieldName("kind");
        assertEquals(SqlType.VARCHAR, kind.getSqlType());
        assertEquals(16, kind.getLength());
        assertTrue(kind.isEnumType());
        // columnDefinition 只识别不解析，长度回到默认 255
        assertEquals(255, table.getColumnByFieldName("note").getLength());
    }

    @javax.persistence.Entity
    @javax.persistence.Table(name = "legacy_item",
            uniqueConstraints = @javax.persistence.UniqueConstraint(name = "uk_legacy_sku", columnNames = {"sku"}))
    static class JavaxItem {
        @javax.persistence.Id
        @javax.persistence.GeneratedValue(strategy = javax.persistence.GenerationType.IDENTITY)
        @javax.persistence.Column
        private Long id;

        @javax.persistence.Column(length = 32, nullable = false)
        private String sku;

        @javax.persistence.Column(name = "display_name", length = 80)
        private String displayName;

        @javax.persistence.Transient
        private String cache;
    }

    @Test
    void readsJavaxEntityWithNamedUniqueConstraint() {
        TestPipeline pipeline = TestPipeline.run(JavaxItem.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertEquals("legacy_item", table.getTableName());
        assertEquals(List.of("id", "sku", "display_name"),
                table.getColumns().stream().map(ColumnModel::getColumnName).toList());
        assertTrue(table.getColumnByFieldName("id").isAutoIncrement());
        assertTrue(table.getColumnByFieldName("id").isPrimaryKey());
        assertEquals(1, table.getIndexes().size());
        assertEquals("uk_legacy_sku", table.getIndexes().get(0).getName());
        assertEquals("sku", table.getIndexes().get(0).getColumns().get(0).getColumnName());
    }

    @jakarta.persistence.Entity
    static class JpaOnlyEntity {
        @jakarta.persistence.Id
        @jakarta.persistence.Column
        private Long id;
    }

    @javax.persistence.Table(name = "javax_only_table")
    static class JavaxTableOnly {
        @Column(primaryKey = true)
        private Long id;
    }

    @Test
    void entityWithoutTableAndJpaTableOnlyAreManaged() {
        TestPipeline pipeline = TestPipeline.run(JpaOnlyEntity.class, JavaxTableOnly.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        assertEquals(List.of("JavaxTableOnly", "JpaOnlyEntity"), pipeline.tables.stream()
                .map(table -> table.getEntityClass().getSimpleName()).toList());
        assertEquals("javax_only_table", pipeline.tables.get(0).getTableName());
        assertEquals("jpa_only_entity", pipeline.tables.get(1).getTableName());
    }

    @Table
    static class CustomAndJpaColumnWithoutConflict {
        @Column(primaryKey = true)
        @jakarta.persistence.Id
        private Long id;

        @Column(length = 64, nullable = false)
        @jakarta.persistence.Column
        private String userName;

        @Column(length = 32)
        @jakarta.persistence.Column(length = 32)
        private String code;
    }

    @Test
    void jpaDefaultsDoNotConflictWithCustomExplicitValues() {
        TestPipeline pipeline = TestPipeline.run(CustomAndJpaColumnWithoutConflict.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertEquals(64, table.getColumnByFieldName("userName").getLength());
        assertFalse(table.getColumnByFieldName("userName").isNullable());
        assertEquals(32, table.getColumnByFieldName("code").getLength());
        assertFalse(table.getColumnByFieldName("id").isNullable());
        assertTrue(table.getColumnByFieldName("id").isPrimaryKey());
    }

    @Table
    static class CustomAndJpaLengthConflict {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 64)
        @jakarta.persistence.Column(length = 128)
        private String userName;
    }

    @Table
    static class CustomAndJpaNameConflict {
        @Column(primaryKey = true)
        private Long id;

        @Column(name = "user_name")
        @jakarta.persistence.Column(name = "username")
        private String userName;
    }

    @Table
    static class CustomAndJpaTableNameConflict {
        // 用自定义 @Table 与 JPA @Table 同时声明不同表名
    }

    @Table(name = "custom_name")
    @jakarta.persistence.Table(name = "jpa_name")
    static class TableNameConflict {
        @Column(primaryKey = true)
        private Long id;
    }

    @Test
    void conflictsBetweenCustomAndJpaAnnotationsAreReported() {
        TestPipeline lengthConflict = TestPipeline.run(CustomAndJpaLengthConflict.class);
        assertTrue(lengthConflict.hasErrorContaining("length冲突"), lengthConflict.joinedErrors());
        assertTrue(lengthConflict.joinedErrors().contains("64"));
        assertTrue(lengthConflict.joinedErrors().contains("128"));

        TestPipeline nameConflict = TestPipeline.run(CustomAndJpaNameConflict.class);
        assertTrue(nameConflict.hasErrorContaining("显式列名冲突"), nameConflict.joinedErrors());
        assertTrue(nameConflict.joinedErrors().contains("user_name"));
        assertTrue(nameConflict.joinedErrors().contains("username"));

        TestPipeline tableConflict = TestPipeline.run(TableNameConflict.class);
        assertTrue(tableConflict.hasErrorContaining("表名配置冲突"), tableConflict.joinedErrors());
        assertTrue(tableConflict.joinedErrors().contains("custom_name"));
        assertTrue(tableConflict.joinedErrors().contains("jpa_name"));
    }

    @Table
    static class UnsupportedGenerationType {
        @Column(primaryKey = true)
        @jakarta.persistence.Id
        @jakarta.persistence.GeneratedValue(strategy = jakarta.persistence.GenerationType.AUTO)
        private Long id;
    }

    @javax.persistence.Entity
    static class UnsupportedJavaxGenerationType {
        @javax.persistence.Id
        @javax.persistence.GeneratedValue(strategy = javax.persistence.GenerationType.SEQUENCE)
        @javax.persistence.Column
        private Long id;
    }

    @Test
    void nonIdentityGeneratedValueIsRejected() {
        TestPipeline jakarta = TestPipeline.run(UnsupportedGenerationType.class);
        assertTrue(jakarta.hasErrorContaining("GenerationType.IDENTITY"), jakarta.joinedErrors());
        assertTrue(jakarta.joinedErrors().contains("AUTO"));

        TestPipeline javax = TestPipeline.run(UnsupportedJavaxGenerationType.class);
        assertTrue(javax.hasErrorContaining("GenerationType.IDENTITY"), javax.joinedErrors());
        assertTrue(javax.joinedErrors().contains("SEQUENCE"));
    }

    @jakarta.persistence.Entity
    @jakarta.persistence.Table(uniqueConstraints = @jakarta.persistence.UniqueConstraint(
            columnNames = {"tenantId", "userName"}))
    static class CompositeJpaUnique {
        @jakarta.persistence.Id
        @jakarta.persistence.Column
        private Long id;
        @jakarta.persistence.Column
        private Long tenantId;
        @jakarta.persistence.Column
        private String userName;
    }

    @Test
    void compositeJpaUniqueConstraintAsksForTableIndex() {
        TestPipeline pipeline = TestPipeline.run(CompositeJpaUnique.class);
        assertTrue(pipeline.hasErrorContaining("不支持复合唯一约束"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("@TableIndex"), pipeline.joinedErrors());
    }

    @jakarta.persistence.Entity
    @jakarta.persistence.Table(name = "jpa_unique_entity",
            uniqueConstraints = @jakarta.persistence.UniqueConstraint(columnNames = {"tenantId"}))
    static class JpaUniqueByFieldName {
        @jakarta.persistence.Id
        @jakarta.persistence.Column
        private Long id;
        @jakarta.persistence.Column
        private Long tenantId;
        @jakarta.persistence.Column(length = 40, unique = true)
        private String code;
    }

    @Test
    void jpaUniqueConstraintsResolveFieldNamesAndColumnUniqueCreatesIndex() {
        TestPipeline pipeline = TestPipeline.run(JpaUniqueByFieldName.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertEquals(2, table.getIndexes().size());
        assertEquals("uk_jpa_unique_entity_code", table.getIndexes().get(0).getName());
        assertEquals("uk_jpa_unique_entity_tenant_id", table.getIndexes().get(1).getName());
        assertTrue(table.isColumnUnique(table.getColumnByFieldName("code")));
    }

    @jakarta.persistence.Entity
    @jakarta.persistence.Table(name = "jpa_snake_unique",
            uniqueConstraints = @jakarta.persistence.UniqueConstraint(columnNames = {"tenant_id"}))
    static class JpaSnakeUniqueConstraint {
        @jakarta.persistence.Id
        @jakarta.persistence.Column
        private Long id;

        @jakarta.persistence.Column(name = "tenant_id")
        private Long tenantId;
    }

    @Test
    void jpaUniqueConstraintsResolveSnakeColumnNames() {
        TestPipeline pipeline = TestPipeline.run(JpaSnakeUniqueConstraint.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertEquals(1, table.getIndexes().size());
        assertEquals("uk_jpa_snake_unique_tenant_id", table.getIndexes().get(0).getName());
        assertEquals("tenant_id", table.getIndexes().get(0).getColumns().get(0).getColumnName());
    }

    @Table
    static class JpaColumnOnlyEntity {
        @jakarta.persistence.Column(name = "plain_id")
        @jakarta.persistence.Id
        private Long id;

        @javax.persistence.Column(name = "title_text", length = 100)
        private String title;

        @javax.persistence.Column(nullable = false, unique = true)
        private String code;
    }

    @Test
    void jpaColumnWorksWithoutCustomColumn() {
        TestPipeline pipeline = TestPipeline.run(JpaColumnOnlyEntity.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertEquals("plain_id", table.getColumnByFieldName("id").getColumnName());
        assertEquals("title_text", table.getColumnByFieldName("title").getColumnName());
        assertEquals(100, table.getColumnByFieldName("title").getLength());
        assertFalse(table.getColumnByFieldName("code").isNullable());
        assertEquals("uk_jpa_column_only_entity_code", table.getIndexes().get(0).getName());
    }
}
