package io.github.biglv666.mybatisschema.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.dialect.H2Dialect;
import io.github.biglv666.mybatisschema.dialect.MySqlDialect;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class DatabaseLockTest {

    @Test
    void h2ProcessLockTimesOutAndReleases() throws Exception {
        String key = "h2-lock-timeout-" + System.nanoTime();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (DatabaseLock first = DatabaseLock.acquire(new H2Dialect(), null, key, Duration.ofSeconds(1))) {
            Future<Throwable> attempt = pool.submit(() -> {
                try {
                    DatabaseLock.acquire(new H2Dialect(), null, key, Duration.ofMillis(50)).close();
                    return null;
                } catch (Throwable ex) {
                    return ex;
                }
            });
            Throwable error = attempt.get(2, TimeUnit.SECONDS);
            assertThat(error)
                    .isInstanceOf(MybatisSchemaException.class)
                    .hasMessageContaining("[数据库锁获取失败]")
                    .hasMessageContaining("超时");
        } finally {
            pool.shutdownNow();
        }
        try (DatabaseLock reacquired = DatabaseLock.acquire(new H2Dialect(), null, key, Duration.ofMillis(100))) {
            assertThat(reacquired).isNotNull();
        }
    }

    @Test
    void mysqlLockUsesGetLockAndReleaseLock() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement lockStatement = mock(PreparedStatement.class);
        PreparedStatement releaseStatement = mock(PreparedStatement.class);
        ResultSet lockResult = mock(ResultSet.class);
        ResultSet releaseResult = mock(ResultSet.class);
        when(connection.prepareStatement("SELECT GET_LOCK(?, ?)")).thenReturn(lockStatement);
        when(lockStatement.executeQuery()).thenReturn(lockResult);
        when(lockResult.next()).thenReturn(true);
        when(lockResult.getObject(1)).thenReturn(1L);
        when(connection.prepareStatement("SELECT RELEASE_LOCK(?)")).thenReturn(releaseStatement);
        when(releaseStatement.executeQuery()).thenReturn(releaseResult);

        DatabaseLock lock = DatabaseLock.acquire(new MySqlDialect(), connection,
                "mybatis_schema:demo:mybatis_schema_history", Duration.ofSeconds(10));
        verify(lockStatement).setString(1, "mybatis_schema:demo:mybatis_schema_history");
        verify(lockStatement).setInt(2, 10);
        lock.close();
        verify(releaseStatement).setString(1, "mybatis_schema:demo:mybatis_schema_history");
        verify(releaseResult).close();
        lock.close();
        verify(releaseStatement).executeQuery();
    }

    @Test
    void mysqlLockTimeoutThrowsChineseErrorAndDoesNotRelease() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement lockStatement = mock(PreparedStatement.class);
        ResultSet lockResult = mock(ResultSet.class);
        when(connection.prepareStatement("SELECT GET_LOCK(?, ?)")).thenReturn(lockStatement);
        when(lockStatement.executeQuery()).thenReturn(lockResult);
        when(lockResult.next()).thenReturn(true);
        when(lockResult.getObject(1)).thenReturn(0L);

        assertThatThrownBy(() -> DatabaseLock.acquire(new MySqlDialect(), connection,
                "mybatis_schema:demo:hist", Duration.ofMillis(500)))
                .isInstanceOf(MybatisSchemaException.class)
                .hasMessageContaining("等待锁超时")
                .hasMessageContaining("mybatis.schema.lock-timeout");
        verify(connection, never()).prepareStatement("SELECT RELEASE_LOCK(?)");
    }

    @Test
    void mysqlLockNullResultIsReported() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement lockStatement = mock(PreparedStatement.class);
        ResultSet lockResult = mock(ResultSet.class);
        when(connection.prepareStatement("SELECT GET_LOCK(?, ?)")).thenReturn(lockStatement);
        when(lockStatement.executeQuery()).thenReturn(lockResult);
        when(lockResult.next()).thenReturn(true);
        when(lockResult.getObject(1)).thenReturn(null);

        assertThatThrownBy(() -> DatabaseLock.acquire(new MySqlDialect(), connection,
                "lock-null", Duration.ofSeconds(1)))
                .isInstanceOf(MybatisSchemaException.class)
                .hasMessageContaining("GET_LOCK 返回 NULL");
    }
}
