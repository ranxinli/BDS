package com.company.baseline.controller;

import com.company.baseline.dto.ApiResponse;
import com.company.baseline.dto.DetectRequest;
import com.company.baseline.dto.DetectResponse;
import com.company.baseline.dto.DetectSummaryResponse;
import com.company.baseline.dto.DetectHistoryRecord;
import com.company.baseline.service.BdsDetectService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/bds")
@RequiredArgsConstructor
public class BdsDetectController {

    private final BdsDetectService detectService;

    /**
     * 触发检测（CI / 手动）
     * 返回检测结果摘要，包含 resultId 用于后续查询详情
     */
    @PostMapping("/detect")
    public ApiResponse<DetectSummaryResponse> detect(@Valid @RequestBody DetectRequest req) {
        DetectSummaryResponse result = detectService.detect(req.getGitPath(), req.getBranch(), req.getProfile());
        return ApiResponse.ok(result);
    }
    
    /**
     * 根据 resultId 查询检测详情
     * 
     * @param resultId 检测结果ID
     * @return 完整的检测结果
     */
    @GetMapping("/detect/result/{resultId}")
    public ApiResponse<DetectResponse> getDetectDetail(@PathVariable String resultId) {
        DetectResponse result = detectService.getDetectDetail(resultId);
        return ApiResponse.ok(result);
    }
    
    /**
     * 根据 Git 路径和分支查询历史记录
     * 
     * @param gitPath Git路径（必填）
     * @param branch 分支名（可选）
     * @param limit 返回数量限制（可选，默认10，最大100）
     * @return 历史记录列表
     */
    @GetMapping("/detect/history")
    public ApiResponse<List<DetectHistoryRecord>> getHistory(
            @RequestParam String gitPath,
            @RequestParam(required = false) String branch,
            @RequestParam(required = false) Integer limit) {
        List<DetectHistoryRecord> records = detectService.getHistoryByGitPath(gitPath, branch, limit);
        return ApiResponse.ok(records);
    }
}

