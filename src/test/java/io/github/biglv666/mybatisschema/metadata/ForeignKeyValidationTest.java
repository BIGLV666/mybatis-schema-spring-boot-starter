package io.github.biglv666.mybatisschema.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.ForeignKey;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.annotation.TableIndex;
import io.github.biglv666.mybatisschema.annotation.Unique;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ForeignKeyValidationTest {

    @Table(name = "tenant")
    static class Tenant {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 32)
        @Unique
        private String code;

        @Column(length = 32)
        @Unique
        private String tenantCode;

        @Column(length = 32)
        private String nonUniqueName;

        @Column(type = SqlType.DECIMAL, precision = 10, scale = 2)
        @Unique
        private BigDecimal amount;
    }

    @Table(name = "app_user")
    static class AppUser {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class)
        private Long tenantId;

        @Column(length = 32)
        @ForeignKey(target = Tenant.class, targetField = "tenantCode")
        private String tenantCode;

        @Column(name = "tenant_code_alias", length = 32)
        @ForeignKey(target = Tenant.class, targetField = "tenant_code")
        private String tenantCodeAlias;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = AppUser.class, targetField = "id", name = "fk_self_parent")
        private Long parentId;
    }

    @Test
    void resolvesForeignKeyTargetsNamesAndSelfReference() {
        TestPipeline pipeline = TestPipeline.run(AppUser.class, Tenant.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel user = pipeline.tables.stream()
                .filter(table -> "app_user".equals(table.getTableName())).findFirst().orElseThrow();
        List<ForeignKeyModel> foreignKeys = user.getForeignKeys();
        assertEquals(4, foreignKeys.size());

        ForeignKeyModel tenantFk = foreignKeys.get(0);
        assertEquals("fk_app_user_tenant_id", tenantFk.getName());
        assertEquals("tenant", tenantFk.getTargetTable().getTableName());
        assertEquals("id", tenantFk.getTargetColumn().getColumnName());
        assertTrue(tenantFk.isResolved());

        ForeignKeyModel fieldNameFk = foreignKeys.get(1);
        assertEquals("fk_app_user_tenant_code", fieldNameFk.getName());
        assertEquals("tenant_code", fieldNameFk.getTargetColumn().getColumnName());

        ForeignKeyModel columnNameFk = foreignKeys.get(2);
        assertEquals("fk_app_user_tenant_code_alias", columnNameFk.getName());
        assertEquals("tenant_code", columnNameFk.getTargetColumn().getColumnName());

        ForeignKeyModel selfFk = foreignKeys.get(3);
        assertEquals("fk_self_parent", selfFk.getName());
        assertEquals("app_user", selfFk.getTargetTable().getTableName());
        assertEquals("id", selfFk.getTargetColumn().getColumnName());
    }

    static class UnmanagedTarget {
    }

    @Table
    static class FkToUnmanaged {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = UnmanagedTarget.class)
        private Long targetId;
    }

    @Test
    void targetMustBeScannedManagedEntity() {
        TestPipeline pipeline = TestPipeline.run(FkToUnmanaged.class);
        assertTrue(pipeline.hasErrorContaining("未被扫描或不是受管实体"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("UnmanagedTarget"));
    }

    @Table(name = "composite_target")
    static class CompositeTarget {
        @Column(primaryKey = true)
        private Long a;

        @Column(primaryKey = true)
        private Long b;
    }

    @Table
    static class FkWithoutTargetFieldOnCompositePk {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = CompositeTarget.class)
        private Long ref;
    }

    @Table
    static class FkExplicitCompositePkColumn {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = CompositeTarget.class, targetField = "a")
        private Long ref;
    }

    @Test
    void compositePrimaryKeyRequiresExplicitTargetField() {
        TestPipeline missing = TestPipeline.run(FkWithoutTargetFieldOnCompositePk.class, CompositeTarget.class);
        assertTrue(missing.hasErrorContaining("复合主键"), missing.joinedErrors());
        assertTrue(missing.hasErrorContaining("显式指定 targetField"), missing.joinedErrors());

        TestPipeline explicit = TestPipeline.run(FkExplicitCompositePkColumn.class, CompositeTarget.class);
        assertTrue(explicit.errors.isEmpty(), explicit.joinedErrors());
        ForeignKeyModel fk = explicit.tables.stream()
                .filter(table -> table.getTableName().equals("fk_explicit_composite_pk_column"))
                .findFirst().orElseThrow().getForeignKeys().get(0);
        assertEquals("a", fk.getTargetColumn().getColumnName());
    }

    @Table
    static class FkTargetFieldMissing {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class, targetField = "missingField")
        private Long ref;
    }

    @Table
    static class NoPkTarget {
        @Column
        private String name;
    }

    @Table
    static class FkToNoPkTarget {
        @Column(primaryKey = true)
        private Long id;

        @Column
        @ForeignKey(target = NoPkTarget.class)
        private String ref;
    }

    @Test
    void targetFieldMissingAndNoPkTargetAreReported() {
        TestPipeline missing = TestPipeline.run(FkTargetFieldMissing.class, Tenant.class);
        assertTrue(missing.joinedErrors().contains("引用 'missingField'"), missing.joinedErrors());
        assertTrue(missing.joinedErrors().contains("归一化为 'missing_field'"), missing.joinedErrors());
        assertTrue(missing.hasErrorContaining("找不到匹配列"), missing.joinedErrors());
        assertTrue(missing.joinedErrors().contains("tenantCode -> tenant_code"), missing.joinedErrors());

        TestPipeline noPk = TestPipeline.run(false, FkToNoPkTarget.class, NoPkTarget.class);
        assertTrue(noPk.hasErrorContaining("没有主键列"), noPk.joinedErrors());
        assertTrue(noPk.hasErrorContaining("显式指定 targetField"), noPk.joinedErrors());
    }

    @Table(name = "ambiguous_target")
    static class AmbiguousTarget {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 32)
        private String userId;

        @Column(name = "user_id", length = 32)
        private String user_id;
    }

    @Table
    static class FkTargetAmbiguous {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 32)
        @ForeignKey(target = AmbiguousTarget.class, targetField = "userId")
        private String ref;
    }

    @Test
    void ambiguousTargetFieldReportsAllMatches() {
        TestPipeline pipeline = TestPipeline.run(FkTargetAmbiguous.class, AmbiguousTarget.class);
        assertTrue(pipeline.hasErrorContaining("命中多个列"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("userId -> user_id"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("user_id -> user_id"), pipeline.joinedErrors());
    }

    @Table
    static class FkToNonUniqueColumn {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 32)
        @ForeignKey(target = Tenant.class, targetField = "nonUniqueName")
        private String ref;
    }

    @Table(name = "composite_unique_target")
    @TableIndex(columns = {"a", "b"}, unique = true)
    static class CompositeUniqueTarget {
        @Column(primaryKey = true)
        private Long id;

        @Column
        private Long a;

        @Column
        private Long b;
    }

    @Table
    static class FkToCompositeUnique {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = CompositeUniqueTarget.class, targetField = "a")
        private Long ref;
    }

    @Table(name = "single_unique_target")
    @TableIndex(columns = {"ukCode"}, unique = true)
    static class SingleUniqueTarget {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 20)
        private String ukCode;
    }

    @Table
    static class FkToSingleUniqueTableIndex {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 20)
        @ForeignKey(target = SingleUniqueTarget.class, targetField = "ukCode")
        private String ref;
    }

    @Test
    void targetColumnMustBePrimaryKeyOrSingleColumnUnique() {
        TestPipeline nonUnique = TestPipeline.run(FkToNonUniqueColumn.class, Tenant.class);
        assertTrue(nonUnique.hasErrorContaining("必须是主键或单列唯一列"), nonUnique.joinedErrors());
        assertTrue(nonUnique.hasErrorContaining("复合唯一索引不能作为外键目标"), nonUnique.joinedErrors());

        TestPipeline compositeUnique = TestPipeline.run(FkToCompositeUnique.class, CompositeUniqueTarget.class);
        assertTrue(compositeUnique.hasErrorContaining("必须是主键或单列唯一列"), compositeUnique.joinedErrors());

        TestPipeline singleUnique = TestPipeline.run(FkToSingleUniqueTableIndex.class, SingleUniqueTarget.class);
        assertTrue(singleUnique.errors.isEmpty(), singleUnique.joinedErrors());
    }

    @jakarta.persistence.Entity
    @jakarta.persistence.Table(name = "jpa_unique_target")
    static class JpaUniqueTarget {
        @jakarta.persistence.Id
        @jakarta.persistence.Column
        private Long id;

        @jakarta.persistence.Column(length = 32, unique = true)
        private String code;
    }

    @Table
    static class FkToJpaUniqueColumn {
        @Column(primaryKey = true)
        private Long id;

        @Column(length = 32)
        @ForeignKey(target = JpaUniqueTarget.class, targetField = "code")
        private String code;
    }

    @Test
    void jpaColumnUniqueCanBeForeignKeyTarget() {
        TestPipeline pipeline = TestPipeline.run(FkToJpaUniqueColumn.class, JpaUniqueTarget.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        ForeignKeyModel fk = pipeline.tables.stream()
                .filter(table -> table.getTableName().equals("fk_to_jpa_unique_column"))
                .findFirst().orElseThrow().getForeignKeys().get(0);
        assertEquals("jpa_unique_target", fk.getTargetTable().getTableName());
        assertEquals("code", fk.getTargetColumn().getColumnName());
    }

    @Table
    static class FkTypeMismatch {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.INT)
        @ForeignKey(target = Tenant.class)
        private Integer tenantId;

        @Column(length = 64)
        @ForeignKey(target = Tenant.class, targetField = "tenantCode")
        private String tenantCode;

        @Column(type = SqlType.DECIMAL, precision = 12, scale = 2)
        @ForeignKey(target = Tenant.class, targetField = "amount")
        private BigDecimal amount;
    }

    @Test
    void sourceAndTargetTypesMustMatchExactly() {
        TestPipeline pipeline = TestPipeline.run(FkTypeMismatch.class, Tenant.class);
        assertTrue(pipeline.hasErrorContaining("外键列类型不一致"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("INT"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("BIGINT"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("VARCHAR(64)"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("VARCHAR(32)"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("DECIMAL(12,2)"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("DECIMAL(10,2)"), pipeline.joinedErrors());
    }

    @Table
    static class FkSourceAndActions {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.TEXT)
        @ForeignKey(target = Tenant.class)
        private String textRef;

        @Column(type = SqlType.BIGINT, nullable = false)
        @ForeignKey(target = Tenant.class, onDelete = ReferentialAction.SET_NULL)
        private Long deleteNullRef;

        @Column(type = SqlType.BIGINT, nullable = false)
        @ForeignKey(target = Tenant.class, onUpdate = ReferentialAction.SET_NULL)
        private Long updateNullRef;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class, onDelete = ReferentialAction.SET_DEFAULT)
        private Long deleteDefaultRef;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class, onUpdate = ReferentialAction.SET_DEFAULT)
        private Long updateDefaultRef;

        @Column(type = SqlType.BIGINT, defaultValue = "0")
        @ForeignKey(target = Tenant.class, onDelete = ReferentialAction.SET_DEFAULT)
        private Long validDefaultRef;

        @Column(type = SqlType.BIGINT, nullable = true)
        @ForeignKey(target = Tenant.class, onDelete = ReferentialAction.SET_NULL)
        private Long validNullableRef;
    }

    @Table
    static class FkAutoIncrementSource {
        @Column(primaryKey = true, autoIncrement = true)
        @ForeignKey(target = Tenant.class)
        private Long id;
    }

    @Test
    void foreignKeySourceRestrictionsAndActionsAreValidated() {
        TestPipeline pipeline = TestPipeline.run(FkSourceAndActions.class, Tenant.class);
        assertTrue(pipeline.hasErrorContaining("不允许作为外键"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("SET_NULL 要求源列"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("delete_null_ref"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("update_null_ref"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("SET_DEFAULT 要求源列"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("delete_default_ref"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("update_default_ref"), pipeline.joinedErrors());
        assertFalse(pipeline.joinedErrors().contains("valid_default_ref"), pipeline.joinedErrors());
        assertFalse(pipeline.joinedErrors().contains("valid_nullable_ref"), pipeline.joinedErrors());

        TestPipeline autoIncrement = TestPipeline.run(FkAutoIncrementSource.class, Tenant.class);
        assertTrue(autoIncrement.hasErrorContaining("自增列"), autoIncrement.joinedErrors());
        assertTrue(autoIncrement.hasErrorContaining("不能作为外键"), autoIncrement.joinedErrors());
    }

    @Table
    static class FkBadNames {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class, name = "bad-fk-name")
        private Long firstRef;

        @Column(name = "second_ref", type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class,
                name = "fffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff")
        private Long secondRef;
    }

    @Table(name = "dup_fk_a")
    static class DuplicateFkNameA {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class, name = "fk_duplicate")
        private Long ref;
    }

    @Table(name = "dup_fk_b")
    static class DuplicateFkNameB {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class, name = "fk_duplicate")
        private Long ref;
    }

    @Table(name = "t_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
    static class AutoFkNameTooLong {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class)
        private Long referenceId;
    }

    @Table
    static class ExplicitFkNameValid {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = Tenant.class, name = "fk_custom_name")
        private Long ref;
    }

    @Test
    void foreignKeyNameRulesAreValidated() {
        TestPipeline badNames = TestPipeline.run(FkBadNames.class, Tenant.class);
        assertTrue(badNames.hasErrorContaining("外键名 'bad-fk-name' 非法"), badNames.joinedErrors());
        assertTrue(badNames.hasErrorContaining("超过 64 字符"), badNames.joinedErrors());

        TestPipeline duplicate = TestPipeline.run(DuplicateFkNameA.class, DuplicateFkNameB.class, Tenant.class);
        assertTrue(duplicate.hasErrorContaining("外键约束名 'fk_duplicate'"), duplicate.joinedErrors());
        assertTrue(duplicate.hasErrorContaining("schema 内需唯一"), duplicate.joinedErrors());
        assertTrue(duplicate.joinedErrors().contains("dup_fk_a.ref"), duplicate.joinedErrors());
        assertTrue(duplicate.joinedErrors().contains("DuplicateFkNameB"), duplicate.joinedErrors());

        TestPipeline tooLong = TestPipeline.run(AutoFkNameTooLong.class, Tenant.class);
        assertTrue(tooLong.hasErrorContaining("自动生成的外键名"), tooLong.joinedErrors());
        assertTrue(tooLong.hasErrorContaining("显式指定更短的 name"), tooLong.joinedErrors());

        TestPipeline valid = TestPipeline.run(ExplicitFkNameValid.class, Tenant.class);
        assertTrue(valid.errors.isEmpty(), valid.joinedErrors());
        ForeignKeyModel fk = valid.tables.stream()
                .filter(table -> table.getTableName().equals("explicit_fk_name_valid"))
                .findFirst().orElseThrow().getForeignKeys().get(0);
        assertEquals("fk_custom_name", fk.getName());
        assertNotNull(fk.getTargetTable());
    }

    @Table(name = "a")
    static class CycleA {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = CycleB.class)
        private Long bId;
    }

    @Table(name = "b")
    static class CycleB {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = CycleC.class)
        private Long cId;
    }

    @Table(name = "c")
    static class CycleC {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = CycleA.class)
        private Long aId;
    }

    @Test
    void threeTableForeignKeyCycleReportsFullPath() {
        TestPipeline pipeline = TestPipeline.run(CycleA.class, CycleB.class, CycleC.class);
        assertTrue(pipeline.hasErrorContaining("外键循环依赖"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("a -> b -> c -> a"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("a.b_id -> b.id"), pipeline.joinedErrors());
        assertTrue(pipeline.joinedErrors().contains("c.a_id -> a.id"), pipeline.joinedErrors());
    }

    @Table(name = "x")
    static class TwoCycleX {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = TwoCycleY.class)
        private Long yId;
    }

    @Table(name = "y")
    static class TwoCycleY {
        @Column(primaryKey = true)
        private Long id;

        @Column(type = SqlType.BIGINT)
        @ForeignKey(target = TwoCycleX.class)
        private Long xId;
    }

    @Test
    void twoTableCycleReportsPathAndSelfReferenceIsAllowed() {
        TestPipeline cycle = TestPipeline.run(TwoCycleX.class, TwoCycleY.class);
        assertTrue(cycle.hasErrorContaining("x -> y -> x"), cycle.joinedErrors());

        TestPipeline self = TestPipeline.run(AppUser.class, Tenant.class);
        assertFalse(self.joinedErrors().contains("循环依赖"), self.joinedErrors());
    }
}
