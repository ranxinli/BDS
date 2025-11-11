package com.company.baseline.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.mapper.BaselineRuleMapper;
import com.company.baseline.service.RuleService;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 基线规则业务实现。
 */
@Service
@RequiredArgsConstructor
public class RuleServiceImpl implements RuleService {

    private final BaselineRuleMapper ruleMapper;

    @Override
    public BaselineRule createRule(BaselineRule rule, String user) {
        rule.setCreateUser(user);
        rule.setCreateTime(LocalDateTime.now());
        ruleMapper.insert(rule);
        return rule;
    }

    @Override
    public List<BaselineRule> listRules() {
        return ruleMapper.selectList(new LambdaQueryWrapper<BaselineRule>()
                .orderByDesc(BaselineRule::getCheckType));
    }
}

