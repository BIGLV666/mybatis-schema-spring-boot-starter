package io.github.biglv666.mybatisschema.it.basic.data;

import io.github.biglv666.mybatisschema.annotation.SeedData;
import io.github.biglv666.mybatisschema.it.basic.entity.Role;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RoleSeedConfig {

    @Bean
    @SeedData(version = 3, description = "初始化角色")
    public List<Role> roleSeeds() {
        return List.of(
                new Role("ADMIN", "管理员", true),
                new Role("USER", "普通用户", null));
    }
}
