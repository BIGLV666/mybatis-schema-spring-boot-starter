package io.github.biglv666.mybatisschema.it.datafail.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.datafail.entity.Item;
import java.util.List;

public class V2TooLongItem implements DataMigration<Item> {
    @Override
    public int version() {
        return 2;
    }

    @Override
    public String description() {
        return "超长编码";
    }

    @Override
    public List<Item> data() {
        return List.of(new Item(2L, "too-long-code"));
    }
}
