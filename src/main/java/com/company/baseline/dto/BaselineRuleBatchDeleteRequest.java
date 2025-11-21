package com.company.baseline.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.List;

/**
 * 基线规则批量删除请求 DTO
 * 
 * 用于批量删除多个基线规则
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BaselineRuleBatchDeleteRequest {
    @NotEmpty(message = "规则ID列表不能为空")
    private List<String> ruleIds;
}

