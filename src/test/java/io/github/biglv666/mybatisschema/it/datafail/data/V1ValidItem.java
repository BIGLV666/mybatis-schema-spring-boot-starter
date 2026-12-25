package io.github.biglv666.mybatisschema.it.datafail.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.datafail.entity.Item;
import java.util.List;

public class V1ValidItem implements DataMigration<Item> {
    @Override
    public int version() {
        return 1;
    }

    @Override
    public String description() {
        return "合法数据";
    }

    @Override
    public List<Item> data() {
        return List.of(new Item(1L, "ok"));
    }
}
