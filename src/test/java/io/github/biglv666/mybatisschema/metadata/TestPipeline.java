package io.github.biglv666.mybatisschema.metadata;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 测试辅助：把 EntityMetaReader 与 MetadataValidator 串起来。
 */
final class TestPipeline {

    final ModelBuildResult result;
    final List<String> readerErrors;
    final List<String> validatorErrors;
    final List<String> errors;
    final List<TableModel> tables;

    private TestPipeline(ModelBuildResult result, List<String> readerErrors, List<String> validatorErrors) {
        this.result = result;
        this.readerErrors = readerErrors;
        this.validatorErrors = validatorErrors;
        this.errors = new ArrayList<>();
        this.errors.addAll(readerErrors);
        this.errors.addAll(validatorErrors);
        this.tables = result.getTables();
    }

    static TestPipeline run(boolean requirePrimaryKey, Class<?>... classes) {
        EntityMetaReader reader = new EntityMetaReader(requirePrimaryKey);
        ModelBuildResult result = reader.read(Arrays.asList(classes));
        List<String> readerErrors = new ArrayList<>(result.getErrors());
        List<String> validatorErrors = new MetadataValidator().validate(result.getTables());
        return new TestPipeline(result, readerErrors, validatorErrors);
    }

    static TestPipeline run(Class<?>... classes) {
        return run(true, classes);
    }

    boolean hasErrorContaining(String fragment) {
        return errors.stream().anyMatch(error -> error.contains(fragment));
    }

    String joinedErrors() {
        return String.join("\n", errors);
    }
}
