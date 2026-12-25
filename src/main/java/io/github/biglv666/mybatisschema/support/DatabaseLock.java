package io.github.biglv666.mybatisschema.support;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.dialect.SqlDialect;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * apply 模式跨实例数据库锁。
 * MySQL 使用 GET_LOCK/RELEASE_LOCK（连接级锁）；H2 使用 JVM 进程内可重入锁（测试用）。
 */
public final class DatabaseLock implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DatabaseLock.class);
    private static final ConcurrentHashMap<String, ReentrantLock> H2_LOCKS = new ConcurrentHashMap<>();

    private final SqlDialect dialect;
    private final Connection connection;
    private final String lockKey;
    private final Duration timeout;
    private boolean acquired;
    private ReentrantLock h2Lock;
    private boolean closed;

    private DatabaseLock(SqlDialect dialect, Connection connection, String lockKey, Duration timeout) {
        this.dialect = dialect;
        this.connection = connection;
        this.lockKey = lockKey;
        this.timeout = timeout;
    }

    /**
     * 获取数据库锁；超时或出错时抛出中文 {@link MybatisSchemaException}。
     */
    public static DatabaseLock acquire(SqlDialect dialect, Connection connection,
                                       String lockKey, Duration timeout) {
        DatabaseLock lock = new DatabaseLock(dialect, connection, lockKey,
                timeout == null ? Duration.ofSeconds(10) : timeout);
        lock.acquireInternal();
        return lock;
    }

    private void acquireInternal() {
        if (dialect.isH2()) {
            ReentrantLock processLock = H2_LOCKS.computeIfAbsent(lockKey, key -> new ReentrantLock());
            try {
                boolean ok;
                long millis = Math.max(0L, timeout.toMillis());
                if (millis == 0L) {
                    ok = processLock.tryLock();
                } else {
                    ok = processLock.tryLock(millis, TimeUnit.MILLISECONDS);
                }
                if (!ok) {
                    throw new MybatisSchemaException("[数据库锁获取失败] 等待锁超时（" + timeout
                            + "），锁名：" + lockKey + "。请等待其他实例完成，或调整 mybatis.schema.lock-timeout");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new MybatisSchemaException("[数据库锁获取失败] 等待锁被中断，锁名：" + lockKey, ex);
            }
            this.h2Lock = processLock;
            this.acquired = true;
            return;
        }
        long timeoutSeconds = timeout.toMillis() <= 0L ? 0L : (timeout.toMillis() + 999L) / 1000L;
        int seconds = (int) Math.min(Integer.MAX_VALUE, timeoutSeconds);
        try (PreparedStatement ps = connection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
            ps.setString(1, lockKey);
            ps.setInt(2, seconds);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new MybatisSchemaException("[数据库锁获取失败] GET_LOCK 未返回结果，锁名：" + lockKey);
                }
                Object value = rs.getObject(1);
                if (value == null) {
                    throw new MybatisSchemaException("[数据库锁获取失败] GET_LOCK 返回 NULL（数据库锁名可能非法或数据库异常），锁名："
                            + lockKey);
                }
                long result = ((Number) value).longValue();
                if (result != 1L) {
                    throw new MybatisSchemaException("[数据库锁获取失败] 等待锁超时（" + timeout
                            + "），锁名：" + lockKey + "。请等待其他实例完成，或调整 mybatis.schema.lock-timeout");
                }
            }
            this.acquired = true;
        } catch (SQLException ex) {
            throw new MybatisSchemaException("[数据库锁获取失败] 获取 MySQL 数据库锁失败，锁名："
                    + lockKey + "，原因：" + ex.getMessage(), ex);
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (!acquired) {
            return;
        }
        if (dialect.isH2()) {
            if (h2Lock != null && h2Lock.isHeldByCurrentThread()) {
                h2Lock.unlock();
            }
            acquired = false;
            return;
        }
        try (PreparedStatement ps = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            ps.setString(1, lockKey);
            ps.executeQuery().close();
        } catch (SQLException ex) {
            log.warn("[mybatis-schema] 释放 MySQL 数据库锁失败，锁名 {}：{}", lockKey, ex.getMessage());
        } finally {
            acquired = false;
        }
    }
}
