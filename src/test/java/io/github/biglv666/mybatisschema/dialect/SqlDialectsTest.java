package io.github.biglv666.mybatisschema.dialect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;

class SqlDialectsTest {

    @Test
    void 识别H2连接() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                "jdbc:h2:mem:detect_h2;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "")) {
            SqlDialect dialect = SqlDialects.detect(connection);
            assertTrue(dialect.isH2());
            assertEquals("h2", dialect.name());
        }
    }

    @Test
    void 识别MySQL产品名() throws Exception {
        SqlDialect dialect = SqlDialects.detect(fakeConnection("MySQL"));
        assertTrue(dialect.isMySql());
        assertEquals("mysql", dialect.name());
    }

    @Test
    void 不支持的数据库抛中文异常() throws Exception {
        MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                () -> SqlDialects.detect(fakeConnection("PostgreSQL")));
        assertTrue(ex.getMessage().contains("方言识别失败"));
        assertTrue(ex.getMessage().contains("PostgreSQL"));
        assertTrue(ex.getMessage().contains("仅支持 MySQL 8 与 H2"));
    }

    @Test
    void 空连接抛中文异常() {
        MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                () -> SqlDialects.detect(null));
        assertTrue(ex.getMessage().contains("数据库连接不能为空"));
    }

    private Connection fakeConnection(String productName) {
        DatabaseMetaData metaData = (DatabaseMetaData) Proxy.newProxyInstance(
                DatabaseMetaData.class.getClassLoader(),
                new Class<?>[]{DatabaseMetaData.class},
                (proxy, method, args) -> {
                    if ("getDatabaseProductName".equals(method.getName())) {
                        return productName;
                    }
                    if ("toString".equals(method.getName())) {
                        return "FakeDatabaseMetaData(" + productName + ")";
                    }
                    return null;
                });
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("getMetaData".equals(method.getName())) {
                        return metaData;
                    }
                    if ("toString".equals(method.getName())) {
                        return "FakeConnection(" + productName + ")";
                    }
                    return null;
                });
    }
}
