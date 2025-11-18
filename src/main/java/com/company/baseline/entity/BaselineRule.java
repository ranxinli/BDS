package com.company.baseline.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.company.baseline.config.JsonTypeHandler;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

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
@NoArgsConstructor
@AllArgsConstructor
@Builder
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
     * 组件名称（artifactId）
     * 当 checkType = "component" 时，用于匹配 pom.xml 中的 artifactId
     * 例如：redis、log4j-core、spring-boot-starter-web
     */
    private String componentName;
    
    /**
     * 检查类型
     * 可选值：
     * - "component": 组件版本检查，需匹配 componentName
     * - "config": 配置项检查，需匹配 configKey
     */
    private String checkType;
    
    /**
     * 配置项键名（点号路径）
     * 当 checkType = "config" 时使用
     * 格式：点号分隔的扁平键，对应 YAML 配置的嵌套路径
     * 示例：redis.tls.enabled、management.endpoints.web.exposure.include
     */
    private String configKey;

    /**
     * 匹配类型
     * 可选值：
     * - EQUALS（默认）：等值匹配，期望值存于 matchParam
     * - REGEX：正则匹配，正则表达式存于 matchParam
     * - IN_LIST：值在列表中，列表存于 matchParam（JSON 数组）
     * - RANGE：数值区间，区间定义存于 matchParam（JSON）
     * - VERSION_RANGE：版本范围，版本范围表达式存于 matchParam
     * - CUSTOM：自定义匹配类型，参数格式由自定义逻辑定义
     */
    @TableField("match_type")
    private String matchType;

    /**
     * 匹配参数（JSON 格式）
     * 按 matchType 解析：
     * - EQUALS：期望值字符串，如 "true" 或 JSON {"expected":"true","caseSensitive":false}
     * - REGEX：JSON，如 {"pattern":"^foo|bar$","flags":"i"}
     * - IN_LIST：JSON 数组，如 ["1","2","3"]
     * - RANGE：JSON，如 {"min":1,"max":100,"inclusiveMin":true,"inclusiveMax":false}
     * - VERSION_RANGE：版本范围表达式，如 "[2.17.0,)" 或 JSON {"range":"[2.17.0,)"}
     * - CUSTOM：自定义 JSON 结构
     */
    @TableField(value = "match_param", typeHandler = JsonTypeHandler.class)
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
