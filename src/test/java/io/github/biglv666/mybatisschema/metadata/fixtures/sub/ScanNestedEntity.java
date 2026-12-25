package io.github.biglv666.mybatisschema.metadata.fixtures.sub;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;

@Table
public class ScanNestedEntity {
    @Column(primaryKey = true)
    private Long id;
}
