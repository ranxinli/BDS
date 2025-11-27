package com.company.baseline.detectHelp;

import com.company.baseline.entity.BaselineRule;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 规则处理辅助类
 * 负责处理基线规则的匹配、违规项生成、风险等级计算等
 */
@Component
@Slf4j
public class RuleProcessor {
    
    /**
     * 构造单条违规项的返回结构
     *
     * @param rule      命中的基线规则
     * @param key       配置键或校验键（component类型为"version"，config类型为configKey）
     * @param expected  期望值/版本范围
     * @param actual    实际值/版本
     * @param desc      违规描述
     * @param componentName 组件名称（可选，用于 component 类型，如果规则中没有则从匹配的依赖中获取）
     * @return 违规项 Map
     */
    public Map<String, Object> violation(BaselineRule rule, String key, String expected, String actual, String desc, String componentName) {
        Map<String, Object> v = new java.util.HashMap<>();
        v.put("ruleId", rule.getRuleId());
        v.put("expectedValue", expected);
        v.put("actualValue", actual);
        v.put("riskLevel", rule.getRuleLevel() == null ? "low" : rule.getRuleLevel().toLowerCase());
        v.put("violationDesc", desc);
        
        // 根据规则类型设置相应字段，方便前端展示
        if (rule.getCheckType() != null) {
            if ("component".equalsIgnoreCase(rule.getCheckType())) {
                // 组件类型：添加组件名称，让前端知道是哪个组件的问题
                // 优先使用传入的 componentName（从匹配的依赖中获取），其次使用规则中的 componentName
                String finalComponentName = (componentName != null && !componentName.isBlank()) 
                        ? componentName 
                        : (rule.getComponentName() != null && !rule.getComponentName().isBlank() 
                                ? rule.getComponentName() 
                                : null);
                
                if (finalComponentName != null && !finalComponentName.isBlank()) {
                    v.put("componentName", finalComponentName);
                    log.debug("Added componentName to violation: ruleId={}, componentName={}", rule.getRuleId(), finalComponentName);
                } else {
                    log.warn("Component rule {} has no componentName available", rule.getRuleId());
                }
                // configKey 优先使用数据库中规则的实际 configKey，如果为空则使用传入的 key（通常是 "version"）
                String finalConfigKey = (rule.getConfigKey() != null && !rule.getConfigKey().isBlank()) 
                        ? rule.getConfigKey() 
                        : key;
                v.put("configKey", finalConfigKey);
            } else if ("config".equalsIgnoreCase(rule.getCheckType())) {
                // 配置类型：设置配置键，让前端知道是哪个配置项的问题
                // key 参数就是 rule.getConfigKey()
                v.put("configKey", key);
            } else {
                // 未知类型，使用传入的 key
                v.put("configKey", key);
            }
        } else {
            // checkType 为空，使用传入的 key
            v.put("configKey", key);
        }
        
        return v;
    }
    
    /**
     * 构造单条违规项的返回结构（重载方法，兼容旧代码）
     */
    public Map<String, Object> violation(BaselineRule rule, String key, String expected, String actual, String desc) {
        return violation(rule, key, expected, actual, desc, null);
    }

    /**
     * 从规则中提取期望值（用于违规信息展示）
     * 根据 matchType 和 matchParam 提取可读的期望值描述
     */
    public String getExpectedValue(BaselineRule rule) {
        if (rule == null) {
            return "N/A";
        }
        
        String matchType = rule.getMatchType();
        String matchParam = rule.getMatchParam();
        
        // 如果 matchType 为空，根据 checkType 推断
        if (matchType == null || matchType.isBlank()) {
            if ("component".equalsIgnoreCase(rule.getCheckType())) {
                matchType = "VERSION_RANGE";
            } else {
                matchType = "EQUALS";
            }
        }
        
        if (matchParam == null || matchParam.isBlank()) {
            return "N/A";
        }
        
        try {
            switch (matchType.toUpperCase()) {
                case "EQUALS":
                    // 尝试解析 JSON，提取 expected 字段
                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        com.fasterxml.jackson.databind.JsonNode jsonNode = mapper.readTree(matchParam);
                        if (jsonNode.isObject() && jsonNode.has("expected")) {
                            return jsonNode.get("expected").asText();
                        }
                    } catch (Exception e) {
                        // 不是 JSON，直接返回
                    }
                    return matchParam;
                case "REGEX":
                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        com.fasterxml.jackson.databind.JsonNode jsonNode = mapper.readTree(matchParam);
                        if (jsonNode.isObject() && jsonNode.has("pattern")) {
                            return "匹配正则: " + jsonNode.get("pattern").asText();
                        }
                    } catch (Exception e) {
                        // 不是 JSON，直接返回
                    }
                    return "匹配正则: " + matchParam;
                case "IN_LIST":
                    return "值在列表中: " + matchParam;
                case "RANGE":
                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        com.fasterxml.jackson.databind.JsonNode jsonNode = mapper.readTree(matchParam);
                        if (jsonNode.isObject()) {
                            StringBuilder sb = new StringBuilder();
                            if (jsonNode.has("min")) {
                                sb.append(jsonNode.get("min").asText());
                            } else {
                                sb.append("-∞");
                            }
                            sb.append(" ~ ");
                            if (jsonNode.has("max")) {
                                sb.append(jsonNode.get("max").asText());
                            } else {
                                sb.append("+∞");
                            }
                            return "数值范围: " + sb.toString();
                        }
                    } catch (Exception e) {
                        // 不是 JSON，直接返回
                    }
                    return "数值范围: " + matchParam;
                case "VERSION_RANGE":
                    // 尝试解析 JSON，提取 range 字段
                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        com.fasterxml.jackson.databind.JsonNode jsonNode = mapper.readTree(matchParam);
                        if (jsonNode.isObject() && jsonNode.has("range")) {
                            return jsonNode.get("range").asText();
                        }
                    } catch (Exception e) {
                        // 不是 JSON，直接返回
                    }
                    return matchParam;
                default:
                    return matchParam;
            }
        } catch (Exception e) {
            log.warn("Error extracting expected value from rule {}: {}", rule.getRuleId(), e.getMessage());
            return matchParam;
        }
    }

    /**
     * 根据所有违规项的风险级别，计算整体风险（high > medium > low > none）
     */
    public String summarizeRisk(List<Map<String, Object>> violations) {
        Set<String> levels = violations.stream().map(v -> String.valueOf(v.get("riskLevel"))).collect(Collectors.toSet());
        if (levels.contains("high")) return "high";
        if (levels.contains("medium")) return "medium";
        if (levels.contains("low")) return "low";
        return "none";
    }

    /**
     * 根据整体风险给出建议动作
     *  - high: 阻断构建/发布
     *  - medium: 告警并要求审批
     *  - low: 仅告警
     *  - none: 通过
     */
    public String actionForRisk(String risk) {
        return switch (risk) {
            case "high" -> "BLOCK_BUILD";
            case "medium" -> "WARN_AND_REQUIRE_APPROVAL";
            case "low" -> "WARN";
            default -> "PASS";
        };
    }
}

