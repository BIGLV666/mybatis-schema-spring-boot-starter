package io.github.biglv666.mybatisschema.it.invalid;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table
public class DuplicateColumnEntity {

    @Column(type = SqlType.BIGINT, primaryKey = true)
    private Long id;

    @Column(type = SqlType.VARCHAR, length = 32)
    private String userName;

    @Column(type = SqlType.VARCHAR, length = 32)
    private String user_name;
}
