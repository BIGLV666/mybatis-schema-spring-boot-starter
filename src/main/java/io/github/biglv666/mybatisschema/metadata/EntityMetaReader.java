package io.github.biglv666.mybatisschema.metadata;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.ForeignKey;
import io.github.biglv666.mybatisschema.annotation.Index;
import io.github.biglv666.mybatisschema.annotation.TableIndex;
import io.github.biglv666.mybatisschema.annotation.Transient;
import io.github.biglv666.mybatisschema.annotation.Unique;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 实体元模型读取器：读取自定义注解并兼容 JPA 注解，完成类型推断、属性校验与默认值校验。
 * <p>所有错误收集为中文消息，不在第一个错误处中断；字段按父类在前、声明顺序处理。</p>
 */
public class EntityMetaReader {

    private static final Set<SqlType> INTEGER_TYPES = Set.of(
            SqlType.TINYINT, SqlType.SMALLINT, SqlType.INT, SqlType.BIGINT);

    private final boolean requirePrimaryKey;

    /**
     * @param requirePrimaryKey 是否要求每张表至少有一个主键列
     */
    public EntityMetaReader(boolean requirePrimaryKey) {
        this.requirePrimaryKey = requirePrimaryKey;
    }

    /**
     * 读取并构建受管实体元模型。
     *
     * @param scannedClasses 扫描到的类（未标注受管注解的类会被跳过）
     * @return 表模型与读取阶段错误
     */
    public ModelBuildResult read(List<Class<?>> scannedClasses) {
        List<TableModel> tables = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (Class<?> clazz : sortedDistinct(scannedClasses)) {
            if (!isManagedEntity(clazz)) {
                continue;
            }
            TableModel table = readEntity(clazz, errors);
            if (table != null) {
                tables.add(table);
            }
        }
        return new ModelBuildResult(tables, errors);
    }

    private List<Class<?>> sortedDistinct(List<Class<?>> classes) {
        if (classes == null || classes.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, Class<?>> byName = new LinkedHashMap<>();
        for (Class<?> clazz : classes) {
            if (clazz != null) {
                byName.putIfAbsent(clazz.getName(), clazz);
            }
        }
        List<Class<?>> ordered = new ArrayList<>(byName.values());
        ordered.sort(Comparator.comparing(Class::getName));
        return ordered;
    }

    private boolean isManagedEntity(Class<?> clazz) {
        return clazz.getAnnotation(io.github.biglv666.mybatisschema.annotation.Table.class) != null
                || !JpaSupport.findAll(clazz, JpaSupport.ENTITY).isEmpty()
                || !JpaSupport.findAll(clazz, JpaSupport.TABLE).isEmpty();
    }

    private TableModel readEntity(Class<?> clazz, List<String> errors) {
        String prefix = "[模型校验失败] 实体 " + clazz.getName() + " ";
        String invalidKind = invalidKind(clazz);
        if (invalidKind != null) {
            errors.add(prefix + "标注为受管实体，但受管实体不能是" + invalidKind
                    + "；请改为普通类，或移除 @Table/@Entity 注解");
            return null;
        }
        io.github.biglv666.mybatisschema.annotation.Table customTable =
                clazz.getAnnotation(io.github.biglv666.mybatisschema.annotation.Table.class);
        List<Annotation> jpaTables = JpaSupport.findAll(clazz, JpaSupport.TABLE);
        String tableName = resolveTableName(clazz, customTable, jpaTables, prefix, errors);

        List<FieldMapping> mappings = new ArrayList<>();
        List<String> invalidFieldNames = new ArrayList<>();
        readFields(clazz, tableName, prefix, errors, mappings, invalidFieldNames);

        List<ColumnModel> columns = new ArrayList<>();
        for (FieldMapping mapping : mappings) {
            columns.add(mapping.column);
        }
        if (requirePrimaryKey) {
            boolean hasPrimaryKey = false;
            for (ColumnModel column : columns) {
                if (column.isPrimaryKey()) {
                    hasPrimaryKey = true;
                    break;
                }
            }
            if (!hasPrimaryKey) {
                errors.add(prefix + "表 " + tableName + " 没有主键列（mybatis.schema.require-primary-key=true）"
                        + "；请为字段添加 @Column(primaryKey = true) 或 JPA @Id，或关闭该配置");
            }
        }
        List<IndexModel> indexes = readFieldIndexes(tableName, mappings);
        readTableIndexes(clazz, tableName, columns, prefix, errors, indexes);
        readJpaUniqueConstraints(jpaTables, tableName, columns, prefix, errors, indexes);
        List<ForeignKeyModel> foreignKeys = readForeignKeys(mappings);

        String comment = customTable == null ? "" : customTable.comment();
        String engine = customTable == null ? "InnoDB" : customTable.engine();
        String charset = customTable == null ? "utf8mb4" : customTable.charset();
        String collate = customTable == null ? "" : customTable.collate();
        return new TableModel(clazz, tableName, comment, engine, charset, collate, columns, indexes, foreignKeys);
    }

    private String invalidKind(Class<?> clazz) {
        if (clazz.isAnnotation()) {
            return "注解类型";
        }
        if (clazz.isInterface()) {
            return "接口";
        }
        if (clazz.isEnum()) {
            return "枚举";
        }
        if (Modifier.isAbstract(clazz.getModifiers())) {
            return "抽象类";
        }
        return null;
    }

    private String resolveTableName(Class<?> clazz, io.github.biglv666.mybatisschema.annotation.Table customTable,
                                    List<Annotation> jpaTables, String prefix, List<String> errors) {
        List<String> values = new ArrayList<>();
        List<String> sources = new ArrayList<>();
        if (customTable != null && !customTable.name().isEmpty()) {
            values.add(customTable.name());
            sources.add("自定义 @Table(name)");
        }
        for (Annotation jpaTable : jpaTables) {
            String name = JpaSupport.stringAttr(jpaTable, "name", "");
            if (!name.isEmpty()) {
                values.add(name);
                sources.add(JpaSupport.boundsName(jpaTable, "name"));
            }
        }
        if (values.isEmpty()) {
            return NamingStrategies.toSnakeCase(clazz.getSimpleName());
        }
        String chosen = values.get(0);
        Set<String> distinct = new LinkedHashSet<>(values);
        if (distinct.size() > 1) {
            StringBuilder detail = new StringBuilder();
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) {
                    detail.append("、");
                }
                detail.append(sources.get(i)).append("='").append(values.get(i)).append("'");
            }
            errors.add(prefix + "表名配置冲突：" + detail
                    + "；自定义注解与 JPA 显式表名不一致，请统一两处写法或只保留一处");
        }
        return chosen;
    }

    private void readFields(Class<?> entityClazz, String tableName, String prefix, List<String> errors,
                            List<FieldMapping> mappings, List<String> invalidFieldNames) {
        List<Class<?>> hierarchy = new ArrayList<>();
        Class<?> current = entityClazz;
        while (current != null && current != Object.class) {
            hierarchy.add(current);
            current = current.getSuperclass();
        }
        Collections.reverse(hierarchy);
        Map<String, Class<?>> seenFieldNames = new LinkedHashMap<>();
        List<Field> fields = new ArrayList<>();
        for (Class<?> declaring : hierarchy) {
            for (Field field : declaring.getDeclaredFields()) {
                if (field.isSynthetic()) {
                    continue;
                }
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Class<?> previous = seenFieldNames.putIfAbsent(field.getName(), declaring);
                if (previous != null) {
                    errors.add(prefix + "字段 " + field.getName() + "：父子类同名字段冲突（父类 " + previous.getName()
                            + "，子类 " + declaring.getName() + "）；字段隐藏会导致映射歧义，请重命名子类字段");
                    continue;
                }
                fields.add(field);
            }
        }
        for (Field field : fields) {
            if (isIgnored(field)) {
                continue;
            }
            Column customColumn = field.getAnnotation(Column.class);
            List<Annotation> jpaColumns = JpaSupport.findAll(field, JpaSupport.COLUMN);
            List<Annotation> jpaIds = JpaSupport.findAll(field, JpaSupport.ID);
            if (customColumn == null && jpaColumns.isEmpty() && jpaIds.isEmpty()) {
                errors.add(prefix + "字段 " + field.getName()
                        + "：非 static/transient 字段未标注 @Column（自定义或 JPA）或 @Transient，无法确定是否映射列；"
                        + "请补充 @Column 或 @Transient");
                continue;
            }
            ColumnAttributes attributes = readColumnAttributes(clazzName(entityClazz), field, customColumn,
                    jpaColumns, prefix, errors);
            ResolvedType resolvedType = resolveType(field, attributes, prefix, errors);
            if (resolvedType == null) {
                invalidFieldNames.add(field.getName());
                continue;
            }
            String columnName = attributes.explicitColumnName;
            if (columnName == null || columnName.isEmpty()) {
                columnName = NamingStrategies.toSnakeCase(field.getName());
            }
            boolean nullable = attributes.primaryKey ? false : attributes.nullable;

            boolean hasLiteral = attributes.defaultValue != null && !attributes.defaultValue.isEmpty();
            boolean hasExpression = attributes.defaultValueExpression != null
                    && attributes.defaultValueExpression != DefaultExpression.NONE;
            String generatedExpression = attributes.generatedExpression == null
                    ? "" : attributes.generatedExpression.trim();
            boolean generated = !generatedExpression.isEmpty();
            if (generated && generatedExpression.contains(";")) {
                errors.add(prefix + "字段 " + field.getName() + "（@Column）：generatedExpression 不能包含分号 ';'"
                        + "；请只填写生成列表达式本身（如 if(deleted = 1, name, null)）");
            }
            int fractionalSeconds = attributes.fractionalSeconds;
            if (fractionalSeconds != 0) {
                boolean temporal = resolvedType.sqlType == SqlType.DATETIME
                        || resolvedType.sqlType == SqlType.TIMESTAMP
                        || resolvedType.sqlType == SqlType.TIME;
                if (!temporal) {
                    errors.add(prefix + "字段 " + field.getName() + "（@Column）：fractionalSeconds 仅支持 "
                            + "DATETIME/TIMESTAMP/TIME 列，当前列为 " + resolvedType.sqlType);
                } else if (fractionalSeconds < 0 || fractionalSeconds > 6) {
                    errors.add(prefix + "字段 " + field.getName()
                            + "（@Column）：fractionalSeconds 必须在 0..6，当前为 " + fractionalSeconds);
                }
            }
            if (hasLiteral && hasExpression) {
                errors.add(prefix + "字段 " + field.getName() + "（@Column）：defaultValue（字面量 '"
                        + attributes.defaultValue + "'）与 defaultValueExpression（"
                        + attributes.defaultValueExpression + "）互斥；请只保留其中一种默认值配置");
            } else if (hasLiteral) {
                String reason = DefaultValueValidator.validateLiteral(attributes.defaultValue,
                        resolvedType.sqlType, resolvedType.length, resolvedType.precision, resolvedType.scale,
                        field.getType());
                if (reason != null) {
                    errors.add(prefix + "字段 " + field.getName() + "（@Column）：defaultValue '"
                            + attributes.defaultValue + "' 不符合列类型 " + describeType(resolvedType.sqlType,
                            resolvedType.length, resolvedType.precision, resolvedType.scale) + " 的要求：" + reason
                            + "；请修正默认值字面量");
                }
            } else if (hasExpression) {
                String incompatibility = expressionIncompatibility(attributes.defaultValueExpression, resolvedType.sqlType);
                if (incompatibility != null) {
                    errors.add(prefix + "字段 " + field.getName() + "（@Column）：" + incompatibility
                            + "；请改用匹配列类型的表达式或字面量");
                }
            }
            if (generated && (hasLiteral || hasExpression)) {
                errors.add(prefix + "字段 " + field.getName()
                        + "（@Column）：生成列（generatedExpression 非空）不能同时设置默认值"
                        + "（defaultValue/defaultValueExpression）；请移除默认值配置");
            }
            if (generated && attributes.primaryKey) {
                errors.add(prefix + "字段 " + field.getName()
                        + "（@Column）：生成列不能作为主键（primaryKey = true）；请移除 primaryKey 或 generatedExpression");
            }
            if (generated && attributes.autoIncrement) {
                errors.add(prefix + "字段 " + field.getName()
                        + "（@Column）：生成列不能自增（autoIncrement = true）；请移除 autoIncrement 或 generatedExpression");
            }

            ColumnModel column = new ColumnModel(field, field.getName(), columnName, field.getType(),
                    resolvedType.sqlType, resolvedType.length, resolvedType.precision, resolvedType.scale,
                    nullable, attributes.primaryKey, attributes.autoIncrement,
                    hasLiteral ? attributes.defaultValue : null,
                    hasExpression ? attributes.defaultValueExpression : DefaultExpression.NONE,
                    attributes.comment,
                    generated, generated ? generatedExpression : null, attributes.stored, fractionalSeconds);
            mappings.add(new FieldMapping(field, column, attributes));
        }
    }

    private String clazzName(Class<?> clazz) {
        return clazz == null ? "" : clazz.getName();
    }

    private boolean isIgnored(Field field) {
        int modifiers = field.getModifiers();
        if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers)) {
            return true;
        }
        if (field.getAnnotation(Transient.class) != null) {
            return true;
        }
        return !JpaSupport.findAll(field, JpaSupport.TRANSIENT).isEmpty();
    }

    private ColumnAttributes readColumnAttributes(String entityName, Field field, Column custom,
                                                  List<Annotation> jpaColumns, String prefix,
                                                  List<String> errors) {
        ColumnAttributes attributes = new ColumnAttributes();
        List<String> nameValues = new ArrayList<>();
        List<String> nameSources = new ArrayList<>();
        if (custom != null) {
            attributes.declaredType = custom.type() == null ? SqlType.AUTO : custom.type();
            attributes.comment = custom.comment();
            attributes.nullable = custom.nullable();
            attributes.primaryKey = custom.primaryKey();
            attributes.autoIncrement = custom.autoIncrement();
            attributes.defaultValue = custom.defaultValue();
            attributes.defaultValueExpression = custom.defaultValueExpression() == null
                    ? DefaultExpression.NONE : custom.defaultValueExpression();
            attributes.generatedExpression = custom.generatedExpression();
            attributes.stored = custom.stored();
            attributes.fractionalSeconds = custom.fractionalSeconds();
            if (!custom.name().isEmpty()) {
                nameValues.add(custom.name());
                nameSources.add("自定义 @Column(name)");
            }
            if (custom.length() != 0) {
                attributes.lengthValues.add(custom.length());
                attributes.lengthSources.add("自定义 @Column(length)");
            }
            if (custom.precision() != 0) {
                attributes.precisionValues.add(custom.precision());
                attributes.precisionSources.add("自定义 @Column(precision)");
            }
            if (custom.scale() != 0) {
                attributes.scaleValues.add(custom.scale());
                attributes.scaleSources.add("自定义 @Column(scale)");
            }
        } else {
            attributes.defaultValue = "";
            attributes.defaultValueExpression = DefaultExpression.NONE;
            attributes.generatedExpression = "";
            attributes.stored = true;
            attributes.fractionalSeconds = 0;
        }
        for (Annotation jpaColumn : jpaColumns) {
            String jpaName = JpaSupport.stringAttr(jpaColumn, "name", "");
            if (!jpaName.isEmpty()) {
                nameValues.add(jpaName);
                nameSources.add(JpaSupport.boundsName(jpaColumn, "name"));
            }
            if (!JpaSupport.booleanAttr(jpaColumn, "nullable", true)) {
                attributes.nullable = false;
            }
            int length = JpaSupport.intAttr(jpaColumn, "length", 255);
            if (length != 255) {
                attributes.lengthValues.add(length);
                attributes.lengthSources.add(JpaSupport.boundsName(jpaColumn, "length"));
            }
            int precision = JpaSupport.intAttr(jpaColumn, "precision", 0);
            if (precision != 0) {
                attributes.precisionValues.add(precision);
                attributes.precisionSources.add(JpaSupport.boundsName(jpaColumn, "precision"));
            }
            int scale = JpaSupport.intAttr(jpaColumn, "scale", 0);
            if (scale != 0) {
                attributes.scaleValues.add(scale);
                attributes.scaleSources.add(JpaSupport.boundsName(jpaColumn, "scale"));
            }
            if (JpaSupport.booleanAttr(jpaColumn, "unique", false)) {
                attributes.jpaUnique = true;
            }
        }
        if (!JpaSupport.findAll(field, JpaSupport.ID).isEmpty()) {
            attributes.primaryKey = true;
        }
        for (Annotation generated : JpaSupport.findAll(field, JpaSupport.GENERATED_VALUE)) {
            Object strategyValue = JpaSupport.attribute(generated, "strategy");
            String strategy = strategyValue instanceof Enum<?>
                    ? ((Enum<?>) strategyValue).name() : String.valueOf(strategyValue);
            if ("IDENTITY".equals(strategy)) {
                attributes.autoIncrement = true;
            } else {
                errors.add(prefix + "字段 " + field.getName() + "："
                        + JpaSupport.boundsName(generated, "strategy") + " = " + strategy
                        + " 不支持；JPA 主键仅支持 GenerationType.IDENTITY，请显式改为 IDENTITY 或移除 @GeneratedValue");
            }
        }
        attributes.explicitColumnName = chooseConsistent(nameValues, nameSources, field.getName(),
                "显式列名", prefix, errors);
        attributes.rawLength = chooseConsistentInt(attributes.lengthValues, attributes.lengthSources,
                field.getName(), "length", prefix, errors);
        attributes.lengthExplicit = !attributes.lengthValues.isEmpty();
        attributes.rawPrecision = chooseConsistentInt(attributes.precisionValues, attributes.precisionSources,
                field.getName(), "precision", prefix, errors);
        attributes.precisionExplicit = !attributes.precisionValues.isEmpty();
        attributes.rawScale = chooseConsistentInt(attributes.scaleValues, attributes.scaleSources,
                field.getName(), "scale", prefix, errors);
        attributes.scaleExplicit = !attributes.scaleValues.isEmpty();
        return attributes;
    }

    private String chooseConsistent(List<String> values, List<String> sources, String fieldName, String label,
                                    String prefix, List<String> errors) {
        if (values.isEmpty()) {
            return "";
        }
        String first = values.get(0);
        Set<String> distinct = new LinkedHashSet<>(values);
        if (distinct.size() > 1) {
            StringBuilder detail = new StringBuilder();
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) {
                    detail.append("、");
                }
                detail.append(sources.get(i)).append("='").append(values.get(i)).append("'");
            }
            errors.add(prefix + "字段 " + fieldName + "：自定义注解与 JPA 注解的" + label + "冲突（" + detail
                    + "）；两处显式配置不一致，请统一写法或只保留一处");
        }
        return first;
    }

    private int chooseConsistentInt(List<Integer> values, List<String> sources, String fieldName, String label,
                                    String prefix, List<String> errors) {
        if (values.isEmpty()) {
            return 0;
        }
        int first = values.get(0);
        boolean distinct = false;
        for (Integer value : values) {
            if (value != first) {
                distinct = true;
                break;
            }
        }
        if (distinct) {
            StringBuilder detail = new StringBuilder();
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) {
                    detail.append("、");
                }
                detail.append(sources.get(i)).append("=").append(values.get(i));
            }
            errors.add(prefix + "字段 " + fieldName + "：自定义注解与 JPA 注解的" + label + "冲突（" + detail
                    + "）；两处显式配置不一致，请统一写法或只保留一处");
        }
        return first;
    }

    private SqlType inferSqlType(Class<?> javaType) {
        if (javaType == null) {
            return null;
        }
        if (javaType == Byte.class || javaType == byte.class) {
            return SqlType.TINYINT;
        }
        if (javaType == Short.class || javaType == short.class) {
            return SqlType.SMALLINT;
        }
        if (javaType == Integer.class || javaType == int.class) {
            return SqlType.INT;
        }
        if (javaType == Long.class || javaType == long.class) {
            return SqlType.BIGINT;
        }
        if (javaType == Boolean.class || javaType == boolean.class) {
            return SqlType.BOOLEAN;
        }
        if (javaType == Float.class || javaType == float.class) {
            return SqlType.FLOAT;
        }
        if (javaType == Double.class || javaType == double.class) {
            return SqlType.DOUBLE;
        }
        if (javaType == java.math.BigDecimal.class) {
            return SqlType.DECIMAL;
        }
        if (javaType == String.class) {
            return SqlType.VARCHAR;
        }
        if (javaType.isEnum()) {
            return SqlType.VARCHAR;
        }
        if (javaType == LocalDate.class || javaType == java.sql.Date.class) {
            return SqlType.DATE;
        }
        if (javaType == LocalTime.class || javaType == java.sql.Time.class) {
            return SqlType.TIME;
        }
        if (javaType == LocalDateTime.class || javaType == java.sql.Timestamp.class
                || javaType == java.util.Date.class || javaType == Instant.class
                || javaType == OffsetDateTime.class || javaType == ZonedDateTime.class) {
            return SqlType.DATETIME;
        }
        return null;
    }

    private ResolvedType resolveType(Field field, ColumnAttributes attributes, String prefix, List<String> errors) {
        SqlType sqlType = attributes.declaredType == null ? SqlType.AUTO : attributes.declaredType;
        if (sqlType == SqlType.AUTO) {
            Class<?> javaType = field.getType();
            if (javaType == byte[].class) {
                errors.add(prefix + "字段 " + field.getName()
                        + "：byte[] 使用 AUTO 无法推断；请显式指定 @Column(type = SqlType.VARBINARY, length = ...)，"
                        + "或改用 SqlType.BLOB（不允许 length），或标注 @Transient 忽略");
                return null;
            }
            sqlType = inferSqlType(javaType);
            if (sqlType == null) {
                errors.add(prefix + "字段 " + field.getName() + "：无法从 Java 类型 " + javaType.getName()
                        + " 推断 SqlType；请显式指定 @Column(type = ...)，或标注 @Transient 忽略该字段");
                return null;
            }
        }
        int length = 0;
        int precision = 0;
        int scale = 0;
        boolean lengthAllowed = sqlType == SqlType.CHAR || sqlType == SqlType.VARCHAR
                || sqlType == SqlType.BINARY || sqlType == SqlType.VARBINARY;
        if (attributes.lengthExplicit) {
            int rawLength = attributes.rawLength;
            if (!lengthAllowed) {
                errors.add(prefix + "字段 " + field.getName() + "：类型 " + sqlType
                        + " 不允许设置 length（当前 length = " + rawLength + "）；请移除 length 配置");
            } else if (rawLength <= 0) {
                errors.add(prefix + "字段 " + field.getName() + "：length 必须为正整数，当前为 " + rawLength);
            } else {
                switch (sqlType) {
                    case CHAR:
                        if (rawLength > 255) {
                            errors.add(prefix + "字段 " + field.getName() + "：CHAR 的 length 必须在 1..255，当前为 "
                                    + rawLength);
                        }
                        break;
                    case VARCHAR:
                        if (rawLength > 65535) {
                            errors.add(prefix + "字段 " + field.getName()
                                    + "：VARCHAR 的 length 必须在 1..65535，当前为 " + rawLength);
                        }
                        break;
                    case BINARY:
                        if (rawLength > 255) {
                            errors.add(prefix + "字段 " + field.getName()
                                    + "：BINARY 的 length 必须在 1..255，当前为 " + rawLength);
                        }
                        break;
                    case VARBINARY:
                        if (rawLength > 65535) {
                            errors.add(prefix + "字段 " + field.getName()
                                    + "：VARBINARY 的 length 必须在 1..65535，当前为 " + rawLength);
                        }
                        break;
                    default:
                        break;
                }
            }
            length = rawLength;
        } else {
            switch (sqlType) {
                case CHAR:
                    length = 1;
                    break;
                case VARCHAR:
                    length = 255;
                    break;
                case BINARY:
                    length = 1;
                    break;
                case VARBINARY:
                    errors.add(prefix + "字段 " + field.getName()
                            + "：VARBINARY 必须显式设置 length（1..65535）；请添加 @Column(length = ...)，"
                            + "或改用 SqlType.BLOB");
                    length = 0;
                    break;
                default:
                    length = 0;
                    break;
            }
        }
        if (sqlType == SqlType.DECIMAL) {
            boolean precisionExplicit = attributes.precisionExplicit;
            boolean scaleExplicit = attributes.scaleExplicit;
            int rawPrecision = attributes.rawPrecision;
            int rawScale = attributes.rawScale;
            precision = precisionExplicit ? rawPrecision : 10;
            if (precisionExplicit) {
                if (rawPrecision < 1 || rawPrecision > 65) {
                    errors.add(prefix + "字段 " + field.getName()
                            + "：DECIMAL 的 precision 必须在 1..65，当前为 " + rawPrecision);
                }
                scale = scaleExplicit ? rawScale : 0;
            } else {
                scale = scaleExplicit ? rawScale : 2;
            }
            if (scaleExplicit && (rawScale < 0 || rawScale > 30)) {
                errors.add(prefix + "字段 " + field.getName()
                        + "：DECIMAL 的 scale 必须在 0..30，当前为 " + rawScale);
            }
            boolean precisionInRange = precision >= 1 && precision <= 65;
            boolean scaleInRange = scale >= 0 && scale <= 30;
            if (precisionInRange && scaleInRange && scale > precision) {
                errors.add(prefix + "字段 " + field.getName() + "：DECIMAL 的 scale（" + scale
                        + "）不能大于 precision（" + precision + "）");
            }
        } else if (attributes.precisionExplicit || attributes.scaleExplicit) {
            errors.add(prefix + "字段 " + field.getName() + "：类型 " + sqlType
                    + " 不允许设置 precision/scale；仅 DECIMAL 支持该属性");
            precision = 0;
            scale = 0;
        }
        return new ResolvedType(sqlType, length, precision, scale);
    }

    private String expressionIncompatibility(DefaultExpression expression, SqlType sqlType) {
        switch (expression) {
            case CURRENT_TIMESTAMP:
                if (sqlType != SqlType.DATETIME && sqlType != SqlType.TIMESTAMP) {
                    return "默认值表达式 CURRENT_TIMESTAMP 仅支持 DATETIME/TIMESTAMP 列，当前列为 " + sqlType;
                }
                return null;
            case CURRENT_DATE:
                if (sqlType != SqlType.DATE) {
                    return "默认值表达式 CURRENT_DATE 仅支持 DATE 列，当前列为 " + sqlType;
                }
                return null;
            case CURRENT_TIME:
                if (sqlType != SqlType.TIME) {
                    return "默认值表达式 CURRENT_TIME 仅支持 TIME 列，当前列为 " + sqlType;
                }
                return null;
            default:
                return null;
        }
    }

    private String describeType(SqlType sqlType, int length, int precision, int scale) {
        switch (sqlType) {
            case CHAR:
            case VARCHAR:
            case BINARY:
            case VARBINARY:
                return sqlType + "(" + length + ")";
            case DECIMAL:
                return sqlType + "(" + precision + "," + scale + ")";
            default:
                return sqlType.name();
        }
    }

    private List<IndexModel> readFieldIndexes(String tableName, List<FieldMapping> mappings) {
        List<IndexModel> indexes = new ArrayList<>();
        for (FieldMapping mapping : mappings) {
            ColumnModel column = mapping.column;
            Index index = mapping.field.getAnnotation(Index.class);
            if (index != null) {
                String explicit = index.name();
                String name = explicit.isEmpty()
                        ? autoIndexName(false, tableName, List.of(column)) : explicit;
                String source = "字段 " + mapping.field.getName() + " 的 @Index"
                        + (explicit.isEmpty() ? "" : "(name = \"" + explicit + "\")");
                indexes.add(new IndexModel(name, List.of(column), false, source));
            }
            Unique unique = mapping.field.getAnnotation(Unique.class);
            if (unique != null) {
                String explicit = unique.name();
                String name = explicit.isEmpty()
                        ? autoIndexName(true, tableName, List.of(column)) : explicit;
                String source = "字段 " + mapping.field.getName() + " 的 @Unique"
                        + (explicit.isEmpty() ? "" : "(name = \"" + explicit + "\")");
                indexes.add(new IndexModel(name, List.of(column), true, source));
            }
            if (mapping.attributes.jpaUnique) {
                String name = autoIndexName(true, tableName, List.of(column));
                indexes.add(new IndexModel(name, List.of(column), true,
                        "字段 " + mapping.field.getName() + " 的 JPA @Column(unique = true)"));
            }
        }
        return indexes;
    }

    private void readTableIndexes(Class<?> clazz, String tableName, List<ColumnModel> columns, String prefix,
                                  List<String> errors, List<IndexModel> indexes) {
        TableIndex[] tableIndexes = clazz.getAnnotationsByType(TableIndex.class);
        for (TableIndex tableIndex : tableIndexes) {
            String[] rawColumns = tableIndex.columns();
            String usage = "@TableIndex(columns = " + formatColumns(rawColumns)
                    + (tableIndex.unique() ? ", unique = true" : "") + ")";
            if (rawColumns == null || rawColumns.length == 0) {
                errors.add(prefix + usage + "：columns 不能为空，请至少指定一个字段名或列名");
                continue;
            }
            List<ColumnModel> resolved = new ArrayList<>();
            Map<String, String> seenNormalized = new LinkedHashMap<>();
            boolean valid = true;
            for (String raw : rawColumns) {
                if (raw == null || raw.trim().isEmpty()) {
                    errors.add(prefix + usage + "：columns 中存在空白的列引用，请填写字段名或列名");
                    valid = false;
                    continue;
                }
                ColumnModel column = ReferenceResolver.resolveOrReport(columns, raw, prefix, usage, errors);
                if (column == null) {
                    valid = false;
                    continue;
                }
                String normalized = NamingStrategies.normalizeReference(column.getColumnName());
                String previousRaw = seenNormalized.putIfAbsent(normalized, raw);
                if (previousRaw != null) {
                    errors.add(prefix + usage + "：列引用 '" + raw + "' 与 '" + previousRaw
                            + "' 归一化后均为列 '" + column.getColumnName()
                            + "'，属于重复列（候选：" + candidateText(columns) + "）；请删除重复项");
                    valid = false;
                    continue;
                }
                resolved.add(column);
            }
            if (!valid) {
                continue;
            }
            String explicit = tableIndex.name();
            String name = explicit.isEmpty()
                    ? autoIndexName(tableIndex.unique(), tableName, resolved) : explicit;
            String source = usage.substring(0, usage.length() - 1)
                    + (explicit.isEmpty() ? "" : ", name = \"" + explicit + "\"") + ")";
            indexes.add(new IndexModel(name, resolved, tableIndex.unique(), source));
        }
    }

    private void readJpaUniqueConstraints(List<Annotation> jpaTables, String tableName, List<ColumnModel> columns,
                                          String prefix, List<String> errors, List<IndexModel> indexes) {
        for (Annotation jpaTable : jpaTables) {
            Annotation[] constraints = JpaSupport.annotationArrayAttr(jpaTable, "uniqueConstraints");
            for (Annotation constraint : constraints) {
                String[] columnNames = JpaSupport.stringArrayAttr(constraint, "columnNames");
                String constraintName = JpaSupport.stringAttr(constraint, "name", "");
                String usage = "JPA @Table(uniqueConstraints = @UniqueConstraint(columnNames = "
                        + formatColumns(columnNames)
                        + (constraintName.isEmpty() ? "" : ", name = \"" + constraintName + "\"") + "))";
                if (columnNames.length == 0) {
                    errors.add(prefix + usage + "：columnNames 不能为空，请填写列名或字段名");
                    continue;
                }
                if (columnNames.length > 1) {
                    errors.add(prefix + usage + "：不支持复合唯一约束（声明了 " + columnNames.length
                            + " 列）；请改用自定义 @TableIndex(columns = {...}, unique = true)");
                    continue;
                }
                ColumnModel column = ReferenceResolver.resolveOrReport(columns, columnNames[0], prefix, usage, errors);
                if (column == null) {
                    continue;
                }
                String name = constraintName.isEmpty()
                        ? autoIndexName(true, tableName, List.of(column)) : constraintName;
                indexes.add(new IndexModel(name, List.of(column), true, usage));
            }
        }
    }


    private String candidateText(List<ColumnModel> columns) {
        if (columns == null || columns.isEmpty()) {
            return "无";
        }
        List<String> parts = new ArrayList<>();
        for (ColumnModel column : columns) {
            parts.add(ReferenceResolver.describe(column));
        }
        return String.join("，", parts);
    }

    private String formatColumns(String[] columns) {
        if (columns == null || columns.length == 0) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < columns.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('"').append(columns[i] == null ? "" : columns[i]).append('"');
        }
        return sb.append('}').toString();
    }

    private String autoIndexName(boolean unique, String tableName, List<ColumnModel> columns) {
        StringBuilder sb = new StringBuilder(unique ? "uk_" : "idx_");
        sb.append(NamingStrategies.toSnakeCase(tableName));
        for (ColumnModel column : columns) {
            sb.append('_').append(NamingStrategies.toSnakeCase(column.getColumnName()));
        }
        return sb.toString();
    }

    private List<ForeignKeyModel> readForeignKeys(List<FieldMapping> mappings) {
        List<ForeignKeyModel> foreignKeys = new ArrayList<>();
        for (FieldMapping mapping : mappings) {
            ForeignKey[] annotations = mapping.field.getAnnotationsByType(ForeignKey.class);
            for (ForeignKey foreignKey : annotations) {
                foreignKeys.add(new ForeignKeyModel(mapping.column, mapping.field.getName(),
                        foreignKey.target(), foreignKey.targetField(), foreignKey.onDelete(),
                        foreignKey.onUpdate(), foreignKey.name()));
            }
        }
        return foreignKeys;
    }

    private static final class FieldMapping {
        private final Field field;
        private final ColumnModel column;
        private final ColumnAttributes attributes;

        private FieldMapping(Field field, ColumnModel column, ColumnAttributes attributes) {
            this.field = field;
            this.column = column;
            this.attributes = attributes;
        }
    }

    private static final class ColumnAttributes {
        private String explicitColumnName = "";
        private String comment = "";
        private boolean nullable = true;
        private boolean primaryKey = false;
        private boolean autoIncrement = false;
        private boolean jpaUnique = false;
        private int rawLength = 0;
        private boolean lengthExplicit = false;
        private int rawPrecision = 0;
        private boolean precisionExplicit = false;
        private int rawScale = 0;
        private boolean scaleExplicit = false;
        private String defaultValue = "";
        private DefaultExpression defaultValueExpression = DefaultExpression.NONE;
        private String generatedExpression = "";
        private boolean stored = true;
        private int fractionalSeconds = 0;
        private final List<Integer> lengthValues = new ArrayList<>();
        private final List<String> lengthSources = new ArrayList<>();
        private final List<Integer> precisionValues = new ArrayList<>();
        private final List<String> precisionSources = new ArrayList<>();
        private final List<Integer> scaleValues = new ArrayList<>();
        private final List<String> scaleSources = new ArrayList<>();
        private SqlType declaredType = SqlType.AUTO;
    }

    private static final class ResolvedType {
        private final SqlType sqlType;
        private final int length;
        private final int precision;
        private final int scale;

        private ResolvedType(SqlType sqlType, int length, int precision, int scale) {
            this.sqlType = sqlType;
            this.length = length;
            this.precision = precision;
            this.scale = scale;
        }
    }
}
