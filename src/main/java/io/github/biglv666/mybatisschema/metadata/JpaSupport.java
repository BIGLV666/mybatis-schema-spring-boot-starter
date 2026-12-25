package io.github.biglv666.mybatisschema.metadata;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * JPA 注解反射辅助。不依赖 JPA API，同时支持 jakarta.persistence 与 javax.persistence。
 */
final class JpaSupport {

    static final String JAKARTA = "jakarta.persistence.";
    static final String JAVAX = "javax.persistence.";

    static final String[] ENTITY = {JAKARTA + "Entity", JAVAX + "Entity"};
    static final String[] TABLE = {JAKARTA + "Table", JAVAX + "Table"};
    static final String[] COLUMN = {JAKARTA + "Column", JAVAX + "Column"};
    static final String[] ID = {JAKARTA + "Id", JAVAX + "Id"};
    static final String[] GENERATED_VALUE = {JAKARTA + "GeneratedValue", JAVAX + "GeneratedValue"};
    static final String[] TRANSIENT = {JAKARTA + "Transient", JAVAX + "Transient"};
    static final String[] ENUMERATED = {JAKARTA + "Enumerated", JAVAX + "Enumerated"};

    private JpaSupport() {
    }

    static List<Annotation> findAll(AnnotatedElement element, String... names) {
        List<String> targets = Arrays.asList(names);
        List<Annotation> result = new ArrayList<>();
        if (element == null) {
            return result;
        }
        for (Annotation annotation : element.getAnnotations()) {
            if (targets.contains(annotation.annotationType().getName())) {
                result.add(annotation);
            }
        }
        return result;
    }

    static Annotation find(AnnotatedElement element, String... names) {
        List<Annotation> all = findAll(element, names);
        return all.isEmpty() ? null : all.get(0);
    }

    static String shortName(Annotation annotation) {
        String fqn = annotation.annotationType().getName();
        int idx = fqn.lastIndexOf('.');
        return idx < 0 ? fqn : fqn.substring(idx + 1);
    }

    static String boundsName(Annotation annotation, String attribute) {
        String fqn = annotation.annotationType().getName();
        String namespace = fqn.startsWith(JAVAX) ? "javax.persistence" : "jakarta.persistence";
        return "@" + namespace + "." + shortName(annotation) + "(" + attribute + ")";
    }

    static Object attribute(Annotation annotation, String methodName) {
        try {
            Method method = annotation.annotationType().getMethod(methodName);
            method.setAccessible(true);
            return method.invoke(annotation);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("无法读取注解属性 " + annotation.annotationType().getName()
                    + "." + methodName, ex);
        }
    }

    static String stringAttr(Annotation annotation, String methodName, String defaultValue) {
        Object value = attribute(annotation, methodName);
        return value == null ? defaultValue : value.toString();
    }

    static boolean booleanAttr(Annotation annotation, String methodName, boolean defaultValue) {
        Object value = attribute(annotation, methodName);
        return value instanceof Boolean ? (Boolean) value : defaultValue;
    }

    static int intAttr(Annotation annotation, String methodName, int defaultValue) {
        Object value = attribute(annotation, methodName);
        return value instanceof Number ? ((Number) value).intValue() : defaultValue;
    }

    static String[] stringArrayAttr(Annotation annotation, String methodName) {
        Object value = attribute(annotation, methodName);
        if (value instanceof String[]) {
            return (String[]) value;
        }
        return new String[0];
    }

    static Annotation[] annotationArrayAttr(Annotation annotation, String methodName) {
        Object value = attribute(annotation, methodName);
        if (value instanceof Annotation[]) {
            return (Annotation[]) value;
        }
        return new Annotation[0];
    }
}
