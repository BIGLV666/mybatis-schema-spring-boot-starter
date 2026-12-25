package io.github.biglv666.mybatisschema.it.basic.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.basic.entity.Role;
import io.github.biglv666.mybatisschema.it.basic.entity.Tenant;
import io.github.biglv666.mybatisschema.it.basic.entity.User;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BasicDataConfig {

    @Bean
    public DataMigration<Tenant> v1TenantSeed() {
        return new V1TenantSeed();
    }

    @Bean
    public DataMigration<User> v2UserSeed() {
        return new V2UserSeed();
    }
}
