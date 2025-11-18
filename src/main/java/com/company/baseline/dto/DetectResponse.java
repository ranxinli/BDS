package com.company.baseline.dto;

import java.util.List;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DetectResponse {
    
    /**
     * 审计ID
     */
    private String auditId;
    
    /**
     * 项目类型：single（单体项目）或 multi-module（多模块项目）
     */
    private String projectType;
    
    /**
     * 整体风险等级（high/medium/low/none）
     */
    private String overallRiskLevel;
    
    /**
     * 整体建议动作（BLOCK_BUILD/WARN_AND_REQUIRE_APPROVAL/WARN_ONLY/PASS）
     */
    private String overallAction;
    
    /**
     * 模块数量（单体项目为1）
     */
    private Integer moduleCount;
    
    /**
     * 检测到的组件总数
     */
    private Integer totalComponents;
    
    /**
     * 违规项总数
     */
    private Integer totalViolations;
    
    /**
     * 模块检测结果列表（单体项目只有一个元素）
     */
    private List<ModuleResult> moduleResults;
    
    
    
    /**
     * 模块检测结果
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ModuleResult {
        /**
         * 模块名称
         */
        private String moduleName;
        
        /**
         * 模块路径（可选）
         */
        private String modulePath;
        
        /**
         * 模块风险等级
         */
        private String riskLevel;
        
        /**
         * 模块建议动作
         */
        private String action;
        
        /**
         * 模块检测到的组件数量
         */
        private Integer componentCount;
        
        /**
         * 模块违规项数量
         */
        private Integer violationCount;
        
        /**
         * 检测到的组件列表
         */
        private List<ComponentInfo> components;
        
        /**
         * 违规项列表
         */
        private List<ViolationInfo> violations;
        
    }
    
    /**
     * 组件信息
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ComponentInfo {
        /**
         * 组件名称
         */
        private String name;
        
        /**
         * 组件版本
         */
        private String version;
        
        /**
         * 组件来源（如 "Maven POM"）
         */
        private String source;
        
        /**
         * 所属模块（多模块项目时使用）
         */
        private String module;
        
    }
    
    /**
     * 违规项信息
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ViolationInfo {
        /**
         * 规则ID
         */
        private String ruleId;
        
        /**
         * 配置键或检查项
         */
        private String configKey;
        
        /**
         * 期望值
         */
        private String expectedValue;
        
        /**
         * 实际值
         */
        private String actualValue;
        
        /**
         * 风险等级
         */
        private String riskLevel;
        
        /**
         * 违规描述
         */
        private String violationDesc;
        
        /**
         * 所属模块（多模块项目时使用）
         */
        private String module;
        
        /**
         * 组件名称（组件类型违规时使用）
         */
        private String componentName;
        
    }
}

