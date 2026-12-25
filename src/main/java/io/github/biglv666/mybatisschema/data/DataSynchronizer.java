package io.github.biglv666.mybatisschema.data;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties;
import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties.Mode;
import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import io.github.biglv666.mybatisschema.history.HistoryRecord;
import io.github.biglv666.mybatisschema.history.HistoryRepository;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;

/**
 * 数据变更阶段总控：收集定义、全量严格校验，并按模式（validate / dry-run / apply）处理。
 *
 * <p>apply 模式下全部待执行版本共用同一数据库事务：任一版本失败整体回滚且不写任何 DATA history；
 * 仅当全部版本校验通过时才创建 history 表并执行 INSERT。</p>
 */
public class DataSynchronizer {

    private final MybatisSchemaProperties properties;
    private final SqlDialect dialect;
    private final HistoryRepository historyRepository;
    private final ConfigurableListableBeanFactory beanFactory;
    private final List<String> basePackages;

    public DataSynchronizer(MybatisSchemaProperties properties,
                            SqlDialect dialect,
                            HistoryRepository historyRepository,
                            ConfigurableListableBeanFactory beanFactory,
                            List<String> basePackages) {
        this.properties = properties;
        this.dialect = dialect;
        this.historyRepository = historyRepository;
        this.beanFactory = beanFactory;
        this.basePackages = basePackages == null ? List.of() : List.copyOf(basePackages);
    }

    /**
     * 执行数据变更阶段。
     *
     * @param connection     数据库连接（validate/dry-run 的待执行行冲突查询、apply 执行需要）
     * @param tables         经模型校验的受管表元模型
     * @param historyRecords 当前 history 表记录（只读；validate/dry-run 不写 history）
     * @return 执行结果；无待执行版本时 apply 不开启事务、不写 history
     */
    public DataSyncResult synchronize(Connection connection,
                                      List<TableModel> tables,
                                      List<HistoryRecord> historyRecords) {
        if (properties == null) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema 配置不能为空");
        }
        MybatisSchemaProperties.Data data = properties.getData();
        if (data == null || !data.isEnabled()) {
            return DataSyncResult.empty();
        }
        Mode schemaMode = properties.parseSchemaMode();
        Mode dataMode = properties.parseDataMode(schemaMode);
        int batchSize = data.getBatchSize();
        if (batchSize <= 0) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.data.batch-size 必须为正整数，当前为："
                    + batchSize);
        }
        if (dialect == null) {
            throw new MybatisSchemaException("[配置错误] 数据变更需要 SqlDialect，当前为空");
        }

        DataChangeCollector.Result collected = new DataChangeCollector()
                .collect(beanFactory, basePackages);
        DataValidator.Result validation = new DataValidator(dialect)
                .validate(connection, tables, collected.getDefinitions(), historyRecords, properties);

        List<String> errors = new ArrayList<>();
        errors.addAll(collected.getErrors());
        errors.addAll(validation.getErrors());
        if (!errors.isEmpty()) {
            throw new MybatisSchemaException(formatValidationErrors(errors));
        }

        List<DataChangeDefinition> pending = validation.getPending();
        List<String> warnings = new ArrayList<>(validation.getWarnings());
        switch (dataMode) {
            case VALIDATE: {
                if (!pending.isEmpty()) {
                    if (data.isFailOnPending()) {
                        throw new MybatisSchemaException(formatPendingFailure(pending, validation));
                    }
                    addPendingWarnings(warnings, "validate", pending, validation);
                }
                return new DataSyncResult(List.of(), versions(pending), warnings);
            }
            case DRY_RUN: {
                if (!pending.isEmpty()) {
                    addPendingWarnings(warnings, "dry-run", pending, validation);
                }
                return new DataSyncResult(List.of(), versions(pending), warnings);
            }
            case APPLY:
            default: {
                if (pending.isEmpty()) {
                    return new DataSyncResult(List.of(), List.of(), warnings);
                }
                List<Integer> applied = execute(connection, pending, validation, batchSize);
                return new DataSyncResult(applied, List.of(), warnings);
            }
        }
    }

    private List<Integer> execute(Connection connection,
                                  List<DataChangeDefinition> pending,
                                  DataValidator.Result validation,
                                  int batchSize) {
        if (connection == null) {
            throw new MybatisSchemaException("[数据执行失败] 存在待执行数据变更 " + versionsText(pending)
                    + "，但未提供数据库连接，无法执行");
        }
        if (historyRepository == null) {
            throw new MybatisSchemaException("[数据执行失败] 缺少 HistoryRepository，无法执行数据变更");
        }
        InsertSqlBuilder sqlBuilder = new InsertSqlBuilder(dialect);
        Map<DataChangeDefinition, List<InsertSqlBuilder.InsertBatch>> batchesByDefinition = new LinkedHashMap<>();
        Map<DataChangeDefinition, String> checksumByDefinition = new LinkedHashMap<>();
        for (DataChangeDefinition definition : pending) {
            ValidatedRows validatedRows = validation.getValidatedRows(definition);
            if (validatedRows == null) {
                throw new MybatisSchemaException("[数据执行失败] 版本 " + definition.getVersion()
                        + " (" + definition.getScript() + ") 缺少校验后的数据，无法生成 INSERT SQL");
            }
            try {
                batchesByDefinition.put(definition, sqlBuilder.build(validatedRows, batchSize));
                checksumByDefinition.put(definition, InsertSqlBuilder.checksum(validatedRows));
            } catch (RuntimeException ex) {
                throw new MybatisSchemaException("[数据执行失败] 版本 " + definition.getVersion()
                        + " (" + definition.getScript() + ") 生成 INSERT SQL 失败："
                        + SeedDataResolver.rootMessage(ex), ex);
            }
        }
        try {
            historyRepository.ensureTable(connection);
        } catch (SQLException ex) {
            throw new MybatisSchemaException("[数据执行失败] 准备 history 表失败：" + DataValidator.dbReason(ex)
                    + "\n本次未执行任何数据变更（待执行版本：" + versionsText(pending) + "）。", ex);
        } catch (RuntimeException ex) {
            throw new MybatisSchemaException("[数据执行失败] 准备 history 表失败："
                    + SeedDataResolver.rootMessage(ex)
                    + "\n本次未执行任何数据变更（待执行版本：" + versionsText(pending) + "）。", ex);
        }

        List<Integer> applied = new ArrayList<>();
        DataChangeDefinition current = null;
        boolean transactionStarted = false;
        try {
            connection.setAutoCommit(false);
            transactionStarted = true;
            for (DataChangeDefinition definition : pending) {
                current = definition;
                long startNanos = System.nanoTime();
                for (InsertSqlBuilder.InsertBatch batch : batchesByDefinition.get(definition)) {
                    try (PreparedStatement ps = connection.prepareStatement(batch.getSql())) {
                        List<Object> parameters = batch.getParameters();
                        for (int i = 0; i < parameters.size(); i++) {
                            ps.setObject(i + 1, parameters.get(i));
                        }
                        ps.executeUpdate();
                    }
                }
                long elapsedMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
                HistoryRecord record = new HistoryRecord(
                        null,
                        HistoryRecord.TYPE_DATA,
                        definition.getVersion(),
                        definition.getDescription(),
                        definition.getScript(),
                        checksumByDefinition.get(definition),
                        LocalDateTime.now(),
                        elapsedMs,
                        true,
                        null);
                historyRepository.insert(connection, record);
                applied.add(definition.getVersion());
            }
            connection.commit();
            return applied;
        } catch (Exception ex) {
            String rollbackError = rollbackQuietly(connection);
            String reason = ex instanceof SQLException
                    ? DataValidator.dbReason(ex) : SeedDataResolver.rootMessage(ex);
            StringBuilder message = new StringBuilder();
            if (current != null && transactionStarted) {
                message.append("[数据执行失败] 版本 ").append(current.getVersion())
                        .append(" (").append(current.getScript()).append(") 执行数据变更失败：")
                        .append(reason);
            } else if (transactionStarted) {
                message.append("[数据执行失败] 执行数据变更失败：").append(reason);
            } else {
                message.append("[数据执行失败] 开启数据变更事务失败：").append(reason);
            }
            message.append("\n本次全部待执行数据变更已回滚，修复后可直接重启重试。");
            message.append("\n注意：表结构 DDL 已在数据变更之前执行，DDL 不受本次回滚影响（如适用）。");
            if (rollbackError != null) {
                message.append("\n警告：回滚过程出错：").append(rollbackError)
                        .append("，请人工确认数据库状态。");
            }
            throw new MybatisSchemaException(message.toString(), ex);
        } finally {
            if (connection != null) {
                try {
                    if (!connection.isClosed()) {
                        connection.setAutoCommit(true);
                    }
                } catch (SQLException ignored) {
                    // 连接不可用时尽力恢复 autoCommit
                }
            }
        }
    }

    private static String rollbackQuietly(Connection connection) {
        if (connection == null) {
            return null;
        }
        try {
            if (!connection.isClosed()) {
                connection.rollback();
            }
            return null;
        } catch (SQLException ex) {
            return DataValidator.dbReason(ex);
        }
    }

    private static String formatValidationErrors(List<String> errors) {
        StringBuilder sb = new StringBuilder("[数据校验失败] 共发现 ")
                .append(errors.size()).append(" 处问题，未执行任何数据变更：");
        for (String error : errors) {
            sb.append("\n  - ").append(error);
        }
        return sb.toString();
    }

    private static String formatPendingFailure(List<DataChangeDefinition> pending,
                                               DataValidator.Result validation) {
        StringBuilder sb = new StringBuilder("[数据变更待执行] 存在 ")
                .append(pending.size())
                .append(" 个未执行的数据变更版本，当前模式为 validate，未执行任何 SQL：");
        for (DataChangeDefinition definition : pending) {
            sb.append("\n  - 版本 ").append(definition.getVersion())
                    .append(" (").append(definition.getScript()).append(")");
            String description = definition.getDescription();
            if (description != null && !description.trim().isEmpty()) {
                sb.append("：").append(description);
            }
            ValidatedRows rows = validation.getValidatedRows(definition);
            if (rows != null) {
                sb.append("（共 ").append(rows.getRowCount()).append(" 行）");
            }
        }
        sb.append("\n请切换为 apply 模式执行，或将 mybatis.schema.data.fail-on-pending 设置为 false 以仅告警后启动。");
        return sb.toString();
    }

    private static void addPendingWarnings(List<String> warnings,
                                           String mode,
                                           List<DataChangeDefinition> pending,
                                           DataValidator.Result validation) {
        for (DataChangeDefinition definition : pending) {
            StringBuilder warning = new StringBuilder();
            warning.append(mode).append(" 模式：存在待执行数据变更 版本 ")
                    .append(definition.getVersion())
                    .append(" (").append(definition.getScript()).append(")");
            String description = definition.getDescription();
            if (description != null && !description.trim().isEmpty()) {
                warning.append("（").append(description).append("）");
            }
            ValidatedRows rows = validation.getValidatedRows(definition);
            if (rows != null) {
                warning.append("，共 ").append(rows.getRowCount()).append(" 行");
            }
            warning.append("，未执行任何 SQL、未写 history");
            if ("validate".equals(mode)) {
                warning.append("；可切换为 apply 模式执行");
            }
            warnings.add(warning.toString());
        }
    }

    private static List<Integer> versions(List<DataChangeDefinition> pending) {
        List<Integer> versions = new ArrayList<>(pending.size());
        for (DataChangeDefinition definition : pending) {
            versions.add(definition.getVersion());
        }
        return versions;
    }

    private static String versionsText(List<DataChangeDefinition> definitions) {
        StringBuilder sb = new StringBuilder();
        for (DataChangeDefinition definition : definitions) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            sb.append("版本 ").append(definition.getVersion())
                    .append(" (").append(definition.getScript()).append(")");
        }
        return sb.toString();
    }
}
