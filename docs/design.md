# mybatis-schema-spring-boot-starter 详细设计文档

> 版本：0.1 设计稿
> 日期：2026-12-25
> 模块坐标：`io.github.biglv666:mybatis-schema-spring-boot-starter`
> 包名：`io.github.biglv666.mybatisschema`

---

## 1. 概述

### 1.1 目标

为 MyBatis（非 JPA）项目提供注解驱动的数据库结构管理能力，让开发者只在 Java 代码里就能完成数据库初始化与变更：

1. **表结构声明**：在实体类上使用简单注解（类型用枚举，名称默认蛇形，尽量不写字符串）声明表、列、索引、唯一索引、外键。
2. **启动自动建表与变更**：应用启动时对比实体声明与数据库真实结构，生成增量 DDL。
3. **SQL 落盘**：DDL 以 Flyway 兼容的 `V{n}__{描述}.sql` 文件名落盘，文件头包含版本号、生成时间、变更摘要；同时写入 `schema_history` 表。
4. **三种运行模式**：`validate`（只校验）、`dry-run`（只生成 SQL 不执行）、`apply`（生成并执行）。
5. **严格校验**：注解模型和数据行在写入前做完整校验，任何错误都在插入/建表前报错，避免"插一半崩掉"。
6. **代码式数据初始化/变更**：在代码里返回实体 `List`，由 starter 批量生成 INSERT 并校验，不用手写 SQL。
7. **中文优先**：注解 Javadoc、配置说明、README、启动错误提示全部使用中文。

### 1.2 非目标（v1 不做）

- 不做表/列重命名自动识别（重命名表现为新增+旧列保留，默认不删旧）。
- 默认不删除、不收缩数据库中的已有表、列、索引、外键（只告警）。
- 不做复合外键（v1 只支持单列外键）。
- 不兼容 MyBatis-Plus 的 `@TableName/@TableField`（后续可扩展）。
- 不替代 Flyway/Liquibase 的全量能力（不处理 SQL 回滚脚本、多数据源编排）。
- 不自动迁移已有的存量历史数据（只做代码声明的数据初始化/新增变更）。

### 1.3 技术栈

- Spring Boot 3.x（`AutoConfiguration.imports`）
- Java 17
- MyBatis 3.x（可选依赖，仅 `DataMigration` 之外不强制）
- MySQL 8 为目标数据库；H2（MySQL 兼容模式）用于单元测试与集成测试
- 构建：Maven

### 1.4 严格校验原则（硬性要求）

> **核心原则：宁可启动失败，也不带病运行。** 所有能在启动阶段发现的问题，必须在启动阶段以中文错误信息拦下，不允许降级、忽略、静默兜底或自动猜测修复。

1. **启动即拦截**
   - 注解模型错误、命名冲突、索引/外键引用错误、类型属性非法、数据行不合法、数据冲突等，全部在启动阶段抛出异常并终止应用启动。
   - 不允许"先启动成功，运行到某条 SQL 才报错"的情况；数据变更必须先全量校验通过，才允许执行任何写入。
   - 唯一允许只告警的情况是明确列出的非破坏性差异（如数据库多出未声明的列/索引/外键）；其余全部按错误处理，并可通过后续 `strict` 配置进一步收紧。

2. **字符串引用必须归一化后严格校验**
   - `@TableIndex.columns`、`@ForeignKey.targetField` 等由用户手写字符串的字段引用，**同时兼容 Java 字段名（驼峰）和数据库列名（蛇形/下划线）**；最终统一按命名策略归一化为列名后再校验。
   - 示例：字段 `tenantId` 的列名为 `tenant_id`，以下写法都合法且等价：
     - `@TableIndex(columns = {"tenantId", "username"})`
     - `@TableIndex(columns = {"tenant_id", "username"})`
     - `@ForeignKey(target = Tenant.class)`（省略 `targetField`，默认目标主键）
     - `@ForeignKey(target = Tenant.class, targetField = "tenantId")` 或 `targetField = "tenant_id"`
   - 归一化后必须能唯一命中一个已映射字段（或目标列）；出现**找不到、命中多个、列名重复、类型不匹配、非唯一列**等情况，一律启动失败，错误信息列出原始写法、归一化结果和候选/冲突项。
   - 显式 `@Table(name=...)`、`@Column(name=...)`、索引名、外键名等同样做合法性与重复校验，不合法直接启动失败。

3. **命名冲突检测**
   - 驼峰字段 `userName` 与下划线字段 `user_name` 同时存在时会归一化为同一列名，启动失败并提示两个字段。
   - 表名、列名、索引名、外键名分别在各自命名空间内查重（索引名、外键名在同表内唯一），自动生成名与显式名一起参与查重。

4. **不静默兜底**
   - 未标注 `@Column` / `@Transient` 的字段 → 启动失败，要求显式声明。
   - 自定义注解与 JPA 注解同时存在且配置冲突 → 启动失败，不静默覆盖。
   - 无法推断的 Java 类型、非法类型属性组合、无法解析的默认值字面量 → 启动失败。
   - 数据行出现 `null` 必填列、超长、越界、精度不符、批内重复、库内冲突、外键缺失 → 汇总报错，不插入任何一行。
   - 已执行的数据变更内容被修改（checksum 不一致）→ 启动失败。
   - 生成的 SQL 文件被手动修改（checksum 不一致）→ 启动失败。

5. **错误信息可定位**
   - 每个错误必须包含阶段、实体/表/版本/script/行号/字段、原因和修复建议；同一阶段发现多个问题时汇总输出，避免改一个报一个。

---

## 2. 快速开始

### 2.1 引入依赖

```xml
<dependency>
    <groupId>io.github.biglv666</groupId>
    <artifactId>mybatis-schema-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

### 2.2 配置

```yaml
mybatis:
  schema:
    mode: apply # 开发环境自动执行；生产建议 validate 或 dry-run
    script-location: file:src/main/resources/db/migration
```

### 2.3 声明实体

```java
package com.example.domain;

import io.github.biglv666.mybatisschema.annotation.*;
import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;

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

    @Column(type = SqlType.DATETIME, defaultValueExpression = DefaultExpression.CURRENT_TIMESTAMP, comment = "创建时间")
    private LocalDateTime createTime;

    @Index
    @Column(type = SqlType.VARCHAR, length = 128, comment = "邮箱")
    private String email;
}
```

> 上面的 `@Unique`、`@Index`、`@Column` 可以叠加在同一个字段上；示例为展示拆成了不同字段。

### 2.4 声明代码式数据初始化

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
                new Dict("ADMIN", "管理员")
        );
    }
}
```

或使用声明式 `@SeedData`：

```java
@Configuration
public class RoleSeedConfig {

    @Bean
    @SeedData(version = 2, description = "初始化角色")
    public List<Role> roleSeeds() {
        return List.of(
                new Role("ADMIN", "管理员"),
                new Role("USER", "普通用户")
        );
    }
}
```

---

## 3. 注解与枚举 API

所有注解位于 `io.github.biglv666.mybatisschema.annotation`，枚举位于 `io.github.biglv666.mybatisschema.enums`。

### 3.1 `@Table`

标注在实体类上，表示该类由 starter 管理表结构。

```java
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Table {

    /** 表名。留空时按类名转蛇形，例如 UserOrder -> user_order。 */
    String name() default "";

    /** 表注释（中文优先）。 */
    String comment() default "";

    /** 存储引擎，仅 MySQL 生效。默认 InnoDB。 */
    String engine() default "InnoDB";

    /** 字符集，仅 MySQL 生效。默认 utf8mb4。 */
    String charset() default "utf8mb4";

    /** 字符集排序规则，可选。例如 utf8mb4_general_ci。 */
    String collate() default "";
}
```

规则：

- `name` 为空时默认蛇形命名；显式指定时必须匹配 `^[a-zA-Z_][a-zA-Z0-9_]*$`，长度不超过 64。
- 表名不重复；重复时启动失败并列出两个类。
- `engine` / `charset` / `collate` 只在 MySQL 方言下渲染；H2 测试方言忽略。
- 支持从父类继承字段（父类本身不一定要标 `@Table`，但字段必须标 `@Column` 或 JPA `@Column`）。

### 3.2 `@Column`

标注在字段上。

```java
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Column {

    /** 列名。留空时按字段名转蛇形，例如 tenantId -> tenant_id。 */
    String name() default "";

    /** 列类型。默认 AUTO，根据 Java 字段类型自动推断。 */
    SqlType type() default SqlType.AUTO;

    /** 字符串/二进制长度。VARCHAR 默认 255，CHAR 默认 1；VARBINARY 必须显式指定；其他类型不允许设置。 */
    int length() default 0;

    /** DECIMAL 精度。默认 10。 */
    int precision() default 0;

    /** DECIMAL 小数位。默认 2（precision 显式指定而未指定 scale 时默认为 0）。 */
    int scale() default 0;

    /** 是否允许为 NULL，默认 true。 */
    boolean nullable() default true;

    /** 是否为主键，默认 false。 */
    boolean primaryKey() default false;

    /** 是否自增，默认 false。仅允许单个整数主键列使用。 */
    boolean autoIncrement() default false;

    /** 默认值字面量，例如 "0" / "abc" / "2026-01-01"。字符串内容会按列类型校验并安全转义。 */
    String defaultValue() default "";

    /** 默认值表达式，适合 CURRENT_TIMESTAMP 等；与 defaultValue 互斥。 */
    DefaultExpression defaultValueExpression() default DefaultExpression.NONE;

    /** 列注释（中文优先）。 */
    String comment() default "";
}
```

规则：

- `name` 为空默认蛇形；显式指定规则同表名。
- 同一实体中列名不能重复（包括继承字段与子类字段冲突）。
- 主键列自动归一化为 `nullable=false`（无需显式写 `nullable=false`）。
- 非 `static`、非 `transient`、未标 `@Column`/JPA `@Column`/`@Transient`（自定义或 JPA）的字段会启动报错，提示补 `@Column` 或 `@Transient`（避免漏字段）。
- `autoIncrement=true` 必须是主键、单列主键、整数类型（TINYINT/SMALLINT/INT/BIGINT）。
- `defaultValue` 与 `defaultValueExpression` 同时设置会启动报错。
- `SqlType.AUTO` 根据 Java 类型推断，见 3.6 映射表。
- 主键默认要求存在（`mybatis.schema.require-primary-key=true`）；不支持无主键表时可关闭。

### 3.3 `@Index` 与 `@Unique`

标注在字段上，用于单列普通索引和单列唯一索引。

```java
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Index {

    /** 索引名。留空时自动生成 idx_{表名}_{列名}。 */
    String name() default "";
}

@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Unique {

    /** 唯一索引名。留空时自动生成 uk_{表名}_{列名}。 */
    String name() default "";
}
```

规则：

- `@Unique` 等价于创建一个唯一索引（MySQL `UNIQUE KEY`），不会修改列本身的 `nullable`。
- 自动生成的名字超过 64 字符或与已有索引名冲突时，启动失败并提示显式指定 `name`。
- 索引名、索引列都做严格校验。
- BLOB/TEXT/JSON 列上建索引在 MySQL 需要前缀长度，v1 直接报错提示改用 VARCHAR。

示例：

```java
@Column(type = SqlType.VARCHAR, length = 64, nullable = false)
@Unique
private String username;      // uk_user_username

@Column(type = SqlType.VARCHAR, length = 128)
@Index
private String email;         // idx_user_email
```

### 3.4 `@TableIndex`

标注在实体类上，用于复合索引 / 复合唯一索引；可重复标注，字段名使用 **Java 字段名**。

```java
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(TableIndexes.class)
public @interface TableIndex {

    /** 组成索引的 Java 字段名，按顺序排列。 */
    String[] columns();

    /** 是否唯一索引，默认 false。 */
    boolean unique() default false;

    /** 索引名。留空时自动生成：普通索引 idx_{表名}_{列名...}，唯一索引 uk_{表名}_{列名...}。 */
    String name() default "";
}
```

示例：

```java
@Table(comment = "用户表")
@TableIndex(columns = {"tenantId", "username"}, unique = true)
@TableIndex(columns = {"deptId", "createTime"})
public class User {
    // ...
}
```

规则：

- `columns` 不能为空，不能有重复列（归一化后比较，例如同时写 `tenantId` 和 `tenant_id` 视为重复并报错）。
- 每个字段引用同时兼容 **Java 字段名（驼峰）与数据库列名（蛇形/下划线）**：先按命名策略归一化为列名，再在实体映射（含继承字段）中唯一匹配；找不到、命中多个或未映射为列时启动失败。
- 自动命名规则同上；同名或同列重复定义会启动失败。
- 生成的索引名最终按蛇形列名拼：`uk_user_tenant_id_username`。

### 3.5 `@ForeignKey`

标注在外键字段上，单列外键；默认引用目标实体主键。

```java
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ForeignKey {

    /** 目标实体类，必须在扫描范围内且由 starter 管理。 */
    Class<?> target();

    /**
     * 目标字段（Java 字段名）。
     * 留空时默认引用目标实体的单列主键；
     * 目标为复合主键时必须显式指定。
     */
    String targetField() default "";

    /** 删除时动作，默认 RESTRICT。 */
    ReferentialAction onDelete() default ReferentialAction.RESTRICT;

    /** 更新时动作，默认 RESTRICT。 */
    ReferentialAction onUpdate() default ReferentialAction.RESTRICT;

    /** 外键约束名，留空时自动生成 fk_{表名}_{列名}。 */
    String name() default "";
}
```

示例：

```java
@Column(type = SqlType.BIGINT, nullable = false, comment = "租户ID")
@ForeignKey(target = Tenant.class, onDelete = ReferentialAction.CASCADE)
private Long tenantId;
```

规则（严格校验）：

- `target` 必须是扫描到的受管实体，且不是自身以外的未注册类；允许自引用（例如 `parentId -> 本表 id`）。
- `targetField` 留空：目标实体必须有单列主键；复合主键时报错并要求显式指定。
- `targetField` 同时兼容目标实体的 Java 字段名（驼峰）和数据库列名（蛇形/下划线），归一化后唯一匹配目标列；找不到、命中多个或未映射时启动失败，错误信息打印原始写法与归一化结果。
- `targetField` 指向的列必须是主键或单列唯一列（`@Unique` / JPA `unique=true` / 单列唯一 `@TableIndex`）；复合唯一索引不能作为外键目标。
- 两边 SQL 类型必须完全一致（类型、长度/精度、有符号性一致）；不一致启动报错。
- 外键列不能是 BLOB/TEXT/JSON，不能是自增列；同一字段不能标多个 `@ForeignKey`。
- `SET_NULL` 要求外键列 `nullable=true`；`SET_DEFAULT` 要求外键列有默认值。
- 建表按外键依赖拓扑排序；存在循环依赖时启动失败并输出完整循环路径（如 `a -> b -> c -> a`）。
- 约束名自动生成 `fk_{表名}_{列名}`，超长或冲突时报错提示显式指定。

`ReferentialAction` 枚举：

```java
public enum ReferentialAction {
    RESTRICT,    // 限制
    CASCADE,     // 级联
    SET_NULL,    // 置空
    NO_ACTION,   // 无动作
    SET_DEFAULT  // 置默认值
}
```

### 3.6 `SqlType` 枚举

```java
public enum SqlType {
    AUTO,
    TINYINT, SMALLINT, INT, BIGINT,
    FLOAT, DOUBLE, DECIMAL,
    BOOLEAN,
    CHAR, VARCHAR, TEXT, MEDIUMTEXT, LONGTEXT,
    DATE, TIME, DATETIME, TIMESTAMP,
    BINARY, VARBINARY, BLOB,
    JSON
}
```

Java 类型自动推断（`AUTO`）：

| Java 字段类型 | 推断 SQL 类型 | 默认属性 |
|---|---|---|
| `Byte` / `byte` | `TINYINT` | — |
| `Short` / `short` | `SMALLINT` | — |
| `Integer` / `int` | `INT` | — |
| `Long` / `long` | `BIGINT` | — |
| `Boolean` / `boolean` | `BOOLEAN` | MySQL 渲染为 `TINYINT(1)` |
| `Float` / `float` | `FLOAT` | — |
| `Double` / `double` | `DOUBLE` | — |
| `BigDecimal` | `DECIMAL` | 默认 precision=10, scale=2 |
| `String` | `VARCHAR` | 默认 length=255 |
| `Enum`（任意枚举） | `VARCHAR` | 存 `name()`，默认 length=255 |
| `LocalDate` / `java.sql.Date` | `DATE` | — |
| `LocalTime` | `TIME` | — |
| `LocalDateTime` / `Timestamp` / `java.util.Date` / `Instant` / `OffsetDateTime` / `ZonedDateTime` | `DATETIME` | — |
| `byte[]` | `VARBINARY` | 不自动推断；必须显式指定 `type = SqlType.VARBINARY` 且 `length > 0`，或改用 `BLOB` |
| 其他类型 | — | 启动失败，要求显式指定 `SqlType` 或加 `@Transient` |

显式指定类型时的属性规则：

- `CHAR`：length 1..255，默认 1；`VARCHAR`：length 1..65535，默认 255。
- `TEXT` / `MEDIUMTEXT` / `LONGTEXT` / `BLOB` / `JSON`：不允许设置 length。
- `DECIMAL`：precision 1..65，scale 0..30 且 scale <= precision；未指定 precision 时默认 10,2；显式 precision 未指定 scale 时默认 0。
- `TINYINT` / `SMALLINT` / `INT` / `BIGINT` 不允许设置 length/precision/scale。
- `BINARY` / `VARBINARY`：`BINARY` 默认 1；`VARBINARY` 必须显式指定 length > 0（不提供默认值）。
- 冲突的属性配置直接启动失败。

### 3.7 `DefaultExpression` 枚举

```java
public enum DefaultExpression {
    NONE,               // 无默认值
    CURRENT_TIMESTAMP,  // CURRENT_TIMESTAMP
    CURRENT_DATE,       // CURRENT_DATE
    CURRENT_TIME        // CURRENT_TIME
}
```

- `DefaultExpression` 仅用于表达式默认值，避免用户写原始 SQL 字符串。
- `defaultValue` 字面量按列类型校验后渲染：数字/布尔不加引号，字符串/日期加单引号并转义。

### 3.8 JPA 注解兼容

starter 不依赖 JPA API，通过反射识别以下注解（`jakarta.persistence.*` 与 `javax.persistence.*` 都支持）：

| JPA 注解 | 映射行为 |
|---|---|
| `@Entity` / `@Table` | 标记实体；`@Table.name` 作为表名；`@Table(uniqueConstraints=...)` 支持单列唯一约束 |
| `@Column` | `name`、`nullable`、`length`、`precision`、`scale`、`unique`、`columnDefinition`（仅识别为提示，不解析复杂 SQL） |
| `@Id` | 该列为 `primaryKey=true` |
| `@GeneratedValue(strategy=IDENTITY)` | 该列为 `autoIncrement=true` |
| `@Transient` | 忽略字段（同时支持自定义 `@Transient`、JPA `@Transient` 与 Java `transient` 关键字） |
| `@Enumerated` | 枚举仍按 `name()` 存 VARCHAR |

说明：

- JPA 的 `@ManyToOne` / `@JoinColumn` 在 v1 **不会**自动识别为外键；外键统一用 `@ForeignKey`。
- 同时存在自定义注解与 JPA 注解时：配置一致则正常合并；配置冲突（如列名、可空性、长度不一致）则启动失败并列出冲突项，不静默覆盖。
- JPA 的 `@Entity` 未指定表名时按类名蛇形；无 `@Table` 的 `@Entity` 也会被扫描。

---

## 4. 数据初始化 / 数据变更 API

数据变更（Data）与表结构变更（Schema）共用同一张 history 表和同一套启动流程；数据变更在表结构同步完成之后执行。

### 4.1 核心原则

1. **用户只返回实体 List，不写 SQL**。starter 负责把实体映射成列并生成参数化批量 INSERT。
2. **先全量校验，后统一执行**。任何一行不合法都在写入前报错，不会出现"插了一半"。
3. **全部待执行数据变更在同一个事务内执行**，任意失败整体回滚，不写 history。
4. **每个变更只执行一次**，执行成功后按版本记录到 history；已执行版本再次启动时做内容校验。
5. `version()` / `data()` 必须是纯函数，不得访问数据库或依赖外部可变状态。

### 4.2 接口式：`DataMigration<T>`

```java
package io.github.biglv666.mybatisschema.data;

/**
 * 代码式数据变更。
 *
 * @param <T> 返回的实体类型，必须是受管实体（标有 @Table 或 JPA @Entity/@Table）
 */
public interface DataMigration<T> {

    /** 变更版本号，全局唯一（与 @SeedData 共用命名空间），从 1 开始递增。 */
    int version();

    /** 变更描述，用于日志和 history 表，不能为空。 */
    String description();

    /** 返回本次要插入的数据。只做数据构建，不要在这里操作数据库。 */
    List<T> data();
}
```

实现类注册为 Spring Bean 即可被自动发现：

```java
@Component
public class V102AddAdminUser implements DataMigration<User> {

    @Override
    public int version() {
        return 102;
    }

    @Override
    public String description() {
        return "新增管理员账号";
    }

    @Override
    public List<User> data() {
        User u = new User();
        u.setUsername("admin");
        u.setTenantId(1L);
        return List.of(u);
    }
}
```

说明：

- 泛型 `T` 必须能在运行时解析（实现类直接写 `implements DataMigration<User>`）。使用原始类型、动态代理无法解析时启动失败，并提示改用 `@SeedData` 或明确泛型。
- Spring AOP 代理会被解包到目标类解析泛型。
- `script` 记为 `java:{实现类全限定名}`，类名重命名视为不同变更。
- 同一个类不能注册多个 Bean 实例（会按重复版本/重复实现报错）。

### 4.3 声明式：`@SeedData`

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface SeedData {

    /** 变更版本号，全局唯一（与 DataMigration 共用命名空间）。 */
    int version();

    /** 变更描述。 */
    String description();
}
```

标注在 `@Bean` 方法上，方法返回 `List<T>`、`Collection<T>` 或 `T[]`：

```java
@Configuration
public class SeedConfig {

    @Bean
    @SeedData(version = 2, description = "初始化角色")
    public List<Role> roleSeeds() {
        return List.of(
                new Role("ADMIN", "管理员"),
                new Role("USER", "普通用户")
        );
    }
}
```

规则：

- 必须标在 `@Bean` 方法上（`@Configuration` 或 `@Bean` 方法均可），返回类型必须能解析出**唯一**元素类型 `T`；原始 `List`、`Object` 等无法解析时报错。
- `T` 必须是受管实体。
- `script` 记为 `seed:{beanName}`。
- 每次启动会调用该 Bean 方法构造数据用于校验；因此必须无副作用。
- 与 `DataMigration` 共用版本序号空间：例如 `DataMigration` 用了版本 1，`@SeedData` 就不能再用 1。

### 4.4 数据校验规则（严格）

所有待执行数据变更收集完成后，按以下顺序做全量校验；汇总所有错误后一次性抛出（错误信息包含版本、script、行号、字段名、原因）。

#### 4.4.1 变更定义校验

- `version >= 1`；`description` 非空。
- 版本号全局唯一；重复版本启动失败并列出冲突的两个来源。
- 已执行过的版本：
  - 检查 history 中同版本的 `script` 是否一致；不一致（例如原来是 `seed:roleSeeds`，现在是 `java:xxx`）启动失败。
  - `validate-applied-checksum=true`（默认）时，重新计算当前数据变更的内容校验和，与 history 中记录不一致说明已执行的变更被修改过，启动失败（要求新增版本而不是改旧版本）。
- 实体必须满足第 5 章的表结构模型校验；实体必须有可用构造器/可访问字段（无参构造器可由反射设置字段，prefer 无参构造器）。

#### 4.4.2 行级静态校验

对每一行（从 1 开始编号，错误信息使用 1 基行号）：

| 检查项 | 规则 |
|---|---|
| 行对象 | 不能为 `null`；实际类型必须与声明的实体类型一致 |
| 必填 / NULL | `nullable=false` 且无默认值且不是自增列 → 不能为 `null`；`nullable=true` 允许 `null`；`nullable=false` 但有默认值 → 允许 `null`，生成 SQL 使用 `DEFAULT` |
| 自增列 | 允许为 `null`（省略该列）；非空值必须是正整数；同一列不能混用"部分 null 部分非 null" |
| 字符串长度 | 按 `VARCHAR(length)` / `CHAR(length)` 校验字符数不超过 length；`TEXT*` 不限制 |
| 枚举 | 存储 `name()`，长度按 VARCHAR 规则校验 |
| 整数范围 | 按 `TINYINT` / `SMALLINT` / `INT` / `BIGINT` 的有符号范围校验 |
| 浮点 | 不允许 `NaN` / `Infinity` |
| DECIMAL | 实际小数位 <= `scale`，实际总位数（不含符号和小数点）<= `precision`；不做隐式四舍五入 |
| BOOLEAN | Java `Boolean` 正常；显式 `TINYINT` 时仅允许 0/1 |
| 日期时间 | 非空值合法；`DATE` / `TIME` / `DATETIME` 不接收超出语义的值 |
| 二进制 | `VARBINARY(length)` 长度 <= length；`BLOB` 不限制 |
| JSON | 字段值序列化为 JSON 字符串后必须是合法 JSON（依赖 Jackson；缺失时给出清晰错误） |
| 未映射字段 | 非 `static`/`transient` 且未标 `@Column`/`@Transient` 的字段启动失败 |

字段访问：

- 默认通过反射读取字段值（支持父类字段）；字段顺序与实体声明顺序一致（父类在前）。
- 实体字段可以使用基本类型，此时不会为 `null`；若列 `nullable=false` 正常。
- 默认值类型校验：`defaultValue` 字面量必须能按列类型解析（数字可解析、日期格式合法等），在模型校验阶段完成。

#### 4.4.3 批内冲突校验

先对**全部待执行行**做批内检查，不依赖数据库：

- **主键重复**：主键值组合（忽略自增列为 `null` 的行）不能重复。
- **唯一索引重复**：每个单列 `@Unique`、复合唯一索引、JPA `unique=true`，其列组合在实际值（忽略包含 `null` 的组合，遵循 MySQL 唯一索引允许多个 NULL 的语义）上不能重复。
- **外键存在性**：
  - 外键值为 `null` 且列允许 `null`：合法。
  - 外键值非空：目标值必须存在于以下之一：
    1. 数据库目标表中（现有数据）；
    2. 版本号更小的待执行数据变更中；
    3. 同一批数据中排在当前行**之前**的行（支持自引用）。
  - 若目标行只有在更高版本或后面才出现，启动失败并提示调整版本号或数据顺序。

#### 4.4.4 数据库冲突预检查

在写入前用只读查询检查数据库现状（在表结构同步之后执行；若表不存在，schema 同步已在更早阶段报错）：

- 主键值是否已存在；存在则报错并打印冲突行号与主键值。
- 每个唯一索引键组合是否已存在；存在则报错。
- 外键目标值是否存在于目标表（用于目标数据已存在于数据库的情况）。
- 通配/大列表按 `mybatis.schema.data.batch-size` 分块查询，避免单条 SQL 参数过多。

#### 4.4.5 生成 SQL 的约定

- 只生成 `INSERT INTO {table} ({columns}) VALUES (?, ...), (?, ...)` 参数化批量插入；不生成 `UPDATE` / `ON DUPLICATE KEY UPDATE` / `IGNORE`。
- 列集合：实体所有映射列；自增列全为 `null` 时省略；某列有默认值且某行该列为 `null` 时该位置使用 `DEFAULT` 关键字。
- 批量大小默认 500（可配置）。
- 所有字段值都走 JDBC 参数绑定，无字符串拼接值。

### 4.5 执行顺序与事务语义

1. 按版本号升序收集所有待执行的 `DataMigration` 和 `@SeedData`（跳过 history 中已成功的版本）。
2. 完成 4.4.1 ~ 4.4.4 全部校验；有任何错误 → 汇总抛错，**不执行任何 SQL、不写 history**，应用启动失败。
3. 打开单一数据库连接，开启事务（`autoCommit=false`）：
   - 按版本升序逐个执行批量 INSERT；
   - 每成功一个版本，在同一事务内插入一条 history 记录（`type=DATA`）；
   - 全部完成后提交。
4. 执行期间若发生任何异常（包括并发写入导致的唯一键冲突、数据库错误）：
   - 整体回滚，已插入的任何数据都不保留；
   - 不写 history；
   - 应用启动失败，错误信息包含版本、script、数据库错误原因；
   - 修复后重启会重新执行，因无部分写入所以可安全重试。

边界说明：

- 表结构 DDL 在数据变更之前执行；MySQL 的 DDL 会隐式提交，若数据阶段失败，DDL 不会回滚（history 中 SCHEMA 记录仍保留）。文档与错误信息会明确提示这一点。
- 同一个启动周期内，数据变更共用一个事务，任一版本失败会导致同批其他版本的数据也回滚。
- 多实例同时启动时，apply 模式在整个同步过程（DDL + 数据）持有数据库锁（MySQL `GET_LOCK`），后到的实例等待锁后重新读取结构和 history，不会重复插入。

---

## 5. 表结构模型严格校验清单

启动时先构建实体模型并校验（**所有模式都会执行**；按 1.4 严格校验原则，有错误立即终止启动，不读数据库）。所有用户手写的字段引用字符串先归一化（驼峰/下划线都转为列名）再统一校验，找不到或冲突直接失败：

### 5.1 实体与命名

- 受管实体：标有 `@Table` 自定义注解，或带 JPA `@Entity` / `@Table`；不能是接口、抽象类、枚举、注解。
- 表名默认蛇形（`UserOrder` → `user_order`），显式 `name` 需合法且不重复。
- 列名默认蛇形，显式 `name` 需合法且同一实体不重复。
- 表名、列名、索引名、外键名长度不超过 64。
- 字段：非 `static`、非 `transient`、非 `@Transient`（自定义或 JPA）的字段必须映射；支持父类字段，父子同名字段报错。

### 5.2 主键与列属性

- 默认每张表至少有一个主键（可配置关闭）；允许联合主键。
- `autoIncrement` 只能用于单列主键且为整数类型。
- 主键列自动归一化为 `nullable=false`（无需显式写 `nullable=false`）。
- 自增列默认值必须为空。
- 类型属性规则见 3.6；非法组合直接报错。

### 5.3 索引与唯一索引

- `@Index` / `@Unique` 只能用于普通可索引列（非 BLOB/TEXT/JSON）。
- `@TableIndex.columns` 非空；每项同时接受 Java 字段名（驼峰）或列名（蛇形/下划线），归一化后必须唯一命中有映射的字段；归一化后重复列、找不到、命中多个都启动失败。
- 被引用字段必须是可索引列（非 BLOB/TEXT/JSON）。
- 索引名（自动或显式）唯一且合法。
- 同一组列不能重复声明同名/同定义索引；显式 `name` 与自动生成名冲突时启动失败并提示改名。
- 自动命名规则：普通索引 `idx_{表名}_{列名...}`，唯一索引 `uk_{表名}_{列名...}`，全部蛇形。

### 5.4 外键

- `target` 必须是被扫描到的受管实体。
- `targetField` 默认目标单列主键；复合主键时必填。
- 目标列存在且是主键或单列唯一列。
- 源列与目标列 SQL 类型完全一致。
- 源列非 BLOB/TEXT/JSON、非自增；不能重复标外键。
- `SET_NULL` 要求源列可空；`SET_DEFAULT` 要求源列有默认值。
- 约束名合法且唯一。
- 外键依赖图检测循环；报错时输出完整循环路径。

---

## 6. 数据库结构读取与 DDL Diff 规则

### 6.1 结构读取

- **MySQL 8**：读取 `information_schema.TABLES / COLUMNS / STATISTICS / KEY_COLUMN_USAGE / REFERENTIAL_CONSTRAINTS`，获取表、列、类型、可空、默认值、自增、注释、索引、外键。
- **H2（测试）**：通过 JDBC `DatabaseMetaData` 与信息模式读取同等信息。
- 只对比受管实体对应的表；数据库中的其他表默认不处理，仅 `allow-destructive=true` 时删除所有未声明表（history 表除外）。

### 6.2 Diff 行为

| 差异 | 生成 SQL | apply 行为 |
|---|---|---|
| 表不存在 | `CREATE TABLE ...`（列、主键、索引、注释） | 自动执行 |
| 列不存在 | `ALTER TABLE t ADD COLUMN ...`（追加到末尾） | 自动执行 |
| 列类型/长度/精度/可空/默认值/自增/注释不一致 | `ALTER TABLE t MODIFY COLUMN ...`（完整列定义） | 自动执行 |
| 索引缺失 | `ALTER TABLE t ADD [UNIQUE] INDEX ...` | 自动执行 |
| 索引定义不一致（同名但列/唯一性不同） | `ALTER TABLE t DROP INDEX ... , ADD [UNIQUE] INDEX ...` | 自动执行（可能因重复数据失败） |
| 外键缺失 | `ALTER TABLE t ADD CONSTRAINT fk_... FOREIGN KEY ...` | 自动执行 |
| 外键定义不一致（目标列/动作不同） | `DROP FOREIGN KEY ...` + `ADD CONSTRAINT ...` | 自动执行（存在孤儿数据时 DB 报错） |
| 数据库多出受管表未声明的列/索引/外键 | 不生成 SQL，只输出中文告警 | 不处理 |
| 删除表、删除列、删除索引、删除外键 | 仅在 `allow-destructive=true` 时生成 `DROP ...`（删除表作用于数据库中所有未声明表，history 表除外） | 默认不执行 |
| 实体新增了列（老数据） | `ADD COLUMN` | 自动执行 |

补充：

- 建表语句先创建所有缺失表（按外键拓扑顺序），再统一 `ADD CONSTRAINT` 外键；避免依赖顺序问题。
- `MODIFY COLUMN` 在 MySQL 下会重写列定义，应尽量保持与声明一致（类型、可空、默认、自增、注释）。
- `sync-comments=false` 时忽略注释差异。
- 注释、字符串默认值做转义；标识符用反引号（MySQL）/双引号（H2）。
- 迁移不自动推断重命名：实体字段改名会被视为"新增列 + 旧列多余（仅告警）"。

---

## 7. SQL 文件、版本号与 History 表

### 7.1 落盘位置

- 默认 `mybatis.schema.script-location=file:src/main/resources/db/migration`。
- 目录不存在时自动创建。
- 打包运行无法写入源码目录时，apply/dry-run 在需要写文件时启动报错，提示改为外部可写目录（如 `file:/opt/app/db/migration`）。
- 版本号扫描同时包含配置目录与 classpath 下的 `db/migration`，避免与已提交的 SQL 文件冲突。

### 7.2 文件命名与内容

- 文件名：`V{版本号}__{描述}.sql`，Flyway 兼容。
  - 版本号：整数，从 1 开始递增。
    `nextVersion = max(history 中 SCHEMA 版本, 配置目录已有 V{n}__ 文件, classpath:db/migration 已有 V{n}__ 文件) + 1`。
  - 描述：
    - 首次建表（全部为 `CREATE TABLE` 且无已有受管表）→ `init`；
    - 其他 → `auto_sync_{yyyyMMdd_HHmmss}`。
  - 仅允许 `[a-z0-9_]`。
- 文件**最顶部**必须写入禁止手动修改的警告，然后才是版本/时间/变更摘要注释。警告使用中文，内容固定：

```sql
-- ============================================================
-- 警告：本文件由 mybatis-schema-spring-boot-starter 自动生成，禁止手动修改！
-- 如需变更表结构，请修改实体注解后重新生成；如需变更数据，请新增数据变更版本。
-- 手动修改或改动生成配置会导致校验和不一致，启动校验将直接失败。
-- ============================================================
-- 版本: V2
-- 生成时间: 2026-12-25T14:30:00+08:00
-- 生成器: mybatis-schema-spring-boot-starter 0.1.0
-- 应用: mybatis-schema-demo
-- 变更摘要:
--   [新增列] user.email VARCHAR(128) NULL COMMENT '邮箱'
--   [新增索引] idx_user_email (email)
--   [新增外键] fk_user_tenant_id (tenant_id) -> tenant(id) ON DELETE CASCADE
-- ============================================================
ALTER TABLE `user` ADD COLUMN `email` VARCHAR(128) NULL COMMENT '邮箱';
...
```

- 警告块固定在文件第 1 行，任何生成方式（MySQL / H2、建表 / 变更）都必须带上。
- 每个文件只记录一个版本；重新生成同一版本时覆盖前必须确认仍为未执行状态，不允许覆盖已执行版本的历史文件。
- 无差异时不生成文件、不执行 SQL、不写 history。
- `dry-run` 防重复：若最新未执行文件（版本 > 已执行最大 SCHEMA 版本）去掉注释后的 SQL 与本次生成内容一致，则跳过生成；内容不同则生成新版本并告警提示旧待执行文件仍未应用。
- 文件写入使用 UTF-8，先写临时文件再原子移动。

### 7.3 History 表

默认表名 `mybatis_schema_history`（可配置）。首次需要时自动 `CREATE TABLE IF NOT EXISTS`。

```sql
CREATE TABLE IF NOT EXISTS `mybatis_schema_history` (
    `installed_rank`     INT          NOT NULL AUTO_INCREMENT COMMENT '执行序号',
    `type`               VARCHAR(16)  NOT NULL COMMENT 'SCHEMA / DATA',
    `version`            INT          NOT NULL COMMENT '版本号',
    `description`        VARCHAR(255) NOT NULL COMMENT '描述',
    `script`             VARCHAR(512) NOT NULL COMMENT '脚本文件或变更来源',
    `checksum`           VARCHAR(64)  NULL     COMMENT 'SHA-256 校验和',
    `installed_on`       DATETIME(3)  NOT NULL COMMENT '执行时间',
    `execution_time_ms`  BIGINT       NOT NULL COMMENT '耗时（毫秒）',
    `success`            TINYINT(1)   NOT NULL COMMENT '是否成功',
    `error_message`      VARCHAR(2000) NULL    COMMENT '失败原因',
    PRIMARY KEY (`installed_rank`),
    UNIQUE KEY `uk_type_version` (`type`, `version`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='mybatis-schema 历史记录';
```

字段说明：

- `SCHEMA` 记录：
  - `version`：对应 `V{n}` 的整数。
  - `script`：文件名，如 `V1__init.sql`。
  - `checksum`：文件 SQL 正文（规范化换行后，去除固定警告块与头部注释）的 SHA-256。
  - 启动时若 history 中已执行的 SCHEMA 版本对应文件存在于扫描路径，会校验 checksum；不一致则启动失败（提示已执行脚本被手动修改，要求恢复文件或按新变更新增版本）。
  - 严禁用户手动修改生成文件；文件顶部固定警告 + 启动 checksum 校验双重兜底，改动任何可执行 SQL 都会被启动拦截。
  - 校验失败时不自动"重新生成覆盖"或"修正历史 checksum"，避免掩盖线上结构漂移。
- `DATA` 记录：
  - `version`：`DataMigration.version()` 或 `@SeedData.version()`。
  - `script`：`java:{类全限定名}` 或 `seed:{beanName}`。
  - `checksum`：按确定性规则生成的全部 INSERT SQL + 参数值的 SHA-256。
  - `description`：对应描述。
- 执行失败：
  - SCHEMA 失败：在失败后单独写入一条 `success=0` 记录（含 error_message），应用启动失败；下次启动检测到该失败版本会直接报错，提示人工确认数据库状态并处理该记录。已成功执行的 DDL 不回滚（MySQL 限制）。
  - DATA 失败：整体事务回滚，不写任何 history，修复后可直接重启重试。
- 只读校验：`validate` / `dry-run` 不写 history 表；history 表不存在时视为空。

### 7.4 并发控制

- `apply` 模式在读取数据库结构前获取数据库锁：
  - MySQL：`SELECT GET_LOCK('mybatis_schema:{database}:{historyTable}', {lockTimeout})`
  - H2/其他：进程内锁（测试用）
- 获取失败 → 启动失败并提示等待或调整 `lock-timeout`。
- 拿到锁后重新读取结构与 history，再执行 diff 和写入。
- 整个 DDL + 数据变更过程持有锁，结束后 `RELEASE_LOCK`。
- `validate` / `dry-run` 不加锁。

---

## 8. 启动流程与三种模式

### 8.1 启动时机

通过 `SmartInitializingSingleton`（带 `@Order`）在 Spring 容器所有单例创建完成之后、Web 容器开始接收请求之前执行：

1. 构建实体元模型并做静态模型校验（所有模式）。
2. （apply 模式）获取数据库锁。
3. 读取数据库真实结构并与模型对比。
4. 按模式处理 Schema 差异。
5. 收集数据变更、执行数据校验（及只读冲突检查）。
6. 按模式处理数据变更。
7. 释放锁。

任何未处理异常都会导致 Spring 上下文刷新失败，应用不会启动成功。

### 8.2 模式对照

| 行为 | `validate`（默认） | `dry-run` | `apply` |
|---|---|---|---|
| 实体/注解严格模型校验 | 执行，失败即报错 | 执行，失败即报错 | 执行，失败即报错 |
| 读取数据库结构 + Diff | 是 | 是 | 是 |
| 写 SQL 文件 | 否 | 有差异时写 | 有差异时写 |
| 执行 DDL | 否 | 否 | 是 |
| 写 SCHEMA history | 否 | 否 | 是 |
| Schema 有差异时启动 | `fail-on-diff=true`（默认）失败；否则告警 | 成功，输出待执行文件路径 | 执行后成功 |
| 数据变更行级/批内/DB 冲突校验 | 执行（只读） | 执行（只读） | 执行 |
| 执行数据 INSERT | 否 | 否 | 是 |
| 有待执行数据变更时启动 | `data.fail-on-pending=true`（默认）失败；否则告警 | 成功，输出待执行清单 | 执行后成功 |
| 写 DATA history | 否 | 否 | 是 |

数据模式可单独配置 `mybatis.schema.data.mode`；未配置时跟随 `mybatis.schema.mode`。

使用建议：

- 本地开发：`mode: apply`
- 测试/预发：`mode: dry-run`，人工审阅生成的 SQL 后再切 `apply`
- 生产：`mode: validate`（只校验不一致即报错），变更通过 CI 审核后的 SQL 文件或手动执行；确需自动迁移时再评估使用 `apply`

---

## 9. 配置项

前缀 `mybatis.schema`：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `enabled` | `true` | 是否启用 starter |
| `mode` | `validate` | `validate` / `dry-run` / `apply` |
| `base-packages` | 主启动类所在包 | 实体扫描包，多个用逗号分隔 |
| `script-location` | `file:src/main/resources/db/migration` | SQL 落盘目录（需可写）；支持 `file:` 前缀或直接路径 |
| `history-table` | `mybatis_schema_history` | history 表名 |
| `naming-strategy` | `snake_case` | 命名策略（当前仅 `snake_case`） |
| `require-primary-key` | `true` | 是否要求每张表有主键 |
| `sync-comments` | `true` | 是否把注释差异计入变更 |
| `allow-destructive` | `false` | 是否允许生成并执行 DROP 类和删除 / 外键 / 索引 |
| `fail-on-diff` | `true` | `validate` 模式发现结构差异时是否让启动失败 |
| `lock-timeout` | `10s` | apply 模式获取数据库锁的等待时间 |
| `data.enabled` | `true` | 是否启用数据变更 |
| `data.mode` | 跟随 `mode` | 数据变更模式 `validate` / `dry-run` / `apply` |
| `data.batch-size` | `500` | 批量 INSERT 与冲突查询的分块大小 |
| `data.fail-on-pending` | `true` | `validate` 模式存在未执行数据变更时是否让启动失败 |
| `data.validate-applied-checksum` | `true` | 已执行数据变更内容变化时是否启动失败 |

配置解析失败（非法枚举值、负数等）在启动时直接报错并给出中文说明。

---

## 10. 错误提示规范

所有面向用户的异常继承 `MybatisSchemaException`，消息使用中文，尽量包含：

- 出错阶段：模型校验 / 数据库读取 / 差异计算 / 脚本写入 / DDL 执行 / 数据校验 / 数据执行
- 出错对象：实体类、版本号、script、行号、字段名、列名、索引名、外键名
- 解决建议

示例：

```
[数据校验失败] 共发现 3 处问题，未执行任何数据变更：
  - 版本 2 (seed:roleSeeds) 第 1 行 role.code：长度 65 超过列限制 VARCHAR(64)
  - 版本 2 (seed:roleSeeds) 第 2 行 role.code：与第 1 行主键重复 (code=ADMIN)
  - 版本 3 (java:com.example.V3AddUser) 第 1 行 user.tenantId：外键值 99 在 tenant.id 中不存在
```

```
[模型校验失败] 实体 com.example.User 存在 3 处问题：
  - @TableIndex(columns = {"tenant_id", "user_name"})：user_name 归一化后在实体字段中找不到匹配列（候选：username -> username）
  - 字段 tenantId 标注 @ForeignKey(target = Tenant.class)，外键循环依赖：user -> tenant -> user
  - 字段 email 同时标注 @Index 与 @TableIndex，索引列重复
```

---

## 11. 边界与限制（FAQ）

1. **重命名表/列**：不会自动识别；请新增字段并保留旧字段（仅告警），或后续版本提供 `renameFrom`。
2. **MySQL DDL 不支持事务回滚**：apply 执行多条 DDL 中途失败时，已执行的语句不会回滚；history 会记录失败版本并阻止后续启动，需人工确认后处理。
3. **外键循环**：严格拒绝；请在数据库层去掉其中一条外键或在应用层保证一致性。
4. **复合外键**：v1 不支持。
5. **JPA 关联注解**：v1 不识别 `@ManyToOne` / `@JoinColumn`，外键统一用 `@ForeignKey`。
6. **唯一索引与 NULL**：遵循 MySQL 语义，多个 NULL 不视为重复。
7. **数据变更不支持更新/删除**：v1 只生成 INSERT；需要 UPDATE 等复杂逻辑时后续版本可引入自定义回调，但需自行保证事务与校验。
8. **数据量**：所有待执行数据行一次性在内存中校验；超大初始化数据建议拆分版本并评估内存。
9. **多数据源**：v1 只支持主 `DataSource`；多数据源后续版本支持。
10. **数据库方言**：生产目标 MySQL 8；H2 仅用于测试（MySQL 兼容模式）；不支持 PostgreSQL（后续通过 `SqlDialect` 扩展）。
11. **脚本目录只读**：默认源码目录，打包后需配置外部目录；只读环境可用 `validate` 模式。
12. **外键校验的时序**：数据阶段校验依赖表结构已同步；`validate` 模式结构有差异时会先报结构错误。
13. **手动修改生成文件**：生成文件顶部有固定禁止修改警告；启动 checksum 校验会拦截任何可执行 SQL 的改动，不会自动覆盖或修正。需要变更时请修改实体注解或新增数据版本，再让 starter 生成新版本文件。
14. **字段引用的大小写写法**：`@TableIndex.columns`、`@ForeignKey.targetField` 统一归一化为列名后校验，兼容驼峰与蛇形；仍建议同一项目内保持同一写法。归一化后仍无法唯一匹配的，启动直接失败。

---

## 12. 代码结构（计划）

```
mybatis-schema-spring-boot-starter/
├── pom.xml
├── README.md
├── docs/
│   └── design.md                     # 本文档
├── src/main/java/io/github/biglv666/mybatisschema/
│   ├── annotation/
│   │   ├── Table.java
│   │   ├── Column.java
│   │   ├── Index.java
│   │   ├── Unique.java
│   │   ├── TableIndex.java
│   │   ├── TableIndexes.java
│   │   ├── ForeignKey.java
│   │   ├── Transient.java
│   │   └── SeedData.java
│   ├── enums/
│   │   ├── SqlType.java
│   │   ├── DefaultExpression.java
│   │   └── ReferentialAction.java
│   ├── config/
│   │   ├── MybatisSchemaProperties.java
│   │   ├── MybatisSchemaAutoConfiguration.java
│   │   └── MybatisSchemaException.java
│   ├── metadata/
│   │   ├── EntityScanner.java
│   │   ├── EntityMetaReader.java       # 自定义注解 + JPA 兼容
│   │   ├── TableModel.java / ColumnModel.java / IndexModel.java / ForeignKeyModel.java
│   │   ├── NamingStrategies.java
│   │   └── MetadataValidator.java
│   ├── dialect/
│   │   ├── SqlDialect.java
│   │   ├── MySqlDialect.java
│   │   └── H2Dialect.java
│   ├── db/
│   │   ├── SchemaReader.java
│   │   ├── MySqlSchemaReader.java
│   │   ├── H2SchemaReader.java
│   │   ├── SchemaDiffer.java
│   │   └── SchemaChange.java
│   ├── script/
│   │   ├── VersionResolver.java
│   │   ├── ScriptWriter.java
│   │   └── Checksum.java
│   ├── history/
│   │   └── HistoryRepository.java
│   ├── data/
│   │   ├── DataMigration.java
│   │   ├── DataChangeDefinition.java
│   │   ├── DataChangeCollector.java
│   │   ├── SeedDataResolver.java
│   │   ├── DataValidator.java
│   │   ├── InsertSqlBuilder.java
│   │   └── DataSynchronizer.java
│   └── support/
│       ├── SchemaSynchronizer.java    # 总调度
│       └── DatabaseLock.java
├── src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
└── src/test/java/...
```

---

## 13. 验收与测试计划

### 13.1 单元测试

- 元模型读取：自定义注解、JPA 注解、继承字段、蛇形命名、未映射字段报错。
- 模型校验：主键缺失、重复列、自增非法、类型属性非法、索引字段不存在/重复、外键目标不存在/非唯一/类型不匹配/循环依赖。
- 字段引用归一化：驼峰与蛇形（`tenantId` / `tenant_id`）等价、归一化后重复/找不到/歧义报错、驼峰与下划线字段映射到同一列名时启动失败。
- 类型映射与枚举：Java 类型推断、显式 `SqlType`、默认值字面量校验与转义。
- Diff：建表、加列、改列、可空/默认值/注释变化、索引新增/变更、外键新增/变更、多余列仅告警、destructive 关闭。
- 版本与文件：版本号计算、Flyway 命名、文件头固定警告块位于第一行、dry-run 去重、checksum、手动篡改生成文件后启动失败。
- 数据校验：NULL、长度、整数范围、DECIMAL 精度、批内主键/唯一重复、外键跨版本/同行顺序、默认值与自增规则。
- 数据 SQL 生成：批量 INSERT、列省略、`DEFAULT` 渲染、参数绑定。

### 13.2 H2 集成测试

- 空库 `apply`：建表、生成 `V1__init.sql`、写 SCHEMA history；重启无变化不再生成。
- 新增字段/调整长度/新增索引/新增外键：`dry-run` 生成 `V2` 不执行；`apply` 执行并记账。
- `validate`：有差异启动失败并输出完整差异；无差异启动成功。
- 数据变更：`DataMigration` 与 `@SeedData` 共用版本、执行一次、重启跳过；内容变更触发 checksum 报错。
- 数据校验失败：任何一行非法（null 必填、超长、批内重复、与库内已有数据冲突、外键不存在）时，整个批次无写入、无 history、启动失败；修复后重启成功。
- 事务回滚：多版本数据变更中后一个失败，前一个也回滚。
- 并发锁：两个实例同时 `apply`，只执行一次（H2 进程内锁 + MySQL 方言锁逻辑单测）。
- 无 MyBatis 依赖时 starter 可启动（数据阶段不调用 mapper）；有 MyBatis 时兼容。

### 13.3 测试运行环境

- 单元测试与 H2 集成测试在独立构建机或 CI 上执行，不依赖本机环境。
- 不需要 Docker；如后续增加 MySQL Testcontainers 集成测试再单独配置。

### 13.4 验收标准

- `mvn test` 全绿。
- 示例项目仅靠实体注解 + 配置 + 数据变更代码，即可完成空库初始化、增量变更、数据插入、校验失败拦截。
- 所有注解 Javadoc、错误提示、README、设计文档均为中文。
