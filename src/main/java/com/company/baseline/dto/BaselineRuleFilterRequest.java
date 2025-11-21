package com.company.baseline.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

/**
 * 基线规则筛选请求 DTO
 * 
 * 用于动态筛选规则，所有字段都是可选的
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BaselineRuleFilterRequest {
    /**
     * 规则级别（high/medium/low）
     */
    private String level;
    
    /**
     * 检查类型（component/config）
     */
    private String type;
    
    /**
     * 组件名称（artifactId）
     */
    private String component;
    
    /**
     * 匹配类型（EQUALS/REGEX/IN_LIST/RANGE/VERSION_RANGE/CUSTOM）
     */
    private String matchType;
    
    /**
     * 页码（从1开始），默认为1
     */
    private Integer pageNo;
    
    /**
     * 每页大小，默认为10
     */
    private Integer pageSize;
}

