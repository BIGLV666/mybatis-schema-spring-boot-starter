package io.github.biglv666.mybatisschema.it.jpa.entity;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.Id;
import javax.persistence.Table;

@Entity
@Table(name = "legacy_note")
public class LegacyNote {

    @Id
    private Long id;

    @Column(length = 64, nullable = false)
    private String content;
}
