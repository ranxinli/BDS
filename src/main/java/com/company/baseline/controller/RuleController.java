package com.company.baseline.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.company.baseline.dto.ApiResponse;
import com.company.baseline.dto.BaselineRuleCreateRequest;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.service.RuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rule")
@RequiredArgsConstructor
public class RuleController {

    private final RuleService ruleService;


    @PostMapping("/create")
    public ApiResponse<BaselineRule> create(@RequestBody BaselineRuleCreateRequest req) {
        BaselineRule created = ruleService.createRule(req);
        return ApiResponse.ok(created);
    }

    @GetMapping("/list")
    public ApiResponse<Page<BaselineRule>> list(@RequestParam(value = "pageNo", required = false,defaultValue = "1") Integer pageNo,
                                                @RequestParam(value = "pageSize", required = false,defaultValue = "10") Integer pageSize) {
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

