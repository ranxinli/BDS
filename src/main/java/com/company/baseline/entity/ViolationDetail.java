package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("violation_detail")
public class ViolationDetail {
    @TableId
    private String detailId;
    private String resultId;
    private String ruleId;
    private String configKey;
    private String expectedValue;
    private String actualValue;
    private String violationDesc;

    // Getter methods
    public String getDetailId() { return detailId; }
    public String getResultId() { return resultId; }
    public String getRuleId() { return ruleId; }
    public String getConfigKey() { return configKey; }
    public String getExpectedValue() { return expectedValue; }
    public String getActualValue() { return actualValue; }
    public String getViolationDesc() { return violationDesc; }

    // Setter methods
    public void setDetailId(String detailId) { this.detailId = detailId; }
    public void setResultId(String resultId) { this.resultId = resultId; }
    public void setRuleId(String ruleId) { this.ruleId = ruleId; }
    public void setConfigKey(String configKey) { this.configKey = configKey; }
    public void setExpectedValue(String expectedValue) { this.expectedValue = expectedValue; }
    public void setActualValue(String actualValue) { this.actualValue = actualValue; }
    public void setViolationDesc(String violationDesc) { this.violationDesc = violationDesc; }
}

