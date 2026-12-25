package io.github.biglv666.mybatisschema.it.basic.entity;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.ForeignKey;
import io.github.biglv666.mybatisschema.annotation.Index;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.annotation.Unique;
import io.github.biglv666.mybatisschema.enums.DefaultExpression;
import io.github.biglv666.mybatisschema.enums.ReferentialAction;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Table(comment = "用户表")
public class User {

    @Column(type = SqlType.BIGINT, primaryKey = true, autoIncrement = true, comment = "主键")
    private Long id;

    @Column(type = SqlType.BIGINT, nullable = false, comment = "租户ID")
    @ForeignKey(target = Tenant.class, onDelete = ReferentialAction.CASCADE)
    private Long tenantId;

    @Column(type = SqlType.VARCHAR, length = 64, nullable = false, comment = "用户名")
    @Unique
    private String username;

    @Column(type = SqlType.VARCHAR, length = 128, comment = "邮箱")
    @Index
    private String email;

    @Column(type = SqlType.DECIMAL, precision = 10, scale = 2, nullable = false,
            defaultValue = "0.00", comment = "余额")
    private BigDecimal balance;

    @Column(type = SqlType.DATETIME, defaultValueExpression = DefaultExpression.CURRENT_TIMESTAMP,
            comment = "创建时间")
    private LocalDateTime createTime;

    public User() {
    }

    public User(Long id, Long tenantId, String username, String email,
                BigDecimal balance, LocalDateTime createTime) {
        this.id = id;
        this.tenantId = tenantId;
        this.username = username;
        this.email = email;
        this.balance = balance;
        this.createTime = createTime;
    }

    public Long getId() {
        return id;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public String getUsername() {
        return username;
    }

    public String getEmail() {
        return email;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }
}
