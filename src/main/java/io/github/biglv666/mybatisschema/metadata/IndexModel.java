package io.github.biglv666.mybatisschema.metadata;

import java.util.Collections;
import java.util.List;

/**
 * 索引元模型（含单列 @Index/@Unique、复合 @TableIndex、JPA unique）。
 */
public class IndexModel {

    private final String name;
    private final List<ColumnModel> columns;
    private final boolean unique;
    private final String source;

    public IndexModel(String name, List<ColumnModel> columns, boolean unique, String source) {
        this.name = name;
        this.columns = Collections.unmodifiableList(columns);
        this.unique = unique;
        this.source = source;
    }

    public String getName() {
        return name;
    }

    public List<ColumnModel> getColumns() {
        return columns;
    }

    public boolean isUnique() {
        return unique;
    }

    /** 声明来源描述，用于错误信息（例如 @TableIndex / @Unique / JPA @Column(unique)）。 */
    public String getSource() {
        return source;
    }

    @Override
    public String toString() {
        return name;
    }
}
