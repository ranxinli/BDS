package com.company.baseline.controller;

import com.company.baseline.dto.ApiResponse;
import com.company.baseline.dto.DetectRequest;
import com.company.baseline.service.BdsDetectService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/bds")
public class BdsDetectController {

    private final BdsDetectService detectService;

    public BdsDetectController(BdsDetectService detectService) {
        this.detectService = detectService;
    }

    /**
     * 触发检测（CI / 手动）
     */
    @PostMapping("/detect")
    public ApiResponse<?> detect(@Valid @RequestBody DetectRequest req) {
        var result = detectService.detect(req.getGitPath(), req.getBranch());
        return ApiResponse.ok(result);
    }
}

