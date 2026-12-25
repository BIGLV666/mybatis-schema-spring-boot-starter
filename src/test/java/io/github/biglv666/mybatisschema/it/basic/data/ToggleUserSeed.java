package io.github.biglv666.mybatisschema.it.basic.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.basic.entity.User;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class ToggleUserSeed implements DataMigration<User> {

    public static final AtomicReference<String> EMAIL = new AtomicReference<>("first@example.com");

    @Override
    public int version() {
        return 4;
    }

    @Override
    public String description() {
        return "可切换数据的用户";
    }

    @Override
    public List<User> data() {
        return List.of(new User(null, 1L, "toggle", EMAIL.get(), new BigDecimal("12.34"),
                LocalDateTime.of(2026, 2, 2, 8, 30)));
    }
}
