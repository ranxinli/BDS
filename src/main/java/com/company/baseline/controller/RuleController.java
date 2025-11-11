package com.company.baseline.controller;

import com.company.baseline.dto.ApiResponse;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.mapper.BaselineRuleMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/rule")
public class RuleController {

    private final BaselineRuleMapper ruleMapper;

    public RuleController(BaselineRuleMapper ruleMapper) {
        this.ruleMapper = ruleMapper;
    }

    @PostMapping("/create")
    public ApiResponse<?> create(@RequestBody BaselineRule rule, @RequestHeader("X-User") String user) {
        rule.setCreateTime(LocalDateTime.now());
        rule.setCreateUser(user);
        ruleMapper.insert(rule);
        return ApiResponse.ok(rule);
    }

    @GetMapping("/list")
    public ApiResponse<?> list() {
        return ApiResponse.ok(ruleMapper.selectList(null));
    }
}

