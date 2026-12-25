package io.github.biglv666.mybatisschema.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 数据变更阶段同步结果。
 *
 * <ul>
 *   <li>{@link #getAppliedVersions()}：本次调用实际执行并写入 history 的版本号（仅 apply 模式，按升序）。</li>
 *   <li>{@link #getPendingVersions()}：本次调用结束后仍未执行的数据变更版本号（validate/dry-run 模式，按升序；
 *       apply 成功后为空）。</li>
 *   <li>{@link #getWarnings()}：非阻塞告警（中文）。</li>
 * </ul>
 */
public class DataSyncResult {

    private final List<Integer> appliedVersions;
    private final List<Integer> pendingVersions;
    private final List<String> warnings;

    public DataSyncResult(List<Integer> appliedVersions,
                          List<Integer> pendingVersions,
                          List<String> warnings) {
        this.appliedVersions = Collections.unmodifiableList(
                appliedVersions == null ? new ArrayList<>() : new ArrayList<>(appliedVersions));
        this.pendingVersions = Collections.unmodifiableList(
                pendingVersions == null ? new ArrayList<>() : new ArrayList<>(pendingVersions));
        this.warnings = Collections.unmodifiableList(
                warnings == null ? new ArrayList<>() : new ArrayList<>(warnings));
    }

    public static DataSyncResult empty() {
        return new DataSyncResult(List.of(), List.of(), List.of());
    }

    public List<Integer> getAppliedVersions() {
        return appliedVersions;
    }

    public List<Integer> getPendingVersions() {
        return pendingVersions;
    }

    public List<String> getWarnings() {
        return warnings;
    }
}
