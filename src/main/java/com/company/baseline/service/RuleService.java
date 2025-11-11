package com.company.baseline.service;

import com.company.baseline.entity.BaselineRule;
import java.util.List;

/**
 * 基线规则相关业务接口。
 */
public interface RuleService {

    /**
     * 新建基线规则。
     *
     * @param rule 规则实体
     * @param user 创建人
     * @return 新增后的规则
     */
    BaselineRule createRule(BaselineRule rule, String user);

    /**
     * 查询全部基线规则。
     *
     * @return 规则列表
     */
    List<BaselineRule> listRules();
}

