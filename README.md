# mybatis-schema-spring-boot-starter

[![Maven Central](https://img.shields.io/maven-central/v/io.github.biglv666/mybatis-schema-spring-boot-starter)](https://central.sonatype.com/artifact/io.github.biglv666/mybatis-schema-spring-boot-starter)
[![CI](https://github.com/BIGLV666/mybatis-schema-spring-boot-starter/actions/workflows/ci.yml/badge.svg)](https://github.com/BIGLV666/mybatis-schema-spring-boot-starter/actions/workflows/ci.yml)

> 面向 MyBatis（非 JPA）项目的注解驱动数据库结构管理与数据初始化 starter。

在实体类上用简单注解声明表、列、索引、唯一索引与外键；应用启动时自动对比数据库真实结构，生成 Flyway 兼容的增量 SQL 文件；
并支持在 Java 代码中返回实体 `List` 完成数据初始化/新增。所有模型、数据行都会在写入前做严格校验——宁可启动失败，也不带病运行。

详细设计见 [docs/design.md](docs/design.md)。

## 特性

- **注解声明表结构**：`@Table`、`@Column`、`@Index`、`@Unique`、`@TableIndex`、`@ForeignKey`、`@Transient`，类型自动推断（`SqlType.AUTO`），名称默认蛇形。
- **生成列**：`@Column(generatedExpression = "...", stored = true)` 声明 `GENERATED ALWAYS AS (...) STORED/VIRTUAL`，生成列可建普通/唯一索引；数据变更 INSERT 会自动跳过生成列。
- **小数秒精度**：`@Column(fractionalSeconds = 3)` 渲染 `DATETIME(3)` / `TIMESTAMP(3)` / `TIME(3)`，并与 `information_schema` 精确比较。
- **多数据源选择**：存在多个 `DataSource` Bean 时自动选择唯一 `@Primary`，也可用 `mybatis.schema.data-source` 指定 Bean 名称。
- **启动自动建表与变更**：读取数据库真实结构，生成 `CREATE TABLE` / `ADD COLUMN` / `MODIFY COLUMN` / 索引 / 外键等增量 DDL。
- **SQL 落盘**：生成 Flyway 兼容的 `V{n}__{描述}.sql`，文件头固定在首行写入禁止手动修改的警告块，并记录 SHA-256 校验和。
- **三种运行模式**：`validate`（只校验）、`dry-run`（只生成 SQL 不执行）、`apply`（生成并执行）。
- **代码式数据变更**：`DataMigration<T>` 与 `@SeedData` 共用版本命名空间；只返回实体 `List`，由 starter 生成参数化批量 `INSERT`，先全量校验后统一在事务内执行。
- **严格校验**：模型错误、命名冲突、字段引用歧义、类型/默认值非法、数据行不合法、批内冲突、库内冲突、已执行脚本或数据被修改等，均在启动阶段以中文错误汇总报错。
- **JPA 注解兼容**：可选识别 `jakarta.persistence.*` / `javax.persistence.*` 的 `@Entity`、`@Table`、`@Column`、`@Id`、`@GeneratedValue(IDENTITY)`、`@Transient`、`@Enumerated`。
- **中文优先**：Javadoc、配置说明、错误提示与文档均为中文。

## 环境要求

- JDK 17+
- Spring Boot 3.x
- 生产目标数据库：MySQL 8（测试与本地可用 H2 MySQL 兼容模式）
- MyBatis 3.x 可选（starter 本身不调用 Mapper）

## 快速开始

### 1. 引入依赖

```xml
<dependency>
    <groupId>io.github.biglv666</groupId>
    <artifactId>mybatis-schema-spring-boot-starter</artifactId>
    <version>0.2.0</version>
</dependency>
```

### 2. 配置

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/demo?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai
    username: root
    password: secret

mybatis:
  schema:
    mode: apply # 开发环境自动执行；生产建议 validate 或 dry-run
    script-location: file:src/main/resources/db/migration
```

### 3. 声明实体

```java
package com.example.domain;

import io.github.biglv666.mybatisschema.annotation.*;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table(comment = "用户表")
public class User {

    @Column(type = SqlType.BIGINT, primaryKey = true, autoIncrement = true, comment = "主键")
    private Long id;

    @Column(type = SqlType.VARCHAR, length = 64, nullable = false, comment = "用户名")
    @Unique
    private String username;

    @Column(type = SqlType.BIGINT, nullable = false, comment = "租户ID")
    @ForeignKey(target = Tenant.class, onDelete = ReferentialAction.CASCADE)
    private Long tenantId;

    @Column(type = SqlType.DECIMAL, precision = 10, scale = 2, defaultValue = "0.00", comment = "余额")
    private BigDecimal balance;

    @Column(type = SqlType.DATETIME, defaultValueExpression = DefaultExpression.CURRENT_TIMESTAMP,
            comment = "创建时间")
    private LocalDateTime createTime;

    @Index
    @Column(type = SqlType.VARCHAR, length = 128, comment = "邮箱")
    private String email;
}
```

### 4. 声明数据初始化 / 新增

方式一：实现 `DataMigration<T>` 并注册为 Spring Bean（`script` 记为 `java:{实现类全限定名}`）：

```java
@Component
public class V1InitDictData implements DataMigration<Dict> {

    @Override
    public int version() {
        return 1;
    }

    @Override
    public String description() {
        return "初始化字典数据";
    }

    @Override
    public List<Dict> data() {
        return List.of(
                new Dict("USER", "用户"),
                new Dict("ADMIN", "管理员"));
    }
}
```

方式二：在 `@Bean` 方法上使用 `@SeedData`（`script` 记为 `seed:{beanName}`）：

```java
@Configuration
public class RoleSeedConfig {

    @Bean
    @SeedData(version = 2, description = "初始化角色")
    public List<Role> roleSeeds() {
        return List.of(
                new Role("ADMIN", "管理员"),
                new Role("USER", "普通用户"));
    }
}
```

数据变更版本号在 `DataMigration` 与 `@SeedData` 之间共用，从 1 开始递增；每个版本只执行一次。

## 运行模式

| 行为 | `validate`（默认） | `dry-run` | `apply` |
|---|---|---|---|
| 模型严格校验 | 执行，失败即报错 | 执行，失败即报错 | 执行，失败即报错 |
| 读取数据库结构 + Diff | 是 | 是 | 是 |
| 写 SQL 文件 | 否 | 有差异时写 | 有差异时写 |
| 执行 DDL | 否 | 否 | 是 |
| 写 SCHEMA history | 否 | 否 | 是 |
| 结构有差异时启动 | `fail-on-diff=true` 失败；否则告警 | 成功，输出脚本路径 | 执行后成功 |
| 数据行级/批内/库内冲突校验 | 执行（只读） | 执行（只读） | 执行 |
| 执行数据 INSERT | 否 | 否 | 是 |
| 写 DATA history | 否 | 否 | 是 |
| 有待执行数据变更时启动 | `data.fail-on-pending=true` 失败；否则告警 | 成功，输出清单 | 执行后成功 |

`mybatis.schema.data.mode` 可单独配置数据阶段模式；未配置时跟随 `mybatis.schema.mode`。

建议：本地开发用 `apply`；测试/预发用 `dry-run` 审阅生成的 SQL；生产用 `validate`，变更经审核后执行。

## 配置项

前缀 `mybatis.schema`：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `enabled` | `true` | 是否启用 starter |
| `mode` | `validate` | `validate` / `dry-run` / `apply` |
| `base-packages` | 主启动类所在包 | 实体扫描包，多个用逗号分隔 |
| `data-source` | 空 | 主数据源 Bean 名称；留空时使用唯一 `DataSource` 或唯一 `@Primary` 的 `DataSource` |
| `script-location` | `file:src/main/resources/db/migration` | SQL 落盘目录（需可写，支持 `file:` 前缀或直接路径） |
| `history-table` | `mybatis_schema_history` | history 表名 |
| `naming-strategy` | `snake_case` | 命名策略（当前仅 `snake_case`） |
| `require-primary-key` | `true` | 是否要求每张表有主键 |
| `sync-comments` | `true` | 是否把注释差异计入变更 |
| `allow-destructive` | `false` | 是否允许生成并执行 DROP 冗余列/索引/外键以及删除未声明表 |
| `fail-on-diff` | `true` | `validate` 模式发现结构差异时是否让启动失败 |
| `lock-timeout` | `10s` | apply 模式获取数据库锁的等待时间（支持 `10s`、`500ms` 等） |
| `data.enabled` | `true` | 是否启用数据变更 |
| `data.mode` | 跟随 `mode` | 数据阶段模式 `validate` / `dry-run` / `apply` |
| `data.batch-size` | `500` | 批量 INSERT 与冲突查询的分块大小 |
| `data.fail-on-pending` | `true` | `validate` 模式存在未执行数据变更时是否让启动失败 |
| `data.validate-applied-checksum` | `true` | 已执行数据变更内容变化时是否启动失败 |

配置值非法（如非法模式、负数 batch-size、非法 lock-timeout）会在启动时抛出中文 `MybatisSchemaException`。

## 注解速查

### `@Table`

标注在实体类上。属性：`name`（默认类名蛇形）、`comment`、`engine`（默认 `InnoDB`，仅 MySQL）、`charset`（默认 `utf8mb4`，仅 MySQL）、`collate`（可选，仅 MySQL）。

### `@Column`

标注在实体字段上。属性：`name`、`type`（默认 `AUTO`）、`length`、`precision`、`scale`、`nullable`（默认 `true`，主键自动归一化为 `false`）、`primaryKey`、`autoIncrement`（仅单列整数主键）、`defaultValue`、`defaultValueExpression`、`comment`。

类型映射（`AUTO`）：

| Java 类型 | SQL 类型 | 默认属性 |
|---|---|---|
| `Byte` / `byte` | `TINYINT` | — |
| `Short` / `short` | `SMALLINT` | — |
| `Integer` / `int` | `INT` | — |
| `Long` / `long` | `BIGINT` | — |
| `Boolean` / `boolean` | `BOOLEAN` | MySQL 渲染为 `TINYINT(1)` |
| `Float` / `float` | `FLOAT` | — |
| `Double` / `double` | `DOUBLE` | — |
| `BigDecimal` | `DECIMAL` | 默认 `precision=10, scale=2` |
| `String` | `VARCHAR` | 默认 `length=255` |
| 任意 `Enum` | `VARCHAR` | 存 `name()`，默认 `length=255` |
| `LocalDate` / `java.sql.Date` | `DATE` | — |
| `LocalTime` | `TIME` | — |
| `LocalDateTime` / `Timestamp` / `java.util.Date` / `Instant` / `OffsetDateTime` / `ZonedDateTime` | `DATETIME` | — |
| `byte[]` | — | 不自动推断；需显式 `type=VARBINARY` 且 `length > 0`，或改用 `BLOB` |
| 其他类型 | — | 启动失败，需显式 `SqlType` 或 `@Transient` |

显式类型属性规则：`CHAR` 默认长度 1（1..255）；`VARCHAR` 默认 255（1..65535）；`TEXT` / `MEDIUMTEXT` / `LONGTEXT` / `BLOB` / `JSON` 不允许 length；`DECIMAL` 未指定 precision 默认 10,2，显式 precision 未指定 scale 默认 0；`BINARY` 默认 1，`VARBINARY` 必须显式 length；整数类型不允许 length/precision/scale。

`DefaultExpression`：`NONE`、`CURRENT_TIMESTAMP`、`CURRENT_DATE`、`CURRENT_TIME`（需与列类型匹配）。`defaultValue` 与 `defaultValueExpression` 互斥。

生成列与小数秒：
- `generatedExpression` 非空时声明生成列，`stored` 默认 `true`（`STORED`），`false` 为 `VIRTUAL`；生成列不能设置默认值、主键、自增或外键，也不参与数据变更 INSERT。
- `fractionalSeconds`（0..6）仅用于 `DATETIME` / `TIMESTAMP` / `TIME`，为 0 时渲染不带括号的时间类型。
- 生成列在 MySQL 中回写的表达式会补括号、反引号与字符集前缀，比对时做归一化处理；仍建议模型表达式与数据库保持一致语义。

### `@Index` / `@Unique` / `@TableIndex`

- 字段级 `@Index`（普通单列索引，自动名 `idx_{表名}_{列名}`）、`@Unique`（唯一索引，自动名 `uk_{表名}_{列名}`）。
- 类级 `@TableIndex(columns = {...}, unique = false, name = "")`，可重复标注。`columns` 同时接受 Java 字段名（驼峰）与列名（蛇形），归一化后必须唯一命中字段。
- `BLOB` / `TEXT` / `MEDIUMTEXT` / `LONGTEXT` / `JSON` 列不允许建索引。

### `@ForeignKey`

字段级单列外键，默认引用目标实体的单列主键。属性：`target`、`targetField`（可选，兼容字段名/列名）、`onDelete`、`onUpdate`（默认 `RESTRICT`）、`name`（默认 `fk_{表名}_{列名}`）。
`ReferentialAction`：`RESTRICT`、`CASCADE`、`SET_NULL`、`NO_ACTION`、`SET_DEFAULT`。
支持自引用（如 `parentId -> 本表 id`）；不同表之间的外键循环依赖会在启动时失败并输出完整循环路径。

### `@Transient` 与忽略字段

`static`、Java `transient` 关键字、自定义 `@Transient` 与 JPA `@Transient` 标注的字段不映射数据库列；其余未标 `@Column` 的字段会启动失败，避免漏字段。

### JPA 注解兼容

starter 不依赖 JPA API，通过反射识别 `jakarta.persistence.*` 与 `javax.persistence.*`：

- `@Entity` / `@Table(name, uniqueConstraints)`（支持单列唯一约束；复合唯一约束请用 `@TableIndex`）
- `@Column(name, nullable, length, precision, scale, unique, columnDefinition)`（`columnDefinition` 仅识别不解析）
- `@Id`、`@GeneratedValue(strategy = IDENTITY)`、`@Enumerated`、`@Transient`
- 自定义注解与 JPA 注解可混用；明显配置冲突会导致启动失败，不静默覆盖。
- `@ManyToOne` / `@JoinColumn` 不会自动识别为外键，外键统一用 `@ForeignKey`。

## SQL 文件、版本与 history

- 文件名：`V{版本号}__{描述}.sql`，仅允许 `[a-z0-9_]` 描述；首次建表描述为 `init`，其余为 `auto_sync_{yyyyMMdd_HHmmss}`。
- 版本号：`max(history 中 SCHEMA 版本, 配置目录已有 V{n} 文件, classpath:db/migration 已有 V{n} 文件) + 1`。
- 文件首行固定写入禁止手动修改的警告块；checksum 按去除头部注释后的 SQL 正文计算，已执行脚本正文被修改会导致启动失败。
- `history-table` 默认 `mybatis_schema_history`，记录 `SCHEMA` 与 `DATA` 两类记录；失败的结构变更会写入 `success=0` 记录并在下次启动阻止启动，提示人工确认处理。
- `apply` 模式持有数据库锁（MySQL `GET_LOCK`；H2 进程内锁），多实例同时启动时后到实例等待锁后重新读取结构与 history，不会重复执行。

## 数据变更校验与执行规则

- 收集所有 `DataMigration` Bean 与 `@SeedData` 方法；版本号全局唯一，描述非空；泛型实体类型必须能在运行时解析且为受管实体。
- 先做全量校验，再统一执行：行级（空值/必填/长度/整数范围/浮点/DECIMAL/布尔/日期时间/二进制/JSON/自增）、批内（主键重复、唯一索引重复、外键存在性、自增列混用）、库内只读预检（主键/唯一冲突、外键目标存在性）。
- 任何错误汇总后一次性抛出，**不执行任何一行 SQL、不写 history**。
- 全部待执行数据变更在同一个事务内执行，任一失败整体回滚且不写 history，修复后可直接重启重试；每个成功版本在同一事务内写入一条 `DATA` history（含 checksum）。
- 已执行版本会校验 `script` 与内容 checksum（`data.validate-applied-checksum=true` 时）；修改已执行数据请新增版本，不要改动旧版本内容。
- 生成 SQL 仅使用参数化批量 `INSERT INTO ... VALUES (...), (...)`；自增列全为空时省略该列；`nullable=false` 且有默认值的列遇到 `null` 时使用 `DEFAULT` 关键字；不生成 `UPDATE` / `ON DUPLICATE KEY` / `IGNORE`。

## 常见限制

- 不自动识别表/列重命名：字段改名表现为新增列 + 旧列告警；默认不删除数据库中的冗余列/索引/外键。
- `allow-destructive=true` 会删除受管表的冗余列/索引/外键，并删除当前 schema 中所有未声明表（`history-table` 除外），请谨慎使用。
- MySQL DDL 不支持事务回滚；apply 执行多条 DDL 中途失败时已执行语句不会回滚，history 会记录失败版本并阻止后续启动，需要人工确认数据库状态并处理失败记录。
- 仅支持单列外键、单主 `DataSource`（多个 Bean 时需唯一 `@Primary` 或用 `data-source` 指定）、MySQL 8 / H2（仅测试）；不替代 Flyway/Liquibase 的全量能力。

## 构建与测试

```bash
./mvnw test
```

测试使用 H2 MySQL 兼容模式（`jdbc:h2:mem:...;MODE=MySQL;DATABASE_TO_LOWER=TRUE`）。

## 变更日志与许可

- 变更日志：[CHANGELOG.md](CHANGELOG.md)
- 许可证：[Apache License 2.0](LICENSE)
