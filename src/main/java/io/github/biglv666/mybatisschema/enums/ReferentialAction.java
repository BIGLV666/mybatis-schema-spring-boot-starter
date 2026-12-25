package io.github.biglv666.mybatisschema.enums;

/**
 * 外键引用动作。
 */
public enum ReferentialAction {
    /** 限制。 */
    RESTRICT,
    /** 级联。 */
    CASCADE,
    /** 置空。 */
    SET_NULL,
    /** 无动作。 */
    NO_ACTION,
    /** 置默认值。 */
    SET_DEFAULT
}
