package io.github.biglv666.mybatisschema.it.basic.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.basic.entity.User;
import java.time.LocalDateTime;
import java.util.List;

public class V2UserSeed implements DataMigration<User> {

    @Override
    public int version() {
        return 2;
    }

    @Override
    public String description() {
        return "初始化管理员用户";
    }

    @Override
    public List<User> data() {
        return List.of(new User(null, 1L, "admin", "admin@example.com", null,
                LocalDateTime.of(2026, 1, 1, 12, 0, 0)));
    }
}
