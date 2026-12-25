package io.github.biglv666.mybatisschema.it.evolve.v2.entity;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.ForeignKey;
import io.github.biglv666.mybatisschema.annotation.Index;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table(comment = "文章表")
public class Article {

    @Column(type = SqlType.BIGINT, primaryKey = true, autoIncrement = true, comment = "主键")
    private Long id;

    @Column(type = SqlType.VARCHAR, length = 128, nullable = false, comment = "文章标题")
    private String title;

    @Column(type = SqlType.VARCHAR, length = 255, comment = "摘要")
    private String summary;

    @Column(type = SqlType.VARCHAR, length = 64, comment = "作者")
    @Index
    private String author;

    @Column(type = SqlType.INT, nullable = false, defaultValue = "0", comment = "浏览量")
    private Integer views;

    @Column(type = SqlType.BIGINT, comment = "分类ID")
    @ForeignKey(target = Category.class)
    private Long categoryId;

    public Article() {
    }
}
