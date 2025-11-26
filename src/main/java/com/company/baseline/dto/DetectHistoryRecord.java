package com.company.baseline.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.LocalDateTime;

/**
 * 检测历史记录
 * 用于历史记录查询接口返回
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DetectHistoryRecord {
    /**
     * 检测结果ID（用于后续查询详情）
     */
    private String resultId;
    
    /**
     * 审计ID
     */
    private String auditId;
    
    /**
     * Git路径
     */
    private String gitPath;
    
    /**
     * 分支名
     */
    private String branch;
    
    /**
     * 风险等级
     */
    private String riskLevel;
    
    /**
     * 违规项总数
     */
    private Integer totalViolations;
    
    /**
     * 组件总数
     */
    private Integer totalComponents;
    
    /**
     * 检测时间
     */
    private LocalDateTime detectTime;
    
    /**
     * 详情链接（前端可直接使用）
     */
    private String detailUrl;
}

