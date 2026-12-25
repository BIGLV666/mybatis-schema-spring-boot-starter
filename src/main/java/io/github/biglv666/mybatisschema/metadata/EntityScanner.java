package io.github.biglv666.mybatisschema.metadata;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;

/**
 * 实体类扫描器：按基础包扫描受管实体（自定义 {@code @Table} 或 JPA {@code @Entity/@Table}）。
 * <p>通过类元数据读取注解，避免加载无关类；结果按类名排序，保证顺序确定。</p>
 */
public class EntityScanner {

    private static final Set<String> MANAGED_ANNOTATIONS = new HashSet<>(Arrays.asList(
            "io.github.biglv666.mybatisschema.annotation.Table",
            "jakarta.persistence.Entity",
            "jakarta.persistence.Table",
            "javax.persistence.Entity",
            "javax.persistence.Table"
    ));

    /**
     * 扫描指定基础包下的受管实体类。
     *
     * @param basePackages 基础包列表；为空时返回空列表
     * @return 按类全限定名排序的实体类列表（含非法类型的受管类，由读取阶段报错）
     */
    public List<Class<?>> scan(List<String> basePackages) {
        if (basePackages == null || basePackages.isEmpty()) {
            return new ArrayList<>();
        }
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = EntityScanner.class.getClassLoader();
        }
        ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver(classLoader);
        MetadataReaderFactory readerFactory = new CachingMetadataReaderFactory(resolver);
        Map<String, Class<?>> found = new TreeMap<>();
        Set<String> visitedPackages = new HashSet<>();
        for (String rawPackage : basePackages) {
            if (rawPackage == null) {
                continue;
            }
            String basePackage = rawPackage.trim();
            if (basePackage.isEmpty()) {
                continue;
            }
            if (!visitedPackages.add(basePackage)) {
                continue;
            }
            String packagePath = basePackage.replace('.', '/');
            String pattern = ResourcePatternResolver.CLASSPATH_ALL_URL_PREFIX + packagePath + "/**/*.class";
            Resource[] resources;
            try {
                resources = resolver.getResources(pattern);
            } catch (IOException ex) {
                throw new MybatisSchemaException("[实体扫描失败] 无法扫描基础包 '" + basePackage
                        + "'，请检查 mybatis.schema.base-packages 配置与类路径：" + ex.getMessage(), ex);
            }
            for (Resource resource : resources) {
                if (!resource.isReadable()) {
                    continue;
                }
                String filename = resource.getFilename();
                if (filename == null || "module-info.class".equals(filename) || "package-info.class".equals(filename)) {
                    continue;
                }
                MetadataReader metadataReader;
                try {
                    metadataReader = readerFactory.getMetadataReader(resource);
                } catch (IOException ex) {
                    // 非类文件或不可读资源跳过
                    continue;
                }
                String className = metadataReader.getClassMetadata().getClassName();
                if (found.containsKey(className)) {
                    continue;
                }
                AnnotationMetadata annotationMetadata = metadataReader.getAnnotationMetadata();
                Set<String> annotationTypes = annotationMetadata.getAnnotationTypes();
                boolean managed = false;
                for (String annotationType : annotationTypes) {
                    if (MANAGED_ANNOTATIONS.contains(annotationType)) {
                        managed = true;
                        break;
                    }
                }
                if (!managed) {
                    continue;
                }
                try {
                    Class<?> clazz = Class.forName(className, false, classLoader);
                    found.put(className, clazz);
                } catch (ClassNotFoundException | LinkageError ex) {
                    throw new MybatisSchemaException("[实体扫描失败] 受管实体类 '" + className
                            + "' 无法加载，请检查依赖与编译产物：" + ex.getMessage(), ex);
                }
            }
        }
        return new ArrayList<>(found.values());
    }
}
