package io.github.biglv666.mybatisschema.data.scanbad;

import io.github.biglv666.mybatisschema.annotation.SeedData;
import java.util.List;
import org.springframework.context.annotation.Bean;

/** 未注册到容器的配置类，用于扫描校验测试。 */
public class UnregisteredSeedConfig {

    @Bean
    @SeedData(version = 91, description = "未注册配置")
    public List<String> unregisteredSeeds() {
        return List.of();
    }
}
