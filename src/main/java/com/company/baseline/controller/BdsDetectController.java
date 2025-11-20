package com.company.baseline.controller;

import com.company.baseline.dto.ApiResponse;
import com.company.baseline.dto.DetectRequest;
import com.company.baseline.dto.DetectResponse;
import com.company.baseline.service.BdsDetectService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/bds")
@RequiredArgsConstructor
public class BdsDetectController {

    private final BdsDetectService detectService;


    /**
     * 触发检测（CI / 手动）
     * 返回统一格式的检测结果，兼容单体项目和多模块项目
     */
    @PostMapping("/detect")
    public ApiResponse<DetectResponse> detect(@Valid @RequestBody DetectRequest req) {
        DetectResponse result = detectService.detect(req.getGitPath(), req.getBranch(), req.getProfile());
        return ApiResponse.ok(result);
    }
}

