package com.company.baseline.dto;

/**
 * 创建基线规则的请求 DTO（避免直接使用数据库实体）。
 */
public class BaselineRuleCreateRequest {
    private String ruleId;
    private String ruleLevel;
    private String componentName;
    private String versionRange;
    private String checkType;     // component | config
    private String configKey;
    private String configValue;

    public String getRuleId() { return ruleId; }
    public String getRuleLevel() { return ruleLevel; }
    public String getComponentName() { return componentName; }
    public String getVersionRange() { return versionRange; }
    public String getCheckType() { return checkType; }
    public String getConfigKey() { return configKey; }
    public String getConfigValue() { return configValue; }

    public void setRuleId(String ruleId) { this.ruleId = ruleId; }
    public void setRuleLevel(String ruleLevel) { this.ruleLevel = ruleLevel; }
    public void setComponentName(String componentName) { this.componentName = componentName; }
    public void setVersionRange(String versionRange) { this.versionRange = versionRange; }
    public void setCheckType(String checkType) { this.checkType = checkType; }
    public void setConfigKey(String configKey) { this.configKey = configKey; }
    public void setConfigValue(String configValue) { this.configValue = configValue; }
}

