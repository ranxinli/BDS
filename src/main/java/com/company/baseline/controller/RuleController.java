package com.company.baseline.controller;

import com.company.baseline.dto.ApiResponse;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.service.RuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rule")
@RequiredArgsConstructor
public class RuleController {

    private final RuleService ruleService;

    @PostMapping("/create")
    public ApiResponse<BaselineRule> create(@RequestBody BaselineRule rule, @RequestHeader("X-User") String user) {
        BaselineRule created = ruleService.createRule(rule, user);
        return ApiResponse.ok(created);
    }

    @GetMapping("/list")
    public ApiResponse<?> list() {
        return ApiResponse.ok(ruleService.listRules());
    }
}

