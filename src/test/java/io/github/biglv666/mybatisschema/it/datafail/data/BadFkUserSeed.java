package io.github.biglv666.mybatisschema.it.datafail.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.basic.entity.User;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public class BadFkUserSeed implements DataMigration<User> {

    @Override
    public int version() {
        return 1;
    }

    @Override
    public String description() {
        return "外键目标缺失";
    }

    @Override
    public List<User> data() {
        return List.of(new User(null, 99L, "ghost", null, new BigDecimal("1.00"),
                LocalDateTime.of(2026, 1, 1, 0, 0)));
    }
}
