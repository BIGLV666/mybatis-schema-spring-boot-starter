package io.github.biglv666.mybatisschema.config;

import io.github.biglv666.mybatisschema.support.SchemaSynchronizer;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * starter 自动配置。通过 {@link SchemaSynchronizer}（SmartInitializingSingleton）在容器初始化完成前执行同步。
 */
@AutoConfiguration
@EnableConfigurationProperties(MybatisSchemaProperties.class)
@ConditionalOnProperty(prefix = "mybatis.schema", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MybatisSchemaAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public SchemaSynchronizer mybatisSchemaSynchronizer(MybatisSchemaProperties properties,
                                                        ObjectProvider<DataSource> dataSourceProvider,
                                                        ConfigurableListableBeanFactory beanFactory,
                                                        Environment environment) {
        return new SchemaSynchronizer(properties, dataSourceProvider, beanFactory, environment);
    }
}
