package com.company.baseline.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BaselineRuleCreateRequest {
    private String ruleId;
    
    @Pattern(regexp = "^(high|medium|low)$", flags = Pattern.Flag.CASE_INSENSITIVE, 
            message = "规则级别必须是 high、medium 或 low")
    private String ruleLevel;
    
    private String componentName;
    
    @NotBlank(message = "检查类型不能为空")
    @Pattern(regexp = "^(component|config)$", flags = Pattern.Flag.CASE_INSENSITIVE,
            message = "检查类型必须是 component 或 config")
    private String checkType;
    
    private String configKey;
    
    @Pattern(regexp = "^(EQUALS|REGEX|IN_LIST|RANGE|VERSION_RANGE|CUSTOM)$", 
            flags = Pattern.Flag.CASE_INSENSITIVE,
            message = "匹配类型必须是 EQUALS、REGEX、IN_LIST、RANGE、VERSION_RANGE 或 CUSTOM")
    private String matchType;
    
    @NotBlank(message = "匹配参数不能为空")
    private String matchParam;
}

