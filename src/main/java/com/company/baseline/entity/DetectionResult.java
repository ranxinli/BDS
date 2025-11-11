package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("detection_result")
public class DetectionResult {
    @TableId
    private String resultId;
    private String projectId;
    private String env;
    private String auditId;
    private String riskLevel;
    private LocalDateTime detectTime;
    private String triggerUser;
    private String triggerType;

    // Getter methods
    public String getResultId() { return resultId; }
    public String getProjectId() { return projectId; }
    public String getEnv() { return env; }
    public String getAuditId() { return auditId; }
    public String getRiskLevel() { return riskLevel; }
    public LocalDateTime getDetectTime() { return detectTime; }
    public String getTriggerUser() { return triggerUser; }
    public String getTriggerType() { return triggerType; }

    // Setter methods
    public void setResultId(String resultId) { this.resultId = resultId; }
    public void setProjectId(String projectId) { this.projectId = projectId; }
    public void setEnv(String env) { this.env = env; }
    public void setAuditId(String auditId) { this.auditId = auditId; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }
    public void setDetectTime(LocalDateTime detectTime) { this.detectTime = detectTime; }
    public void setTriggerUser(String triggerUser) { this.triggerUser = triggerUser; }
    public void setTriggerType(String triggerType) { this.triggerType = triggerType; }
}

