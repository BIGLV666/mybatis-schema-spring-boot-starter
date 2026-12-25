package io.github.biglv666.mybatisschema.history;

import java.time.LocalDateTime;

/**
 * history 表记录。
 */
public class HistoryRecord {

    public static final String TYPE_SCHEMA = "SCHEMA";
    public static final String TYPE_DATA = "DATA";

    private final Integer installedRank;
    private final String type;
    private final int version;
    private final String description;
    private final String script;
    private final String checksum;
    private final LocalDateTime installedOn;
    private final long executionTimeMs;
    private final boolean success;
    private final String errorMessage;

    public HistoryRecord(Integer installedRank,
                         String type,
                         int version,
                         String description,
                         String script,
                         String checksum,
                         LocalDateTime installedOn,
                         long executionTimeMs,
                         boolean success,
                         String errorMessage) {
        this.installedRank = installedRank;
        this.type = type;
        this.version = version;
        this.description = description;
        this.script = script;
        this.checksum = checksum;
        this.installedOn = installedOn;
        this.executionTimeMs = executionTimeMs;
        this.success = success;
        this.errorMessage = errorMessage;
    }

    public Integer getInstalledRank() {
        return installedRank;
    }

    public String getType() {
        return type;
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

    public String getChecksum() {
        return checksum;
    }

    public LocalDateTime getInstalledOn() {
        return installedOn;
    }

    public long getExecutionTimeMs() {
        return executionTimeMs;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
