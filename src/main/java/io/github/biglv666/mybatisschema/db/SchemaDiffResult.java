package io.github.biglv666.mybatisschema.db;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 结构 Diff 结果：待执行的变更与仅告警项。
 */
public class SchemaDiffResult {

    private final List<SchemaChange> changes;
    private final List<String> warnings;

    public SchemaDiffResult(List<SchemaChange> changes, List<String> warnings) {
        this.changes = Collections.unmodifiableList(changes);
        this.warnings = Collections.unmodifiableList(warnings);
    }

    public List<SchemaChange> getChanges() {
        return changes;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public boolean hasChanges() {
        return !changes.isEmpty();
    }

    /** 所有非空 SQL 语句，按执行顺序展开。 */
    public List<String> allStatements() {
        Set<String> statements = new LinkedHashSet<>();
        for (SchemaChange change : changes) {
            statements.addAll(change.getStatements());
        }
        return List.copyOf(statements);
    }
}
