package io.github.biglv666.mybatisschema.data.scanbad;

import io.github.biglv666.mybatisschema.annotation.SeedData;
import java.util.List;

/** 故意将 @SeedData 标注在非 @Bean 方法上，用于扫描校验测试。 */
public class BadSeedMethods {

    @SeedData(version = 90, description = "非法种子")
    public List<String> badSeeds() {
        return List.of();
    }
}
