package io.github.biglv666.mybatisschema.it.datafail.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.datafail.entity.Item;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DataFailConfig {

    @Bean
    public DataMigration<Item> v1ValidItem() {
        return new V1ValidItem();
    }

    @Bean
    public DataMigration<Item> v2TooLongItem() {
        return new V2TooLongItem();
    }
}
