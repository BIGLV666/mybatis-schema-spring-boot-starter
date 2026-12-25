package io.github.biglv666.mybatisschema.it.basic.entity;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.enums.SqlType;

@Table(comment = "角色表")
public class Role {

    @Column(type = SqlType.VARCHAR, length = 64, primaryKey = true, comment = "角色编码")
    private String code;

    @Column(type = SqlType.VARCHAR, length = 128, nullable = false, comment = "角色名称")
    private String name;

    @Column(type = SqlType.BOOLEAN, nullable = false, defaultValue = "true", comment = "是否启用")
    private Boolean enabled;

    public Role() {
    }

    public Role(String code, String name, Boolean enabled) {
        this.code = code;
        this.name = name;
        this.enabled = enabled;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public Boolean getEnabled() {
        return enabled;
    }
}
