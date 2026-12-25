package io.github.biglv666.mybatisschema.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.it.basic.data.BasicDataConfig;
import io.github.biglv666.mybatisschema.it.basic.data.RoleSeedConfig;
import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LockConcurrencyIntegrationTest {

    private static final String BASE = "io.github.biglv666.mybatisschema.it.basic.entity";

    @TempDir
    Path scripts;

    @Test
    void twoConcurrentApplyInstancesExecuteOnlyOnce() throws Exception {
        String url = ItSupport.newUrl("lock");
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<String> errorA = new AtomicReference<>();
        AtomicReference<String> errorB = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> a = pool.submit(() -> runApply(url, errorA, ready));
            Future<?> b = pool.submit(() -> runApply(url, errorB, ready));
            ready.countDown();
            a.get(30, TimeUnit.SECONDS);
            b.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(errorA.get()).isNull();
        assertThat(errorB.get()).isNull();
        assertThat(Files.list(scripts).count()).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `tenant`")).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `user`")).isEqualTo(1);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM `role`")).isEqualTo(2);
        assertThat(ItSupport.queryLong(url, "SELECT COUNT(*) FROM mybatis_schema_history")).isEqualTo(4);
        assertThat(ItSupport.queryStrings(url,
                "SELECT type || ':' || version FROM mybatis_schema_history ORDER BY installed_rank"))
                .containsExactly("SCHEMA:1", "DATA:1", "DATA:2", "DATA:3");
    }

    private void runApply(String url, AtomicReference<String> error, CountDownLatch ready) {
        try {
            ready.await(5, TimeUnit.SECONDS);
            ItSupport.runner(url, scripts, BASE, "apply")
                    .withUserConfiguration(BasicDataConfig.class, RoleSeedConfig.class)
                    .run(context -> {
                        if (context.getStartupFailure() != null) {
                            error.set(ItSupport.fullMessage(context.getStartupFailure()));
                        }
                    });
        } catch (Throwable ex) {
            error.set(ItSupport.fullMessage(ex));
        }
    }
}
