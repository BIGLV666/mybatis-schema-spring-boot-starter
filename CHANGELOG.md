# Changelog

格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [SemVer](https://semver.org/lang/zh-CN/)。

## [0.2.0] - 2026-12-27

### Added

- 多数据源支持：存在多个 `DataSource` Bean 时自动选择唯一 `@Primary`，并新增 `mybatis.schema.data-source` 指定 Bean 名称；无 `@Primary` 时给出中文错误与候选列表。
- 生成列支持：`@Column(generatedExpression = "...")`、`stored`（默认 `STORED`，可设 `VIRTUAL`）；读取 MySQL `GENERATION_EXPRESSION`、比对时归一化表达式，DDL 渲染生成列；生成列可建索引/唯一索引，数据变更校验与批量 INSERT 自动跳过生成列。
- 时间小数秒支持：`@Column(fractionalSeconds = 0..6)` 渲染 `DATETIME(3)` / `TIMESTAMP(3)` / `TIME(3)`，MySQL 结构读取与差异比较纳入小数秒精度。
- 新增真实 MySQL 生成列/小数秒集成测试（`MYSQL_TEST_URL` 门控）与多数据源选择测试。

### Changed

- 依赖升级后的 `MySqlSchemaReader` 解析 `datetime(3)` 等类型时保留小数秒精度。
- 校验规则补充：生成列禁止默认值、主键、自增、外键；`fractionalSeconds` 仅允许时间类型且范围 0..6。

## [0.1.0] - 2026-12-25

### Added

- 注解声明表结构：`@Table`、`@Column`、`@Index`、`@Unique`、`@TableIndex`、`@ForeignKey`、`@SeedData`、`@Transient`，支持 `SqlType.AUTO` 类型推断与蛇形命名。
- 启动时读取数据库结构并生成增量 DDL：建表、增改列、索引、外键、主键；支持 `validate` / `dry-run` / `apply` 三种模式及独立 `data.mode`。
- Flyway 兼容的 `V{n}__{描述}.sql` 脚本落盘：固定首行警告块、SHA-256 校验和、`dry-run` 去重、已执行脚本篡改检测。
- `mybatis_schema_history` 历史表：记录 `SCHEMA` / `DATA` 执行结果、checksum 与失败原因；失败记录会在下次启动拦截并提示人工处理。
- 数据变更：`DataMigration<T>` 与 `@SeedData` 共用版本空间，返回实体 `List` 自动生成参数化批量 `INSERT`；全量行级/批内/库内冲突校验后再统一事务执行，失败整体回滚。
- 严格模型校验：字段引用归一化（驼峰/蛇形等价）、`SqlType` 属性组合、默认值字面量、主键/自增、索引唯一性、外键类型与循环依赖检测；错误信息中文汇总。
- JPA 注解兼容：识别 `jakarta.persistence.*` / `javax.persistence.*` 的 `@Entity`、`@Table`、`@Column`、`@Id`、`@GeneratedValue(IDENTITY)`、`@Transient`、`@Enumerated`。
- 方言支持：MySQL 8（生产目标）与 H2 MySQL 兼容模式（测试）；`GET_LOCK` 跨实例并发控制与 H2 进程内锁。
- 支持破坏性同步开关 `allow-destructive`，可清理受管表冗余列/索引/外键以及数据库中未声明表。
