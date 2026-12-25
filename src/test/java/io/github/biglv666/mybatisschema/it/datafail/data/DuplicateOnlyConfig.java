package io.github.biglv666.mybatisschema.it.datafail.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.datafail.entity.Item;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DuplicateOnlyConfig {

    @Bean
    public DataMigration<Item> duplicateItem() {
        return new V3DuplicateItem();
    }
}
