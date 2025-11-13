package com.company.baseline.dto;

import java.util.List;

/**
 * 基线检测响应DTO（统一格式，兼容单体项目和多模块项目）
 * 
 * 设计理念：将单体项目视为只有一个模块的多模块项目，统一返回格式
 */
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
    
    // Getters and Setters
    public String getAuditId() {
        return auditId;
    }
    
    public void setAuditId(String auditId) {
        this.auditId = auditId;
    }
    
    public String getProjectType() {
        return projectType;
    }
    
    public void setProjectType(String projectType) {
        this.projectType = projectType;
    }
    
    public String getOverallRiskLevel() {
        return overallRiskLevel;
    }
    
    public void setOverallRiskLevel(String overallRiskLevel) {
        this.overallRiskLevel = overallRiskLevel;
    }
    
    public String getOverallAction() {
        return overallAction;
    }
    
    public void setOverallAction(String overallAction) {
        this.overallAction = overallAction;
    }
    
    public Integer getModuleCount() {
        return moduleCount;
    }
    
    public void setModuleCount(Integer moduleCount) {
        this.moduleCount = moduleCount;
    }
    
    public Integer getTotalComponents() {
        return totalComponents;
    }
    
    public void setTotalComponents(Integer totalComponents) {
        this.totalComponents = totalComponents;
    }
    
    public Integer getTotalViolations() {
        return totalViolations;
    }
    
    public void setTotalViolations(Integer totalViolations) {
        this.totalViolations = totalViolations;
    }
    
    public List<ModuleResult> getModuleResults() {
        return moduleResults;
    }
    
    public void setModuleResults(List<ModuleResult> moduleResults) {
        this.moduleResults = moduleResults;
    }
    
    /**
     * 模块检测结果
     */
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
        
        // Getters and Setters
        public String getModuleName() {
            return moduleName;
        }
        
        public void setModuleName(String moduleName) {
            this.moduleName = moduleName;
        }
        
        public String getModulePath() {
            return modulePath;
        }
        
        public void setModulePath(String modulePath) {
            this.modulePath = modulePath;
        }
        
        public String getRiskLevel() {
            return riskLevel;
        }
        
        public void setRiskLevel(String riskLevel) {
            this.riskLevel = riskLevel;
        }
        
        public String getAction() {
            return action;
        }
        
        public void setAction(String action) {
            this.action = action;
        }
        
        public Integer getComponentCount() {
            return componentCount;
        }
        
        public void setComponentCount(Integer componentCount) {
            this.componentCount = componentCount;
        }
        
        public Integer getViolationCount() {
            return violationCount;
        }
        
        public void setViolationCount(Integer violationCount) {
            this.violationCount = violationCount;
        }
        
        public List<ComponentInfo> getComponents() {
            return components;
        }
        
        public void setComponents(List<ComponentInfo> components) {
            this.components = components;
        }
        
        public List<ViolationInfo> getViolations() {
            return violations;
        }
        
        public void setViolations(List<ViolationInfo> violations) {
            this.violations = violations;
        }
    }
    
    /**
     * 组件信息
     */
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
        
        // Getters and Setters
        public String getName() {
            return name;
        }
        
        public void setName(String name) {
            this.name = name;
        }
        
        public String getVersion() {
            return version;
        }
        
        public void setVersion(String version) {
            this.version = version;
        }
        
        public String getSource() {
            return source;
        }
        
        public void setSource(String source) {
            this.source = source;
        }
        
        public String getModule() {
            return module;
        }
        
        public void setModule(String module) {
            this.module = module;
        }
    }
    
    /**
     * 违规项信息
     */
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
        
        // Getters and Setters
        public String getRuleId() {
            return ruleId;
        }
        
        public void setRuleId(String ruleId) {
            this.ruleId = ruleId;
        }
        
        public String getConfigKey() {
            return configKey;
        }
        
        public void setConfigKey(String configKey) {
            this.configKey = configKey;
        }
        
        public String getExpectedValue() {
            return expectedValue;
        }
        
        public void setExpectedValue(String expectedValue) {
            this.expectedValue = expectedValue;
        }
        
        public String getActualValue() {
            return actualValue;
        }
        
        public void setActualValue(String actualValue) {
            this.actualValue = actualValue;
        }
        
        public String getRiskLevel() {
            return riskLevel;
        }
        
        public void setRiskLevel(String riskLevel) {
            this.riskLevel = riskLevel;
        }
        
        public String getViolationDesc() {
            return violationDesc;
        }
        
        public void setViolationDesc(String violationDesc) {
            this.violationDesc = violationDesc;
        }
        
        public String getModule() {
            return module;
        }
        
        public void setModule(String module) {
            this.module = module;
        }
        
        public String getComponentName() {
            return componentName;
        }
        
        public void setComponentName(String componentName) {
            this.componentName = componentName;
        }
    }
}

