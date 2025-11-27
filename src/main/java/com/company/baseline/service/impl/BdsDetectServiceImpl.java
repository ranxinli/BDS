package com.company.baseline.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.company.baseline.detectHelp.*;
import com.company.baseline.dto.DetectHistoryRecord;
import com.company.baseline.dto.DetectResponse;
import com.company.baseline.dto.DetectSummaryResponse;
import com.company.baseline.dto.RepoPathInfo;
import com.company.baseline.entity.DetectionResult;
import com.company.baseline.exception.BusinessException;
import com.company.baseline.exception.ErrorCode;
import com.company.baseline.mapper.DetectionResultMapper;
import com.company.baseline.service.BdsDetectService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * 基线检测服务实现
 * 
 * 本类只负责实现 BdsDetectService 接口的方法，具体的检测逻辑由 detectHelp 包下的辅助类处理
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class BdsDetectServiceImpl implements BdsDetectService {
    
    private final DetectionResultMapper detectionResultMapper;
    private final RepositoryHelper repositoryHelper;
    private final ProjectAnalyzer projectAnalyzer;
    private final ModuleDetector moduleDetector;
    private final ResultBuilder resultBuilder;
    
    /**
     * 临时目录路径配置
     * 默认使用系统临时目录（可通过 application.yml 中的 baseline.detect.temp-dir 配置）
     * 在 Linux 服务器上，默认通常是 /tmp
     */
    @Value("${baseline.detect.temp-dir:${java.io.tmpdir:/tmp}}")
    private String tempDirPath;

    /**
     * 基线检测主流程（返回摘要）
     *
     * 入参：gitPath 可以是远程 Git 地址
     * 流程：
     *  - 准备仓库（远程地址则克隆到临时目录）
     *  - 解析 pom.xml 获取依赖列表（artifactId/version）
     *  - 解析全局 YAML 配置，拍平成 key->value 方便按 configKey 定位
     *  - 从 DB 加载基线规则，逐条与依赖/配置对比，收集违规项
     *  - 汇总整体风险等级并决定动作（阻断/告警/通过）
     *  - 将检测结果写入 detection_result/detected_component/violation_detail
     *  - 返回检测摘要（包含 resultId，用于后续查询详情）
     */
    @Override
    public DetectSummaryResponse detect(String gitPath, String branch, String profile) {
        String auditId = IdWorker.getIdStr();
        Path workDir = null;
        boolean isTempDir = false; // 标记是否为临时目录，只有临时目录才需要删除
        String projectId = IdWorker.getIdStr();
        String resultId = null;
        try {
            // 1) 准备仓库目录（可能是克隆出来的临时目录，也可能是传入的本地路径）
            RepoPathInfo repoInfo = repositoryHelper.prepareRepo(gitPath, branch, tempDirPath);
            workDir = repoInfo.getPath();
            isTempDir = repoInfo.isTemp();
            
            // 2) 判断是单体项目还是多模块项目
            File rootPom = workDir.resolve("pom.xml").toFile();
            boolean isMultiModule = projectAnalyzer.isMultiModuleProject(rootPom);
            
            java.util.Map<String, Object> result;
            if (isMultiModule) {
                log.info("Detected multi-module project, processing each module separately");
                result = moduleDetector.detectMultiModule(workDir, auditId, projectId, profile, gitPath, branch, projectAnalyzer);
            } else {
                log.info("Detected single module project");
                result = moduleDetector.detectSingleModule(workDir, auditId, projectId, profile, gitPath, branch);
            }
            
            // 3) 从结果中提取 resultId（在 persistDetectionResults 中生成）
            resultId = (String) result.get("resultId");
            
            // 4) 构建摘要响应
            return resultBuilder.buildSummaryResponse(result, resultId, auditId);
        } catch (Exception e) {
            log.error("Detect failed", e);
            throw new RuntimeException("检测失败: " + e.getMessage());
        } finally {
            // 只有临时目录（远程克隆的）才删除，本地路径不删除
            if (workDir != null && isTempDir) {
                repositoryHelper.deleteTempDirectory(workDir);
            }
        }
    }
    
    /**
     * 根据 resultId 查询检测详情
     * 
     * @param resultId 检测结果ID
     * @return DetectResponse 完整的检测结果
     */
    @Override
    public DetectResponse getDetectDetail(String resultId) {
        DetectResponse response = resultBuilder.buildDetectDetailResponse(resultId);
        if (response == null) {
            throw new BusinessException(ErrorCode.DATA_NOT_FOUND, "检测结果不存在: " + resultId);
        }
        return response;
    }
    
    /**
     * 根据 Git 路径和分支查询历史记录
     * 
     * @param gitPath Git路径（必填）
     * @param branch 分支名（可选）
     * @param limit 返回数量限制（可选，默认10，最大100）
     * @return 历史记录列表
     */
    @Override
    public List<DetectHistoryRecord> getHistoryByGitPath(String gitPath, String branch, Integer limit) {
        if (gitPath == null || gitPath.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "gitPath 不能为空");
        }
        
        // 设置默认 limit
        if (limit == null || limit <= 0) {
            limit = 10;
        }
        if (limit > 100) {
            limit = 100;
        }
        
        // 构建查询条件
        LambdaQueryWrapper<DetectionResult> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DetectionResult::getGitPath, gitPath);
        if (branch != null && !branch.isBlank()) {
            wrapper.eq(DetectionResult::getBranch, branch);
        }
        wrapper.orderByDesc(DetectionResult::getDetectTime);
        wrapper.last("LIMIT " + limit);
        
        List<DetectionResult> results = detectionResultMapper.selectList(wrapper);
        
        // 转换为 DetectHistoryRecord
        return resultBuilder.buildHistoryRecords(results);
    }
}
