package com.company.baseline.service;

import com.company.baseline.dto.DetectResponse;

public interface BdsDetectService {
    /**
     * 基线检测主入口，返回检测结果摘要（统一格式，兼容单体项目和多模块项目）
     */
    DetectResponse detect(String gitPath, String branch, String profile);
}

