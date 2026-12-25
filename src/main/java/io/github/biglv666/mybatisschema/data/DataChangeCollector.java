package io.github.biglv666.mybatisschema.data;

import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.ResolvableType;

/**
 * 收集容器中的 {@link DataMigration} Bean 与 {@code @SeedData} 声明，生成 {@link DataChangeDefinition}。
 *
 * <p>按 Bean 名称排序保证结果确定性；同一实现类注册多个 Bean 实例时报错；
 * DataMigration 泛型 T 必须是可解析的实体类。</p>
 */
public class DataChangeCollector {

    /** 收集结果（含部分成功定义与全部错误）。 */
    public static class Result {
        private final List<DataChangeDefinition> definitions = new ArrayList<>();
        private final List<String> errors = new ArrayList<>();

        public List<DataChangeDefinition> getDefinitions() {
            return Collections.unmodifiableList(new ArrayList<>(definitions));
        }

        public List<String> getErrors() {
            return Collections.unmodifiableList(new ArrayList<>(errors));
        }
    }

    /**
     * 收集数据变更定义；收集过程中的问题全部记录在返回结果的 errors 中，供统一汇总。
     */
    public Result collect(ConfigurableListableBeanFactory beanFactory, List<String> basePackages) {
        Result result = new Result();
        if (beanFactory == null) {
            result.errors.add("收集数据变更失败：Spring BeanFactory 为空");
            return result;
        }
        Map<String, DataMigration> beans;
        try {
            beans = beanFactory.getBeansOfType(DataMigration.class);
        } catch (RuntimeException ex) {
            result.errors.add("收集 DataMigration Bean 失败：" + SeedDataResolver.rootMessage(ex));
            beans = Map.of();
        }
        List<String> beanNames = new ArrayList<>(beans.keySet());
        Collections.sort(beanNames);
        Map<Class<?>, String> classToBeanName = new LinkedHashMap<>();
        for (String beanName : beanNames) {
            DataMigration<?> bean = beans.get(beanName);
            if (bean == null) {
                result.errors.add("DataMigration Bean '" + beanName + "' 实例为 null");
                continue;
            }
            Class<?> targetClass;
            try {
                targetClass = AopUtils.getTargetClass(bean);
            } catch (RuntimeException ex) {
                targetClass = null;
            }
            if (targetClass == null) {
                targetClass = bean.getClass();
            }
            String script = "java:" + targetClass.getName();
            String previousBean = classToBeanName.get(targetClass);
            if (previousBean != null) {
                result.errors.add("DataMigration 实现类 " + targetClass.getName()
                        + " 注册了多个 Bean 实例：'" + previousBean + "' 与 '" + beanName
                        + "'；同一实现类只能注册一个 Bean，请删除重复注册");
                continue;
            }
            classToBeanName.put(targetClass, beanName);

            Class<?> entityClass;
            try {
                entityClass = resolveEntityClass(targetClass);
            } catch (GenericResolutionException ex) {
                result.errors.add(script + "（Bean '" + beanName + "'）：" + ex.getMessage());
                continue;
            }

            int version;
            try {
                version = bean.version();
            } catch (RuntimeException ex) {
                result.errors.add(script + "（Bean '" + beanName + "'）调用 version() 失败："
                        + SeedDataResolver.rootMessage(ex));
                continue;
            }
            String description;
            try {
                description = bean.description();
            } catch (RuntimeException ex) {
                result.errors.add("版本 " + version + " (" + script + ") 调用 description() 失败："
                        + SeedDataResolver.rootMessage(ex));
                continue;
            }
            final DataMigration<?> targetBean = bean;
            Supplier<List<?>> rowsSupplier = () -> {
                try {
                    return targetBean.data();
                } catch (RuntimeException ex) {
                    throw new IllegalStateException("DataMigration#data() 执行失败："
                            + SeedDataResolver.rootMessage(ex), ex);
                }
            };
            result.definitions.add(new DataChangeDefinition(version, description, script, entityClass, rowsSupplier));
        }

        SeedDataResolver.Result seedResult = new SeedDataResolver().resolve(beanFactory, basePackages);
        result.errors.addAll(seedResult.getErrors());
        result.definitions.addAll(seedResult.getDefinitions());

        result.definitions.sort(Comparator
                .comparingInt(DataChangeDefinition::getVersion)
                .thenComparing(def -> def.getScript() == null ? "" : def.getScript())
                .thenComparing(def -> def.getEntityClass() == null ? "" : def.getEntityClass().getName()));
        return result;
    }

    /**
     * 收集并校验定义；有错误时抛出汇总的中文异常。
     */
    public List<DataChangeDefinition> collectOrThrow(ConfigurableListableBeanFactory beanFactory,
                                                     List<String> basePackages) {
        Result result = collect(beanFactory, basePackages);
        if (!result.errors.isEmpty()) {
            StringBuilder sb = new StringBuilder("[数据校验失败] 共发现 ")
                    .append(result.errors.size()).append(" 处问题，未执行任何数据变更：");
            for (String error : result.errors) {
                sb.append("\n  - ").append(error);
            }
            throw new io.github.biglv666.mybatisschema.config.MybatisSchemaException(sb.toString());
        }
        return result.getDefinitions();
    }

    private static final class GenericResolutionException extends Exception {
        GenericResolutionException(String message) {
            super(message);
        }
    }

    private static Class<?> resolveEntityClass(Class<?> targetClass) throws GenericResolutionException {
        ResolvableType migrationType = ResolvableType.forClass(targetClass).as(DataMigration.class);
        if (migrationType == ResolvableType.NONE) {
            throw new GenericResolutionException("类未实现 DataMigration 接口，无法解析实体类型 T");
        }
        ResolvableType generic = migrationType.getGeneric(0);
        if (generic == ResolvableType.NONE) {
            throw new GenericResolutionException("DataMigration 的泛型 T 无法解析（原始类型或通配符）；请直接声明 implements DataMigration<实体类>，或改用 @SeedData");
        }
        Type type = generic.getType();
        if (type instanceof WildcardType) {
            throw new GenericResolutionException("DataMigration 的泛型 T 不能是通配符（" + type
                    + "）；请直接声明 implements DataMigration<实体类>，或改用 @SeedData");
        }
        Class<?> resolved = generic.resolve();
        if (resolved == null) {
            throw new GenericResolutionException("DataMigration 的泛型 T 无法解析（原始类型、通配符或未绑定类型变量 "
                    + type + "）；请直接声明 implements DataMigration<实体类>，或改用 @SeedData");
        }
        if (resolved.isPrimitive() || resolved.isArray() || resolved.isEnum() || resolved.isAnnotation()
                || resolved.isInterface()) {
            throw new GenericResolutionException("DataMigration 的泛型 T 必须是受管实体类，当前解析为 "
                    + resolved.getName());
        }
        return resolved;
    }
}
