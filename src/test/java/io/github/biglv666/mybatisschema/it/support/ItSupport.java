package io.github.biglv666.mybatisschema.it.support;

import io.github.biglv666.mybatisschema.config.MybatisSchemaAutoConfiguration;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

public final class ItSupport {

    private static final AtomicInteger SEQ = new AtomicInteger();

    private ItSupport() {
    }

    public static String newUrl(String prefix) {
        return "jdbc:h2:mem:mss_" + prefix + "_" + SEQ.incrementAndGet()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
    }

    public static DataSource dataSource(String url) {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("org.h2.Driver");
        ds.setUrl(url);
        ds.setUsername("sa");
        ds.setPassword("");
        return ds;
    }

    public static ApplicationContextRunner runner(String url, Path scriptDir, String basePackages, String mode) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MybatisSchemaAutoConfiguration.class))
                .withBean(DataSource.class, () -> dataSource(url))
                .withPropertyValues(
                        "mybatis.schema.base-packages=" + basePackages,
                        "mybatis.schema.mode=" + mode,
                        "mybatis.schema.script-location=file:" + scriptDir.toAbsolutePath());
    }

    public static Connection connection(String url) throws SQLException {
        return DriverManager.getConnection(url, "sa", "");
    }

    public static long queryLong(String url, String sql) throws SQLException {
        try (Connection c = connection(url); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    public static List<String> queryStrings(String url, String sql) throws SQLException {
        List<String> result = new ArrayList<>();
        try (Connection c = connection(url); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                result.add(rs.getString(1));
            }
        }
        return result;
    }

    public static boolean tableExists(String url, String tableName) throws SQLException {
        try (Connection c = connection(url); ResultSet rs = c.getMetaData().getTables(c.getCatalog(), c.getSchema(),
                tableName, null)) {
            return rs.next();
        }
    }

    public static String fullMessage(Throwable error) {
        StringBuilder sb = new StringBuilder();
        Throwable current = error;
        int depth = 0;
        while (current != null && depth++ < 12) {
            if (sb.length() > 0) {
                sb.append("\nCaused by: ");
            }
            sb.append(current.getClass().getSimpleName()).append(": ").append(current.getMessage());
            current = current.getCause();
        }
        return sb.toString();
    }
}
