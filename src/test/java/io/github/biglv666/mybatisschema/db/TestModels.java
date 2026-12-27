package io.github.biglv666.mybatisschema.db;

import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.ForeignKeyModel;
import io.github.biglv666.mybatisschema.metadata.IndexModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 测试用元模型构造工具，按实体元模型校验后的形态补齐默认属性。
 */
public final class TestModels {

    private TestModels() {
    }

    public static ColumnBuilder col(String name, SqlType type) {
        return new ColumnBuilder(name, type);
    }

    public static IndexModel index(String name, boolean unique, ColumnModel... columns) {
        return new IndexModel(name, Arrays.asList(columns), unique, "test");
    }

    public static ForeignKeyModel fk(String name,
                                     ColumnModel sourceColumn,
                                     TableModel targetTable,
                                     ColumnModel targetColumn,
                                     ReferentialAction onDelete,
                                     ReferentialAction onUpdate) {
        ForeignKeyModel fk = new ForeignKeyModel(sourceColumn, sourceColumn.getFieldName(),
                targetTable.getEntityClass(), targetColumn.getFieldName(),
                onDelete, onUpdate, name);
        fk.resolve(name, targetTable, targetColumn);
        return fk;
    }

    public static TableModel table(String name, String comment,
                                   List<ColumnModel> columns,
                                   List<IndexModel> indexes,
                                   List<ForeignKeyModel> foreignKeys) {
        return new TableModel(Object.class, name, comment, "InnoDB", "utf8mb4", "",
                columns, indexes, foreignKeys);
    }

    public static final class ColumnBuilder {
        private final String name;
        private final SqlType type;
        private int length;
        private int precision;
        private int scale;
        private boolean nullable = true;
        private boolean primaryKey;
        private boolean autoIncrement;
        private String defaultValue;
        private DefaultExpression defaultValueExpression = DefaultExpression.NONE;
        private String comment = "";
        private boolean generated;
        private String generatedExpression;
        private boolean stored = true;
        private int fractionalSeconds;

        private ColumnBuilder(String name, SqlType type) {
            this.name = name;
            this.type = type;
            switch (type) {
                case CHAR:
                case BINARY:
                    this.length = 1;
                    break;
                case VARCHAR:
                case VARBINARY:
                    this.length = 255;
                    break;
                case DECIMAL:
                    this.precision = 10;
                    this.scale = 2;
                    break;
                default:
                    break;
            }
        }

        public ColumnBuilder length(int value) {
            this.length = value;
            return this;
        }

        public ColumnBuilder precisionScale(int p, int s) {
            this.precision = p;
            this.scale = s;
            return this;
        }

        public ColumnBuilder notNull() {
            this.nullable = false;
            return this;
        }

        public ColumnBuilder nullable(boolean value) {
            this.nullable = value;
            return this;
        }

        public ColumnBuilder pk() {
            this.primaryKey = true;
            this.nullable = false;
            return this;
        }

        public ColumnBuilder autoIncrement() {
            this.autoIncrement = true;
            this.primaryKey = true;
            this.nullable = false;
            return this;
        }

        public ColumnBuilder defaultValue(String value) {
            this.defaultValue = value;
            return this;
        }

        public ColumnBuilder defaultValueExpression(DefaultExpression expression) {
            this.defaultValueExpression = expression;
            return this;
        }

        public ColumnBuilder comment(String value) {
            this.comment = value;
            return this;
        }

        public ColumnBuilder generated(String expression) {
            this.generated = expression != null && !expression.trim().isEmpty();
            this.generatedExpression = expression;
            return this;
        }

        public ColumnBuilder stored(boolean value) {
            this.stored = value;
            return this;
        }

        public ColumnBuilder fractionalSeconds(int value) {
            this.fractionalSeconds = value;
            return this;
        }

        public ColumnModel build() {
            return new ColumnModel(null, name, name, null, type, length, precision, scale,
                    nullable, primaryKey, autoIncrement, defaultValue, defaultValueExpression, comment,
                    generated, generatedExpression, stored, fractionalSeconds);
        }
    }

    public static List<ColumnModel> columns(ColumnBuilder... builders) {
        List<ColumnModel> result = new ArrayList<>();
        for (ColumnBuilder builder : builders) {
            result.add(builder.build());
        }
        return result;
    }

    public static List<IndexModel> noIndexes() {
        return List.of();
    }

    public static List<ForeignKeyModel> noForeignKeys() {
        return List.of();
    }
}
