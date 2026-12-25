package io.github.biglv666.mybatisschema.it.invalid;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table
public class UnmappedFieldEntity {

    @Column(type = SqlType.BIGINT, primaryKey = true)
    private Long id;

    private String forgotColumn;
}
