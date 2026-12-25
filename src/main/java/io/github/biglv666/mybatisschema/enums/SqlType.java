package io.github.biglv666.mybatisschema.enums;

/**
 * 支持的 SQL 列类型。AUTO 表示根据 Java 字段类型自动推断。
 */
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
