package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.LocalDateTime;

@Data
@TableName("detected_component")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DetectedComponent {
    @TableId
    private String componentId;
    private String projectId;
    private String componentName;
    private String version;
    private String source;
    private LocalDateTime detectTime;


}

