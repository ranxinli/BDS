package com.company.baseline.exception;

/**
 * 业务错误码定义。
 */
public enum ErrorCode {
    SUCCESS(200, "success"),
    VALIDATION_FAILED(400, "参数验证失败"),
    AUTH_FAILED(401, "用户名或密码错误"),
    ACCESS_DENIED(403, "无权访问"),
    NOT_FOUND(404, "资源不存在"),
    DATA_NOT_FOUND(404, "数据不存在"),
    PARAM_ERROR(400, "参数错误"),
    DETECT_FAILED(460, "基线检测失败"),
    GIT_PULL_FAILED(461, "git下拉代码异常"),
    RULE_ERROR(470, "规则处理失败"),
    SERVER_ERROR(500, "服务器内部错误");

    private final int code;
    private final String defaultMessage;

    ErrorCode(int code, String defaultMessage) {
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public int getCode() {
        return code;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}

