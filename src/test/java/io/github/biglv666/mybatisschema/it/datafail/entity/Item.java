package io.github.biglv666.mybatisschema.it.datafail.entity;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.annotation.Unique;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table(comment = "数据校验测试表")
public class Item {

    @Column(type = SqlType.BIGINT, primaryKey = true, comment = "主键")
    private Long id;

    @Column(type = SqlType.VARCHAR, length = 8, nullable = false, comment = "编码")
    @Unique
    private String code;

    public Item() {
    }

    public Item(Long id, String code) {
        this.id = id;
        this.code = code;
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }
}
