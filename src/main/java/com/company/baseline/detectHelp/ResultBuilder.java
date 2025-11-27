package com.company.baseline.detectHelp;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.company.baseline.dto.DetectResponse;
import com.company.baseline.dto.DetectSummaryResponse;
import com.company.baseline.dto.DetectHistoryRecord;
import com.company.baseline.entity.DetectedComponent;
import com.company.baseline.entity.DetectionResult;
import com.company.baseline.entity.ViolationDetail;
import com.company.baseline.mapper.DetectedComponentMapper;
import com.company.baseline.mapper.DetectionResultMapper;
import com.company.baseline.mapper.ViolationDetailMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 结果构建辅助类
 * 负责构建检测结果响应、持久化检测结果、构建历史记录等
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ResultBuilder {
    
    private final DetectionResultMapper detectionResultMapper;
    private final ViolationDetailMapper violationDetailMapper;
    private final DetectedComponentMapper detectedComponentMapper;
    private final RuleProcessor ruleProcessor;
    
    /**
     * 检测服务基础URL配置
     * 用于生成详情链接的完整URL（包含域名和端口）
     * 例如：https://bds.company.com 或 http://localhost:8080
     * 如果未配置，则使用相对路径
     */
    @Value("${baseline.detect.base-url:}")
    private String baseUrl;
    
    /**
     * 持久化检测结果到数据库
     * 
     * 使用雪花算法生成主键ID（IdWorker.getIdStr()）
     * 
     * @param projectId 项目ID
     * @param auditId 审计ID
     * @param riskLevel 风险等级
     * @param detectedComponents 检测到的组件列表
     * @param violations 违规项列表
     * @param gitPath Git路径（用于历史记录查询）
     * @param branch 分支名（用于历史记录查询）
     * @return resultId 检测结果ID
     */
    public String persistDetectionResults(String projectId, String auditId, String riskLevel,
                                          List<Map<String, Object>> detectedComponents,
                                          List<Map<String, Object>> violations,
                                          String gitPath, String branch) {
        // 使用雪花算法生成 resultId
        String resultId = IdWorker.getIdStr();
        DetectionResult result = new DetectionResult();
        result.setResultId(resultId);
        result.setProjectId(projectId);
        result.setEnv("prod");
        result.setAuditId(auditId);
        result.setRiskLevel(riskLevel);
        result.setDetectTime(LocalDateTime.now());
        result.setTriggerUser("system");
        result.setTriggerType("manual");
        result.setGitPath(gitPath);
        result.setBranch(branch);
        detectionResultMapper.insert(result);

        for (Map<String, Object> comp : detectedComponents) {
            DetectedComponent dc = new DetectedComponent();
            // 使用雪花算法生成 componentId
            dc.setComponentId(IdWorker.getIdStr());
            dc.setProjectId(projectId);
            dc.setComponentName(String.valueOf(comp.get("name")));
            dc.setVersion(String.valueOf(comp.get("version")));
            dc.setSource(String.valueOf(comp.get("source")));
            dc.setDetectTime(LocalDateTime.now());
            detectedComponentMapper.insert(dc);
        }

        for (Map<String, Object> v : violations) {
            ViolationDetail detail = new ViolationDetail();
            // 使用雪花算法生成 detailId
            detail.setDetailId(IdWorker.getIdStr());
            detail.setResultId(resultId);
            detail.setRuleId(String.valueOf(v.get("ruleId")));
            detail.setConfigKey(String.valueOf(v.get("configKey")));
            detail.setExpectedValue(String.valueOf(v.get("expectedValue")));
            detail.setActualValue(String.valueOf(v.get("actualValue")));
            detail.setViolationDesc(String.valueOf(v.get("violationDesc")));
            violationDetailMapper.insert(detail);
        }

        return resultId;
    }
    
    /**
     * 构建检测摘要响应
     * 
     * @param resultMap 检测结果 Map（来自 detectSingleModule 或 detectMultiModule）
     * @param resultId 检测结果ID
     * @param auditId 审计ID
     * @return DetectSummaryResponse 摘要响应
     */
    @SuppressWarnings("unchecked")
    public DetectSummaryResponse buildSummaryResponse(Map<String, Object> resultMap, String resultId, String auditId) {
        // 构建详情URL
        String detailPath = "/api/v1/bds/detect/result/" + resultId;
        String detailUrl = (baseUrl != null && !baseUrl.isBlank()) 
                ? (baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl) + detailPath
                : detailPath;
        
        DetectSummaryResponse response = DetectSummaryResponse.builder()
                .resultId(resultId)
                .auditId(auditId)
                .status("success")
                .detectTime(LocalDateTime.now())
                .detailUrl(detailUrl)
                .build();
        
        // 设置风险等级
        String riskLevel = (String) resultMap.get("overallRiskLevel");
        if (riskLevel == null) {
            riskLevel = (String) resultMap.get("riskLevel");
        }
        response.setRiskLevel(riskLevel != null ? riskLevel : "none");
        
        // 构建摘要信息
        DetectSummaryResponse.SummaryInfo summary = new DetectSummaryResponse.SummaryInfo();
        
        // 模块数量
        Object moduleCountObj = resultMap.get("moduleCount");
        if (moduleCountObj != null) {
            summary.setTotalModules(moduleCountObj instanceof Integer ? (Integer) moduleCountObj : Integer.valueOf(moduleCountObj.toString()));
        } else {
            summary.setTotalModules(1);
        }
        
        // 组件总数
        Object totalComponentsObj = resultMap.get("totalComponents");
        if (totalComponentsObj != null) {
            summary.setTotalComponents(totalComponentsObj instanceof Integer ? (Integer) totalComponentsObj : Integer.valueOf(totalComponentsObj.toString()));
        } else {
            summary.setTotalComponents(0);
        }
        
        // 违规项总数
        Object totalViolationsObj = resultMap.get("totalViolations");
        int totalViolations = 0;
        if (totalViolationsObj != null) {
            totalViolations = totalViolationsObj instanceof Integer ? (Integer) totalViolationsObj : Integer.valueOf(totalViolationsObj.toString());
        }
        summary.setTotalViolations(totalViolations);
        
        // 按风险等级统计违规数量
        Map<String, Integer> violationsByLevel = new HashMap<>();
        violationsByLevel.put("high", 0);
        violationsByLevel.put("medium", 0);
        violationsByLevel.put("low", 0);
        
        // 从模块结果中统计违规项
        List<Map<String, Object>> moduleResults = (List<Map<String, Object>>) resultMap.get("moduleResults");
        if (moduleResults != null) {
            for (Map<String, Object> moduleResult : moduleResults) {
                List<Map<String, Object>> violations = (List<Map<String, Object>>) moduleResult.get("violations");
                if (violations != null) {
                    for (Map<String, Object> violation : violations) {
                        String level = (String) violation.get("riskLevel");
                        if (level != null) {
                            violationsByLevel.put(level.toLowerCase(), violationsByLevel.getOrDefault(level.toLowerCase(), 0) + 1);
                        }
                    }
                }
            }
        }
        
        summary.setViolationsByLevel(violationsByLevel);
        response.setSummary(summary);
        
        return response;
    }
    
    /**
     * 根据 resultId 构建完整的检测详情响应
     * 
     * @param resultId 检测结果ID
     * @return DetectResponse 完整的检测结果
     */
    public DetectResponse buildDetectDetailResponse(String resultId) {
        // 1) 查询检测结果基本信息
        DetectionResult result = detectionResultMapper.selectById(resultId);
        if (result == null) {
            return null;
        }
        
        // 2) 查询检测到的组件列表（通过 projectId 关联）
        LambdaQueryWrapper<DetectedComponent> componentWrapper = new LambdaQueryWrapper<>();
        componentWrapper.eq(DetectedComponent::getProjectId, result.getProjectId());
        List<DetectedComponent> detectedComponents = detectedComponentMapper.selectList(componentWrapper);
        
        // 3) 查询违规项列表（通过 resultId 关联）
        LambdaQueryWrapper<ViolationDetail> violationWrapper = new LambdaQueryWrapper<>();
        violationWrapper.eq(ViolationDetail::getResultId, resultId);
        List<ViolationDetail> violationDetails = violationDetailMapper.selectList(violationWrapper);
        
        // 4) 组装 DetectResponse
        DetectResponse response = new DetectResponse();
        response.setAuditId(result.getAuditId());
        response.setOverallRiskLevel(result.getRiskLevel());
        response.setTotalComponents(detectedComponents.size());
        response.setTotalViolations(violationDetails.size());
        
        // 判断项目类型（根据是否有多个模块，这里简化处理，可以根据实际需求调整）
        // 由于数据库中没有直接存储项目类型，这里假设为 single（可以通过其他方式判断）
        response.setProjectType("single");
        response.setModuleCount(1);
        response.setOverallAction(ruleProcessor.actionForRisk(result.getRiskLevel()));
        
        // 构建模块结果
        DetectResponse.ModuleResult moduleResult = new DetectResponse.ModuleResult();
        moduleResult.setModuleName("root");
        moduleResult.setRiskLevel(result.getRiskLevel());
        moduleResult.setAction(ruleProcessor.actionForRisk(result.getRiskLevel()));
        moduleResult.setComponentCount(detectedComponents.size());
        moduleResult.setViolationCount(violationDetails.size());
        
        // 转换组件列表
        List<DetectResponse.ComponentInfo> components = new ArrayList<>();
        for (DetectedComponent dc : detectedComponents) {
            DetectResponse.ComponentInfo component = new DetectResponse.ComponentInfo();
            component.setName(dc.getComponentName());
            component.setVersion(dc.getVersion());
            component.setSource(dc.getSource());
            components.add(component);
        }
        moduleResult.setComponents(components);
        
        // 转换违规项列表
        List<DetectResponse.ViolationInfo> violations = new ArrayList<>();
        for (ViolationDetail vd : violationDetails) {
            DetectResponse.ViolationInfo violation = new DetectResponse.ViolationInfo();
            violation.setRuleId(vd.getRuleId());
            violation.setConfigKey(vd.getConfigKey());
            violation.setExpectedValue(vd.getExpectedValue());
            violation.setActualValue(vd.getActualValue());
            violation.setRiskLevel(result.getRiskLevel()); // 使用结果的风险等级
            violation.setViolationDesc(vd.getViolationDesc());
            violations.add(violation);
        }
        moduleResult.setViolations(violations);
        
        response.setModuleResults(List.of(moduleResult));
        
        return response;
    }
    
    /**
     * 根据 Git 路径和分支构建历史记录列表
     * 
     * @param results 检测结果列表
     * @return 历史记录列表
     */
    public List<DetectHistoryRecord> buildHistoryRecords(List<DetectionResult> results) {
        List<DetectHistoryRecord> records = new ArrayList<>();
        for (DetectionResult result : results) {
            // 查询违规项总数和组件总数
            LambdaQueryWrapper<ViolationDetail> violationWrapper = new LambdaQueryWrapper<>();
            violationWrapper.eq(ViolationDetail::getResultId, result.getResultId());
            int totalViolations = violationDetailMapper.selectCount(violationWrapper).intValue();
            
            LambdaQueryWrapper<DetectedComponent> componentWrapper = new LambdaQueryWrapper<>();
            componentWrapper.eq(DetectedComponent::getProjectId, result.getProjectId());
            int totalComponents = detectedComponentMapper.selectCount(componentWrapper).intValue();
            
            // 构建详情URL
            String detailPath = "/api/v1/bds/detect/result/" + result.getResultId();
            String detailUrl = (baseUrl != null && !baseUrl.isBlank()) 
                    ? (baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl) + detailPath
                    : detailPath;
            
            DetectHistoryRecord record = DetectHistoryRecord.builder()
                    .resultId(result.getResultId())
                    .auditId(result.getAuditId())
                    .gitPath(result.getGitPath())
                    .branch(result.getBranch())
                    .riskLevel(result.getRiskLevel())
                    .totalViolations(totalViolations)
                    .totalComponents(totalComponents)
                    .detectTime(result.getDetectTime())
                    .detailUrl(detailUrl)
                    .build();
            records.add(record);
        }
        
        return records;
    }
}

