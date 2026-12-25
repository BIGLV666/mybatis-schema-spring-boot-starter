package io.github.biglv666.mybatisschema.it.evolve.v2.entity;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.annotation.Unique;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table(comment = "分类表")
public class Category {

    @Column(type = SqlType.BIGINT, primaryKey = true, autoIncrement = true, comment = "主键")
    private Long id;

    @Column(type = SqlType.VARCHAR, length = 32, nullable = false, comment = "分类名")
    @Unique
    private String name;

    public Category() {
    }
}
