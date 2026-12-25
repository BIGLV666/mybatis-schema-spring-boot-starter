package io.github.biglv666.mybatisschema.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collection;

/**
 * 数据库结构读取器。
 */
public interface SchemaReader {

    /**
     * 读取当前 schema 中的表结构。
     *
     * @param connection 数据库连接
     * @param managedTableNames 受管实体对应的表名集合
     * @return 只包含受管表结构的 {@link DbSchema}，同时记录当前 schema 中的其他表名
     */
    DbSchema read(Connection connection, Collection<String> managedTableNames) throws SQLException;
}
