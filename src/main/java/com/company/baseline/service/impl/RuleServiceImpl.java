package com.company.baseline.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.company.baseline.context.RequestUserContext;
import com.company.baseline.dto.BaselineRuleCreateRequest;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.mapper.BaselineRuleMapper;
import com.company.baseline.service.RuleService;
import java.time.LocalDateTime;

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
    public BaselineRule createRule(BaselineRuleCreateRequest req) {
        // 从 ThreadLocal 读取当前用户
        String currentUser = "system";
        if (RequestUserContext.get() != null && RequestUserContext.get().getUsername() != null) {
            currentUser = RequestUserContext.get().getUsername();
        }

        // 组装实体
        BaselineRule rule = new BaselineRule();
        rule.setRuleId(req.getRuleId() != null && !req.getRuleId().isBlank() ? req.getRuleId() : IdWorker.getIdStr());
        rule.setRuleLevel(req.getRuleLevel());
        rule.setComponentName(req.getComponentName());
        rule.setVersionRange(req.getVersionRange());
        rule.setCheckType(req.getCheckType());
        rule.setConfigKey(req.getConfigKey());
        rule.setConfigValue(req.getConfigValue());
        rule.setCreateUser(currentUser);
        rule.setCreateTime(LocalDateTime.now());
        ruleMapper.insert(rule);
        return rule;
    }

    @Override
    public Page<BaselineRule> listRules(int pageNo, int pageSize) {
        Page<BaselineRule> page = new Page<>(pageNo, pageSize);
        LambdaQueryWrapper<BaselineRule> wrapper = new LambdaQueryWrapper<BaselineRule>()
                .orderByDesc(BaselineRule::getCheckType);
        Page<BaselineRule> baselineRulePage = ruleMapper.selectPage(page, wrapper);
        return baselineRulePage;
    }
}

