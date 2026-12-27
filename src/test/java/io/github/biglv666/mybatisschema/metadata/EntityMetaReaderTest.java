package io.github.biglv666.mybatisschema.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Index;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.annotation.Transient;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class EntityMetaReaderTest {

    enum Status {
        ACTIVE, DISABLED
    }

    static class BaseEntity {
        @Column(name = "tenant_id", type = SqlType.BIGINT, nullable = false)
        private Long tenantId;

        @Transient
        private String ignoredParentHelper;
    }

    @Table(name = "user_account", comment = "用户表")
    static class UserAccount extends BaseEntity {
        @Column(primaryKey = true, autoIncrement = true, comment = "主键")
        private Long id;

        @Column(length = 64, nullable = false)
        private String userName;

        @Column(length = 128)
        @Index
        private String email;

        @Column(length = 16)
        private Status status;

        @Column
        private BigDecimal balance;

        @Column(type = SqlType.DATETIME, defaultValueExpression = DefaultExpression.CURRENT_TIMESTAMP)
        private LocalDateTime createTime;

        private static String staticField = "x";
        private transient String javaTransient;
        @Transient
        private String customTransient;
        @jakarta.persistence.Transient
        private String jpaTransient;
    }

    @Test
    void readsBasicEntityInheritanceAndIgnoredFields() {
        TestPipeline pipeline = TestPipeline.run(BaseEntity.class, UserAccount.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        assertEquals(1, pipeline.tables.size());
        TableModel table = pipeline.tables.get(0);
        assertEquals("user_account", table.getTableName());
        assertEquals("用户表", table.getComment());
        assertEquals(List.of("tenant_id", "id", "user_name", "email", "status", "balance", "create_time"),
                table.getColumns().stream().map(ColumnModel::getColumnName).toList());
        assertFalse(table.getColumnByFieldName("id").isNullable());
        assertTrue(table.getColumnByFieldName("id").isAutoIncrement());
        assertTrue(table.getColumnByFieldName("id").isPrimaryKey());
        assertEquals(SqlType.BIGINT, table.getColumnByFieldName("tenantId").getSqlType());
        assertFalse(table.getColumnByFieldName("tenantId").isNullable());
        assertEquals(SqlType.VARCHAR, table.getColumnByFieldName("userName").getSqlType());
        assertEquals(64, table.getColumnByFieldName("userName").getLength());
        assertEquals(SqlType.VARCHAR, table.getColumnByFieldName("status").getSqlType());
        assertEquals(16, table.getColumnByFieldName("status").getLength());
        assertTrue(table.getColumnByFieldName("status").isEnumType());
        assertEquals(SqlType.DECIMAL, table.getColumnByFieldName("balance").getSqlType());
        assertEquals(10, table.getColumnByFieldName("balance").getPrecision());
        assertEquals(2, table.getColumnByFieldName("balance").getScale());
        assertEquals(SqlType.DATETIME, table.getColumnByFieldName("createTime").getSqlType());
        assertEquals(DefaultExpression.CURRENT_TIMESTAMP,
                table.getColumnByFieldName("createTime").getDefaultValueExpression());
        assertEquals(1, table.getIndexes().size());
        assertEquals("idx_user_account_email", table.getIndexes().get(0).getName());
        assertNull(table.getColumnByFieldName("javaTransient"));
        assertNull(table.getColumnByFieldName("staticField"));
    }

    @Table
    static class UserOrder {
        @Column(name = "order_code", length = 32)
        @io.github.biglv666.mybatisschema.annotation.Unique
        private String orderCode;

        @Column(primaryKey = true)
        private Long id;
    }

    @Test
    void defaultTableAndColumnSnakeCaseAndUniqueIndexName() {
        TestPipeline pipeline = TestPipeline.run(UserOrder.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertEquals("user_order", table.getTableName());
        assertEquals("order_code", table.getColumnByFieldName("orderCode").getColumnName());
        assertEquals("uk_user_order_order_code", table.getIndexes().get(0).getName());
        assertTrue(table.getIndexes().get(0).isUnique());
    }

    @Table
    static class UnmappedFields {
        private Long id;
        private String notMapped;

        @Column(primaryKey = true)
        private Long key;
    }

    @Test
    void unmappedFieldReportsError() {
        TestPipeline pipeline = TestPipeline.run(UnmappedFields.class);
        assertTrue(pipeline.hasErrorContaining("未标注 @Column"));
        assertTrue(pipeline.joinedErrors().contains("id"));
        assertTrue(pipeline.joinedErrors().contains("notMapped"));
        assertTrue(pipeline.joinedErrors().contains("@Transient"));
    }

    static class ParentShadow {
        @Column
        private String code;
    }

    @Table
    static class ChildShadow extends ParentShadow {
        @Column
        private String code;

        @Column(primaryKey = true)
        private Long id;
    }

    @Test
    void parentChildSameFieldNameReportsError() {
        TestPipeline pipeline = TestPipeline.run(ChildShadow.class);
        assertTrue(pipeline.hasErrorContaining("父子类同名字段冲突"));
        assertTrue(pipeline.joinedErrors().contains("code"));
    }

    @Table
    interface InterfaceEntity {
    }

    @jakarta.persistence.Entity
    abstract static class AbstractEntity {
    }

    @Table
    enum EnumEntity {
        A
    }

    @Table
    @interface AnnotationEntity {
    }

    @Test
    void invalidEntityKindsReportErrors() {
        TestPipeline pipeline = TestPipeline.run(
                InterfaceEntity.class, AbstractEntity.class, EnumEntity.class, AnnotationEntity.class);
        assertTrue(pipeline.hasErrorContaining("接口"), pipeline.joinedErrors());
        assertTrue(pipeline.hasErrorContaining("抽象类"));
        assertTrue(pipeline.hasErrorContaining("枚举"));
        assertTrue(pipeline.hasErrorContaining("注解类型"));
        assertTrue(pipeline.tables.isEmpty());
    }

    static class PlainClass {
        private String whatever;
    }

    @Test
    void unmanagedClassIsSkipped() {
        TestPipeline pipeline = TestPipeline.run(PlainClass.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        assertTrue(pipeline.tables.isEmpty());
    }

    @Table
    static class AllTypes {
        @Column(primaryKey = true)
        private Long id;
        @Column
        private byte primitiveByte;
        @Column
        private Short wrapperShort;
        @Column
        private int primitiveInt;
        @Column
        private Boolean wrapperBoolean;
        @Column
        private float primitiveFloat;
        @Column
        private Double wrapperDouble;
        @Column
        private BigDecimal decimal;
        @Column
        private String text;
        @Column
        private Status status;
        @Column
        private LocalDate localDate;
        @Column
        private java.sql.Date sqlDate;
        @Column
        private LocalTime localTime;
        @Column
        private java.sql.Time sqlTime;
        @Column
        private LocalDateTime localDateTime;
        @Column
        private java.sql.Timestamp sqlTimestamp;
        @Column
        private java.util.Date utilDate;
        @Column
        private Instant instant;
        @Column
        private OffsetDateTime offsetDateTime;
        @Column
        private ZonedDateTime zonedDateTime;
        @Column(type = SqlType.VARBINARY, length = 16)
        private byte[] varBinary;
        @Column(type = SqlType.BINARY)
        private byte[] binary;
        @Column(type = SqlType.BLOB)
        private byte[] blob;
    }

    @Test
    void infersSqlTypeForAllSupportedJavaTypes() {
        TestPipeline pipeline = TestPipeline.run(AllTypes.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertEquals(SqlType.TINYINT, table.getColumnByFieldName("primitiveByte").getSqlType());
        assertEquals(SqlType.SMALLINT, table.getColumnByFieldName("wrapperShort").getSqlType());
        assertEquals(SqlType.INT, table.getColumnByFieldName("primitiveInt").getSqlType());
        assertEquals(SqlType.BOOLEAN, table.getColumnByFieldName("wrapperBoolean").getSqlType());
        assertEquals(SqlType.FLOAT, table.getColumnByFieldName("primitiveFloat").getSqlType());
        assertEquals(SqlType.DOUBLE, table.getColumnByFieldName("wrapperDouble").getSqlType());
        assertEquals(SqlType.DECIMAL, table.getColumnByFieldName("decimal").getSqlType());
        assertEquals(SqlType.VARCHAR, table.getColumnByFieldName("text").getSqlType());
        assertEquals(255, table.getColumnByFieldName("text").getLength());
        assertEquals(SqlType.VARCHAR, table.getColumnByFieldName("status").getSqlType());
        assertEquals(255, table.getColumnByFieldName("status").getLength());
        assertEquals(SqlType.DATE, table.getColumnByFieldName("localDate").getSqlType());
        assertEquals(SqlType.DATE, table.getColumnByFieldName("sqlDate").getSqlType());
        assertEquals(SqlType.TIME, table.getColumnByFieldName("localTime").getSqlType());
        assertEquals(SqlType.TIME, table.getColumnByFieldName("sqlTime").getSqlType());
        assertEquals(SqlType.DATETIME, table.getColumnByFieldName("localDateTime").getSqlType());
        assertEquals(SqlType.DATETIME, table.getColumnByFieldName("sqlTimestamp").getSqlType());
        assertEquals(SqlType.DATETIME, table.getColumnByFieldName("utilDate").getSqlType());
        assertEquals(SqlType.DATETIME, table.getColumnByFieldName("instant").getSqlType());
        assertEquals(SqlType.DATETIME, table.getColumnByFieldName("offsetDateTime").getSqlType());
        assertEquals(SqlType.DATETIME, table.getColumnByFieldName("zonedDateTime").getSqlType());
        assertEquals(SqlType.VARBINARY, table.getColumnByFieldName("varBinary").getSqlType());
        assertEquals(16, table.getColumnByFieldName("varBinary").getLength());
        assertEquals(SqlType.BINARY, table.getColumnByFieldName("binary").getSqlType());
        assertEquals(1, table.getColumnByFieldName("binary").getLength());
        assertEquals(SqlType.BLOB, table.getColumnByFieldName("blob").getSqlType());
    }

    @Table
    static class ByteArrayAuto {
        @Column
        private byte[] payload;
        @Column(primaryKey = true)
        private Long id;
    }

    @Test
    void byteArrayAutoRequiresExplicitType() {
        TestPipeline pipeline = TestPipeline.run(ByteArrayAuto.class);
        assertTrue(pipeline.hasErrorContaining("byte[]"));
        assertTrue(pipeline.hasErrorContaining("显式指定"));
        assertTrue(pipeline.hasErrorContaining("BLOB"));
    }

    @Table
    static class UnknownTypeEntity {
        @Column
        private Object payload;
        @Column(primaryKey = true)
        private Long id;
    }

    @Test
    void unknownJavaTypeRequiresExplicitSqlType() {
        TestPipeline pipeline = TestPipeline.run(UnknownTypeEntity.class);
        assertTrue(pipeline.hasErrorContaining("无法从 Java 类型"));
        assertTrue(pipeline.hasErrorContaining("显式指定 @Column(type"));
    }

    @Table
    static class TypeRuleErrors {
        @Column(primaryKey = true)
        private Long id;
        @Column(type = SqlType.CHAR, length = 300)
        private String tooLongChar;
        @Column(type = SqlType.VARCHAR, length = 70000)
        private String tooLongVarchar;
        @Column(type = SqlType.INT, length = 5)
        private Integer intWithLength;
        @Column(type = SqlType.BIGINT, precision = 3)
        private Long bigintWithPrecision;
        @Column(type = SqlType.TEXT, length = 10)
        private String textWithLength;
        @Column(type = SqlType.DECIMAL, precision = 70)
        private BigDecimal precisionTooLarge;
        @Column(type = SqlType.DECIMAL, scale = 31)
        private BigDecimal scaleTooLarge;
        @Column(type = SqlType.DECIMAL, precision = 5, scale = 10)
        private BigDecimal scaleGreaterThanPrecision;
        @Column(type = SqlType.VARBINARY)
        private byte[] varBinaryWithoutLength;
        @Column(type = SqlType.BLOB, length = 3)
        private byte[] blobWithLength;
        @Column(type = SqlType.VARCHAR, precision = 2)
        private String varcharWithPrecision;
    }

    @Test
    void illegalTypeAttributeCombinationsReportErrors() {
        TestPipeline pipeline = TestPipeline.run(TypeRuleErrors.class);
        String joined = pipeline.joinedErrors();
        assertTrue(pipeline.hasErrorContaining("CHAR 的 length 必须在 1..255"), joined);
        assertTrue(pipeline.hasErrorContaining("VARCHAR 的 length 必须在 1..65535"), joined);
        assertTrue(pipeline.hasErrorContaining("INT 不允许设置 length"), joined);
        assertTrue(pipeline.hasErrorContaining("BIGINT 不允许设置 precision/scale"), joined);
        assertTrue(pipeline.hasErrorContaining("TEXT 不允许设置 length"), joined);
        assertTrue(pipeline.hasErrorContaining("DECIMAL 的 precision 必须在 1..65"), joined);
        assertTrue(pipeline.hasErrorContaining("DECIMAL 的 scale 必须在 0..30"), joined);
        assertTrue(pipeline.hasErrorContaining("scale（10）不能大于 precision（5）"), joined);
        assertTrue(pipeline.hasErrorContaining("VARBINARY 必须显式设置 length"), joined);
        assertTrue(pipeline.hasErrorContaining("BLOB 不允许设置 length"), joined);
        assertTrue(pipeline.hasErrorContaining("VARCHAR 不允许设置 precision/scale"), joined);
    }

    @Table
    static class DecimalVariants {
        @Column(primaryKey = true)
        private Long id;
        @Column
        private BigDecimal defaultDecimal;
        @Column(type = SqlType.DECIMAL, precision = 12)
        private BigDecimal precisionOnly;
        @Column(type = SqlType.DECIMAL, scale = 3)
        private BigDecimal scaleOnly;
        @Column(type = SqlType.DECIMAL, precision = 12, scale = 4)
        private BigDecimal both;
        @Column(type = SqlType.CHAR)
        private String defaultChar;
        @Column(type = SqlType.VARCHAR)
        private String defaultVarchar;
    }

    @Test
    void decimalAndStringDefaults() {
        TestPipeline pipeline = TestPipeline.run(DecimalVariants.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        TableModel table = pipeline.tables.get(0);
        assertDecimal(table.getColumnByFieldName("defaultDecimal"), 10, 2);
        assertDecimal(table.getColumnByFieldName("precisionOnly"), 12, 0);
        assertDecimal(table.getColumnByFieldName("scaleOnly"), 10, 3);
        assertDecimal(table.getColumnByFieldName("both"), 12, 4);
        ColumnModel charColumn = table.getColumnByFieldName("defaultChar");
        assertEquals(SqlType.CHAR, charColumn.getSqlType());
        assertEquals(1, charColumn.getLength());
        ColumnModel varcharColumn = table.getColumnByFieldName("defaultVarchar");
        assertEquals(255, varcharColumn.getLength());
    }

    private void assertDecimal(ColumnModel column, int precision, int scale) {
        assertEquals(SqlType.DECIMAL, column.getSqlType());
        assertEquals(precision, column.getPrecision());
        assertEquals(scale, column.getScale());
    }

    @Table
    static class PkNormalize {
        @Column(primaryKey = true, nullable = true)
        private Long id;
    }

    @Test
    void primaryKeyNullableIsNormalizedToFalse() {
        TestPipeline pipeline = TestPipeline.run(PkNormalize.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        assertFalse(pipeline.tables.get(0).getColumnByFieldName("id").isNullable());
    }

    @Table
    static class NoPkEntity {
        @Column
        private String name;
    }

    @Test
    void requirePrimaryKeyCanBeEnabledOrDisabled() {
        TestPipeline strict = TestPipeline.run(true, NoPkEntity.class);
        assertTrue(strict.hasErrorContaining("没有主键列"));
        TestPipeline relaxed = TestPipeline.run(false, NoPkEntity.class);
        assertTrue(relaxed.errors.isEmpty(), relaxed.joinedErrors());
    }

    @Table
    static class DefaultLiteralIntegers {
        @Column(primaryKey = true)
        private Long id;
        @Column(type = SqlType.INT, defaultValue = "12")
        private Integer okInt;
        @Column(type = SqlType.TINYINT, defaultValue = "200")
        private Byte badTiny;
        @Column(type = SqlType.BIGINT, defaultValue = "9223372036854775808")
        private Long badBig;
        @Column(type = SqlType.SMALLINT, defaultValue = "abc")
        private Short badShort;
    }

    @Test
    void defaultLiteralIntegerValidation() {
        TestPipeline pipeline = TestPipeline.run(DefaultLiteralIntegers.class);
        assertTrue(pipeline.hasErrorContaining("超出 TINYINT 范围"));
        assertTrue(pipeline.hasErrorContaining("超出 BIGINT 范围"));
        assertTrue(pipeline.hasErrorContaining("不是合法的 SMALLINT 整数字面量"));
        assertFalse(pipeline.joinedErrors().contains("okInt"));
        assertEquals("12", pipeline.tables.get(0).getColumnByFieldName("okInt").getDefaultValue());
    }

    @Table
    static class DefaultLiteralOthers {
        @Column(primaryKey = true)
        private Long id;
        @Column(type = SqlType.DECIMAL, precision = 10, scale = 2, defaultValue = "12345678.99")
        private BigDecimal okDecimal;
        @Column(type = SqlType.DECIMAL, precision = 10, scale = 2, defaultValue = "1.234")
        private BigDecimal badScale;
        @Column(type = SqlType.DECIMAL, precision = 10, scale = 2, defaultValue = "123456789.00")
        private BigDecimal badDigits;
        @Column(type = SqlType.BOOLEAN, defaultValue = "TRUE")
        private Boolean okBool;
        @Column(type = SqlType.BOOLEAN, defaultValue = "yes")
        private Boolean badBool;
        @Column(type = SqlType.VARCHAR, length = 4, defaultValue = "中文中文")
        private String okString;
        @Column(type = SqlType.VARCHAR, length = 4, defaultValue = "abcde")
        private String badString;
        @Column(type = SqlType.JSON, defaultValue = "{\"a\":[1,true,null]}")
        private String okJson;
        @Column(type = SqlType.JSON, defaultValue = "{a:1}")
        private String badJson;
    }

    @Test
    void defaultLiteralDecimalBooleanStringJsonValidation() {
        TestPipeline pipeline = TestPipeline.run(DefaultLiteralOthers.class);
        assertTrue(pipeline.hasErrorContaining("小数位 3 超过 DECIMAL(10,2)"));
        assertTrue(pipeline.hasErrorContaining("整数位 9 超过 DECIMAL(10,2)"));
        assertTrue(pipeline.hasErrorContaining("布尔默认值必须是 true、false、1 或 0"));
        assertTrue(pipeline.hasErrorContaining("默认值长度 5 超过 VARCHAR(4)"));
        assertTrue(pipeline.hasErrorContaining("JSON 默认值不是合法 JSON"));
        assertFalse(pipeline.joinedErrors().contains("okDecimal"), pipeline.joinedErrors());
        assertFalse(pipeline.joinedErrors().contains("okBool"));
        assertFalse(pipeline.joinedErrors().contains("okString"));
        assertFalse(pipeline.joinedErrors().contains("okJson"));
    }

    @Table
    static class DefaultLiteralDates {
        @Column(primaryKey = true)
        private Long id;
        @Column(defaultValue = "2026-01-01")
        private LocalDate okDate;
        @Column(defaultValue = "2026-02-30")
        private LocalDate badDate;
        @Column(defaultValue = "23:59:59")
        private LocalTime okTime;
        @Column(defaultValue = "24:00:00")
        private LocalTime badTime;
        @Column(defaultValue = "2026-01-01 10:00:00")
        private LocalDateTime okDateTime;
        @Column(defaultValue = "2026-01-01T10:00:00")
        private LocalDateTime okIso;
        @Column(defaultValue = "2026/01/01 10:00:00")
        private LocalDateTime badDateTime;
    }

    @Test
    void defaultLiteralDateTimeValidation() {
        TestPipeline pipeline = TestPipeline.run(DefaultLiteralDates.class);
        assertTrue(pipeline.hasErrorContaining("不是合法日期"));
        assertTrue(pipeline.hasErrorContaining("不是合法时间"));
        assertTrue(pipeline.hasErrorContaining("日期时间默认值格式必须为"));
        assertFalse(pipeline.joinedErrors().contains("okDate"), pipeline.joinedErrors());
        assertFalse(pipeline.joinedErrors().contains("okTime"));
        assertFalse(pipeline.joinedErrors().contains("okDateTime"));
        assertFalse(pipeline.joinedErrors().contains("okIso"));
    }

    @Table
    static class EnumDefaultEntity {
        @Column(primaryKey = true)
        private Long id;
        @Column(defaultValue = "ACTIVE")
        private Status okStatus;
        @Column(defaultValue = "active")
        private Status badStatus;
    }

    @Test
    void enumDefaultLiteralMustBeConstantName() {
        TestPipeline pipeline = TestPipeline.run(EnumDefaultEntity.class);
        assertTrue(pipeline.hasErrorContaining("枚举字段默认值必须是枚举常量名"));
        assertTrue(pipeline.hasErrorContaining("ACTIVE"));
        assertFalse(pipeline.joinedErrors().contains("okStatus"), pipeline.joinedErrors());
    }

    @Table
    static class DefaultConflictEntity {
        @Column(primaryKey = true)
        private Long id;
        @Column(defaultValue = "1", defaultValueExpression = DefaultExpression.CURRENT_TIMESTAMP)
        private Integer both;
    }

    @Test
    void defaultValueAndExpressionAreMutuallyExclusive() {
        TestPipeline pipeline = TestPipeline.run(DefaultConflictEntity.class);
        assertTrue(pipeline.hasErrorContaining("互斥"));
        assertTrue(pipeline.hasErrorContaining("defaultValueExpression"));
    }

    @Table
    static class ExpressionEntity {
        @Column(primaryKey = true)
        private Long id;
        @Column(defaultValueExpression = DefaultExpression.CURRENT_TIMESTAMP)
        private String badTimestamp;
        @Column(defaultValueExpression = DefaultExpression.CURRENT_DATE)
        private LocalDate okDate;
        @Column(defaultValueExpression = DefaultExpression.CURRENT_TIME)
        private LocalDate badTime;
        @Column(defaultValueExpression = DefaultExpression.CURRENT_TIMESTAMP)
        private java.sql.Timestamp okTimestamp;
    }

    @Test
    void defaultExpressionMustMatchColumnType() {
        TestPipeline pipeline = TestPipeline.run(ExpressionEntity.class);
        assertTrue(pipeline.hasErrorContaining("CURRENT_TIMESTAMP 仅支持 DATETIME/TIMESTAMP"));
        assertTrue(pipeline.hasErrorContaining("CURRENT_TIME 仅支持 TIME"));
        assertFalse(pipeline.joinedErrors().contains("okDate"), pipeline.joinedErrors());
        assertFalse(pipeline.joinedErrors().contains("okTimestamp"));
    }

    @Table(name = "gen_entity")
    static class GeneratedEntity {
        @Column(primaryKey = true, autoIncrement = true)
        private Long id;
        @Column(length = 64, nullable = false)
        private String name;
        @Column(type = SqlType.INT, nullable = false, defaultValue = "1")
        private Integer deleted;
        @Column(length = 64, generatedExpression = "if(deleted = 1, name, null)")
        private String activeName;
        @Column(type = SqlType.DATETIME, nullable = false, fractionalSeconds = 3)
        private LocalDateTime createdAt;
    }

    @Test
    void readsGeneratedColumnAndFractionalSeconds() {
        TestPipeline pipeline = TestPipeline.run(GeneratedEntity.class);
        assertTrue(pipeline.errors.isEmpty(), pipeline.joinedErrors());
        ColumnModel activeName = pipeline.tables.get(0).getColumnByFieldName("activeName");
        assertTrue(activeName.isGenerated());
        assertEquals("if(deleted = 1, name, null)", activeName.getGeneratedExpression());
        assertTrue(activeName.isStored());
        assertEquals(64, activeName.getLength());
        assertEquals("if(deleted = 1, name, null)", activeName.getGeneratedExpression());
        ColumnModel createdAt = pipeline.tables.get(0).getColumnByFieldName("createdAt");
        assertEquals(3, createdAt.getFractionalSeconds());
    }

    @Table(name = "bad_gen")
    static class BadGeneratedEntity {
        @Column(primaryKey = true)
        private Long id;
        @Column(length = 10, generatedExpression = "x", defaultValue = "1")
        private String withDefault;
        @Column(length = 10, generatedExpression = "x", autoIncrement = true)
        private String withAutoIncrement;
        @Column(length = 10, generatedExpression = "x;drop table t")
        private String withSemicolon;
        @Column(length = 10, fractionalSeconds = 3)
        private String badTemporalType;
        @Column(type = SqlType.DATETIME, fractionalSeconds = 7)
        private LocalDateTime badFraction;
        @Column(type = SqlType.DATETIME, fractionalSeconds = 3)
        private LocalDateTime okTime;
        @Column(length = 10, generatedExpression = "x", stored = false)
        private String virtualOk;
    }

    @Test
    void rejectsInvalidGeneratedColumnAndFractionalSeconds() {
        TestPipeline pipeline = TestPipeline.run(BadGeneratedEntity.class);
        assertTrue(pipeline.hasErrorContaining("生成列（generatedExpression 非空）不能同时设置默认值"));
        assertTrue(pipeline.hasErrorContaining("生成列不能自增"));
        assertTrue(pipeline.hasErrorContaining("generatedExpression 不能包含分号"));
        assertTrue(pipeline.hasErrorContaining("fractionalSeconds 仅支持 DATETIME/TIMESTAMP/TIME"));
        assertTrue(pipeline.hasErrorContaining("fractionalSeconds 必须在 0..6"));
        assertFalse(pipeline.joinedErrors().contains("okTime"), pipeline.joinedErrors());
        assertFalse(pipeline.joinedErrors().contains("virtualOk"), pipeline.joinedErrors());
        ColumnModel virtualOk = pipeline.tables.get(0).getColumnByFieldName("virtualOk");
        assertTrue(virtualOk.isGenerated());
        assertFalse(virtualOk.isStored());
    }
}
