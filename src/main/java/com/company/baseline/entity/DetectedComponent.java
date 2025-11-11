package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("detected_component")
public class DetectedComponent {
    @TableId
    private String componentId;
    private String projectId;
    private String componentName;
    private String version;
    private String source;
    private LocalDateTime detectTime;

    // Getter methods
    public String getComponentId() { return componentId; }
    public String getProjectId() { return projectId; }
    public String getComponentName() { return componentName; }
    public String getVersion() { return version; }
    public String getSource() { return source; }
    public LocalDateTime getDetectTime() { return detectTime; }

    // Setter methods
    public void setComponentId(String componentId) { this.componentId = componentId; }
    public void setProjectId(String projectId) { this.projectId = projectId; }
    public void setComponentName(String componentName) { this.componentName = componentName; }
    public void setVersion(String version) { this.version = version; }
    public void setSource(String source) { this.source = source; }
    public void setDetectTime(LocalDateTime detectTime) { this.detectTime = detectTime; }
}

