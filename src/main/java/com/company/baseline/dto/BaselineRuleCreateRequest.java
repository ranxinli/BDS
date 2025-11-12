package com.company.baseline.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 创建基线规则的请求 DTO（避免直接使用数据库实体）。
 * 
 * 适配新表结构：使用 matchType 和 matchParam 替代 versionRange 和 configValue
 */
public class BaselineRuleCreateRequest {
    private String ruleId;
    
    @Pattern(regexp = "^(high|medium|low)$", flags = Pattern.Flag.CASE_INSENSITIVE, 
            message = "规则级别必须是 high、medium 或 low")
    private String ruleLevel;
    
    private String componentName;
    
    @NotBlank(message = "检查类型不能为空")
    @Pattern(regexp = "^(component|config)$", flags = Pattern.Flag.CASE_INSENSITIVE,
            message = "检查类型必须是 component 或 config")
    private String checkType;     // component | config
    
    private String configKey;
    
    @Pattern(regexp = "^(EQUALS|REGEX|IN_LIST|RANGE|VERSION_RANGE|CUSTOM)$", 
            flags = Pattern.Flag.CASE_INSENSITIVE,
            message = "匹配类型必须是 EQUALS、REGEX、IN_LIST、RANGE、VERSION_RANGE 或 CUSTOM")
    private String matchType;     // EQUALS | REGEX | IN_LIST | RANGE | VERSION_RANGE | CUSTOM
    
    @NotBlank(message = "匹配参数不能为空")
    private String matchParam;     // JSON 格式的匹配参数

    public String getRuleId() { return ruleId; }
    public String getRuleLevel() { return ruleLevel; }
    public String getComponentName() { return componentName; }
    public String getCheckType() { return checkType; }
    public String getConfigKey() { return configKey; }
    public String getMatchType() { return matchType; }
    public String getMatchParam() { return matchParam; }

    public void setRuleId(String ruleId) { this.ruleId = ruleId; }
    public void setRuleLevel(String ruleLevel) { this.ruleLevel = ruleLevel; }
    public void setComponentName(String componentName) { this.componentName = componentName; }
    public void setCheckType(String checkType) { this.checkType = checkType; }
    public void setConfigKey(String configKey) { this.configKey = configKey; }
    public void setMatchType(String matchType) { this.matchType = matchType; }
    public void setMatchParam(String matchParam) { this.matchParam = matchParam; }
}

