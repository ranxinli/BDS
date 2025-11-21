package com.company.baseline.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.company.baseline.context.RequestUserContext;
import com.company.baseline.dto.BaselineRuleCreateRequest;
import com.company.baseline.dto.BaselineRuleUpdateRequest;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.exception.BusinessException;
import com.company.baseline.exception.ErrorCode;
import com.company.baseline.mapper.BaselineRuleMapper;
import com.company.baseline.service.RuleService;
import java.time.LocalDateTime;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 基线规则业务实现。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RuleServiceImpl implements RuleService {

    private final BaselineRuleMapper ruleMapper;

    private static final Set<String> VALID_CHECK_TYPES = Set.of("component", "config");
    private static final Set<String> VALID_RULE_LEVELS = Set.of("high", "medium", "low");
    private static final Set<String> VALID_MATCH_TYPES = Set.of("EQUALS", "REGEX", "IN_LIST", "RANGE", "VERSION_RANGE", "CUSTOM");

    @Override
    public BaselineRule createRule(BaselineRuleCreateRequest req) {
        // 1. 参数验证
        validateRequest(req);

        // 2. 从 ThreadLocal 读取当前用户
        String currentUser = "system";
        if (RequestUserContext.get() != null && RequestUserContext.get().getUsername() != null) {
            currentUser = RequestUserContext.get().getUsername();
        }

        // 3. 处理默认值
        String matchType = req.getMatchType();
        if (matchType == null || matchType.isBlank()) {
            // 根据 checkType 自动设置默认 matchType
            if ("component".equalsIgnoreCase(req.getCheckType())) {
                matchType = "VERSION_RANGE";
            } else if ("config".equalsIgnoreCase(req.getCheckType())) {
                matchType = "EQUALS";
            }
            log.debug("Auto-set matchType to {} for checkType {}", matchType, req.getCheckType());
        }

        // 4. 组装实体
        BaselineRule rule = new BaselineRule();
        rule.setRuleId(IdWorker.getIdStr());
        rule.setRuleLevel(req.getRuleLevel());
        rule.setComponentName(req.getComponentName());
        rule.setCheckType(req.getCheckType());
        rule.setConfigKey(req.getConfigKey());
        rule.setMatchType(matchType);
        rule.setMatchParam(req.getMatchParam());
        rule.setCreateUser(currentUser);
        rule.setCreateTime(LocalDateTime.now());

        // 5. 插入数据库
        ruleMapper.insert(rule);
        log.info("Created baseline rule: ruleId={}, checkType={}, matchType={}", 
                rule.getRuleId(), rule.getCheckType(), rule.getMatchType());
        
        return rule;
    }

    /**
     * 验证创建请求的参数
     */
    private void validateRequest(BaselineRuleCreateRequest req) {
        // 验证 checkType
        if (req.getCheckType() == null || req.getCheckType().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "检查类型(checkType)不能为空");
        }
        if (!VALID_CHECK_TYPES.contains(req.getCheckType().toLowerCase())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                    "检查类型(checkType)必须是 component 或 config");
        }

        // 验证 ruleLevel
        if (req.getRuleLevel() != null && !req.getRuleLevel().isBlank()) {
            if (!VALID_RULE_LEVELS.contains(req.getRuleLevel().toLowerCase())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                        "规则级别(ruleLevel)必须是 high、medium 或 low");
            }
        }

        // 根据 checkType 验证必填字段
        if ("component".equalsIgnoreCase(req.getCheckType())) {
            if (req.getComponentName() == null || req.getComponentName().isBlank()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                        "组件类型规则必须填写组件名称(componentName)");
            }
        } else if ("config".equalsIgnoreCase(req.getCheckType())) {
            if (req.getConfigKey() == null || req.getConfigKey().isBlank()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                        "配置类型规则必须填写配置键(configKey)");
            }
        }

        // 验证 matchType（如果提供）
        if (req.getMatchType() != null && !req.getMatchType().isBlank()) {
            if (!VALID_MATCH_TYPES.contains(req.getMatchType().toUpperCase())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                        "匹配类型(matchType)必须是 EQUALS、REGEX、IN_LIST、RANGE、VERSION_RANGE 或 CUSTOM");
            }
        }

        // 验证 matchParam
        if (req.getMatchParam() == null || req.getMatchParam().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                    "匹配参数(matchParam)不能为空");
        }
    }

    @Override
    public Page<BaselineRule> listRules(int pageNo, int pageSize) {
        Page<BaselineRule> page = new Page<>(pageNo, pageSize);
        LambdaQueryWrapper<BaselineRule> wrapper = new LambdaQueryWrapper<BaselineRule>()
                .orderByDesc(BaselineRule::getCheckType);
        Page<BaselineRule> baselineRulePage = ruleMapper.selectPage(page, wrapper);
        return baselineRulePage;
    }

    @Override
    public BaselineRule updateRule(BaselineRuleUpdateRequest req) {
        // 1. 验证 ruleId 必填
        if (req.getRuleId() == null || req.getRuleId().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "规则ID(ruleId)不能为空");
        }

        // 2. 检查规则是否存在
        BaselineRule existing = ruleMapper.selectById(req.getRuleId());
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, 
                    "规则不存在: ruleId=" + req.getRuleId());
        }

        // 3. 获取当前用户
        String currentUser = "system";
        if (RequestUserContext.get() != null && RequestUserContext.get().getUsername() != null) {
            currentUser = RequestUserContext.get().getUsername();
        }

        // 4. 验证更新字段的有效性
        validateUpdateRequest(req);

        // 5. 构建更新对象（只更新非空字段）
        LambdaUpdateWrapper<BaselineRule> updateWrapper = new LambdaUpdateWrapper<BaselineRule>()
                .eq(BaselineRule::getRuleId, req.getRuleId());

        boolean hasUpdate = false;

        if (req.getRuleLevel() != null && !req.getRuleLevel().isBlank()) {
            updateWrapper.set(BaselineRule::getRuleLevel, req.getRuleLevel());
            hasUpdate = true;
        }

        if (req.getComponentName() != null) {
            updateWrapper.set(BaselineRule::getComponentName, req.getComponentName());
            hasUpdate = true;
        }

        if (req.getCheckType() != null && !req.getCheckType().isBlank()) {
            updateWrapper.set(BaselineRule::getCheckType, req.getCheckType());
            hasUpdate = true;
        }

        if (req.getConfigKey() != null) {
            updateWrapper.set(BaselineRule::getConfigKey, req.getConfigKey());
            hasUpdate = true;
        }

        if (req.getMatchType() != null && !req.getMatchType().isBlank()) {
            updateWrapper.set(BaselineRule::getMatchType, req.getMatchType());
            hasUpdate = true;
        }

        if (req.getMatchParam() != null && !req.getMatchParam().isBlank()) {
            updateWrapper.set(BaselineRule::getMatchParam, req.getMatchParam());
            hasUpdate = true;
        }

        // 如果没有需要更新的字段，直接返回原规则
        if (!hasUpdate) {
            log.warn("Update request has no fields to update: ruleId={}", req.getRuleId());
            return existing;
        }

        // 6. 更新更新时间
        updateWrapper.set(BaselineRule::getUpdateUser, currentUser)
                .set(BaselineRule::getUpdateTime, LocalDateTime.now());

        // 7. 执行更新
        int updated = ruleMapper.update(null, updateWrapper);
        if (updated <= 0) {
            throw new BusinessException(ErrorCode.RULE_ERROR, 
                    "更新规则失败: ruleId=" + req.getRuleId());
        }

        // 8. 返回更新后的规则
        BaselineRule updatedRule = ruleMapper.selectById(req.getRuleId());
        log.info("Updated baseline rule: ruleId={}", req.getRuleId());
        return updatedRule;
    }

    /**
     * 验证更新请求的参数
     */
    private void validateUpdateRequest(BaselineRuleUpdateRequest req) {
        // 验证 ruleLevel（如果提供）
        if (req.getRuleLevel() != null && !req.getRuleLevel().isBlank()) {
            if (!VALID_RULE_LEVELS.contains(req.getRuleLevel().toLowerCase())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                        "规则级别(ruleLevel)必须是 high、medium 或 low");
            }
        }

        // 验证 checkType（如果提供）
        if (req.getCheckType() != null && !req.getCheckType().isBlank()) {
            if (!VALID_CHECK_TYPES.contains(req.getCheckType().toLowerCase())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                        "检查类型(checkType)必须是 component 或 config");
            }
        }

        // 验证 matchType（如果提供）
        if (req.getMatchType() != null && !req.getMatchType().isBlank()) {
            if (!VALID_MATCH_TYPES.contains(req.getMatchType().toUpperCase())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, 
                        "匹配类型(matchType)必须是 EQUALS、REGEX、IN_LIST、RANGE、VERSION_RANGE 或 CUSTOM");
            }
        }

        // 如果 checkType 和 componentName/configKey 都提供了，需要验证一致性
        if (req.getCheckType() != null && !req.getCheckType().isBlank()) {
            if ("component".equalsIgnoreCase(req.getCheckType())) {
                // 如果更新为 component 类型，但 componentName 为空，可能有问题
                // 不过考虑到可能是部分更新，这里只记录警告，不抛出异常
            } else if ("config".equalsIgnoreCase(req.getCheckType())) {
                // 如果更新为 config 类型，但 configKey 为空，可能有问题
                // 不过考虑到可能是部分更新，这里只记录警告，不抛出异常
            }
        }
    }

    @Override
    public void deleteRule(String ruleId) {
        // 1. 验证 ruleId 必填
        if (ruleId == null || ruleId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "规则ID(ruleId)不能为空");
        }

        // 2. 检查规则是否存在
        BaselineRule existing = ruleMapper.selectById(ruleId);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, 
                    "规则不存在: ruleId=" + ruleId);
        }

        // 3. 执行删除
        int deleted = ruleMapper.deleteById(ruleId);
        if (deleted <= 0) {
            throw new BusinessException(ErrorCode.RULE_ERROR, 
                    "删除规则失败: ruleId=" + ruleId);
        }

        log.info("Deleted baseline rule: ruleId={}", ruleId);
    }
}

