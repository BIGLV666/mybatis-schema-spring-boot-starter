package io.github.biglv666.mybatisschema.it.evolve.v1.entity;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table(comment = "文章表")
public class Article {

    @Column(type = SqlType.BIGINT, primaryKey = true, autoIncrement = true, comment = "主键")
    private Long id;

    @Column(type = SqlType.VARCHAR, length = 64, nullable = false, comment = "标题")
    private String title;

    public Article() {
    }

    public Article(String title) {
        this.title = title;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }
}
