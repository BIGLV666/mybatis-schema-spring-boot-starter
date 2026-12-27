package io.github.biglv666.mybatisschema.it.mysql.entity;

import io.github.biglv666.mybatisschema.annotation.Column;
import io.github.biglv666.mybatisschema.annotation.Table;
import io.github.biglv666.mybatisschema.annotation.Unique;
import io.github.biglv666.mybatisschema.enums.SqlType;
import java.time.LocalDateTime;

@Table(name = "gen_sample", comment = "生成列示例")
public class GenSample {

    @Column(type = SqlType.BIGINT, primaryKey = true, autoIncrement = true, comment = "主键")
    private Long id;

    @Column(type = SqlType.VARCHAR, length = 64, nullable = false, comment = "名称")
    private String name;

    @Column(type = SqlType.INT, nullable = false, defaultValue = "1", comment = "删除标记")
    private Integer deleted;

    @Column(type = SqlType.VARCHAR, length = 64, generatedExpression = "if(deleted = 1, name, null)",
            comment = "有效名称")
    @Unique(name = "uk_gen_sample_active_name")
    private String activeName;

    @Column(type = SqlType.DATETIME, nullable = false, fractionalSeconds = 3, comment = "创建时间")
    private LocalDateTime createdAt;

    public GenSample() {
    }

    public GenSample(String name, Integer deleted, LocalDateTime createdAt) {
        this.name = name;
        this.deleted = deleted;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Integer getDeleted() {
        return deleted;
    }

    public String getActiveName() {
        return activeName;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
