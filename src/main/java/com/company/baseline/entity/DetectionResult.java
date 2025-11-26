package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.LocalDateTime;

@Data
@TableName("detection_result")
@NoArgsConstructor
@AllArgsConstructor
@Builder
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
    /**
     * Git路径（用于历史记录查询）
     */
    private String gitPath;
    /**
     * 分支名（用于历史记录查询）
     */
    private String branch;

}

