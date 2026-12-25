package io.github.biglv666.mybatisschema.dialect;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Locale;

/**
 * 方言识别工具：根据数据库连接自动选择 MySQL 8 或 H2（MySQL 兼容模式）方言。
 */
public final class SqlDialects {

    private SqlDialects() {
    }

    /**
     * 根据连接的产品名识别方言。
     *
     * @param connection 数据库连接
     * @return MySQL 方言或 H2 方言
     * @throws SQLException 读取数据库元数据失败
     * @throws MybatisSchemaException 数据库类型不受支持
     */
    public static SqlDialect detect(Connection connection) throws SQLException {
        if (connection == null) {
            throw new MybatisSchemaException("[方言识别失败] 数据库连接不能为空");
        }
        DatabaseMetaData metaData = connection.getMetaData();
        String productName = metaData == null ? null : metaData.getDatabaseProductName();
        String normalized = productName == null ? "" : productName.trim().toLowerCase(Locale.ROOT);
        if (normalized.contains("h2")) {
            return new H2Dialect();
        }
        if (normalized.contains("mysql")) {
            return new MySqlDialect();
        }
        throw new MybatisSchemaException(
                "[方言识别失败] 不支持的数据库类型：" + (productName == null ? "未知" : productName)
                        + "。当前仅支持 MySQL 8 与 H2（MySQL 兼容模式），请检查数据源配置。");
    }
}
