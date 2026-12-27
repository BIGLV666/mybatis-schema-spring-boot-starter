package io.github.biglv666.mybatisschema.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * mybatis.schema 配置项。
 */
@ConfigurationProperties(prefix = "mybatis.schema")
public class MybatisSchemaProperties {

    /** 运行模式。 */
    public enum Mode {
        VALIDATE, DRY_RUN, APPLY;

        public String configValue() {
            return this == DRY_RUN ? "dry-run" : name().toLowerCase(Locale.ROOT);
        }

        public static Mode parse(String raw, String fieldDescription) {
            String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            switch (value) {
                case "validate":
                    return VALIDATE;
                case "dry-run":
                    return DRY_RUN;
                case "apply":
                    return APPLY;
                default:
                    throw new MybatisSchemaException("[配置错误] " + fieldDescription + " 值非法：'" + raw
                            + "'，可选值为 validate、dry-run、apply");
            }
        }
    }

    private boolean enabled = true;
    private String mode = "validate";
    private String basePackages = "";
    private String dataSource = "";
    private String scriptLocation = "file:src/main/resources/db/migration";
    private String historyTable = "mybatis_schema_history";
    private String namingStrategy = "snake_case";
    private boolean requirePrimaryKey = true;
    private boolean syncComments = true;
    private boolean allowDestructive = false;
    private boolean failOnDiff = true;
    private String lockTimeout = "10s";
    private Data data = new Data();

    public static class Data {
        private boolean enabled = true;
        private String mode = "";
        private int batchSize = 500;
        private boolean failOnPending = true;
        private boolean validateAppliedChecksum = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public boolean isFailOnPending() {
            return failOnPending;
        }

        public void setFailOnPending(boolean failOnPending) {
            this.failOnPending = failOnPending;
        }

        public boolean isValidateAppliedChecksum() {
            return validateAppliedChecksum;
        }

        public void setValidateAppliedChecksum(boolean validateAppliedChecksum) {
            this.validateAppliedChecksum = validateAppliedChecksum;
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getBasePackages() {
        return basePackages;
    }

    public void setBasePackages(String basePackages) {
        this.basePackages = basePackages;
    }

    /** 主数据源 Bean 名称；留空时自动使用唯一的 DataSource 或唯一标有 @Primary 的 Bean。 */
    public String getDataSource() {
        return dataSource;
    }

    public void setDataSource(String dataSource) {
        this.dataSource = dataSource;
    }

    public String getScriptLocation() {
        return scriptLocation;
    }

    public void setScriptLocation(String scriptLocation) {
        this.scriptLocation = scriptLocation;
    }

    public String getHistoryTable() {
        return historyTable;
    }

    public void setHistoryTable(String historyTable) {
        this.historyTable = historyTable;
    }

    public String getNamingStrategy() {
        return namingStrategy;
    }

    public void setNamingStrategy(String namingStrategy) {
        this.namingStrategy = namingStrategy;
    }

    public boolean isRequirePrimaryKey() {
        return requirePrimaryKey;
    }

    public void setRequirePrimaryKey(boolean requirePrimaryKey) {
        this.requirePrimaryKey = requirePrimaryKey;
    }

    public boolean isSyncComments() {
        return syncComments;
    }

    public void setSyncComments(boolean syncComments) {
        this.syncComments = syncComments;
    }

    public boolean isAllowDestructive() {
        return allowDestructive;
    }

    public void setAllowDestructive(boolean allowDestructive) {
        this.allowDestructive = allowDestructive;
    }

    public boolean isFailOnDiff() {
        return failOnDiff;
    }

    public void setFailOnDiff(boolean failOnDiff) {
        this.failOnDiff = failOnDiff;
    }

    public String getLockTimeout() {
        return lockTimeout;
    }

    public void setLockTimeout(String lockTimeout) {
        this.lockTimeout = lockTimeout;
    }

    public Data getData() {
        return data;
    }

    public void setData(Data data) {
        this.data = data == null ? new Data() : data;
    }

    public Mode parseSchemaMode() {
        return Mode.parse(mode, "mybatis.schema.mode");
    }

    public Mode parseDataMode(Mode schemaMode) {
        if (!data.enabled) {
            return schemaMode;
        }
        if (data.mode == null || data.mode.trim().isEmpty()) {
            return schemaMode;
        }
        return Mode.parse(data.mode, "mybatis.schema.data.mode");
    }

    public Duration parseLockTimeout() {
        String raw = lockTimeout == null ? "" : lockTimeout.trim();
        if (raw.isEmpty()) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.lock-timeout 不能为空，例如 10s");
        }
        try {
            Duration duration;
            String lower = raw.toLowerCase(Locale.ROOT);
            if (lower.startsWith("pt") || lower.startsWith("p")) {
                duration = Duration.parse(raw.toUpperCase(Locale.ROOT));
            } else if (lower.endsWith("ms")) {
                duration = Duration.ofMillis(Long.parseLong(lower.substring(0, lower.length() - 2).trim()));
            } else if (lower.endsWith("s")) {
                duration = Duration.ofSeconds(Long.parseLong(lower.substring(0, lower.length() - 1).trim()));
            } else if (lower.endsWith("m")) {
                duration = Duration.ofMinutes(Long.parseLong(lower.substring(0, lower.length() - 1).trim()));
            } else if (lower.endsWith("h")) {
                duration = Duration.ofHours(Long.parseLong(lower.substring(0, lower.length() - 1).trim()));
            } else {
                duration = Duration.ofSeconds(Long.parseLong(lower));
            }
            if (duration.isNegative()) {
                throw new IllegalArgumentException("负数");
            }
            return duration;
        } catch (RuntimeException ex) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.lock-timeout 值非法：'" + lockTimeout
                    + "'，请使用如 10s、500ms 的时长格式");
        }
    }

    public List<String> basePackageList() {
        List<String> result = new ArrayList<>();
        if (basePackages == null) {
            return result;
        }
        for (String part : basePackages.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    /**
     * 校验配置并抛出中文错误。非法配置会导致应用启动失败。
     */
    public void validate() {
        parseSchemaMode();
        Duration timeout = parseLockTimeout();
        if (timeout.toMillis() > Integer.MAX_VALUE * 1000L) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.lock-timeout 过大");
        }
        if (historyTable == null || historyTable.trim().isEmpty()) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.history-table 不能为空");
        }
        String table = historyTable.trim();
        if (!table.matches("^[a-zA-Z_][a-zA-Z0-9_]*$") || table.length() > 64) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.history-table 非法：'" + historyTable
                    + "'，必须是字母/数字/下划线组成且不超过 64 个字符");
        }
        if (namingStrategy == null || !"snake_case".equals(namingStrategy.trim())) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.naming-strategy 仅支持 snake_case，当前为：'"
                    + namingStrategy + "'");
        }
        if (scriptLocation == null || scriptLocation.trim().isEmpty()) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.script-location 不能为空");
        }
        if (data == null) {
            data = new Data();
        }
        if (data.getBatchSize() <= 0) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.data.batch-size 必须为正整数，当前为："
                    + data.getBatchSize());
        }
        if (data.isEnabled() && data.getMode() != null && !data.getMode().trim().isEmpty()) {
            Mode.parse(data.getMode(), "mybatis.schema.data.mode");
        }
        String base = basePackages == null ? "" : basePackages.trim();
        if (!base.isEmpty() && basePackageList().isEmpty()) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.base-packages 格式非法：'" + basePackages + "'");
        }
    }
}
