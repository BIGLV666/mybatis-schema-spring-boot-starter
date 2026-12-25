# Changelog

格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [SemVer](https://semver.org/lang/zh-CN/)。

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
