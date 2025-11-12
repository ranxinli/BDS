package com.company.baseline.enums;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * 匹配类型枚举
 */
public enum MatchType {
    EQUALS("EQUALS", "精确匹配"),
    REGEX("REGEX", "正则匹配"),
    IN_LIST("IN_LIST", "枚举匹配"),
    RANGE("RANGE", "数值范围"),
    VERSION_RANGE("VERSION_RANGE", "版本范围"),
    CUSTOM("CUSTOM", "自定义规则");

    private final String code;
    private final String description;

    MatchType(String code, String description) {
        this.code = code;
        this.description = description;
    }

    @JsonValue
    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    @JsonCreator
    public static MatchType fromCode(String code) {
        for (MatchType t : values()) {
            if (t.code.equalsIgnoreCase(code)) {
                return t;
            }
        }
        throw new IllegalArgumentException("Unknown MatchType: " + code);
    }
}
