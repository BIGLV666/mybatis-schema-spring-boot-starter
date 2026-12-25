package io.github.biglv666.mybatisschema.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.annotation.SeedData;
import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class DataChangeCollectorTest {

    static class TenantMigration implements DataMigration<TestFixtures.TenantEntity> {
        @Override
        public int version() {
            return 1;
        }

        @Override
        public String description() {
            return "初始化租户";
        }

        @Override
        public List<TestFixtures.TenantEntity> data() {
            return List.of(new TestFixtures.TenantEntity(1L, "T1"));
        }
    }

    static class RoleMigration implements DataMigration<TestFixtures.RoleEntity> {
        @Override
        public int version() {
            return 3;
        }

        @Override
        public String description() {
            return "初始化角色";
        }

        @Override
        public List<TestFixtures.RoleEntity> data() {
            return List.of(new TestFixtures.RoleEntity(1L, "ADMIN", "管理员"));
        }
    }

    @SuppressWarnings("rawtypes")
    static class RawMigration implements DataMigration {
        @Override
        public int version() {
            return 7;
        }

        @Override
        public String description() {
            return "原始类型";
        }

        @Override
        public List data() {
            return List.of();
        }
    }

    static class FailingMigration implements DataMigration<TestFixtures.RoleEntity> {
        @Override
        public int version() {
            return 6;
        }

        @Override
        public String description() {
            return "数据抛错";
        }

        @Override
        public List<TestFixtures.RoleEntity> data() {
            throw new IllegalStateException("boom");
        }
    }

    @Configuration
    static class GoodConfig {
        @Bean
        TenantMigration tenantMigration() {
            return new TenantMigration();
        }

        @Bean
        RoleMigration roleMigration() {
            return new RoleMigration();
        }

        @Bean
        @SeedData(version = 2, description = "初始化角色种子")
        List<TestFixtures.RoleEntity> roleSeeds() {
            return List.of(new TestFixtures.RoleEntity(2L, "USER", "普通用户"));
        }

        @Bean
        @SeedData(version = 4, description = "数组种子")
        TestFixtures.RoleEntity[] roleArraySeeds() {
            return new TestFixtures.RoleEntity[]{
                    new TestFixtures.RoleEntity(4L, "GUEST", "访客")};
        }

        @Bean
        @SeedData(version = 5, description = "集合种子")
        Collection<TestFixtures.TenantEntity> tenantSeeds() {
            return List.of(new TestFixtures.TenantEntity(5L, "T5"));
        }
    }

    @Test
    void collectsMigrationAndSeedDefinitionsInVersionOrder() {
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext(GoodConfig.class)) {
            DataChangeCollector.Result result = new DataChangeCollector().collect(context.getBeanFactory(), List.of());
            assertTrue(result.getErrors().isEmpty(), () -> "收集错误：" + result.getErrors());
            List<DataChangeDefinition> defs = result.getDefinitions();
            assertEquals(List.of(1, 2, 3, 4, 5),
                    defs.stream().map(DataChangeDefinition::getVersion).toList());
            assertEquals("java:" + TenantMigration.class.getName(), defs.get(0).getScript());
            assertEquals("seed:roleSeeds", defs.get(1).getScript());
            assertEquals("java:" + RoleMigration.class.getName(), defs.get(2).getScript());
            assertEquals("seed:roleArraySeeds", defs.get(3).getScript());
            assertEquals("seed:tenantSeeds", defs.get(4).getScript());
            assertEquals(TestFixtures.TenantEntity.class, defs.get(0).getEntityClass());
            assertEquals(TestFixtures.RoleEntity.class, defs.get(1).getEntityClass());
            assertEquals(TestFixtures.RoleEntity.class, defs.get(3).getEntityClass());
            assertEquals(TestFixtures.TenantEntity.class, defs.get(4).getEntityClass());
            assertEquals(1, defs.get(0).rows().size());
            assertEquals(1, defs.get(1).rows().size());
            assertEquals(1, defs.get(3).rows().size());
            assertEquals(1, defs.get(4).rows().size());
            // 行数据只构造一次（缓存）
            assertTrue(defs.get(0).rows() == defs.get(0).rows());
        }
    }

    @Configuration
    static class RawConfig {
        @Bean
        @SuppressWarnings("rawtypes")
        RawMigration rawMigration() {
            return new RawMigration();
        }

        @Bean
        @SeedData(version = 10, description = "原始 List 返回")
        @SuppressWarnings("rawtypes")
        List rawListSeeds() {
            return List.of();
        }

        @Bean
        @SeedData(version = 11, description = "通配 List 返回")
        List<?> wildcardSeeds() {
            return List.of();
        }

        @Bean
        @SeedData(version = 12, description = "非集合返回")
        Object objectSeeds() {
            return new Object();
        }

        @Bean
        @SeedData(version = 13, description = "有界通配返回")
        List<? extends TestFixtures.RoleEntity> boundedSeeds() {
            return List.of();
        }
    }

    @Test
    void rejectsRawGenericWildcardAndNonCollectionSeedReturns() {
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext(RawConfig.class)) {
            DataChangeCollector.Result result = new DataChangeCollector().collect(context.getBeanFactory(), List.of());
            assertTrue(result.getDefinitions().isEmpty());
            String all = String.join("\n", result.getErrors());
            assertTrue(all.contains("RawMigration"), all);
            assertTrue(all.contains("泛型 T"), all);
            assertTrue(all.contains("rawListSeeds"), all);
            assertTrue(all.contains("wildcardSeeds"), all);
            assertTrue(all.contains("objectSeeds"), all);
            assertTrue(all.contains("boundedSeeds"), all);
            assertTrue(all.contains("通配符"), all);
            assertTrue(all.contains("必须为 List<T>"), all);
        }
    }

    abstract static class BaseMigration<T> implements DataMigration<T> {
    }

    static class GenericRoleMigration extends BaseMigration<TestFixtures.RoleEntity> {
        @Override
        public int version() {
            return 21;
        }

        @Override
        public String description() {
            return "泛型父类解析";
        }

        @Override
        public List<TestFixtures.RoleEntity> data() {
            return List.of(new TestFixtures.RoleEntity(1L, "G", "泛型"));
        }
    }

    @Test
    void resolvesGenericEntityThroughParameterizedSuperclass() {
        try (AnnotationConfigApplicationContext context = TestFixtures.contextWith(new GenericRoleMigration())) {
            DataChangeCollector.Result result = new DataChangeCollector().collect(context.getBeanFactory(), List.of());
            assertTrue(result.getErrors().isEmpty(), () -> String.join("\n", result.getErrors()));
            assertEquals(1, result.getDefinitions().size());
            assertEquals(TestFixtures.RoleEntity.class, result.getDefinitions().get(0).getEntityClass());
        }
    }

    @Configuration
    static class DuplicateImplConfig {
        @Bean
        RoleMigration firstMigration() {
            return new RoleMigration();
        }

        @Bean
        RoleMigration secondMigration() {
            return new RoleMigration();
        }
    }

    @Test
    void rejectsSameMigrationImplementationRegisteredTwice() {
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext(DuplicateImplConfig.class)) {
            DataChangeCollector.Result result = new DataChangeCollector().collect(context.getBeanFactory(), List.of());
            assertEquals(1, result.getDefinitions().size());
            assertEquals(1, result.getErrors().size());
            String error = result.getErrors().get(0);
            assertTrue(error.contains("注册了多个 Bean 实例"), error);
            assertTrue(error.contains("firstMigration"), error);
            assertTrue(error.contains("secondMigration"), error);
            assertTrue(error.contains(RoleMigration.class.getName()), error);
        }
    }

    @Test
    void wrapsDataSupplierExceptionWithMigrationInfo() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean("failingMigration", FailingMigration.class, FailingMigration::new);
            context.refresh();
            DataChangeCollector.Result result = new DataChangeCollector().collect(context.getBeanFactory(), List.of());
            assertTrue(result.getErrors().isEmpty(), () -> String.join("\n", result.getErrors()));
            DataChangeDefinition definition = result.getDefinitions().get(0);
            IllegalStateException ex = assertThrows(IllegalStateException.class, definition::rows);
            assertTrue(ex.getMessage().contains("boom"), ex.getMessage());
            assertTrue(ex.getMessage().contains("data()"), ex.getMessage());
        }
    }

    @Test
    void unwrapsSpringAopProxyWithAopUtils() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.refresh();
            ProxyFactory proxyFactory = new ProxyFactory(new RoleMigration());
            proxyFactory.setProxyTargetClass(false);
            Object proxy = proxyFactory.getProxy();
            context.getBeanFactory().registerSingleton("proxiedRoleMigration", proxy);
            DataChangeCollector.Result result = new DataChangeCollector().collect(context.getBeanFactory(), List.of());
            assertTrue(result.getErrors().isEmpty(), () -> String.join("\n", result.getErrors()));
            assertEquals(1, result.getDefinitions().size());
            DataChangeDefinition definition = result.getDefinitions().get(0);
            assertEquals("java:" + RoleMigration.class.getName(), definition.getScript());
            assertEquals(TestFixtures.RoleEntity.class, definition.getEntityClass());
            assertEquals(3, definition.getVersion());
        }
    }

    @Test
    void scansSeedDataOnNonBeanOrUnregisteredClass() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.refresh();
            SeedDataResolver.Result result = new SeedDataResolver().resolve(context.getBeanFactory(),
                    List.of("io.github.biglv666.mybatisschema.data.scanbad"));
            assertTrue(result.getDefinitions().isEmpty());
            String all = String.join("\n", result.getErrors());
            assertTrue(all.contains("badSeeds"), all);
            assertTrue(all.contains("未标注 @Bean"), all);
            assertTrue(all.contains("unregisteredSeeds"), all);
            assertTrue(all.contains("未注册到 Spring 容器"), all);
        }
    }

    @Test
    void scanningValidRegisteredSeedConfigDoesNotReportFalsePositive() {
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext(
                             io.github.biglv666.mybatisschema.data.validscan.ValidSeedConfig.class)) {
            SeedDataResolver.Result result = new SeedDataResolver().resolve(context.getBeanFactory(),
                    List.of("io.github.biglv666.mybatisschema.data.validscan"));
            assertTrue(result.getErrors().isEmpty(), () -> String.join("\n", result.getErrors()));
            assertEquals(1, result.getDefinitions().size());
            assertEquals("seed:validSeeds", result.getDefinitions().get(0).getScript());
            assertEquals(100, result.getDefinitions().get(0).getVersion());
        }
    }

    @Test
    void collectOrThrowAggregatesErrors() {
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext(RawConfig.class)) {
            MybatisSchemaException ex = assertThrows(MybatisSchemaException.class,
                    () -> new DataChangeCollector().collectOrThrow(context.getBeanFactory(), List.of()));
            assertTrue(ex.getMessage().contains("[数据校验失败]"), ex.getMessage());
            assertTrue(ex.getMessage().contains("共发现"), ex.getMessage());
            assertFalse(ex.getMessage().contains("RawMigration") && ex.getMessage().contains("null"));
        }
    }
}
