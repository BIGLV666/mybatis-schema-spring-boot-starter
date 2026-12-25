package io.github.biglv666.mybatisschema.metadata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class EntityScannerTest {

    @Test
    void scansManagedClassesRecursivelyAndSorted() {
        List<Class<?>> classes = new EntityScanner()
                .scan(List.of("io.github.biglv666.mybatisschema.metadata.fixtures"));
        List<String> names = classes.stream().map(Class::getName).collect(Collectors.toList());
        assertEquals(List.of(
                "io.github.biglv666.mybatisschema.metadata.fixtures.ScanAlphaEntity",
                "io.github.biglv666.mybatisschema.metadata.fixtures.ScanBetaEntity",
                "io.github.biglv666.mybatisschema.metadata.fixtures.sub.ScanNestedEntity"), names);
        assertTrue(names.stream().noneMatch(name -> name.contains("ScanPlainPojo")));
    }

    @Test
    void emptyBasePackagesReturnEmptyList() {
        EntityScanner scanner = new EntityScanner();
        assertTrue(scanner.scan(null).isEmpty());
        assertTrue(scanner.scan(List.of()).isEmpty());
        assertTrue(scanner.scan(List.of("  ")).isEmpty());
    }
}
