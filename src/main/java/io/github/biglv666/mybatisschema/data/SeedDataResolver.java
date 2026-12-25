package io.github.biglv666.mybatisschema.data;

import io.github.biglv666.mybatisschema.annotation.SeedData;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.MethodMetadata;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

/**
 * 从 Spring 容器发现 {@link SeedData} 声明的数据变更。
 *
 * <p>支持 @Bean 方法返回 {@code List<T>}、{@code Collection<T>} 或 {@code T[]}；
 * 会尽力扫描 basePackages 下错误标注在非 @Bean 方法上的 @SeedData 并报错。</p>
 */
public class SeedDataResolver {

    /** 解析结果。 */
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
     * 扫描容器中带 @SeedData 的 Bean 工厂方法，并可选扫描 basePackages 检测非法的 @SeedData 方法。
     */
    public Result resolve(ConfigurableListableBeanFactory beanFactory, List<String> basePackages) {
        Result result = new Result();
        if (beanFactory == null) {
            result.errors.add("解析 @SeedData 失败：Spring BeanFactory 为空");
            return result;
        }
        List<String> beanNames = new ArrayList<>(Arrays.asList(beanFactory.getBeanDefinitionNames()));
        Collections.sort(beanNames);
        for (String beanName : beanNames) {
            BeanDefinition definition;
            try {
                definition = beanFactory.getBeanDefinition(beanName);
            } catch (RuntimeException ex) {
                result.errors.add("读取 Bean 定义 '" + beanName + "' 失败，无法检查 @SeedData：" + rootMessage(ex));
                continue;
            }
            if (!(definition instanceof AnnotatedBeanDefinition)) {
                continue;
            }
            AnnotatedBeanDefinition annotated = (AnnotatedBeanDefinition) definition;
            MethodMetadata methodMetadata = annotated.getFactoryMethodMetadata();
            if (methodMetadata == null) {
                continue;
            }
            if (!methodMetadata.isAnnotated(SeedData.class.getName())) {
                continue;
            }
            resolveFactoryMethod(beanFactory, beanName, descriptionOf(beanName, methodMetadata, definition),
                    methodMetadata, result);
        }
        scanStraySeedMethods(beanFactory, basePackages, result);
        return result;
    }

    private void resolveFactoryMethod(ConfigurableListableBeanFactory beanFactory,
                                      String beanName,
                                      String methodRef,
                                      MethodMetadata metadata,
                                      Result result) {
        String declaringClassName = metadata.getDeclaringClassName();
        String methodName = metadata.getMethodName();
        ClassLoader classLoader = beanFactory.getBeanClassLoader();
        if (classLoader == null) {
            classLoader = ClassUtils.getDefaultClassLoader();
        }
        Class<?> declaringClass;
        try {
            declaringClass = ClassUtils.forName(declaringClassName, classLoader);
        } catch (Throwable ex) {
            result.errors.add("Bean '" + beanName + "' 的 @SeedData 方法 " + methodRef
                    + " 无法加载声明类：" + rootMessage(ex));
            return;
        }
        List<Method> sameName = new ArrayList<>();
        for (Method method : ReflectionUtils.getUniqueDeclaredMethods(declaringClass)) {
            if (!method.isBridge() && !method.isSynthetic() && method.getName().equals(methodName)) {
                sameName.add(method);
            }
        }
        List<Method> annotated = new ArrayList<>();
        for (Method method : sameName) {
            if (AnnotatedElementUtils.findMergedAnnotation(method, SeedData.class) != null) {
                annotated.add(method);
            }
        }
        Method method;
        if (annotated.size() == 1) {
            method = annotated.get(0);
        } else if (annotated.size() > 1) {
            List<Method> beanAnnotated = new ArrayList<>();
            for (Method candidate : annotated) {
                if (AnnotatedElementUtils.hasAnnotation(candidate, Bean.class)) {
                    beanAnnotated.add(candidate);
                }
            }
            if (beanAnnotated.size() == 1) {
                method = beanAnnotated.get(0);
            } else {
                result.errors.add("Bean '" + beanName + "' 的 @SeedData 方法同名重载无法区分："
                        + declaringClassName + "#" + methodName + "（存在 " + annotated.size()
                        + " 个同名方法），请避免重载或重命名方法");
                return;
            }
        } else {
            result.errors.add("Bean '" + beanName + "' 声明了 @SeedData，但在类 " + declaringClassName
                    + " 中找不到标注 @SeedData 的方法 " + methodName);
            return;
        }
        SeedData seedData = AnnotatedElementUtils.findMergedAnnotation(method, SeedData.class);
        if (seedData == null) {
            result.errors.add("Bean '" + beanName + "' 的方法 " + methodRef + " 缺少 @SeedData 注解");
            return;
        }
        if (!AnnotatedElementUtils.hasAnnotation(method, Bean.class)) {
            result.errors.add("类 " + declaringClass.getName() + " 的方法 " + methodName
                    + " 标注了 @SeedData，但未同时标注 @Bean；@SeedData 只能用于 @Bean 方法");
            return;
        }
        if (!isClassInContainer(beanFactory, declaringClass)) {
            result.errors.add("类 " + declaringClass.getName() + " 的方法 " + methodName
                    + " 标注了 @SeedData，但声明类未注册为 Spring Bean/配置类");
            return;
        }
        Class<?> resolutionClass = declaringClass;
        String factoryBeanName = null;
        try {
            BeanDefinition beanDefinition = beanFactory.getBeanDefinition(beanName);
            factoryBeanName = beanDefinition.getFactoryBeanName();
        } catch (RuntimeException ignored) {
            // 保持 null，回退到声明类解析
        }
        if (factoryBeanName != null && !factoryBeanName.isEmpty()) {
            try {
                Class<?> factoryType = beanFactory.getType(factoryBeanName);
                if (factoryType != null && declaringClass.isAssignableFrom(factoryType)) {
                    resolutionClass = factoryType;
                }
            } catch (RuntimeException ignored) {
                // 回退到声明类解析
            }
        }
        ResolvableType returnType = ResolvableType.forMethodReturnType(method, resolutionClass);
        ElementResolution element = resolveElementType(returnType);
        if (element.error != null) {
            result.errors.add("@SeedData 方法 " + declaringClass.getName() + "#" + methodName + "：" + element.error);
            return;
        }
        final String seedBeanName = beanName;
        Supplier<List<?>> supplier = () -> {
            Object value;
            try {
                value = beanFactory.getBean(seedBeanName);
            } catch (RuntimeException ex) {
                throw new IllegalStateException("@SeedData Bean '" + seedBeanName + "' 获取失败："
                        + rootMessage(ex), ex);
            }
            return toRowList(value, seedBeanName);
        };
        result.definitions.add(new DataChangeDefinition(seedData.version(), seedData.description(),
                "seed:" + beanName, element.entityClass, supplier));
    }

    private static String descriptionOf(String beanName, MethodMetadata metadata, BeanDefinition definition) {
        String declared = metadata.getDeclaringClassName() + "#" + metadata.getMethodName();
        if (definition.getFactoryBeanName() != null) {
            return declared + "（配置 Bean '" + definition.getFactoryBeanName() + "'）";
        }
        return declared + "（Bean '" + beanName + "'）";
    }

    private static List<?> toRowList(Object value, String beanName) {
        if (value == null) {
            throw new IllegalArgumentException("@SeedData Bean '" + beanName
                    + "' 返回了 null，应返回数据集合或数组（空数据请返回空集合）");
        }
        if (value instanceof Collection) {
            return new ArrayList<>((Collection<?>) value);
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> rows = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                rows.add(Array.get(value, i));
            }
            return rows;
        }
        throw new IllegalArgumentException("@SeedData Bean '" + beanName + "' 的返回值类型为 "
                + value.getClass().getName() + "，必须是集合（List/Collection）或数组");
    }

    private static final class ElementResolution {
        private final Class<?> entityClass;
        private final String error;

        private ElementResolution(Class<?> entityClass, String error) {
            this.entityClass = entityClass;
            this.error = error;
        }

        static ElementResolution ok(Class<?> type) {
            return new ElementResolution(type, null);
        }

        static ElementResolution error(String message) {
            return new ElementResolution(null, message);
        }
    }

    private static ElementResolution resolveElementType(ResolvableType returnType) {
        if (returnType == null || returnType == ResolvableType.NONE) {
            return ElementResolution.error("方法返回类型无法解析");
        }
        if (returnType.isArray()) {
            return resolveSingleElement(returnType.getComponentType(), "数组元素类型 T");
        }
        Class<?> raw = returnType.resolve();
        if (raw == null) {
            return ElementResolution.error("方法返回类型无法解析（可能是未绑定的类型变量），应声明为 List<实体类>、Collection<实体类> 或 实体类[]");
        }
        if (!Collection.class.isAssignableFrom(raw)) {
            return ElementResolution.error("方法返回类型必须为 List<T>、Collection<T> 或 T[]，当前为 "
                    + returnType.getType());
        }
        ResolvableType collectionType = returnType.as(Collection.class);
        if (collectionType == ResolvableType.NONE) {
            return ElementResolution.error("方法返回类型无法解析为 Collection<T>：" + returnType.getType());
        }
        if (!collectionType.hasGenerics()) {
            return ElementResolution.error("集合返回类型（" + raw.getName()
                    + "）缺少元素泛型 T，请声明为 List<实体类>、Collection<实体类> 或实体类[]");
        }
        // 先检查声明返回类型上的直接泛型参数，以识别通配符（如 List<? extends User>）；
        // 对无泛型的集合子类（如 MyList extends ArrayList<User>）再回退到 Collection 泛型解析。
        ResolvableType direct = returnType.getGeneric(0);
        if (direct != null && direct != ResolvableType.NONE) {
            Object directType = direct.getType();
            if (directType instanceof WildcardType) {
                return ElementResolution.error("集合元素类型 T不能是通配符（" + directType
                        + "），请声明具体实体类型");
            }
            if (direct.resolve() != null) {
                return resolveSingleElement(direct, "集合元素类型 T");
            }
        }
        return resolveSingleElement(collectionType.getGeneric(0), "集合元素类型 T");
    }

    private static ElementResolution resolveSingleElement(ResolvableType elementType, String label) {
        if (elementType == null || elementType == ResolvableType.NONE) {
            return ElementResolution.error(label + "无法解析（原始类型或未提供泛型），请声明具体实体类型");
        }
        Object type = elementType.getType();
        if (type instanceof WildcardType) {
            return ElementResolution.error(label + "不能是通配符（" + type + "），请声明具体实体类型");
        }
        Class<?> resolved = elementType.resolve();
        if (resolved == null) {
            return ElementResolution.error(label
                    + "无法解析（原始类型、通配符或类型变量 " + type + "），请声明具体实体类型");
        }
        return ElementResolution.ok(resolved);
    }

    private boolean isClassInContainer(ConfigurableListableBeanFactory beanFactory, Class<?> clazz) {
        try {
            if (beanFactory.getBeanNamesForType(clazz, true, false).length > 0) {
                return true;
            }
        } catch (RuntimeException ignored) {
            // 回退到 Bean 定义名称比较
        }
        for (String name : beanFactory.getBeanDefinitionNames()) {
            try {
                BeanDefinition bd = beanFactory.getBeanDefinition(name);
                if (clazz.getName().equals(bd.getBeanClassName())) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // 忽略无法读取的 Bean 定义
            }
        }
        return false;
    }

    private void scanStraySeedMethods(ConfigurableListableBeanFactory beanFactory,
                                      List<String> basePackages,
                                      Result result) {
        if (basePackages == null || basePackages.isEmpty()) {
            return;
        }
        ClassLoader classLoader = beanFactory.getBeanClassLoader();
        if (classLoader == null) {
            classLoader = ClassUtils.getDefaultClassLoader();
        }
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.setResourceLoader(new DefaultResourceLoader(classLoader));
        scanner.addIncludeFilter((metadataReader, metadataReaderFactory) ->
                !metadataReader.getAnnotationMetadata()
                        .getAnnotatedMethods(SeedData.class.getName()).isEmpty());
        Set<String> reported = new HashSet<>();
        for (String rawPackage : basePackages) {
            String basePackage = rawPackage == null ? "" : rawPackage.trim();
            if (basePackage.isEmpty()) {
                continue;
            }
            Set<BeanDefinition> candidates;
            try {
                candidates = scanner.findCandidateComponents(basePackage);
            } catch (RuntimeException ex) {
                result.errors.add("扫描 @SeedData 方法失败（包 " + basePackage + "）：" + rootMessage(ex));
                continue;
            }
            for (BeanDefinition candidate : candidates) {
                String className = candidate.getBeanClassName();
                if (className == null) {
                    continue;
                }
                Class<?> clazz;
                try {
                    clazz = ClassUtils.forName(className, classLoader);
                } catch (Throwable ex) {
                    result.errors.add("扫描到可能标注 @SeedData 的类 " + className + "，但无法加载："
                            + rootMessage(ex));
                    continue;
                }
                for (Method method : ReflectionUtils.getUniqueDeclaredMethods(clazz)) {
                    if (method.isBridge() || method.isSynthetic()) {
                        continue;
                    }
                    SeedData seedData = AnnotatedElementUtils.findMergedAnnotation(method, SeedData.class);
                    if (seedData == null) {
                        continue;
                    }
                    String key = clazz.getName() + "#" + method.toGenericString();
                    if (!reported.add(key)) {
                        continue;
                    }
                    boolean beanAnnotated = AnnotatedElementUtils.hasAnnotation(method, Bean.class);
                    if (!beanAnnotated) {
                        result.errors.add("类 " + clazz.getName() + " 的方法 " + method.getName()
                                + " 标注了 @SeedData，但未标注 @Bean；@SeedData 只能标注在 @Bean 方法上");
                        continue;
                    }
                    if (!isClassInContainer(beanFactory, method.getDeclaringClass())
                            && !isClassInContainer(beanFactory, clazz)) {
                        result.errors.add("类 " + clazz.getName() + " 的方法 " + method.getName()
                                + " 标注了 @SeedData 和 @Bean，但声明类未注册到 Spring 容器，无法作为数据变更执行");
                    }
                }
            }
        }
    }

    static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        Set<Throwable> seen = new HashSet<>();
        while (current.getCause() != null && current.getCause() != current
                && !seen.contains(current.getCause())) {
            seen.add(current);
            current = current.getCause();
        }
        String message = current.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = current.getClass().getName();
        }
        return message.replace('\r', ' ').replace('\n', ' ').trim();
    }
}
