package io.github.biglv666.mybatisschema.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.biglv666.mybatisschema.it.support.ItSupport;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EvolveIntegrationTest {

    @TempDir
    Path scripts;

    @Test
    void secondVersionEntityChangesGenerateIncrementalScriptAndApply() throws Exception {
        String url = ItSupport.newUrl("evolve");

        ItSupport.runner(url, scripts, "io.github.biglv666.mybatisschema.it.evolve.v1.entity", "apply")
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("v1 启动失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(ItSupport.queryStrings(url,
                "SELECT column_name FROM information_schema.columns WHERE table_name='article' ORDER BY ordinal_position"))
                .containsExactly("id", "title");

        ItSupport.runner(url, scripts, "io.github.biglv666.mybatisschema.it.evolve.v2.entity", "apply")
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("v2 启动失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });

        List<String> files = Files.list(scripts).map(p -> p.getFileName().toString()).sorted()
                .collect(Collectors.toList());
        assertThat(files).hasSize(2);
        assertThat(files.get(0)).isEqualTo("V1__init.sql");
        String v2 = files.get(1);
        assertThat(v2).startsWith("V2__auto_sync_").endsWith(".sql");
        String content = Files.readString(scripts.resolve(v2), StandardCharsets.UTF_8);
        assertThat(content).contains("-- 版本: V2");
        assertThat(content).contains("[新增表] category");
        assertThat(content).contains("[修改列] article.title");
        assertThat(content).contains("[新增列] article.summary");
        assertThat(content).contains("[新增列] article.author");
        assertThat(content).contains("[新增列] article.views");
        assertThat(content).contains("[新增列] article.category_id");
        assertThat(content).contains("[新增索引] idx_article_author (author)");
        assertThat(content).contains("[新增外键] fk_article_category_id");
        assertThat(content).contains("CREATE TABLE `category`");
        assertThat(content).contains("ALTER TABLE `article` ADD COLUMN `summary`");
        assertThat(content).contains("MODIFY COLUMN `title` VARCHAR(128)");
        assertThat(content).contains("ALTER TABLE `article` ADD CONSTRAINT `fk_article_category_id`");

        assertThat(ItSupport.tableExists(url, "category")).isTrue();
        assertThat(ItSupport.queryStrings(url,
                "SELECT column_name FROM information_schema.columns WHERE table_name='article' ORDER BY ordinal_position"))
                .containsExactly("id", "title", "summary", "author", "views", "category_id");
        assertThat(ItSupport.queryStrings(url,
                "SELECT character_maximum_length FROM information_schema.columns WHERE table_name='article' AND column_name='title'"))
                .containsExactly("128");
        assertThat(ItSupport.queryStrings(url,
                "SELECT index_name FROM information_schema.indexes WHERE table_name='article' AND index_name LIKE 'idx_article_author%'"))
                .isNotEmpty();
        assertThat(ItSupport.queryLong(url,
                "SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_name='article' AND constraint_name='fk_article_category_id'"))
                .isEqualTo(1);
        assertThat(ItSupport.queryStrings(url,
                "SELECT type || ':' || version FROM mybatis_schema_history WHERE type='SCHEMA' ORDER BY installed_rank"))
                .containsExactly("SCHEMA:1", "SCHEMA:2");

        // v2 再次 validate 应无差异
        ItSupport.runner(url, scripts, "io.github.biglv666.mybatisschema.it.evolve.v2.entity", "validate")
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        throw new AssertionError("v2 validate 失败：" + ItSupport.fullMessage(context.getStartupFailure()));
                    }
                });
        assertThat(Files.list(scripts).count()).isEqualTo(2);
    }
}
