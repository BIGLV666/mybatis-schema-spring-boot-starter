package io.github.biglv666.mybatisschema.metadata.fixtures;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class ScanBetaEntity {
    @Id
    @Column
    private Long id;
}
