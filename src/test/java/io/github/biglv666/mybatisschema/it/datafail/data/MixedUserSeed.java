package io.github.biglv666.mybatisschema.it.datafail.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.basic.entity.User;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public class MixedUserSeed implements DataMigration<User> {

    @Override
    public int version() {
        return 2;
    }

    @Override
    public String description() {
        return "自增列混合 null 与非 null";
    }

    @Override
    public List<User> data() {
        return List.of(
                new User(null, 1L, "a", null, new BigDecimal("1.00"), LocalDateTime.of(2026, 1, 1, 0, 0)),
                new User(5L, 1L, "b", null, new BigDecimal("1.00"), LocalDateTime.of(2026, 1, 1, 0, 0)));
    }
}
