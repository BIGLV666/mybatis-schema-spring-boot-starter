package io.github.biglv666.mybatisschema.metadata.fixtures;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;

@Table(name = "scan_alpha")
class ScanAlphaEntity {
    @Column(primaryKey = true)
    private Long id;
}

class ScanPlainPojo {
    private String ignored;
}
