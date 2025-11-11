package com.company.baseline.service;

import java.util.Map;

public interface BdsDetectService {
    /**
     * 基线检测主入口，返回检测结果摘要
     */
    Map<String, Object> detect(String gitPath, String branch);
}

