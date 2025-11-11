package com.company.baseline.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.company.baseline.dto.BaselineRuleCreateRequest;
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
}

