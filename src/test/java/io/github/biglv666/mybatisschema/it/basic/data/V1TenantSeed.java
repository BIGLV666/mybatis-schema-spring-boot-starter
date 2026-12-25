package io.github.biglv666.mybatisschema.it.basic.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.basic.entity.Tenant;
import java.util.List;

public class V1TenantSeed implements DataMigration<Tenant> {

    @Override
    public int version() {
        return 1;
    }

    @Override
    public String description() {
        return "初始化默认租户";
    }

    @Override
    public List<Tenant> data() {
        return List.of(new Tenant(1L, "默认租户"));
    }
}
