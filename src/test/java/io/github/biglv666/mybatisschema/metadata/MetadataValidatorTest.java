package io.github.biglv666.mybatisschema.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.ForeignKey;
import io.github.biglv666.mybatisschema.annotation.Index;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.annotation.TableIndex;
import io.github.biglv666.mybatisschema.annotation.TableIndexes;
import io.github.biglv666.mybatisschema.annotation.Unique;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.util.List;
import org.junit.jupiter.api.Test;

class MetadataValidatorTest {

    @Table(name = "bad-table")
    static class InvalidTableName {
        @Column(primaryKey = true)
        private Long id;
    }

    @Table(name = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
    static class TooLongTableName {
        @Column(primaryKey = true)
        private Long id;
    }

    @Table
    static class InvalidColumnNames {
        @Column(name = "bad-col", primaryKey = true)
        private Long id;

        @Column(name = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
        private String tooLongColumn;
    }

    @Test
    void invalidTableAndColumnNamesAreReported() {
        TestPipeline invalidTable = TestPipeline.run(InvalidTableName.class);
        assertTrue(invalidTable.hasErrorContaining("表名 'bad-table' 非法"), invalidTable.joinedErrors());

        TestPipeline longTable = TestPipeline.run(TooLongTableName.class);
        assertTrue(longTable.hasErrorContaining("表名"), longTable.joinedErrors());
        assertTrue(longTable.hasErrorContaining("超过 64 字符"), longTable.joinedErrors());

        TestPipeline invalidColumns = TestPipeline.run(InvalidColumnNames.class);
        assertTrue(invalidColumns.hasErrorContaining("列名 'bad-col' 非法"), invalidColumns.joinedErrors());
        assertTrue(invalidColumns.hasErrorContaining("超过 64 字符"), invalidColumns.joinedErrors());
    }

    @Table(name = "same_table")
    static class DupTableA {
        @Column(primaryKey = true)
        private Long id;
    }

    @Table(name = "same_table")
    static class DupTableB {
        @Column(primaryKey = true)
        private Long id;
    }

    @Test
    void duplicateTableNamesAreReportedWithBothClasses() {
        TestPipeline pipeline = TestPipeline.run(DupTableA.class, DupTableB.class);
        assertTrue(pipeline.hasErrorContaining("表名 'same_table' 重复"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("DupTableA"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("DupTableB"), pipeline.joinedErrors());
    }

    @Table
    static class CamelAndSnakeColumns {
        @Column(primaryKey = true)
        private Long id;

        @Column
        private String userName;

        @Column
        private String user_name;
    }

    @Test
    void columnsNormalizingToSameNameAreRejected() {
        TestPipeline pipeline = TestPipeline.run(CamelAndSnakeColumns.class);
        assertTrue(pipeline.hasErrorContaining("归一化后均为 'user_name'"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("userName"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("user_name"), pipeline.joinedErrors());
    }

    @Table
    static class AutoIncrementNonPk {
        @Column(primaryKey = true)
        private Long id;

        @Column(autoIncrement = true)
        private Long seq;
    }

    @Table
    static class AutoIncrementCompositePk {
        @Column(primaryKey = true, autoIncrement = true)
        private Long id;

        @Column(primaryKey = true)
        private Long tenantId;
    }

    @Table
    static class AutoIncrementNonInteger {
        @Column(primaryKey = true, autoIncrement = true, length = 32)
        private String id;

        @Column(name = "id2", primaryKey = true)
        private Long other;
    }

    @Table
    static class AutoIncrementWithDefault {
        @Column(primaryKey = true, autoIncrement = true, defaultValue = "1")
        private Long id;
    }

    @Table
    static class AutoIncrementWithExpression {
        @Column(primaryKey = true, autoIncrement = true,
                defaultValueExpression = DefaultExpression.CURRENT_TIMESTAMP)
        private Long id;
    }

    @Test
    void autoIncrementRulesAreValidated() {
        TestPipeline nonPk = TestPipeline.run(AutoIncrementNonPk.class);
        assertTrue(nonPk.hasErrorContaining("autoIncrement=true，但该列不是主键"), nonPk.joinedErrors());

        TestPipeline composite = TestPipeline.run(AutoIncrementCompositePk.class);
        assertTrue(composite.hasErrorContaining("复合主键"), composite.joinedErrors());
        assertTrue(composite.hasErrorContaining("仅支持单列主键"), composite.joinedErrors());

        TestPipeline nonInteger = TestPipeline.run(AutoIncrementNonInteger.class);
        assertTrue(nonInteger.hasErrorContaining("仅支持 TINYINT/SMALLINT/INT/BIGINT"), nonInteger.joinedErrors());

        TestPipeline withDefault = TestPipeline.run(AutoIncrementWithDefault.class);
        assertTrue(withDefault.hasErrorContaining("自增列"), withDefault.joinedErrors());
        assertTrue(withDefault.hasErrorContaining("不能设置默认值"), withDefault.joinedErrors());

        TestPipeline withExpression = TestPipeline.run(AutoIncrementWithExpression.class);
        assertTrue(withExpression.hasErrorContaining("不能设置默认值"), withExpression.joinedErrors());
    }

    @Table
    static class NonIndexableColumns {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.TEXT)
        @Index
        private String text;

        @Column(type = SqlType.BLOB)
        @Unique
        private byte[] blob;

        @Column(type = SqlType.JSON)
        private String json;
    }

    @Test
    void indexesOnNonIndexableColumnsAreRejected() {
        TestPipeline pipeline = TestPipeline.run(NonIndexableColumns.class);
        assertTrue(pipeline.hasErrorContaining("TEXT 不允许建索引"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("BLOB 不允许建索引"), pipeline.joinedErrors());
    }

    @Table
    static class InvalidIndexNames {
        @Column(primaryKey = true)
        private Long id;

        @Column(name = "a")
        @Index(name = "bad-index")
        private String a;

        @Column(name = "b")
        @Index(name = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
        private String b;
    }

    @Test
    void invalidIndexNamesAreRejected() {
        TestPipeline pipeline = TestPipeline.run(InvalidIndexNames.class);
        assertTrue(pipeline.hasErrorContaining("索引名 'bad-index' 非法"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("超过 64 字符"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("显式指定更短的 name"), pipeline.joinedErrors());
    }

    @Table(name = "t_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
    static class AutoIndexNameTooLong {
        @Column(primaryKey = true)
        private Long id;

        @Column(name = "abcdefghij")
        @Index
        private String value;
    }

    @Test
    void autoIndexNameOverLimitSuggestsExplicitName() {
        TestPipeline pipeline = TestPipeline.run(AutoIndexNameTooLong.class);
        assertTrue(pipeline.hasErrorContaining("索引名"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("超过 64 字符"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("自动生成名"), pipeline.joinedErrors());
    }

    @Table
    static class DuplicateIndexNames {
        @Column(primaryKey = true)
        private Long id;

        @Column(name = "first_col")
        @Index(name = "same_name")
        private String first;

        @Column(name = "second_col")
        @Index(name = "same_name")
        private String second;
    }

    @Test
    void duplicateIndexNamesAreRejected() {
        TestPipeline pipeline = TestPipeline.run(DuplicateIndexNames.class);
        assertTrue(pipeline.hasErrorContaining("索引名 'same_name' 重复"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("字段 first"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("字段 second"), pipeline.joinedErrors());
    }

    @Table
    static class DuplicateIndexDefinitions {
        @Column(primaryKey = true)
        private Long id;

        @Column(name = "code")
        @Index
        @Unique
        private String code;

        @Column(name = "other")
        @Index
        private String other;
    }

    @Table
    @TableIndex(columns = {"other"})
    static class DuplicateIndexViaTableIndex {
        @Column(primaryKey = true)
        private Long id;

        @Column(name = "other")
        @Index
        private String other;
    }

    @Table
    @TableIndex(columns = {"a", "b"})
    @TableIndex(columns = {"b", "a"})
    static class DuplicateTableIndexDefinitions {
        @Column(primaryKey = true)
        private Long id;
        @Column
        private String a;
        @Column
        private String b;
    }

    @Test
    void duplicateIndexColumnSetDefinitionsAreRejected() {
        TestPipeline sameField = TestPipeline.run(DuplicateIndexDefinitions.class);
        assertTrue(sameField.hasErrorContaining("同一列集合重复定义"), sameField.joinedErrors());
        assertTrue(sameField.hasErrorContaining("code"), sameField.joinedErrors());

        TestPipeline withTableIndex = TestPipeline.run(DuplicateIndexViaTableIndex.class);
        assertTrue(withTableIndex.hasErrorContaining("同一列集合重复定义"), withTableIndex.joinedErrors());

        TestPipeline twoTableIndexes = TestPipeline.run(DuplicateTableIndexDefinitions.class);
        assertTrue(twoTableIndexes.hasErrorContaining("同一列集合重复定义"), twoTableIndexes.joinedErrors());
    }

    @Table
    @TableIndex(columns = {})
    static class EmptyTableIndex {
        @Column(primaryKey = true)
        private Long id;
    }

    @Table(name = "order_item")
    @TableIndex(columns = {"orderId", "sku"})
    @TableIndex(columns = {"tenantId", "sku"}, unique = true)
    static class CompositeIndexEntity {
        @Column(primaryKey = true)
        private Long id;
        @Column
        private Long orderId;
        @Column(length = 32)
        private String sku;
        @Column
        private Long tenantId;
    }

    @Table
    @TableIndex(columns = {"tenantId", "tenant_id"})
    static class DuplicateColumnInsideTableIndex {
        @Column(primaryKey = true)
        private Long id;
        @Column
        private Long tenantId;
    }

    @Table
    @TableIndexes({@TableIndex(columns = {"a"}), @TableIndex(columns = {"b"}, unique = true)})
    static class TableIndexesContainerEntity {
        @Column(primaryKey = true)
        private Long id;
        @Column
        private String a;
        @Column
        private String b;
    }

    @Table
    static class ExplicitFieldIndexNames {
        @Column(primaryKey = true)
        private Long id;
        @Column
        @Index(name = "idx_custom_email")
        private String email;
        @Column
        @Unique(name = "uk_custom_phone")
        private String phone;
    }

    @Test
    void tableIndexesContainerAndExplicitFieldIndexNames() {
        TestPipeline container = TestPipeline.run(TableIndexesContainerEntity.class);
        assertTrue(container.errors.isEmpty(), container.joinedErrors());
        assertEquals(List.of("idx_table_indexes_container_entity_a",
                        "uk_table_indexes_container_entity_b"),
                container.tables.get(0).getIndexes().stream().map(IndexModel::getName).toList());

        TestPipeline explicit = TestPipeline.run(ExplicitFieldIndexNames.class);
        assertTrue(explicit.errors.isEmpty(), explicit.joinedErrors());
        assertEquals(List.of("idx_custom_email", "uk_custom_phone"),
                explicit.tables.get(0).getIndexes().stream().map(IndexModel::getName).toList());
    }

    @Test
    void tableIndexNamingAndDuplicateColumnChecks() {
        TestPipeline empty = TestPipeline.run(EmptyTableIndex.class);
        assertTrue(empty.hasErrorContaining("columns 不能为空"), empty.joinedErrors());

        TestPipeline composite = TestPipeline.run(CompositeIndexEntity.class);
        assertTrue(composite.errors.isEmpty(), composite.joinedErrors());
        List<String> names = composite.tables.get(0).getIndexes().stream().map(IndexModel::getName).toList();
        assertEquals(List.of("idx_order_item_order_id_sku", "uk_order_item_tenant_id_sku"), names);

        TestPipeline duplicate = TestPipeline.run(DuplicateColumnInsideTableIndex.class);
        assertTrue(duplicate.hasErrorContaining("重复列"), duplicate.joinedErrors());
        assertTrue(duplicate.hasErrorContaining("归一化后均为列"), duplicate.joinedErrors());
    }

    @Table
    static class CamelSnakeReferenceEntity {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 32)
        private String userName;

        @Column
        private Long tenantId;
    }

    @Table
    @TableIndex(columns = {"tenantId", "user_name"})
    static class ValidMixedReference extends CamelSnakeReferenceEntity {
    }

    @Table
    @TableIndex(columns = {"tenant_id", "userName"})
    static class ValidReversedReference extends CamelSnakeReferenceEntity {
    }

    @Test
    void tableIndexAcceptsCamelAndSnakeReferencesEquivalently() {
        for (Class<?> entity : List.of(ValidMixedReference.class, ValidReversedReference.class)) {
            TestPipeline pipeline = TestPipeline.run(entity);
            assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
            TableModel table = pipeline.tables.get(0);
            assertEquals(List.of("tenant_id", "user_name"),
                    table.getIndexes().get(0).getColumns().stream().map(ColumnModel::getColumnName).toList());
        }
    }

    @Table
    @TableIndex(columns = {"missingField"})
    static class MissingReferenceEntity {
        @Column(primaryKey = true)
        private Long id;

        @Column
        private Long tenantId;
    }

    @Test
    void missingReferenceReportsRawNormalizedAndCandidates() {
        TestPipeline pipeline = TestPipeline.run(MissingReferenceEntity.class);
        String joined = pipeline.joinedErrors();
        assertTrue(joined.contains("引用 'missingField'"), joined);
        assertTrue(joined.contains("归一化为 'missing_field'"), joined);
        assertTrue(joined.contains("找不到匹配列"), joined);
        assertTrue(joined.contains("id -> id"), joined);
        assertTrue(joined.contains("tenantId -> tenant_id"), joined);
    }

    @Table
    static class AmbiguousReferenceEntity {
        @Column(primaryKey = true)
        private Long id;

        @Column
        private String userId;

        @Column
        private String user_id;
    }

    @Table
    @TableIndex(columns = {"userId"})
    static class AmbiguousReferenceUsage extends AmbiguousReferenceEntity {
    }

    @Test
    void ambiguousReferenceReportsMultipleMatches() {
        TestPipeline pipeline = TestPipeline.run(AmbiguousReferenceUsage.class);
        assertTrue(pipeline.hasErrorContaining("命中多个列"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("userId -> user_id"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("user_id -> user_id"), pipeline.joinedErrors());
    }
}
