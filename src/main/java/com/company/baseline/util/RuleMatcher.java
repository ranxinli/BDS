package com.company.baseline.util;

import com.company.baseline.entity.BaselineRule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 规则匹配器工具类
 * 
 * 根据 matchType 和 matchParam 对实际值进行匹配判断
 */
@Slf4j
public class RuleMatcher {
    
    private static final ObjectMapper objectMapper = new ObjectMapper();
    
    /**
     * 判断实际值是否满足规则要求
     * 
     * @param rule 基线规则
     * @param actualValue 实际值（字符串形式）
     * @return true 表示满足规则，false 表示不满足
     */
    public static boolean matches(BaselineRule rule, String actualValue) {
        if (rule == null) {
            return true; // 规则为空，默认通过
        }
        
        String matchType = rule.getMatchType();
        String matchParam = rule.getMatchParam();
        
        // 如果 matchType 为空，默认使用 EQUALS
        if (matchType == null || matchType.isBlank()) {
            matchType = "EQUALS";
        }
        
        // 如果 matchParam 为空，无法进行匹配，默认不通过
        if (matchParam == null || matchParam.isBlank()) {
            log.warn("Rule {} has empty matchParam, cannot match", rule.getRuleId());
            return false;
        }
        
        try {
            switch (matchType.toUpperCase()) {
                case "EQUALS":
                    return matchesEquals(matchParam, actualValue);
                case "REGEX":
                    return matchesRegex(matchParam, actualValue);
                case "IN_LIST":
                    return matchesInList(matchParam, actualValue);
                case "RANGE":
                    return matchesRange(matchParam, actualValue);
                case "VERSION_RANGE":
                    return matchesVersionRange(matchParam, actualValue);
                case "CUSTOM":
                    // 自定义匹配类型，暂时返回 false（需要根据具体业务扩展）
                    log.warn("CUSTOM match type not implemented for rule {}", rule.getRuleId());
                    return false;
                default:
                    log.warn("Unknown match type: {} for rule {}, using EQUALS as fallback", matchType, rule.getRuleId());
                    return matchesEquals(matchParam, actualValue);
            }
        } catch (Exception e) {
            log.error("Error matching rule {} with matchType {} and matchParam {}: {}", 
                    rule.getRuleId(), matchType, matchParam, e.getMessage(), e);
            return false;
        }
    }
    
    /**
     * EQUALS 匹配：等值匹配
     * matchParam 可以是：
     * - 简单字符串：直接作为期望值
     * - JSON 对象：{"expected":"value","caseSensitive":false}
     * - JSON 字符串："value" -> 提取字符串值作为期望值
     */
    private static boolean matchesEquals(String matchParam, String actualValue) {
        if (actualValue == null) {
            return false;
        }
        
        try {
            // 尝试解析为 JSON
            JsonNode jsonNode = objectMapper.readTree(matchParam);
            if (jsonNode.isObject()) {
                // JSON 对象格式：{"expected":"value","caseSensitive":false}
                JsonNode expectedNode = jsonNode.get("expected");
                if (expectedNode == null || !expectedNode.isTextual()) {
                    log.warn("Invalid EQUALS matchParam JSON format, expected field missing or not string");
                    return false;
                }
                String expected = expectedNode.asText();
                boolean caseSensitive = jsonNode.has("caseSensitive") && jsonNode.get("caseSensitive").asBoolean(true);
                
                if (caseSensitive) {
                    return expected.equals(actualValue);
                } else {
                    return expected.equalsIgnoreCase(actualValue);
                }
            } else if (jsonNode.isTextual()) {
                // JSON 字符串格式："value" -> 提取字符串值作为期望值
                String expected = jsonNode.asText();
                return expected.equals(actualValue);
            }
        } catch (Exception e) {
            // 不是 JSON 格式，当作普通字符串处理
        }
        
        // 简单字符串匹配（默认大小写敏感）
        return matchParam.equals(actualValue);
    }
    
    /**
     * REGEX 匹配：正则表达式匹配
     * matchParam 格式：{"pattern":"^foo|bar$","flags":"i"}
     * 或简单字符串：直接作为正则表达式
     */
    private static boolean matchesRegex(String matchParam, String actualValue) {
        if (actualValue == null) {
            return false;
        }
        
        try {
            // 尝试解析为 JSON
            JsonNode jsonNode = objectMapper.readTree(matchParam);
            if (jsonNode.isObject()) {
                // JSON 对象格式：{"pattern":"...","flags":"..."}
                JsonNode patternNode = jsonNode.get("pattern");
                if (patternNode == null || !patternNode.isTextual()) {
                    log.warn("Invalid REGEX matchParam JSON format, pattern field missing or not string");
                    return false;
                }
                String pattern = patternNode.asText();
                String flags = jsonNode.has("flags") ? jsonNode.get("flags").asText() : "";
                
                int regexFlags = 0;
                if (flags.contains("i")) {
                    regexFlags |= Pattern.CASE_INSENSITIVE;
                }
                if (flags.contains("m")) {
                    regexFlags |= Pattern.MULTILINE;
                }
                if (flags.contains("s")) {
                    regexFlags |= Pattern.DOTALL;
                }
                
                Pattern compiledPattern = Pattern.compile(pattern, regexFlags);
                return compiledPattern.matcher(actualValue).matches();
            } else if (jsonNode.isTextual()) {
                // JSON 字符串格式：".*" -> 提取字符串值作为正则表达式
                String pattern = jsonNode.asText();
                Pattern compiledPattern = Pattern.compile(pattern);
                return compiledPattern.matcher(actualValue).matches();
            }
        } catch (Exception e) {
            // 不是 JSON 格式，当作普通正则表达式处理
        }
        
        // 简单正则表达式匹配（非 JSON 格式）
        try {
            Pattern pattern = Pattern.compile(matchParam);
            return pattern.matcher(actualValue).matches();
        } catch (Exception e) {
            log.error("Invalid regex pattern: {}", matchParam, e);
            return false;
        }
    }
    
    /**
     * IN_LIST 匹配：值在列表中
     * matchParam 格式：JSON 数组，如 ["1","2","3"] 或 JSON 字符串 "[\"1\",\"2\",\"3\"]"
     */
    private static boolean matchesInList(String matchParam, String actualValue) {
        if (actualValue == null) {
            return false;
        }
        
        try {
            JsonNode jsonNode = objectMapper.readTree(matchParam);
            
            // 如果是 JSON 字符串，提取字符串值后再解析
            if (jsonNode.isTextual()) {
                String arrayString = jsonNode.asText();
                // 尝试将提取的字符串再次解析为 JSON
                jsonNode = objectMapper.readTree(arrayString);
            }
            
            if (!jsonNode.isArray()) {
                log.warn("Invalid IN_LIST matchParam format, expected JSON array");
                return false;
            }
            
            List<String> allowedValues = new ArrayList<>();
            for (JsonNode node : jsonNode) {
                if (node.isTextual()) {
                    allowedValues.add(node.asText());
                } else {
                    allowedValues.add(node.toString());
                }
            }
            
            return allowedValues.contains(actualValue);
        } catch (Exception e) {
            log.error("Error parsing IN_LIST matchParam: {}", matchParam, e);
            return false;
        }
    }
    
    /**
     * RANGE 匹配：数值区间匹配
     * matchParam 格式：{"min":1,"max":100,"inclusiveMin":true,"inclusiveMax":false} 或 JSON 字符串 "{\"min\":1,\"max\":100}"
     */
    private static boolean matchesRange(String matchParam, String actualValue) {
        if (actualValue == null) {
            return false;
        }
        
        try {
            // 解析实际值为数值
            double actualNum;
            try {
                actualNum = Double.parseDouble(actualValue.trim());
            } catch (NumberFormatException e) {
                log.warn("Actual value {} is not a valid number for RANGE matching", actualValue);
                return false;
            }
            
            // 解析 matchParam
            JsonNode jsonNode = objectMapper.readTree(matchParam);
            
            // 如果是 JSON 字符串，提取字符串值后再解析
            if (jsonNode.isTextual()) {
                String objectString = jsonNode.asText();
                // 尝试将提取的字符串再次解析为 JSON
                jsonNode = objectMapper.readTree(objectString);
            }
            
            if (!jsonNode.isObject()) {
                log.warn("Invalid RANGE matchParam format, expected JSON object");
                return false;
            }
            
            boolean minOk = true;
            if (jsonNode.has("min")) {
                double min = jsonNode.get("min").asDouble();
                boolean inclusiveMin = jsonNode.has("inclusiveMin") && jsonNode.get("inclusiveMin").asBoolean(true);
                if (inclusiveMin) {
                    minOk = actualNum >= min;
                } else {
                    minOk = actualNum > min;
                }
            }
            
            boolean maxOk = true;
            if (jsonNode.has("max")) {
                double max = jsonNode.get("max").asDouble();
                boolean inclusiveMax = jsonNode.has("inclusiveMax") && jsonNode.get("inclusiveMax").asBoolean(true);
                if (inclusiveMax) {
                    maxOk = actualNum <= max;
                } else {
                    maxOk = actualNum < max;
                }
            }
            
            return minOk && maxOk;
        } catch (Exception e) {
            log.error("Error parsing RANGE matchParam: {}", matchParam, e);
            return false;
        }
    }
    
    /**
     * VERSION_RANGE 匹配：版本范围匹配
     * matchParam 格式：版本范围表达式，如 "[2.17.0,)" 或 JSON {"range":"[2.17.0,)"} 或 JSON 字符串 "[2.17.0,)"
     */
    private static boolean matchesVersionRange(String matchParam, String actualValue) {
        if (actualValue == null || actualValue.isBlank()) {
            return false;
        }
        
        String versionRange;
        try {
            // 尝试解析为 JSON
            JsonNode jsonNode = objectMapper.readTree(matchParam);
            if (jsonNode.isObject() && jsonNode.has("range")) {
                // JSON 对象格式：{"range":"[2.17.0,)"}
                versionRange = jsonNode.get("range").asText();
            } else if (jsonNode.isTextual()) {
                // JSON 字符串格式："[2.2.0,)" -> 提取字符串值（去掉引号）
                versionRange = jsonNode.asText();
            } else {
                versionRange = matchParam;
            }
        } catch (Exception e) {
            // 不是 JSON 格式，直接使用 matchParam
            versionRange = matchParam;
        }
        
        return isVersionInRange(actualValue.trim(), versionRange.trim());
    }
    
    /**
     * 判断版本是否在指定的版本范围内
     *
     * 支持以下写法（首尾括号决定是否包含端点）：
     * <pre>
     *   单边范围：
     *     [3.5.3,)   表示 version >= 3.5.3
     *     (3.5.3,)   表示 version >  3.5.3
     *     [,3.5.3]   表示 version <= 3.5.3
     *     [,3.5.3)   表示 version <  3.5.3
     *
     *   双边范围（混合边界亦可）：
     *     [3.5.3,3.6.0]   表示 3.5.3 <= version <= 3.6.0
     *     [3.5.3,3.6.0)   表示 3.5.3 <= version <  3.6.0
     *     (3.5.3,3.6.0]   表示 3.5.3 <  version <= 3.6.0
     *     (3.5.3,3.6.0)   表示 3.5.3 <  version <  3.6.0
     * </pre>
     * 其中 min / max 为空时表示无限制，例如 `[ , 3.6.0)` 等价于 `[,3.6.0)`.
     */
    private static boolean isVersionInRange(String version, String versionRange) {
        if (version == null || version.isBlank() || versionRange == null || versionRange.isBlank()) {
            return false;
        }

        // 移除空格
        versionRange = versionRange.trim();
        version = version.trim();

        // 通用格式解析：[min,max]、[min,max)、(min,max]、(min,max)、[min,) 等
        if ((versionRange.startsWith("[") || versionRange.startsWith("("))
                && (versionRange.endsWith("]") || versionRange.endsWith(")"))
                && versionRange.contains(",")) {
            char startBoundary = versionRange.charAt(0);
            char endBoundary = versionRange.charAt(versionRange.length() - 1);
            String inner = versionRange.substring(1, versionRange.length() - 1);
            String[] parts = inner.split(",", 2);
            if (parts.length == 2) {
                String minVersion = parts[0].trim();
                String maxVersion = parts[1].trim();

                boolean minOk = true;
                if (!minVersion.isBlank()) {
                    int cmp = compareVersions(version, minVersion);
                    minOk = startBoundary == '[' ? cmp >= 0 : cmp > 0;
                }

                boolean maxOk = true;
                if (!maxVersion.isBlank()) {
                    int cmp = compareVersions(version, maxVersion);
                    maxOk = endBoundary == ']' ? cmp <= 0 : cmp < 0;
                }

                return minOk && maxOk;
            }
        }

        // 处理 [min,) / (min,) / [,max] / [,max) 旧格式（兼容历史数据）
        if (versionRange.startsWith("[") && versionRange.endsWith(",)")) {
            String minVersion = versionRange.substring(1, versionRange.length() - 2).trim();
            if (minVersion.isBlank()) {
                return true; // [,) 表示所有版本
            }
            return compareVersions(version, minVersion) >= 0;
        }

        if (versionRange.startsWith("(") && versionRange.endsWith(",)")) {
            String minVersion = versionRange.substring(1, versionRange.length() - 2).trim();
            if (minVersion.isBlank()) {
                return true;
            }
            return compareVersions(version, minVersion) > 0;
        }

        if (versionRange.startsWith("[,") && versionRange.endsWith("]")) {
            String maxVersion = versionRange.substring(2, versionRange.length() - 1).trim();
            if (maxVersion.isBlank()) {
                return true;
            }
            return compareVersions(version, maxVersion) <= 0;
        }

        if (versionRange.startsWith("[,") && versionRange.endsWith(")")) {
            String maxVersion = versionRange.substring(2, versionRange.length() - 1).trim();
            if (maxVersion.isBlank()) {
                return true;
            }
            return compareVersions(version, maxVersion) < 0;
        }

        // 如果无法解析版本范围格式，使用简单的字符串包含判断（向后兼容）
        log.warn("Unsupported version range format: {}, using simple contains check", versionRange);
        return versionRange.contains(version);
    }
    
    /**
     * 简单的版本比较方法
     * 比较两个版本号，返回：
     * - 负数：version1 < version2
     * - 0：version1 == version2
     * - 正数：version1 > version2
     */
    private static int compareVersions(String version1, String version2) {
        if (version1 == null && version2 == null) return 0;
        if (version1 == null) return -1;
        if (version2 == null) return 1;

        version1 = version1.trim();
        version2 = version2.trim();

        // 移除常见的版本后缀（如 -SNAPSHOT, -RELEASE 等）
        version1 = version1.replaceAll("[-_](SNAPSHOT|RELEASE|RC|BETA|ALPHA).*$", "");
        version2 = version2.replaceAll("[-_](SNAPSHOT|RELEASE|RC|BETA|ALPHA).*$", "");

        String[] parts1 = version1.split("\\.");
        String[] parts2 = version2.split("\\.");

        int maxLength = Math.max(parts1.length, parts2.length);
        for (int i = 0; i < maxLength; i++) {
            int num1 = i < parts1.length ? parseVersionPart(parts1[i]) : 0;
            int num2 = i < parts2.length ? parseVersionPart(parts2[i]) : 0;

            if (num1 < num2) return -1;
            if (num1 > num2) return 1;
        }

        return 0;
    }
    
    /**
     * 解析版本号的一部分（如 "3"、"5"、"RC2"）
     * 如果是数字，返回数字值；否则返回 0
     */
    private static int parseVersionPart(String part) {
        if (part == null || part.isBlank()) {
            return 0;
        }
        try {
            // 尝试提取数字部分
            String numStr = part.replaceAll("[^0-9]", "");
            if (!numStr.isEmpty()) {
                return Integer.parseInt(numStr);
            }
        } catch (NumberFormatException e) {
            // 忽略
        }
        return 0;
    }
}

