package com.company.baseline.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.company.baseline.dto.ApiResponse;
import com.company.baseline.dto.BaselineRuleCreateRequest;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.service.RuleService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 基线规则管理控制器
 * 
 * 提供规则的创建和查询功能，适配新的表结构（使用 matchType 和 matchParam）
 */
@RestController
@RequestMapping("/api/v1/rule")
@RequiredArgsConstructor
@Validated
public class RuleController {

    private final RuleService ruleService;

    /**
     * 创建基线规则
     * 
     * 请求参数说明：
     * - checkType: 必填，必须是 "component" 或 "config"
     * - componentName: 当 checkType="component" 时必填
     * - configKey: 当 checkType="config" 时必填
     * - matchType: 可选，如果不提供会根据 checkType 自动设置（component→VERSION_RANGE, config→EQUALS）
     * - matchParam: 必填，JSON 格式的匹配参数
     * 
     * @param req 创建规则请求
     * @return 创建成功的规则对象
     */
    @PostMapping("/create")
    public ApiResponse<BaselineRule> create(@Valid @RequestBody BaselineRuleCreateRequest req) {
        BaselineRule created = ruleService.createRule(req);
        return ApiResponse.ok(created);
    }

    /**
     * 查询基线规则列表（分页）
     * 
     * @param pageNo 页码，必须 >= 1，默认为 1
     * @param pageSize 每页大小，必须在 1-100 之间，默认为 10
     * @return 分页规则列表
     */
    @GetMapping("/list")
    public ApiResponse<Page<BaselineRule>> list(
            @RequestParam(value = "pageNo", required = false, defaultValue = "1") 
            @Min(value = 1, message = "页码必须大于等于1") Integer pageNo,
            @RequestParam(value = "pageSize", required = false, defaultValue = "10") 
            @Min(value = 1, message = "每页大小必须大于等于1") 
            @Max(value = 100, message = "每页大小不能超过100") Integer pageSize) {
        return ApiResponse.ok(ruleService.listRules(pageNo, pageSize));
    }


    /**
     * 健康检测接口
     */
    @GetMapping("/health")
    public ApiResponse health(){
        return ApiResponse.ok(null);
    }
}

