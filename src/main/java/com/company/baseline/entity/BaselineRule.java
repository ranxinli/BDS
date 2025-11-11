package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 基线规则实体类
 * 
 * 用于定义基线检测的标准规则，包括：
 * - 组件版本范围检查（checkType = "component"）
 * - 配置项检查（checkType = "config"）
 * 
 * 规则级别（ruleLevel）用于评估风险等级：high/medium/low
 * 规则作用域可以是：Env（环境级）、Service（服务级）、Component（组件级）、Global（全局级）
 */
@Data
@TableName("baseline_rule")
public class BaselineRule {
    /**
     * 规则唯一标识
     */
    @TableId
    private String ruleId;
    
    /**
     * 规则级别（风险等级）
     * 可选值：high（高风险）、medium（中风险）、low（低风险）
     * 作用域标识：Env/Service/Component/Global（用于规则作用范围分类）
     */
    private String ruleLevel;
    
    /**
     * 组件名称
     * 当 checkType = "component" 时，用于匹配 pom.xml 中的 artifactId
     * 例如：redis、log4j-core、spring-boot-starter-web
     */
    private String componentName;
    
    /**
     * 版本范围
     * 当 checkType = "component" 时使用，定义允许的版本范围
     * 示例：[2.17.0,) 表示 >= 2.17.0
     * 注意：当前实现为简单字符串包含判断，可升级为语义化版本比较
     */
    private String versionRange;
    
    /**
     * 检查类型
     * 可选值：
     * - "component": 组件版本检查，需匹配 componentName 和 versionRange
     * - "config": 配置项检查，需匹配 configKey 和 configValue
     */
    private String checkType;
    
    /**
     * 配置键（扁平化键名）
     * 当 checkType = "config" 时使用
     * 格式：点号分隔的扁平键，对应 YAML 配置的嵌套路径
     * 示例：redis.tls.enabled、management.endpoints.web.exposure.include
     */
    private String configKey;
    
    /**
     * 配置期望值
     * 当 checkType = "config" 时使用，定义配置项应该的值
     * 示例：true、false、none、特定字符串等
     */
    private String configValue;
    
    /**
     * 创建人
     */
    private String createUser;
    
    /**
     * 创建时间
     */
    private LocalDateTime createTime;
    
    /**
     * 更新人
     */
    private String updateUser;
    
    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public void setCreateUser(String createUser) {
        this.createUser = createUser;
    }

    // Getter methods
    public String getRuleId() { return ruleId; }
    public String getRuleLevel() { return ruleLevel; }
    public String getComponentName() { return componentName; }
    public String getVersionRange() { return versionRange; }
    public String getCheckType() { return checkType; }
    public String getConfigKey() { return configKey; }
    public String getConfigValue() { return configValue; }
    public String getCreateUser() { return createUser; }
    public LocalDateTime getCreateTime() { return createTime; }
    public String getUpdateUser() { return updateUser; }
    public LocalDateTime getUpdateTime() { return updateTime; }

    // Setter methods
    public void setRuleId(String ruleId) { this.ruleId = ruleId; }
    public void setRuleLevel(String ruleLevel) { this.ruleLevel = ruleLevel; }
    public void setComponentName(String componentName) { this.componentName = componentName; }
    public void setVersionRange(String versionRange) { this.versionRange = versionRange; }
    public void setCheckType(String checkType) { this.checkType = checkType; }
    public void setConfigKey(String configKey) { this.configKey = configKey; }
    public void setConfigValue(String configValue) { this.configValue = configValue; }
    public void setUpdateUser(String updateUser) { this.updateUser = updateUser; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}

