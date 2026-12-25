package io.github.biglv666.mybatisschema.metadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 实体元模型读取结果，包含构建出的表模型与全部错误消息。
 */
public class ModelBuildResult {

    private final List<TableModel> tables;
    private final List<String> errors;

    public ModelBuildResult(List<TableModel> tables, List<String> errors) {
        this.tables = Collections.unmodifiableList(new ArrayList<>(tables == null ? Collections.emptyList() : tables));
        this.errors = Collections.unmodifiableList(new ArrayList<>(errors == null ? Collections.emptyList() : errors));
    }

    /** 已构建的表模型（仅受管实体，顺序确定）。 */
    public List<TableModel> getTables() {
        return tables;
    }

    /** 读取阶段收集到的全部错误消息。 */
    public List<String> getErrors() {
        return errors;
    }

    /** 是否存在读取/校验错误。 */
    public boolean hasErrors() {
        return !errors.isEmpty();
    }
}
