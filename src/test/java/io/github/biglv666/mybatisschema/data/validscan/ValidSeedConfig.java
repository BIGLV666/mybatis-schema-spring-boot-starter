package io.github.biglv666.mybatisschema.data.validscan;

import io.github.biglv666.mybatisschema.annotation.SeedData;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 合法的 @Bean + @SeedData 配置，用于确认扫描不会误报。 */
@Configuration
public class ValidSeedConfig {

    @Bean
    @SeedData(version = 100, description = "合法种子")
    public List<Object> validSeeds() {
        return List.of();
    }
}
