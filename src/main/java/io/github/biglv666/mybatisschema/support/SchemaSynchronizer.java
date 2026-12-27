package io.github.biglv666.mybatisschema.support;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties;
import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties.Mode;
import io.github.biglv666.mybatisschema.data.DataSyncResult;
import io.github.biglv666.mybatisschema.data.DataSynchronizer;
import io.github.biglv666.mybatisschema.db.DbSchema;
import io.github.biglv666.mybatisschema.db.H2SchemaReader;
import io.github.biglv666.mybatisschema.db.MySqlSchemaReader;
import io.github.biglv666.mybatisschema.db.SchemaChange;
import io.github.biglv666.mybatisschema.db.SchemaDiffResult;
import io.github.biglv666.mybatisschema.db.SchemaDiffer;
import io.github.biglv666.mybatisschema.db.SchemaReader;
import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import io.github.biglv666.mybatisschema.dialect.SqlDialects;
import io.github.biglv666.mybatisschema.history.HistoryRecord;
import io.github.biglv666.mybatisschema.history.HistoryRepository;
import io.github.biglv666.mybatisschema.metadata.EntityMetaReader;
import io.github.biglv666.mybatisschema.metadata.EntityScanner;
import io.github.biglv666.mybatisschema.metadata.MetadataValidator;
import io.github.biglv666.mybatisschema.metadata.ModelBuildResult;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import io.github.biglv666.mybatisschema.script.Checksum;
import io.github.biglv666.mybatisschema.script.ScriptWriter;
import io.github.biglv666.mybatisschema.script.VersionResolver;
import io.github.biglv666.mybatisschema.script.VersionResolver.ScriptFile;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.core.env.Environment;

/**
 * 启动总调度：模型校验 → 加锁 → 读取结构与 history → 结构 Diff/执行 → 数据校验/执行。
 */
public class SchemaSynchronizer implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(SchemaSynchronizer.class);

    private final MybatisSchemaProperties properties;
    private final ObjectProvider<DataSource> dataSourceProvider;
    private final ConfigurableListableBeanFactory beanFactory;
    private final Environment environment;
    private boolean executed;

    public SchemaSynchronizer(MybatisSchemaProperties properties,
                              ObjectProvider<DataSource> dataSourceProvider,
                              ConfigurableListableBeanFactory beanFactory,
                              Environment environment) {
        this.properties = properties;
        this.dataSourceProvider = dataSourceProvider;
        this.beanFactory = beanFactory;
        this.environment = environment;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (executed) {
            return;
        }
        executed = true;
        synchronize();
    }

    private static class SchemaPhaseOutcome {
        final boolean applied;
        final Integer appliedVersion;

        SchemaPhaseOutcome(boolean applied, Integer appliedVersion) {
            this.applied = applied;
            this.appliedVersion = appliedVersion;
        }

        static SchemaPhaseOutcome none() {
            return new SchemaPhaseOutcome(false, null);
        }
    }

    private void synchronize() {
        properties.validate();
        DataSource dataSource = resolveDataSource();
        List<String> basePackages = resolveBasePackages();
        List<TableModel> tables = buildModel(basePackages);

        Mode schemaMode = properties.parseSchemaMode();
        boolean dataEnabled = properties.getData() != null && properties.getData().isEnabled();
        Mode dataMode = dataEnabled ? properties.parseDataMode(schemaMode) : null;
        boolean needLock = schemaMode == Mode.APPLY || (dataEnabled && dataMode == Mode.APPLY);

        try (Connection connection = dataSource.getConnection()) {
            SqlDialect dialect;
            try {
                dialect = SqlDialects.detect(connection);
            } catch (SQLException ex) {
                throw new MybatisSchemaException("[数据库读取失败] 无法识别数据库类型：" + ex.getMessage(), ex);
            }
            DatabaseLock lock = null;
            try {
                if (needLock) {
                    String database = resolveDatabaseName(connection);
                    String lockKey = "mybatis_schema:" + database + ":" + properties.getHistoryTable();
                    lock = DatabaseLock.acquire(dialect, connection, lockKey, properties.parseLockTimeout());
                }

                HistoryRepository historyRepository = new HistoryRepository(dialect, properties.getHistoryTable());
                List<HistoryRecord> historyRecords = readHistory(historyRepository, connection);
                checkFailedHistory(historyRecords);

                VersionResolver versionResolver = new VersionResolver(properties);
                checkAppliedSchemaChecksums(historyRecords, versionResolver);

                DbSchema dbSchema = readDbSchema(dialect, connection, tables);
                SchemaDiffer differ = new SchemaDiffer();
                SchemaDiffResult diff = differ.diff(tables, dbSchema, dialect,
                        properties.isSyncComments(), properties.isAllowDestructive(), properties.getHistoryTable());
                for (String warning : diff.getWarnings()) {
                    log.warn("[mybatis-schema] {}", warning);
                }

                SchemaPhaseOutcome schemaOutcome = handleSchemaPhase(
                        schemaMode, tables, dbSchema, diff, historyRecords,
                        historyRepository, versionResolver, dialect, connection);

                if (dataEnabled) {
                    try {
                        DataSynchronizer dataSynchronizer = new DataSynchronizer(
                                properties, dialect, historyRepository, beanFactory, basePackages);
                        DataSyncResult dataResult = dataSynchronizer.synchronize(connection, tables, historyRecords);
                        if (dataResult != null) {
                            for (String warning : dataResult.getWarnings()) {
                                log.warn("[mybatis-schema] {}", warning);
                            }
                            if (dataResult.getAppliedVersions() != null && !dataResult.getAppliedVersions().isEmpty()) {
                                log.info("[mybatis-schema] 已执行数据变更版本：{}", dataResult.getAppliedVersions());
                            }
                            if (dataResult.getPendingVersions() != null && !dataResult.getPendingVersions().isEmpty()
                                    && dataMode != Mode.APPLY) {
                                log.info("[mybatis-schema] 待执行数据变更版本：{}", dataResult.getPendingVersions());
                            }
                        }
                    } catch (MybatisSchemaException ex) {
                        if (schemaOutcome.applied) {
                            String note = "\n注意：本次启动已成功执行并提交表结构 DDL（V" + schemaOutcome.appliedVersion
                                    + "）。MySQL 下 DDL 会自动提交，不会随数据阶段失败回滚；"
                                    + "请修复数据问题后重启（已执行的 SCHEMA history 记录仍保留）。";
                            throw new MybatisSchemaException(ex.getMessage() + note, ex);
                        }
                        throw ex;
                    }
                }
            } catch (SQLException ex) {
                throw new MybatisSchemaException("[数据库读取失败] 数据库操作失败：" + ex.getMessage(), ex);
            } finally {
                if (lock != null) {
                    lock.close();
                }
            }
        } catch (SQLException ex) {
            throw new MybatisSchemaException("[数据库读取失败] 获取或关闭数据库连接失败：" + ex.getMessage(), ex);
        }
    }

    private DataSource resolveDataSource() {
        String configured = properties.getDataSource() == null ? "" : properties.getDataSource().trim();
        if (!configured.isEmpty()) {
            if (!beanFactory.containsBean(configured)) {
                throw new MybatisSchemaException("[初始化失败] 配置的 mybatis.schema.data-source Bean '"
                        + configured + "' 不存在；请检查 Bean 名称或移除该配置");
            }
            Object bean;
            try {
                bean = beanFactory.getBean(configured);
            } catch (RuntimeException ex) {
                throw new MybatisSchemaException("[初始化失败] 获取 mybatis.schema.data-source Bean '"
                        + configured + "' 失败：" + ex.getMessage(), ex);
            }
            if (!(bean instanceof DataSource)) {
                throw new MybatisSchemaException("[初始化失败] mybatis.schema.data-source Bean '"
                        + configured + "' 不是 DataSource 类型，实际为 "
                        + (bean == null ? "null" : bean.getClass().getName()));
            }
            return (DataSource) bean;
        }
        String[] beanNames = beanFactory.getBeanNamesForType(DataSource.class, true, false);
        List<String> names = new ArrayList<>();
        for (String name : beanNames) {
            if (name != null && !name.isEmpty()) {
                names.add(name);
            }
        }
        if (names.isEmpty()) {
            throw new MybatisSchemaException("[初始化失败] 未找到 DataSource Bean，无法执行 mybatis-schema 同步；"
                    + "请确保已配置数据源，或设置 mybatis.schema.enabled=false");
        }
        if (names.size() == 1) {
            return beanFactory.getBean(names.get(0), DataSource.class);
        }
        List<String> primaryNames = new ArrayList<>();
        for (String name : names) {
            if (beanFactory.getBeanDefinition(name).isPrimary()) {
                primaryNames.add(name);
            }
        }
        if (primaryNames.size() == 1) {
            return beanFactory.getBean(primaryNames.get(0), DataSource.class);
        }
        if (primaryNames.size() > 1) {
            throw new MybatisSchemaException("[初始化失败] 找到多个标有 @Primary 的 DataSource Bean（"
                    + primaryNames + "），无法确定主数据源；请只保留一个 @Primary，或配置 "
                    + "mybatis.schema.data-source 指定 Bean 名称");
        }
        throw new MybatisSchemaException("[初始化失败] 找到多个 DataSource Bean（" + names
                + "）且没有 @Primary；请在主数据源上标注 @Primary，或配置 mybatis.schema.data-source 指定 Bean 名称");
    }

    private List<String> resolveBasePackages() {
        List<String> fromConfig = properties.basePackageList();
        if (!fromConfig.isEmpty()) {
            return fromConfig;
        }
        try {
            List<String> auto = AutoConfigurationPackages.get(beanFactory);
            List<String> result = new ArrayList<>();
            for (String pkg : auto) {
                if (pkg != null && !pkg.trim().isEmpty()) {
                    result.add(pkg.trim());
                }
            }
            if (!result.isEmpty()) {
                return result;
            }
        } catch (IllegalStateException ignored) {
            // 未通过 @SpringBootApplication/@EnableAutoConfiguration 注册包时回退到配置项
        }
        throw new MybatisSchemaException("[模型校验失败] 无法确定实体扫描包，请配置 mybatis.schema.base-packages");
    }

    private List<TableModel> buildModel(List<String> basePackages) {
        EntityScanner scanner = new EntityScanner();
        List<Class<?>> classes = scanner.scan(basePackages);
        EntityMetaReader reader = new EntityMetaReader(properties.isRequirePrimaryKey());
        ModelBuildResult result = reader.read(classes);
        List<TableModel> tables = result.getTables() == null ? new ArrayList<>() : new ArrayList<>(result.getTables());
        List<String> errors = new ArrayList<>();
        if (result.getErrors() != null) {
            errors.addAll(result.getErrors());
        }
        MetadataValidator validator = new MetadataValidator();
        List<String> validationErrors = validator.validate(tables);
        if (validationErrors != null) {
            errors.addAll(validationErrors);
        }
        for (TableModel table : tables) {
            if (table.getTableName().equalsIgnoreCase(properties.getHistoryTable())) {
                errors.add("实体 " + table.getEntityClass().getName() + " 的表名 " + table.getTableName()
                        + " 与 history 表名 " + properties.getHistoryTable() + " 冲突，请修改 @Table(name) 或 mybatis.schema.history-table");
            }
        }
        if (!errors.isEmpty()) {
            throw new MybatisSchemaException("[模型校验失败] 共发现 " + errors.size() + " 处问题：\n" + bullets(errors));
        }
        return tables;
    }

    private List<HistoryRecord> readHistory(HistoryRepository repository, Connection connection) {
        try {
            return repository.readAll(connection);
        } catch (SQLException ex) {
            throw new MybatisSchemaException("[数据库读取失败] 读取 history 表 " + properties.getHistoryTable()
                    + " 失败：" + ex.getMessage(), ex);
        }
    }

    private void checkFailedHistory(List<HistoryRecord> records) {
        List<String> errors = new ArrayList<>();
        for (HistoryRecord record : records) {
            if (!record.isSuccess()) {
                errors.add("类型 " + record.getType() + " 版本 " + record.getVersion()
                        + "（script=" + record.getScript() + "）执行失败：" + nullToEmpty(record.getErrorMessage()));
            }
        }
        if (!errors.isEmpty()) {
            throw new MybatisSchemaException("[历史记录异常] 检测到 " + errors.size()
                    + " 条执行失败的 history 记录，拒绝启动：\n" + bullets(errors)
                    + "\n请人工确认数据库状态并删除该失败记录后重启。");
        }
    }

    private void checkAppliedSchemaChecksums(List<HistoryRecord> records, VersionResolver versionResolver) {
        List<String> errors = new ArrayList<>();
        for (HistoryRecord record : records) {
            if (!HistoryRecord.TYPE_SCHEMA.equals(record.getType()) || !record.isSuccess()) {
                continue;
            }
            ScriptFile file = versionResolver.findByFilename(record.getScript());
            if (file == null) {
                continue;
            }
            String actual = Checksum.bodyChecksum(file.getContent());
            if (record.getChecksum() == null || !record.getChecksum().equals(actual)) {
                errors.add("版本 V" + record.getVersion() + "（" + record.getScript() + "）：history 记录的 checksum 为 "
                        + record.getChecksum() + "，当前文件内容 checksum 为 " + actual);
            }
        }
        if (!errors.isEmpty()) {
            throw new MybatisSchemaException("[结构校验失败] 已执行的结构脚本内容被修改，共发现 "
                    + errors.size() + " 处问题：\n" + bullets(errors)
                    + "\n请恢复被修改的脚本文件；如需变更表结构，请修改实体注解后生成新版本，不要手动修改已执行脚本。");
        }
    }

    private DbSchema readDbSchema(SqlDialect dialect, Connection connection, List<TableModel> tables) {
        SchemaReader reader = dialect.isMySql() ? new MySqlSchemaReader() : new H2SchemaReader();
        List<String> tableNames = tables.stream().map(TableModel::getTableName).collect(Collectors.toList());
        try {
            return reader.read(connection, tableNames);
        } catch (SQLException ex) {
            throw new MybatisSchemaException("[数据库读取失败] 读取数据库结构失败：" + ex.getMessage(), ex);
        } catch (MybatisSchemaException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new MybatisSchemaException("[数据库读取失败] 解析数据库结构失败：" + ex.getMessage(), ex);
        }
    }

    private SchemaPhaseOutcome handleSchemaPhase(Mode schemaMode,
                                                 List<TableModel> tables,
                                                 DbSchema dbSchema,
                                                 SchemaDiffResult diff,
                                                 List<HistoryRecord> historyRecords,
                                                 HistoryRepository historyRepository,
                                                 VersionResolver versionResolver,
                                                 SqlDialect dialect,
                                                 Connection connection) {
        if (!diff.hasChanges()) {
            log.info("[mybatis-schema] 表结构一致，无变更（模式 {}）", schemaMode.configValue());
            return SchemaPhaseOutcome.none();
        }
        if (schemaMode == Mode.VALIDATE) {
            if (properties.isFailOnDiff()) {
                throw new MybatisSchemaException("[结构校验失败] 检测到 " + diff.getChanges().size()
                        + " 处表结构差异（当前模式 validate，未执行任何变更）：\n" + formatDiff(diff.getChanges()));
            }
            log.warn("[mybatis-schema] [结构校验] 检测到 {} 处表结构差异（fail-on-diff=false，仅告警，未执行）：\n{}",
                    diff.getChanges().size(), formatDiff(diff.getChanges()));
            return SchemaPhaseOutcome.none();
        }

        List<Integer> schemaHistoryVersions = historyRecords.stream()
                .filter(r -> HistoryRecord.TYPE_SCHEMA.equals(r.getType()))
                .map(HistoryRecord::getVersion)
                .collect(Collectors.toList());
        int maxAppliedSchemaVersion = historyRecords.stream()
                .filter(r -> HistoryRecord.TYPE_SCHEMA.equals(r.getType()) && r.isSuccess())
                .mapToInt(HistoryRecord::getVersion)
                .max().orElse(0);
        String description = isInitCreate(dbSchema, diff) ? "init"
                : ScriptWriter.autoSyncDescription(OffsetDateTime.now());

        if (schemaMode == Mode.DRY_RUN) {
            String newBody = ScriptWriter.buildSqlBody(diff.getChanges());
            List<ScriptFile> pending = versionResolver.pendingConfigFiles(maxAppliedSchemaVersion);
            boolean sameAsPending = false;
            if (!pending.isEmpty()) {
                ScriptFile latest = pending.get(pending.size() - 1);
                String pendingBody = Checksum.extractSqlBody(latest.getContent());
                sameAsPending = pendingBody.trim().equals(newBody.trim());
                if (sameAsPending) {
                    log.info("[mybatis-schema] dry-run：最新未执行脚本 {} 与本次差异一致，跳过重复生成",
                            latest.getPath() == null ? latest.getFilename() : latest.getPath());
                }
            }
            if (!sameAsPending) {
                int version = versionResolver.nextVersion(schemaHistoryVersions);
                ScriptWriter.WriteResult writeResult = new ScriptWriter(versionResolver)
                        .write(version, description, applicationName(), diff.getChanges());
                log.info("[mybatis-schema] dry-run 已生成表结构变更脚本：{}（{} 处差异，未执行）",
                        writeResult.getPath(), diff.getChanges().size());
                if (!pending.isEmpty()) {
                    String pendingNames = pending.stream().map(ScriptFile::getFilename).collect(Collectors.joining(", "));
                    log.warn("[mybatis-schema] [结构校验] 存在未执行的旧脚本文件：{}；本次已生成新版本 V{}，"
                            + "请确认后清理或人工应用旧文件", pendingNames, version);
                }
            }
            return SchemaPhaseOutcome.none();
        }

        // apply
        int version = versionResolver.nextVersion(schemaHistoryVersions);
        ScriptWriter.WriteResult writeResult = new ScriptWriter(versionResolver)
                .write(version, description, applicationName(), diff.getChanges());
        List<String> statements = new ArrayList<>(new LinkedHashSet<>(diff.allStatements()));
        long start = System.currentTimeMillis();
        int executed = 0;
        try {
            for (String sql : statements) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
                executed++;
            }
        } catch (SQLException ex) {
            long elapsed = System.currentTimeMillis() - start;
            String error = "第 " + (executed + 1) + " 条语句失败：" + ex.getMessage();
            try {
                historyRepository.ensureTable(connection);
                historyRepository.insert(connection, new HistoryRecord(
                        null, HistoryRecord.TYPE_SCHEMA, version, description,
                        writeResult.getFilename(), writeResult.getChecksum(),
                        LocalDateTime.now(), elapsed, false, error));
            } catch (SQLException recordEx) {
                error = error + "；写入失败 history 记录也失败：" + recordEx.getMessage();
            }
            throw new MybatisSchemaException("[DDL 执行失败] 执行 V" + version + "（" + writeResult.getFilename()
                    + "）" + error + "。注意：MySQL 下 DDL 会自动提交，已成功执行的 " + executed
                    + " 条语句无法回滚；已写入失败 history 记录，请人工确认数据库结构并处理该记录后重启。", ex);
        }
        long elapsed = System.currentTimeMillis() - start;
        try {
            historyRepository.ensureTable(connection);
            historyRepository.insert(connection, new HistoryRecord(
                    null, HistoryRecord.TYPE_SCHEMA, version, description,
                    writeResult.getFilename(), writeResult.getChecksum(),
                    LocalDateTime.now(), elapsed, true, null));
        } catch (SQLException ex) {
            throw new MybatisSchemaException("[历史记录写入失败] 表结构 DDL V" + version + " 已执行（"
                    + statements.size() + " 条语句），但写入 SCHEMA history 记录失败：" + ex.getMessage()
                    + "。请人工检查数据库并补写 history 记录或处理后重启。", ex);
        }
        log.info("[mybatis-schema] 已应用表结构变更 V{}（{}）：执行 {} 条 SQL，耗时 {} ms，脚本 {}",
                version, description, statements.size(), elapsed, writeResult.getPath());
        return new SchemaPhaseOutcome(true, version);
    }

    private boolean isInitCreate(DbSchema dbSchema, SchemaDiffResult diff) {
        if (!dbSchema.getTables().isEmpty()) {
            return false;
        }
        for (SchemaChange change : diff.getChanges()) {
            if (change.getType() != SchemaChange.Type.CREATE_TABLE
                    && change.getType() != SchemaChange.Type.ADD_FOREIGN_KEY) {
                return false;
            }
        }
        return true;
    }

    private String formatDiff(List<SchemaChange> changes) {
        StringBuilder sb = new StringBuilder();
        int index = 1;
        for (SchemaChange change : changes) {
            sb.append("  ").append(index++).append(". ").append(change.getSummary()).append('\n');
            for (String sql : change.getStatements()) {
                sb.append("     SQL: ").append(sql.replace("\n", " ")).append('\n');
            }
        }
        return sb.toString().stripTrailing();
    }

    private String applicationName() {
        String name = environment == null ? null : environment.getProperty("spring.application.name");
        return name == null || name.trim().isEmpty() ? "application" : name.trim();
    }

    private String resolveDatabaseName(Connection connection) throws SQLException {
        String catalog = connection.getCatalog();
        if (catalog != null && !catalog.trim().isEmpty()) {
            return catalog.trim();
        }
        try {
            String schema = connection.getSchema();
            if (schema != null && !schema.trim().isEmpty()) {
                return schema.trim();
            }
        } catch (SQLException ignored) {
            // 某些驱动不支持 getSchema
        }
        return "default";
    }

    private static String bullets(List<String> errors) {
        StringBuilder sb = new StringBuilder();
        for (String error : errors) {
            sb.append("  - ").append(error).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
