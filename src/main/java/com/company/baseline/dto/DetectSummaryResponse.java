package com.company.baseline.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 检测摘要响应
 * 用于检测接口返回轻量级摘要信息，适合 Jenkins 流水线显示
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DetectSummaryResponse {
    /**
     * 检测结果ID（用于后续查询详情）
     */
    private String resultId;
    
    /**
     * 审计ID
     */
    private String auditId;
    
    /**
     * 检测状态（success/failed）
     */
    private String status;
    
    /**
     * 风险等级（high/medium/low/none）
     */
    private String riskLevel;
    
    /**
     * 摘要信息
     */
    private SummaryInfo summary;
    
    /**
     * 检测时间
     */
    private LocalDateTime detectTime;
    
    /**
     * 详情链接（前端可直接使用）
     */
    private String detailUrl;
    
    /**
     * 摘要信息
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class SummaryInfo {
        /**
         * 模块总数
         */
        private Integer totalModules;
        
        /**
         * 组件总数
         */
        private Integer totalComponents;
        
        /**
         * 违规项总数
         */
        private Integer totalViolations;
        
        /**
         * 按风险等级统计的违规数量
         */
        private Map<String, Integer> violationsByLevel;
    }
}

