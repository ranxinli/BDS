package com.company.baseline.service;

import com.company.baseline.dto.DetectResponse;
import com.company.baseline.dto.DetectSummaryResponse;
import com.company.baseline.dto.DetectHistoryRecord;

import java.util.List;

public interface BdsDetectService {
    /**
     * 基线检测主入口，返回检测结果摘要（统一格式，兼容单体项目和多模块项目）
     * 
     * @param gitPath Git路径
     * @param branch 分支名
     * @param profile Spring profile
     * @return DetectSummaryResponse 检测摘要响应
     */
    DetectSummaryResponse detect(String gitPath, String branch, String profile);
    
    /**
     * 根据 resultId 查询检测详情
     * 
     * @param resultId 检测结果ID
     * @return DetectResponse 完整的检测结果
     */
    DetectResponse getDetectDetail(String resultId);
    
    /**
     * 根据 Git 路径和分支查询历史记录
     * 
     * @param gitPath Git路径（必填）
     * @param branch 分支名（可选）
     * @param limit 返回数量限制（可选，默认10，最大100）
     * @return 历史记录列表
     */
    List<DetectHistoryRecord> getHistoryByGitPath(String gitPath, String branch, Integer limit);
}

