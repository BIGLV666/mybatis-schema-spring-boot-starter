package io.github.biglv666.mybatisschema.data;

import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * 收集到的数据变更定义（DataMigration 或 @SeedData）。
 */
public class DataChangeDefinition {

    private final int version;
    private final String description;
    private final String script;
    private final Class<?> entityClass;
    private final Supplier<List<?>> rowsSupplier;
    private List<?> cachedRows;
    private boolean loaded;

    public DataChangeDefinition(int version,
                                String description,
                                String script,
                                Class<?> entityClass,
                                Supplier<List<?>> rowsSupplier) {
        this.version = version;
        this.description = description == null ? "" : description;
        this.script = script;
        this.entityClass = entityClass;
        this.rowsSupplier = rowsSupplier;
    }

    public int getVersion() {
        return version;
    }

    public String getDescription() {
        return description;
    }

    public String getScript() {
        return script;
    }

    public Class<?> getEntityClass() {
        return entityClass;
    }

    /** 构造并缓存本次启动使用的数据行；仅调用一次 supplier。 */
    public List<?> rows() {
        if (!loaded) {
            List<?> rows = rowsSupplier.get();
            if (rows == null) {
                throw new IllegalStateException("数据变更返回了 null，应返回数据列表（空数据请返回空列表）");
            }
            cachedRows = Collections.unmodifiableList(rows);
            loaded = true;
        }
        return cachedRows;
    }
}
