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
     * 匹配类型
     * 可选值：
     * - EQUALS（默认）：等值匹配，使用 configValue 进行比较
     * - REGEX：正则匹配，正则表达式存于 matchParam
     * - IN_LIST：值在列表中，列表存于 matchParam（建议 JSON 数组）
     * - RANGE：数值区间，区间定义存于 matchParam（建议 JSON）
     * - VERSION_RANGE：版本范围（可与 versionRange 配合或由 matchParam 定义）
     * - 自定义：后续扩展的匹配类型
     */
    private String matchType;

    /**
     * 匹配参数
     * 按 matchType 解析：
     * - REGEX：存正则表达式（可扩展 flags）
     * - IN_LIST：JSON 数组，如 ["1","2","3"]
     * - RANGE：JSON，如 {"min":1,"max":100,"inclusiveMin":true,"inclusiveMax":false}
     * - 自定义：自定义 JSON 结构
     */
    private String matchParam;
    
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
}

