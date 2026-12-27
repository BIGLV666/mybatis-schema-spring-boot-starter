package io.github.biglv666.mybatisschema.it.mysql.data;

import io.github.biglv666.mybatisschema.data.DataMigration;
import io.github.biglv666.mybatisschema.it.mysql.entity.GenSample;
import java.time.LocalDateTime;
import java.util.List;

public class V1GenSampleSeed implements DataMigration<GenSample> {

    @Override
    public int version() {
        return 1;
    }

    @Override
    public String description() {
        return "初始化生成列示例";
    }

    @Override
    public List<GenSample> data() {
        LocalDateTime time = LocalDateTime.of(2026, 1, 1, 12, 0, 0, 123_000_000);
        return List.of(
                new GenSample("A", 1, time),
                new GenSample("B", 0, time));
    }
}
