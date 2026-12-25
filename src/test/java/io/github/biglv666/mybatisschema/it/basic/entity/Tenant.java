package io.github.biglv666.mybatisschema.it.basic.entity;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.annotation.Unique;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table(comment = "租户表")
public class Tenant {

    @Column(type = SqlType.BIGINT, primaryKey = true, comment = "主键")
    private Long id;

    @Column(type = SqlType.VARCHAR, length = 64, nullable = false, comment = "租户名")
    @Unique
    private String name;

    public Tenant() {
    }

    public Tenant(Long id, String name) {
        this.id = id;
        this.name = name;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }
}
