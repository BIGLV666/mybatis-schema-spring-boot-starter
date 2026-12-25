package io.github.biglv666.mybatisschema.config;

/**
 * starter 统一异常。所有面向用户的错误信息使用中文，并尽量包含阶段、对象与修复建议。
 */
public class MybatisSchemaException extends RuntimeException {

    public MybatisSchemaException(String message) {
        super(message);
    }

    public MybatisSchemaException(String message, Throwable cause) {
        super(message, cause);
    }
}
