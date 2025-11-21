package com.company.baseline.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.company.baseline.dto.BaselineRuleCreateRequest;
import com.company.baseline.dto.BaselineRuleUpdateRequest;
import com.company.baseline.dto.BaselineRuleBatchDeleteRequest;
import com.company.baseline.dto.BaselineRuleFilterRequest;
import com.company.baseline.entity.BaselineRule;

/**
 * 基线规则相关业务接口。
 */
public interface RuleService {

    /**
     * 新建基线规则。
     *
     * @param req 创建请求
     * @return 新增后的规则
     */
    BaselineRule createRule(BaselineRuleCreateRequest req);

    /**
     * 分页查询规则列表。
     *
     * @param pageNo 页码（从1开始）
     * @param pageSize 每页数量
     * @return 分页结果
     */
    Page<BaselineRule> listRules(int pageNo, int pageSize);

    /**
     * 更新基线规则。
     *
     * @param req 更新请求（ruleId 必填，其他字段可选）
     * @return 更新后的规则
     */
    BaselineRule updateRule(BaselineRuleUpdateRequest req);

    /**
     * 删除基线规则。
     *
     * @param ruleId 规则ID
     */
    void deleteRule(String ruleId);

    /**
     * 批量删除基线规则。
     *
     * @param req 批量删除请求（包含规则ID列表）
     * @return 成功删除的数量
     */
    int batchDeleteRules(BaselineRuleBatchDeleteRequest req);

    /**
     * 条件筛选规则列表（分页）。
     *
     * @param req 筛选请求（包含筛选条件和分页参数）
     * @return 分页结果
     */
    Page<BaselineRule> filterRules(BaselineRuleFilterRequest req);
}

