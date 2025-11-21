package com.company.baseline.service.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.company.baseline.executors.BaselineThreadPool;
import com.company.baseline.dto.RepoPathInfo;
import com.company.baseline.dto.ModuleInfo;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.entity.DetectedComponent;
import com.company.baseline.entity.DetectionResult;
import com.company.baseline.entity.ViolationDetail;
import com.company.baseline.exception.BusinessException;
import com.company.baseline.exception.ErrorCode;
import com.company.baseline.mapper.BaselineRuleMapper;
import com.company.baseline.mapper.DetectedComponentMapper;
import com.company.baseline.mapper.DetectionResultMapper;
import com.company.baseline.mapper.ViolationDetailMapper;
import com.company.baseline.service.BdsDetectService;
import com.company.baseline.dto.DetectResponse;
import com.company.baseline.util.RuleMatcher;
import com.company.baseline.util.MavenModelService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;
import org.apache.maven.model.*;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import com.ctrip.framework.apollo.Config;
import com.ctrip.framework.apollo.core.ConfigConsts;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.stream.Collectors;
import java.util.Properties;

/**
 * 基线检测服务实现
 *
 * 负责：
 * 1) 准备/克隆代码仓库
 * 2) 解析 pom.xml 依赖与 YAML 配置
 * 3) 从数据库加载基线规则并进行比对
 * 4) 生成风险等级与对应动作
 * 5) 将检测摘要、组件与违规明细落库
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class BdsDetectServiceImpl implements BdsDetectService {
    // 全局线程池，类加载时初始化，复用整个类生命周期
    private static final ExecutorService executor = BaselineThreadPool.getExecutor();

    private final BaselineRuleMapper baselineRuleMapper;
    private final DetectionResultMapper detectionResultMapper;
    private final ViolationDetailMapper violationDetailMapper;
    private final DetectedComponentMapper detectedComponentMapper;
    private final MavenModelService mavenModelService;
    
    /**
     * 临时目录路径配置
     * 默认使用系统临时目录（可通过 application.yml 中的 baseline.detect.temp-dir 配置）
     * 在 Linux 服务器上，默认通常是 /tmp
     */
    @Value("${baseline.detect.temp-dir:${java.io.tmpdir:/tmp}}")
    private String tempDirPath;


    /**
     * 基线检测主流程
     *
     * 入参：gitPath 可以是远程 Git 地址
     * 流程：
     *  - 准备仓库（远程地址则克隆到临时目录）
     *  - 解析 pom.xml 获取依赖列表（artifactId/version）
     *  - 解析全局 YAML 配置，拍平成 key->value 方便按 configKey 定位
     *  - 从 DB 加载基线规则，逐条与依赖/配置对比，收集违规项
     *  - 汇总整体风险等级并决定动作（阻断/告警/通过）
     *  - 将检测结果写入 detection_result/detected_component/violation_detail
     *  - 返回前端需要的检测摘要
     */
    @Override
    public DetectResponse detect(String gitPath, String branch, String profile) {
        String auditId = IdWorker.getIdStr();
        Path workDir = null;
        boolean isTempDir = false; // 标记是否为临时目录，只有临时目录才需要删除
        String projectId = IdWorker.getIdStr();
        try {
            // 1) 准备仓库目录（可能是克隆出来的临时目录，也可能是传入的本地路径）
            RepoPathInfo repoInfo = prepareRepo(gitPath, branch);
            workDir = repoInfo.getPath();
            isTempDir = repoInfo.isTemp();
            
            // 2) 判断是单体项目还是多模块项目
            File rootPom = workDir.resolve("pom.xml").toFile();
            boolean isMultiModule = isMultiModuleProject(rootPom);
            
            if (isMultiModule) {
                log.info("Detected multi-module project, processing each module separately");
                Map<String, Object> result = detectMultiModule(workDir, auditId, projectId, profile);
                return convertToDetectResponse(result);
            } else {
                log.info("Detected single module project");
                Map<String, Object> result = detectSingleModule(workDir, auditId, projectId, profile);
                return convertToDetectResponse(result);
            }
        } catch (Exception e) {
            log.error("Detect failed", e);
            throw new RuntimeException("检测失败: " + e.getMessage());
        } finally {
            // 只有临时目录（远程克隆的）才删除，本地路径不删除
            if (workDir != null && isTempDir) {
                deleteTempDirectory(workDir);
            }
        }
    }

    /**
     * 安全删除临时目录（处理 Windows 文件锁定问题）
     * 
     * 在 Windows 上，文件句柄可能不会立即释放，导致删除失败。
     * 此方法通过以下策略优化：
     * 1. 强制触发 GC 和文件句柄释放
     * 2. 使用递增延迟重试（500ms, 1000ms, 2000ms）
     * 3. 如果最终失败，记录警告但不抛出异常（清理操作不应影响检测结果）
     * 
     * @param workDir 要删除的临时目录
     */
    private void deleteTempDirectory(Path workDir) {
        if (workDir == null) {
            return;
        }

        // 强制触发 GC，帮助释放文件句柄
        System.gc();
        
        int maxAttempts = 5;
        long[] delays = {500L, 1000L, 2000L, 3000L, 5000L}; // 递增延迟时间（毫秒）
        
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            try {
                // 尝试删除目录
                FileUtils.deleteDirectory(workDir.toFile());
                log.debug("Successfully deleted temporary directory: {}", workDir);
                return;
            } catch (Exception e) {
                if (attempt < maxAttempts - 1) {
                    // 不是最后一次尝试，等待后重试
                    long delay = delays[Math.min(attempt, delays.length - 1)];
                    log.debug("Failed to delete temporary directory (attempt {}/{}), retrying after {}ms: {}", 
                            attempt + 1, maxAttempts, delay, workDir);
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        log.warn("Interrupted while waiting to retry directory deletion");
                        break;
                    }
                    // 再次触发 GC
                    System.gc();
                } else {
                    // 最后一次尝试也失败，记录警告但不抛出异常
                    // 这是清理操作，不应该影响检测结果
                    log.warn("Failed to delete temporary directory after {} attempts: {}. " +
                            "The directory may be cleaned up later by the system. Error: {}", 
                            maxAttempts, workDir, e.getMessage());
                    // 尝试标记目录为删除（在 JVM 退出时删除）
                    try {
                        workDir.toFile().deleteOnExit();
                    } catch (Exception ex) {
                        // 忽略标记失败
                    }
                }
            }
        }
    }

    /**
     * 检测单体项目
     */
    private Map<String, Object> detectSingleModule(Path workDir, String auditId, String projectId, String requestedProfile) throws Exception {
        // 2) 解析 POM 依赖
        List<Map<String, String>> dependencies = parsePomDependencies(workDir.resolve("pom.xml").toFile());
        // 3) 解析本地配置文件（YAML 和 Properties），并拍平为点号分隔的键
        ConfigContext configContext = parseLocalConfigs(workDir.toFile(), requestedProfile);
        Map<String, Object> localConfigs = configContext.getConfigs();
        String effectiveProfile = configContext.getActiveProfile();
        
        // 3.1) 检测是否使用了配置中心，如果使用了则连接到待检测项目的配置中心获取远程配置并合并（远程优先）
        // 注意：这里连接的是待检测项目的配置中心，而不是检测项目自身的配置中心
        String configCenterType = detectConfigCenter(dependencies);
        if (configCenterType != null) {
            log.info("Detected config center: {} in target project, fetching remote configurations from target project's config center", configCenterType);
            Map<String, Object> remoteConfigs = fetchRemoteConfig(configCenterType, localConfigs, effectiveProfile);
            // 合并配置：远程配置优先，本地配置作为补充
            localConfigs = mergeConfigs(remoteConfigs, localConfigs);
            log.info("Merged {} remote config items from target project's config center with local configs, total: {}", remoteConfigs.size(), localConfigs.size());
        }

        // 4) 加载基线规则
        List<BaselineRule> allRules = baselineRuleMapper.selectList(null);
        
        // 5) 筛选规则：
        //    - 组件类型规则：只保留项目中实际使用的组件对应的规则
        //    - 配置类型规则：保留通用配置（componentName="common"）和项目使用的组件配置
        Set<String> projectComponents = dependencies.stream()
                .map(d -> d.get("artifactId"))
                .filter(Objects::nonNull)
                .map(String::toLowerCase)
                .collect(Collectors.toSet());
        
        List<BaselineRule> filteredRules = allRules.stream()
                .filter(rule -> {
                    if (rule.getComponentName() == null || rule.getComponentName().isBlank()) {
                        return false;
                    }
                    String componentNameLower = rule.getComponentName().toLowerCase();
                    
                    // 如果是配置类型规则，需要包含通用配置（componentName="common"）
                    if ("config".equalsIgnoreCase(rule.getCheckType())) {
                        // 通用配置或项目使用的组件配置
                        return "common".equalsIgnoreCase(componentNameLower) 
                                || projectComponents.contains(componentNameLower);
                    } else {
                        // 组件类型规则：只保留项目使用的组件
                        return projectComponents.contains(componentNameLower);
                    }
                })
                .collect(Collectors.toList());
        
        log.debug("Loaded {} rules from DB, filtered to {} rules (components: {}, configs including common: {})", 
                allRules.size(), filteredRules.size(), 
                filteredRules.stream().filter(r -> "component".equalsIgnoreCase(r.getCheckType())).count(),
                filteredRules.stream().filter(r -> "config".equalsIgnoreCase(r.getCheckType())).count());

        // Compare
        List<Map<String, Object>> violations = new ArrayList<>();
        List<Map<String, Object>> detectedComponents = new ArrayList<>();

        // 6) 记录解析到的组件
        for (Map<String, String> dep : dependencies) {
            detectedComponents.add(Map.of(
                    "name", dep.get("artifactId"),
                    "version", dep.get("version"),
                    "source", "Maven POM"
            ));
        }

        // 7) 逐条规则比对
        for (BaselineRule rule : filteredRules) {
            if (rule.getCheckType() != null && rule.getCheckType().equalsIgnoreCase("component")) {
                // 组件版本检查：使用 VERSION_RANGE 匹配类型
                Optional<Map<String, String>> match = dependencies.stream()
                        .filter(d -> rule.getComponentName() != null && rule.getComponentName().equalsIgnoreCase(d.get("artifactId")))
                        .findFirst();
                if (match.isPresent()) {
                    String actualVersion = match.get().get("version");
                    String matchedComponentName = match.get().get("artifactId"); // 从匹配的依赖中获取组件名称
                    
                    if (actualVersion == null) {
                        Map<String, Object> v = violation(rule, "version", getExpectedValue(rule), null, "组件版本为空", matchedComponentName);
                        log.debug("Component violation (null version): ruleId={}, componentName={}", 
                                rule.getRuleId(), matchedComponentName);
                        violations.add(v);
                        continue;
                    }
                    
                    // 如果 matchParam 为空，无法进行版本检查
                    if (rule.getMatchParam() == null || rule.getMatchParam().isBlank()) {
                        log.warn("Component rule {} has empty matchParam, cannot check version", rule.getRuleId());
                        continue;
                    }
                    
                    // 严格按照数据库中的 matchType 进行匹配
                    // 如果 matchType 为空，需要创建临时规则对象，设置默认的 VERSION_RANGE（因为 RuleMatcher 默认使用 EQUALS）
                    BaselineRule ruleToUse = rule;
                    String matchType = rule.getMatchType();
                    if (matchType == null || matchType.isBlank()) {
                        // matchType 为空时，默认使用 VERSION_RANGE（组件版本检查的默认匹配类型）
                        BaselineRule tempRule = new BaselineRule();
                        tempRule.setRuleId(rule.getRuleId());
                        tempRule.setMatchType("VERSION_RANGE");
                        tempRule.setMatchParam(rule.getMatchParam());
                        ruleToUse = tempRule;
                        matchType = "VERSION_RANGE";
                    }
                    
                    if (!RuleMatcher.matches(ruleToUse, actualVersion)) {
                        Map<String, Object> v = violation(rule, "version", getExpectedValue(rule), actualVersion, "组件版本不满足基线", matchedComponentName);
                        log.debug("Component violation created: ruleId={}, componentName={}, actualVersion={}, matchType={}", 
                                rule.getRuleId(), matchedComponentName, actualVersion, matchType);
                        violations.add(v);
                    }
                }
            }
            if (rule.getCheckType() != null && rule.getCheckType().equalsIgnoreCase("config")) {
                // 配置项检查：根据 matchType 进行匹配
                // 支持两种类型的配置规则：
                // 1. 通用配置（componentName="common"）：直接检查
                // 2. 组件配置（componentName=具体组件名）：需要先检查组件是否存在
                if (rule.getComponentName() != null && !rule.getComponentName().isBlank()) {
                    String componentName = rule.getComponentName();
                    
                    // 如果是通用配置，直接检查
                    if ("common".equalsIgnoreCase(componentName)) {
                        log.debug("Checking common config rule {}: {}", rule.getRuleId(), rule.getConfigKey());
                    } else {
                        // 如果是组件配置，需要先检查组件是否存在
                        Optional<Map<String, String>> componentMatch = dependencies.stream()
                                .filter(d -> componentName.equalsIgnoreCase(d.get("artifactId")))
                                .findFirst();
                        
                        if (!componentMatch.isPresent()) {
                            // 组件不存在，跳过该规则
                            log.debug("Skipping config rule {} - component {} not found in dependencies", 
                                    rule.getRuleId(), componentName);
                            continue;
                        }
                        log.debug("Checking config rule {} for component {}: {}", 
                                rule.getRuleId(), componentName, rule.getConfigKey());
                    }
                }
                
                // 检查配置项
                String actual = resolveConfigValue(localConfigs, rule.getConfigKey());
                if (actual == null) {
                    // 配置项不存在，视为违规
                    violations.add(violation(rule, rule.getConfigKey(), getExpectedValue(rule), null, "配置项不存在"));
                    continue;
                }
                
                // 如果 matchType 为空，默认使用 EQUALS
                String matchType = rule.getMatchType();
                if (matchType == null || matchType.isBlank()) {
                    matchType = "EQUALS";
                }
                
                // 如果 matchParam 为空，无法进行匹配
                if (rule.getMatchParam() == null || rule.getMatchParam().isBlank()) {
                    log.warn("Config rule {} has empty matchParam, cannot check config value", rule.getRuleId());
                    continue;
                }
                
                if (!RuleMatcher.matches(rule, actual)) {
                    violations.add(violation(rule, rule.getConfigKey(), getExpectedValue(rule), actual, "配置不满足基线"));
                }
            }
        }

        // 8) 综合违规项得出整体风险等级
        String riskLevel = summarizeRisk(violations);

        // 9) 入库
        String resultId = persistDetectionResults(projectId, auditId, riskLevel, detectedComponents, violations);

        // 10) 组装返回结构（统一格式：将单体项目视为只有一个模块的多模块项目）
        Map<String, Object> resp = new HashMap<>();
        resp.put("auditId", auditId);
        resp.put("projectType", "single");
        resp.put("overallRiskLevel", riskLevel);
        resp.put("overallAction", actionForRisk(riskLevel));
        resp.put("moduleCount", 1);
        resp.put("totalComponents", detectedComponents.size());
        resp.put("totalViolations", violations.size());
        
        // 构建单个模块结果
        Map<String, Object> moduleResult = new HashMap<>();
        moduleResult.put("moduleName", "root"); // 单体项目使用 "root" 作为模块名
        moduleResult.put("modulePath", workDir.toString());
        moduleResult.put("riskLevel", riskLevel);
        moduleResult.put("action", actionForRisk(riskLevel));
        moduleResult.put("componentCount", detectedComponents.size());
        moduleResult.put("violationCount", violations.size());
        moduleResult.put("components", detectedComponents);
        moduleResult.put("violations", violations);
        
        resp.put("moduleResults", List.of(moduleResult));
        return resp;
    }

    /**
     * 检测多模块项目
     */
    private Map<String, Object> detectMultiModule(Path workDir, String auditId, String projectId, String requestedProfile) throws Exception {
        // 1) 获取所有模块路径
        List<ModuleInfo> modules = getModulePaths(workDir);
        log.info("Found {} modules in multi-module project", modules.size());

        // 2) 加载基线规则
        List<BaselineRule> allRules = baselineRuleMapper.selectList(null);

        // 3) 并行检测各模块
        List<Map<String, Object>> moduleResults = new ArrayList<>();
        List<Map<String, Object>> allViolations = new ArrayList<>();
        List<Map<String, Object>> allDetectedComponents = new ArrayList<>();

        final String profileSnapshot = requestedProfile;
        List<CompletableFuture<Map<String, Object>>> futures = modules.stream()
                .map(module -> CompletableFuture.supplyAsync(() -> {
                    log.debug("Processing module: {} at path: {}", module.getName(), module.getPath());
                    try {
                        return detectModule(module, allRules, workDir, profileSnapshot);
                    } catch (Exception ex) {
                        log.error("Module detection failed: {} at path {}", module.getName(), module.getPath(), ex);
                        // 返回空结果，避免中断其他模块
                        Map<String, Object> emptyResult = new HashMap<>();
                        emptyResult.put("moduleName", module.getName());
                        emptyResult.put("modulePath", module.getPath());
                        emptyResult.put("components", Collections.emptyList());
                        emptyResult.put("violations", Collections.emptyList());
                        return emptyResult;
                    }
                }, executor))
                .collect(Collectors.toList());

        // 等待所有任务完成
        for (CompletableFuture<Map<String, Object>> future : futures) {
            Map<String, Object> moduleResult = future.join();
            moduleResults.add(moduleResult);

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> moduleViolations = (List<Map<String, Object>>) moduleResult.get("violations");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> moduleComponents = (List<Map<String, Object>>) moduleResult.get("components");

            if (moduleViolations != null) allViolations.addAll(moduleViolations);
            if (moduleComponents != null) allDetectedComponents.addAll(moduleComponents);
        }

        // 4) 综合整体风险等级
        String overallRiskLevel = summarizeRisk(allViolations);

        // 5) 入库（汇总所有模块的结果）
        String resultId = persistDetectionResults(projectId, auditId, overallRiskLevel, allDetectedComponents, allViolations);

        // 6) 组装返回结构（按模块组织）
        Map<String, Object> resp = new HashMap<>();
        resp.put("auditId", auditId);
        resp.put("projectType", "multi-module");
        resp.put("moduleCount", modules.size());
        resp.put("moduleResults", moduleResults);
        resp.put("overallRiskLevel", overallRiskLevel);
        resp.put("overallAction", actionForRisk(overallRiskLevel));
        resp.put("totalViolations", allViolations.size());
        resp.put("totalComponents", allDetectedComponents.size());

        return resp;
    }

  

    /**
     * 检测单个模块
     */
    private Map<String, Object> detectModule(ModuleInfo module, List<BaselineRule> allRules, Path rootDir, String requestedProfile) throws Exception {
        List<Map<String, String>> dependencies = parsePomDependencies(module.getPomFile());
        
        // 3) 解析模块的本地配置文件（YAML 和 Properties），从模块目录开始
        ConfigContext configContext = parseLocalConfigs(module.getPath().toFile(), requestedProfile);
        Map<String, Object> localConfigs = configContext.getConfigs();
        String effectiveProfile = configContext.getActiveProfile();
        
        // 3.1) 检测是否使用了配置中心，如果使用了则连接到待检测项目的配置中心获取远程配置并合并（远程优先）
        // 注意：这里连接的是待检测项目的配置中心，而不是检测项目自身的配置中心
        String configCenterType = detectConfigCenter(dependencies);
        if (configCenterType != null) {
            log.info("Module {} detected config center: {} in target project, fetching remote configurations from target project's config center", 
                    module.getName(), configCenterType);
            Map<String, Object> remoteConfigs = fetchRemoteConfig(configCenterType, localConfigs, effectiveProfile);
            // 合并配置：远程配置优先，本地配置作为补充
            localConfigs = mergeConfigs(remoteConfigs, localConfigs);
            log.info("Module {} merged {} remote config items from target project's config center with local configs, total: {}", 
                    module.getName(), remoteConfigs.size(), localConfigs.size());
        }

        // 4) 筛选规则：
        //    - 组件类型规则：只保留模块中实际使用的组件对应的规则
        //    - 配置类型规则：保留通用配置（componentName="common"）和模块使用的组件配置
        Set<String> moduleComponents = dependencies.stream()
                .map(d -> d.get("artifactId"))
                .filter(Objects::nonNull)
                .map(String::toLowerCase)
                .collect(Collectors.toSet());
        
        List<BaselineRule> filteredRules = allRules.stream()
                .filter(rule -> {
                    if (rule.getComponentName() == null || rule.getComponentName().isBlank()) {
                        return false;
                    }
                    String componentNameLower = rule.getComponentName().toLowerCase();
                    
                    // 如果是配置类型规则，需要包含通用配置（componentName="common"）
                    if ("config".equalsIgnoreCase(rule.getCheckType())) {
                        // 通用配置或模块使用的组件配置
                        return "common".equalsIgnoreCase(componentNameLower) 
                                || moduleComponents.contains(componentNameLower);
                    } else {
                        // 组件类型规则：只保留模块使用的组件
                        return moduleComponents.contains(componentNameLower);
                    }
                })
                .collect(Collectors.toList());

        // 5) 记录解析到的组件
        List<Map<String, Object>> detectedComponents = new ArrayList<>();
        for (Map<String, String> dep : dependencies) {
            detectedComponents.add(Map.of(
                    "name", dep.get("artifactId"),
                    "version", dep.get("version"),
                    "source", "Maven POM",
                    "module", module.getName()
            ));
        }

        // 6) 逐条规则比对
        List<Map<String, Object>> violations = new ArrayList<>();
        for (BaselineRule rule : filteredRules) {
            if (rule.getCheckType() != null && rule.getCheckType().equalsIgnoreCase("component")) {
                // 组件版本检查：使用 VERSION_RANGE 匹配类型
                Optional<Map<String, String>> match = dependencies.stream()
                        .filter(d -> rule.getComponentName() != null && rule.getComponentName().equalsIgnoreCase(d.get("artifactId")))
                        .findFirst();
                if (match.isPresent()) {
                    String actualVersion = match.get().get("version");
                    String matchedComponentName = match.get().get("artifactId"); // 从匹配的依赖中获取组件名称
                    
                    if (actualVersion == null) {
                        Map<String, Object> v = violation(rule, "version", getExpectedValue(rule), null, "组件版本为空", matchedComponentName);
                        v.put("module", module.getName());
                        violations.add(v);
                        continue;
                    }
                    
                    // 如果 matchParam 为空，无法进行版本检查
                    if (rule.getMatchParam() == null || rule.getMatchParam().isBlank()) {
                        log.warn("Module {}: Component rule {} has empty matchParam, cannot check version", module.getName(), rule.getRuleId());
                        continue;
                    }
                    
                    // 严格按照数据库中的 matchType 进行匹配
                    // 如果 matchType 为空，需要创建临时规则对象，设置默认的 VERSION_RANGE（因为 RuleMatcher 默认使用 EQUALS）
                    BaselineRule ruleToUse = rule;
                    String matchType = rule.getMatchType();
                    if (matchType == null || matchType.isBlank()) {
                        // matchType 为空时，默认使用 VERSION_RANGE（组件版本检查的默认匹配类型）
                        BaselineRule tempRule = new BaselineRule();
                        tempRule.setRuleId(rule.getRuleId());
                        tempRule.setMatchType("VERSION_RANGE");
                        tempRule.setMatchParam(rule.getMatchParam());
                        ruleToUse = tempRule;
                        matchType = "VERSION_RANGE";
                    }
                    
                    if (!RuleMatcher.matches(ruleToUse, actualVersion)) {
                        Map<String, Object> v = violation(rule, "version", getExpectedValue(rule), actualVersion, "组件版本不满足基线", matchedComponentName);
                        v.put("module", module.getName());
                        log.debug("Module {}: Component violation created: ruleId={}, componentName={}, actualVersion={}, matchType={}", 
                                module.getName(), rule.getRuleId(), matchedComponentName, actualVersion, matchType);
                        violations.add(v);
                    }
                }
            }
            if (rule.getCheckType() != null && rule.getCheckType().equalsIgnoreCase("config")) {
                // 配置项检查：根据 matchType 进行匹配
                // 支持两种类型的配置规则：
                // 1. 通用配置（componentName="common"）：直接检查
                // 2. 组件配置（componentName=具体组件名）：需要先检查组件是否存在
                if (rule.getComponentName() != null && !rule.getComponentName().isBlank()) {
                    String componentName = rule.getComponentName();
                    
                    // 如果是通用配置，直接检查
                    if ("common".equalsIgnoreCase(componentName)) {
                        log.debug("Module {}: Checking common config rule {}: {}", 
                                module.getName(), rule.getRuleId(), rule.getConfigKey());
                    } else {
                        // 如果是组件配置，需要先检查组件是否存在
                        Optional<Map<String, String>> componentMatch = dependencies.stream()
                                .filter(d -> componentName.equalsIgnoreCase(d.get("artifactId")))
                                .findFirst();
                        
                        if (!componentMatch.isPresent()) {
                            // 组件不存在，跳过该规则
                            log.debug("Module {}: Skipping config rule {} - component {} not found in dependencies", 
                                    module.getName(), rule.getRuleId(), componentName);
                            continue;
                        }
                        log.debug("Module {}: Checking config rule {} for component {}: {}", 
                                module.getName(), rule.getRuleId(), componentName, rule.getConfigKey());
                    }
                }
                
                // 检查配置项
                String actual = resolveConfigValue(localConfigs, rule.getConfigKey());
                if (actual == null) {
                    // 配置项不存在，视为违规
                    Map<String, Object> v = violation(rule, rule.getConfigKey(), getExpectedValue(rule), null, "配置项不存在");
                    v.put("module", module.getName());
                    violations.add(v);
                    continue;
                }
                
                // 如果 matchType 为空，默认使用 EQUALS
                String matchType = rule.getMatchType();
                if (matchType == null || matchType.isBlank()) {
                    matchType = "EQUALS";
                }
                
                // 如果 matchParam 为空，无法进行匹配
                if (rule.getMatchParam() == null || rule.getMatchParam().isBlank()) {
                    log.warn("Module {}: Config rule {} has empty matchParam, cannot check config value", module.getName(), rule.getRuleId());
                    continue;
                }
                
                if (!RuleMatcher.matches(rule, actual)) {
                    Map<String, Object> v = violation(rule, rule.getConfigKey(), getExpectedValue(rule), actual, "配置不满足基线");
                    v.put("module", module.getName());
                    violations.add(v);
                }
            }
        }

        // 7) 计算模块风险等级
        String moduleRiskLevel = summarizeRisk(violations);

        // 8) 组装模块结果
        Map<String, Object> moduleResult = new HashMap<>();
        moduleResult.put("moduleName", module.getName());
        moduleResult.put("modulePath", module.getPath().toString().replace(File.separator, "/"));
        moduleResult.put("components", detectedComponents);
        moduleResult.put("violations", violations);
        moduleResult.put("riskLevel", moduleRiskLevel);
        moduleResult.put("action", actionForRisk(moduleRiskLevel));
        moduleResult.put("componentCount", detectedComponents.size());
        moduleResult.put("violationCount", violations.size());

        return moduleResult;
    }

    /**
     * 判断是否是多模块项目（检查是否有 <modules> 标签）
     */
    private boolean isMultiModuleProject(File rootPom) throws Exception {
        if (!rootPom.exists()) return false;
        MavenXpp3Reader reader = new MavenXpp3Reader();
        Model model = reader.read(new FileReader(rootPom));
        List<String> modules = model.getModules();
        return modules != null && !modules.isEmpty();
    }

    /**
     * 获取所有模块路径（使用 Maven Model API）
     */
    private List<ModuleInfo> getModulePaths(Path workDir) throws Exception {
        List<ModuleInfo> modules = new ArrayList<>();
        
        // 解析根 pom.xml 获取模块列表
        File rootPom = workDir.resolve("pom.xml").toFile();
        MavenXpp3Reader reader = new MavenXpp3Reader();
        Model model = reader.read(new FileReader(rootPom));
        
        List<String> moduleNames = model.getModules();
        if (moduleNames != null && !moduleNames.isEmpty()) {
            for (String moduleName : moduleNames) {
                moduleName = moduleName.trim();
                if (!moduleName.isEmpty()) {
                    Path modulePath = workDir.resolve(moduleName);
                    File modulePom = modulePath.resolve("pom.xml").toFile();
                    
                    if (modulePom.exists()) {
                        modules.add(new ModuleInfo(moduleName, modulePath, modulePom));
                        log.debug("Found module: {} at {}", moduleName, modulePath);
                    } else {
                        log.warn("Module {} declared but pom.xml not found at {}", moduleName, modulePom);
                    }
                }
            }
        }
        
        return modules;
    }

    /**
     * 持久化检测结果到数据库
     * 
     * 使用雪花算法生成主键ID（IdWorker.getIdStr()）
     */
    private String persistDetectionResults(String projectId, String auditId, String riskLevel,
                                          List<Map<String, Object>> detectedComponents,
                                          List<Map<String, Object>> violations) {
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
     * 准备仓库目录（支持指定分支）
     * @param gitPath 远程 Git 地址或本地目录
     * @param branch  目标分支名（为空则默认 main）
     * @return RepoPathInfo 包含路径和是否为临时目录的标识
     */
    private RepoPathInfo prepareRepo(String gitPath, String branch) throws Exception {
        File path = new File(gitPath);
        // 判断是否为本地已存在的目录
        if (path.exists() && path.isDirectory()) {
            log.debug("Using local directory: {}", gitPath);
            return new RepoPathInfo(path.toPath(), false); // 本地路径，不需要删除
        }
        // 远程 Git 地址，需要克隆到临时目录
        // 使用配置的临时目录路径（如果未配置则使用系统默认临时目录）
        Path tempBaseDir = Path.of(tempDirPath);
        // 确保临时目录存在
        if (!Files.exists(tempBaseDir)) {
            Files.createDirectories(tempBaseDir);
        }
        Path tmp = Files.createTempDirectory(tempBaseDir, "bds-git-");
        String targetBranch = (branch == null || branch.isBlank()) ? "main" : branch;
        log.info("Cloning remote repository {} branch {} to temporary directory: {} (base temp dir: {})", 
                gitPath, targetBranch, tmp, tempBaseDir);
        try {
            Git.cloneRepository()
                    .setURI(gitPath)
                    .setDirectory(tmp.toFile())
                    .setBranch(targetBranch)
                    .setCloneAllBranches(false)
                    .call()
                    .close();
        }catch (Exception e){
            throw new BusinessException(ErrorCode.GIT_PULL_FAILED);
        }
        return new RepoPathInfo(tmp, true); // 临时目录，需要删除
    }

    /**
     * 解析 pom.xml 获取依赖列表（重载方法，用于单体项目）
     */
    private List<Map<String, String>> parsePomDependencies(File pomFile) throws Exception {
        Path localRepoPath = Path.of(tempDirPath).resolve("local-m2");
        if (!Files.exists(localRepoPath)) {
            Files.createDirectories(localRepoPath);
        }
        List<Map<String, String>> deps = mavenModelService.resolveDependencies(pomFile, localRepoPath.toFile());
        return deps;
    }

    /**
     * 解析 pom.xml 获取依赖列表（使用 Maven Model API）
     * 输出字段：groupId / artifactId / version
     * 
     * 增强功能：
     * 1) 解析 properties 中的变量定义（优先使用子模块的，如果没有则使用父工程的）
     * 2) 处理版本变量替换（${xxx}）
     * 3) 处理继承自父 POM 的版本（通过 parent 标签）
     * 4) 支持从父工程的 properties 和 dependencyManagement 中解析版本
     * 
     * @param pomFile 当前模块的 pom.xml 文件
     * @param parentProperties 父工程的 properties（可以为 null）
     * @param parentDependencyManagement 父工程的 dependencyManagement（可以为 null）
     * @param parentVersion 父工程的版本（可以为 null）
     */
    private List<Map<String, String>> parsePomDependencies(File pomFile, 
                                                           Map<String, String> parentProperties,
                                                           Map<String, String> parentDependencyManagement,
                                                           String parentVersion) throws Exception {
        return parsePomDependencies(pomFile);
    }

    /**
     * 递归解析待检测项目中所有配置文件（YAML 和 Properties），并拍平成 key->value 的 Map
     * 例如：{ redis: { tls: { enabled: true } } } 拍平为 "redis.tls.enabled" -> true
     * 
     * 注意：此方法只解析待检测项目的配置文件，不会解析检测项目（baseline-bds）自身的配置
     * 
     * @param root 待检测项目的根目录（或模块目录）
     * @return 拍平后的配置键值对 Map
     */
    private ConfigContext parseLocalConfigs(File root, String requestedProfile) throws Exception {
        Map<String, Object> merged = new HashMap<>();
        
        log.debug("Parsing local configs from directory: {}", root.getAbsolutePath());
        
        Collection<File> yamlFiles = FileUtils.listFiles(root, new String[]{"yml", "yaml"}, true);
        Collection<File> propFiles = FileUtils.listFiles(root, new String[]{"properties"}, true);
        
        // 先解析通用配置（未带 profile 后缀）
        parseYamlFiles(filterCommonConfigFiles(yamlFiles), merged);
        parsePropertyFiles(filterCommonConfigFiles(propFiles), merged);
        
        // 根据请求或配置文件解析有效 profile
        String effectiveProfile = resolveEffectiveProfile(requestedProfile, merged);
        
        // 如果识别出了 profile，再解析 profile 对应的配置文件（覆盖通用配置）
        if (hasText(effectiveProfile)) {
            parseYamlFiles(filterProfileConfigFiles(yamlFiles, effectiveProfile), merged);
            parsePropertyFiles(filterProfileConfigFiles(propFiles, effectiveProfile), merged);
        }
        
        log.debug("Parsed {} config items from local configs (profile={})", merged.size(), 
                hasText(effectiveProfile) ? effectiveProfile : "default");
        return new ConfigContext(merged, effectiveProfile);
    }

    /**
     * 解析指定的 YAML 文件列表并合并
     */
    private void parseYamlFiles(Collection<File> files, Map<String, Object> target) {
        if (files == null || files.isEmpty()) {
            return;
        }
        Yaml yaml = new Yaml();
        for (File f : files) {
            try (FileInputStream in = new FileInputStream(f)) {
                Object obj = yaml.load(in);
                if (obj instanceof Map<?, ?> m) {
                    mergeMaps(target, (Map<?, ?>) m, "");
                    log.debug("Parsed YAML file: {}", f.getAbsolutePath());
                }
            } catch (Exception e) {
                log.warn("Skip yaml {} due to {}", f.getName(), e.getMessage());
            }
        }
    }

    /**
     * 解析指定的 Properties 文件列表并合并
     */
    private void parsePropertyFiles(Collection<File> files, Map<String, Object> target) {
        if (files == null || files.isEmpty()) {
            return;
        }
        for (File f : files) {
            try (FileInputStream in = new FileInputStream(f)) {
                Properties props = new Properties();
                props.load(in);
                for (String key : props.stringPropertyNames()) {
                    target.put(key, props.getProperty(key));
                }
                log.debug("Parsed Properties file: {}", f.getAbsolutePath());
            } catch (Exception e) {
                log.warn("Skip properties {} due to {}", f.getName(), e.getMessage());
            }
        }
    }

    /**
     * 过滤出通用配置文件（未带 profile 后缀）
     */
    private List<File> filterCommonConfigFiles(Collection<File> files) {
        if (files == null || files.isEmpty()) {
            return Collections.emptyList();
        }
        return files.stream()
                .filter(file -> !isProfileSpecificConfig(file.getName()))
                .collect(Collectors.toList());
    }

    /**
     * 过滤出与指定 profile 匹配的配置文件
     */
    private List<File> filterProfileConfigFiles(Collection<File> files, String profile) {
        if (files == null || files.isEmpty() || !hasText(profile)) {
            return Collections.emptyList();
        }
        String normalized = profile.trim().toLowerCase();
        return files.stream()
                .filter(file -> profileMatches(file.getName(), normalized))
                .collect(Collectors.toList());
    }

    private boolean profileMatches(String fileName, String targetProfileLower) {
        String extracted = extractProfileFromFileName(fileName);
        if (extracted != null) {
            return extracted.equalsIgnoreCase(targetProfileLower);
        }
        String lowerName = fileName.toLowerCase();
        return lowerName.contains("-" + targetProfileLower + ".");
    }

    private boolean isProfileSpecificConfig(String fileName) {
        return extractProfileFromFileName(fileName) != null;
    }

    private String extractProfileFromFileName(String fileName) {
        String lower = fileName.toLowerCase();
        if ((lower.startsWith("application-") || lower.startsWith("bootstrap-"))
                && (lower.endsWith(".yml") || lower.endsWith(".yaml") || lower.endsWith(".properties"))) {
            int dashIdx = lower.indexOf('-');
            int dotIdx = lower.lastIndexOf('.');
            if (dashIdx > -1 && dotIdx > dashIdx) {
                return lower.substring(dashIdx + 1, dotIdx);
            }
        }
        return null;
    }

    private String resolveEffectiveProfile(String requestedProfile, Map<String, Object> currentConfigs) {
        if (hasText(requestedProfile)) {
            return requestedProfile.trim();
        }
        String active = getConfigValueFromFlatMap(currentConfigs, "spring.profiles.active");
        if (!hasText(active)) {
            active = getConfigValueFromFlatMap(currentConfigs, "spring.profiles.default");
        }
        if (hasText(active)) {
            String[] segments = active.split(",");
            String candidate = segments.length > 0 ? segments[0].trim() : active.trim();
            return hasText(candidate) ? candidate : null;
        }
        return null;
    }

    private String buildDefaultNacosDataId(Map<String, Object> localConfigs, String profile) {
        String appName = getConfigValueFromFlatMap(localConfigs, "spring.application.name");
        String baseName = hasText(appName) ? appName : "application";
        if (hasText(profile)) {
            return baseName + "-" + profile.trim() + ".yml";
        }
        return baseName + ".yml";
    }

    /**
     * 将多层 Map 递归拍平为以点号拼接的扁平键
     * @param target 目标平铺 Map
     * @param src    原始嵌套 Map
     * @param prefix 递归时使用的前缀
     */
    private void mergeMaps(Map<String, Object> target, Map<?, ?> src, String prefix) {
        for (Map.Entry<?, ?> e : src.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(e.getKey()) : prefix + "." + e.getKey();
            Object val = e.getValue();
            if (val instanceof Map<?, ?> m) {
                mergeMaps(target, (Map<?, ?>) m, key);
            } else {
                target.put(key, val);
            }
        }
    }

    /**
     * 在拍平后的配置 Map 中读取指定 key 的值
     */
    private String resolveConfigValue(Map<String, Object> flatMap, String key) {
        if (flatMap == null || key == null) return null;
        return flatMap.containsKey(key) ? String.valueOf(flatMap.get(key)) : null;
    }
    
    /**
     * 从规则中提取期望值（用于违规信息展示）
     * 根据 matchType 和 matchParam 提取可读的期望值描述
     */
    private String getExpectedValue(BaselineRule rule) {
        if (rule == null) {
            return "N/A";
        }
        
        String matchType = rule.getMatchType();
        String matchParam = rule.getMatchParam();
        
        // 如果 matchType 为空，根据 checkType 推断
        if (matchType == null || matchType.isBlank()) {
            if ("component".equalsIgnoreCase(rule.getCheckType())) {
                matchType = "VERSION_RANGE";
            } else {
                matchType = "EQUALS";
            }
        }
        
        if (matchParam == null || matchParam.isBlank()) {
            return "N/A";
        }
        
        try {
            switch (matchType.toUpperCase()) {
                case "EQUALS":
                    // 尝试解析 JSON，提取 expected 字段
                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        com.fasterxml.jackson.databind.JsonNode jsonNode = mapper.readTree(matchParam);
                        if (jsonNode.isObject() && jsonNode.has("expected")) {
                            return jsonNode.get("expected").asText();
                        }
                    } catch (Exception e) {
                        // 不是 JSON，直接返回
                    }
                    return matchParam;
                case "REGEX":
                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        com.fasterxml.jackson.databind.JsonNode jsonNode = mapper.readTree(matchParam);
                        if (jsonNode.isObject() && jsonNode.has("pattern")) {
                            return "匹配正则: " + jsonNode.get("pattern").asText();
                        }
                    } catch (Exception e) {
                        // 不是 JSON，直接返回
                    }
                    return "匹配正则: " + matchParam;
                case "IN_LIST":
                    return "值在列表中: " + matchParam;
                case "RANGE":
                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        com.fasterxml.jackson.databind.JsonNode jsonNode = mapper.readTree(matchParam);
                        if (jsonNode.isObject()) {
                            StringBuilder sb = new StringBuilder();
                            if (jsonNode.has("min")) {
                                sb.append(jsonNode.get("min").asText());
                            } else {
                                sb.append("-∞");
                            }
                            sb.append(" ~ ");
                            if (jsonNode.has("max")) {
                                sb.append(jsonNode.get("max").asText());
                            } else {
                                sb.append("+∞");
                            }
                            return "数值范围: " + sb.toString();
                        }
                    } catch (Exception e) {
                        // 不是 JSON，直接返回
                    }
                    return "数值范围: " + matchParam;
                case "VERSION_RANGE":
                    // 尝试解析 JSON，提取 range 字段
                    try {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        com.fasterxml.jackson.databind.JsonNode jsonNode = mapper.readTree(matchParam);
                        if (jsonNode.isObject() && jsonNode.has("range")) {
                            return jsonNode.get("range").asText();
                        }
                    } catch (Exception e) {
                        // 不是 JSON，直接返回
                    }
                    return matchParam;
                default:
                    return matchParam;
            }
        } catch (Exception e) {
            log.warn("Error extracting expected value from rule {}: {}", rule.getRuleId(), e.getMessage());
            return matchParam;
        }
    }

    /**
     * 构造单条违规项的返回结构
     *
     * @param rule      命中的基线规则
     * @param key       配置键或校验键（component类型为"version"，config类型为configKey）
     * @param expected  期望值/版本范围
     * @param actual    实际值/版本
     * @param desc      违规描述
     * @param componentName 组件名称（可选，用于 component 类型，如果规则中没有则从匹配的依赖中获取）
     */
    private Map<String, Object> violation(BaselineRule rule, String key, String expected, String actual, String desc, String componentName) {
        Map<String, Object> v = new HashMap<>();
        v.put("ruleId", rule.getRuleId());
        v.put("expectedValue", expected);
        v.put("actualValue", actual);
        v.put("riskLevel", rule.getRuleLevel() == null ? "low" : rule.getRuleLevel().toLowerCase());
        v.put("violationDesc", desc);
        
        // 根据规则类型设置相应字段，方便前端展示
        if (rule.getCheckType() != null) {
            if ("component".equalsIgnoreCase(rule.getCheckType())) {
                // 组件类型：添加组件名称，让前端知道是哪个组件的问题
                // 优先使用传入的 componentName（从匹配的依赖中获取），其次使用规则中的 componentName
                String finalComponentName = (componentName != null && !componentName.isBlank()) 
                        ? componentName 
                        : (rule.getComponentName() != null && !rule.getComponentName().isBlank() 
                                ? rule.getComponentName() 
                                : null);
                
                if (finalComponentName != null && !finalComponentName.isBlank()) {
                    v.put("componentName", finalComponentName);
                    log.debug("Added componentName to violation: ruleId={}, componentName={}", rule.getRuleId(), finalComponentName);
                } else {
                    log.warn("Component rule {} has no componentName available", rule.getRuleId());
                }
                // configKey 优先使用数据库中规则的实际 configKey，如果为空则使用传入的 key（通常是 "version"）
                String finalConfigKey = (rule.getConfigKey() != null && !rule.getConfigKey().isBlank()) 
                        ? rule.getConfigKey() 
                        : key;
                v.put("configKey", finalComponentName);
            } else if ("config".equalsIgnoreCase(rule.getCheckType())) {
                // 配置类型：设置配置键，让前端知道是哪个配置项的问题
                // key 参数就是 rule.getConfigKey()
                v.put("configKey", key);
            } else {
                // 未知类型，使用传入的 key
                v.put("configKey", key);
            }
        } else {
            // checkType 为空，使用传入的 key
            v.put("configKey", key);
        }
        
        return v;
    }
    
    /**
     * 构造单条违规项的返回结构（重载方法，兼容旧代码）
     */
    private Map<String, Object> violation(BaselineRule rule, String key, String expected, String actual, String desc) {
        return violation(rule, key, expected, actual, desc, null);
    }

    /**
     * 根据所有违规项的风险级别，计算整体风险（high > medium > low > none）
     */
    private String summarizeRisk(List<Map<String, Object>> violations) {
        Set<String> levels = violations.stream().map(v -> String.valueOf(v.get("riskLevel"))).collect(Collectors.toSet());
        if (levels.contains("high")) return "high";
        if (levels.contains("medium")) return "medium";
        if (levels.contains("low")) return "low";
        return "none";
    }

    /**
     * 根据整体风险给出建议动作
     *  - high: 阻断构建/发布
     *  - medium: 告警并要求审批
     *  - low: 仅告警
     *  - none: 通过
     */
    private String actionForRisk(String risk) {
        return switch (risk) {
            case "high" -> "BLOCK_BUILD";
            case "medium" -> "WARN_AND_REQUIRE_APPROVAL";
            case "low" -> "WARN";
            default -> "PASS";
        };
    }

    /**
     * 检测项目是否使用了配置中心（Nacos 或 Apollo）
     * 通过检查依赖列表中是否包含配置中心相关依赖
     * 
     * @param dependencies 项目依赖列表
     * @return 配置中心类型："nacos"、"apollo" 或 null
     */
    private String detectConfigCenter(List<Map<String, String>> dependencies) {
        if (dependencies == null || dependencies.isEmpty()) {
            return null;
        }

        for (Map<String, String> dep : dependencies) {
            String artifactId = dep.get("artifactId");
            if (artifactId != null) {
                String lowerArtifactId = artifactId.toLowerCase();
                // 检查是否包含 Nacos Config 或 Discovery 相关依赖
                if (lowerArtifactId.contains("nacos-config") || 
                    lowerArtifactId.contains("nacos-discovery") ||
                    lowerArtifactId.contains("spring-cloud-alibaba-nacos-config") ||
                    lowerArtifactId.contains("spring-cloud-alibaba-nacos-discovery")) {
                    log.debug("Detected Nacos config center dependency: {}", artifactId);
                    return "nacos";
                }
                // 检查是否包含 Apollo 相关依赖
                if (lowerArtifactId.contains("apollo-client") || 
                    lowerArtifactId.contains("apollo-config")) {
                    log.debug("Detected Apollo config center dependency: {}", artifactId);
                    return "apollo";
                }
            }
        }

        return null;
    }

    /**
     * 从配置中心获取远程配置内容
     * 
     * @param configCenterType 配置中心类型（"nacos" 或 "apollo"）
     * @param localConfigs 本地配置文件（用于解析配置中心连接信息）
     * @return 从配置中心获取的配置内容（拍平后的键值对）
     */
    private Map<String, Object> fetchRemoteConfig(String configCenterType, Map<String, Object> localConfigs, String profile) {
        if (configCenterType == null || localConfigs == null) {
            return new HashMap<>();
        }

        Map<String, Object> remoteConfigs = new HashMap<>();

        try {
            if ("nacos".equalsIgnoreCase(configCenterType)) {
                remoteConfigs = fetchFromNacos(localConfigs, profile);
            } else if ("apollo".equalsIgnoreCase(configCenterType)) {
                remoteConfigs = fetchFromApollo(localConfigs, profile);
            }
        } catch (Exception e) {
            log.warn("Failed to fetch config from {}: {}", configCenterType, e.getMessage(), e);
        }

        return remoteConfigs;
    }

    /**
     * 从待检测项目的 Nacos 配置中心获取配置
     * 
     * 注意：此方法连接到待检测项目配置的 Nacos 服务器，而不是检测项目自身的配置中心
     * 连接信息从待检测项目的配置文件中读取（localConfigs）
     * 
     * @param localConfigs 待检测项目的本地配置文件（已拍平），用于读取 Nacos 连接信息
     * @return 从 Nacos 获取的配置内容（拍平后的键值对）
     */
    private Map<String, Object> fetchFromNacos(Map<String, Object> localConfigs, String profile) throws Exception {
        Map<String, Object> remoteConfigs = new HashMap<>();

        // 从待检测项目的配置文件中解析 Nacos 连接配置
        String serverAddr = getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.server-addr");
        String namespace = getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.namespace");
        String group = getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.group");
        String dataId = getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.data-id");
        
        // 如果 data-id 不存在，尝试从应用名称构造
        if (!hasText(dataId)) {
            dataId = buildDefaultNacosDataId(localConfigs, profile);
        } else if (hasText(profile) && dataId.contains("{profile}")) {
            dataId = dataId.replace("{profile}", profile.trim());
        }

        // 如果 server-addr 不存在，无法连接
        if (!hasText(serverAddr)) {
            log.warn("Nacos server-addr not found in configuration, skip fetching remote config");
            return remoteConfigs;
        }

        // 默认值
        if (!hasText(namespace)) {
            namespace = ""; // 默认 namespace（public）
        }
        if (!hasText(group)) {
            group = "DEFAULT_GROUP"; // 默认 group
        }

        log.info("Fetching config from Nacos: server={}, namespace={}, group={}, dataId={}", 
                serverAddr, namespace, group, dataId);

        try {
            Properties properties = new Properties();
            properties.put("serverAddr", serverAddr);
            if (hasText(namespace)) {
                properties.put("namespace", namespace);
            }

            ConfigService configService = NacosFactory.createConfigService(properties);
            
            // 获取配置内容
            String configContent = configService.getConfig(dataId, group, 5000);
            
            if (configContent != null && !configContent.isBlank()) {
                // 解析 YAML 格式的配置内容
                Yaml yaml = new Yaml();
                Object configObj = yaml.load(configContent);
                if (configObj instanceof Map<?, ?>) {
                    flattenConfigMap(remoteConfigs, (Map<?, ?>) configObj, "");
                    log.info("Successfully fetched {} config items from Nacos", remoteConfigs.size());
                }
            } else {
                log.warn("No config content found in Nacos for dataId={}, group={}", dataId, group);
            }
        } catch (NacosException e) {
            // 连接失败时，记录警告日志但不抛出异常，返回空配置，让检测流程继续使用本地配置
            log.warn("Failed to connect to Nacos (server={}, namespace={}): {}. Will use local config only.", 
                    serverAddr, namespace, e.getMessage());
            return remoteConfigs;
        } catch (Exception e) {
            // 其他异常也捕获，避免中断检测流程
            log.warn("Unexpected error while fetching config from Nacos: {}. Will use local config only.", 
                    e.getMessage());
            return remoteConfigs;
        }

        return remoteConfigs;
    }

    /**
     * 从待检测项目的 Apollo 配置中心获取配置
     * 
     * 注意：此方法连接到待检测项目配置的 Apollo 服务器，而不是检测项目自身的配置中心
     * 连接信息从待检测项目的配置文件中读取（localConfigs）
     * 
     * @param localConfigs 待检测项目的本地配置文件（已拍平），用于读取 Apollo 连接信息
     * @return 从 Apollo 获取的配置内容（拍平后的键值对）
     */
    private Map<String, Object> fetchFromApollo(Map<String, Object> localConfigs, String profile) throws Exception {
        Map<String, Object> remoteConfigs = new HashMap<>();

        // 从待检测项目的配置文件中解析 Apollo 连接配置
        String appId = getConfigValueFromFlatMap(localConfigs, "app.id");
        String metaServer = getConfigValueFromFlatMap(localConfigs, "apollo.meta");
        String cluster = getConfigValueFromFlatMap(localConfigs, "apollo.cluster");
        String namespace = getConfigValueFromFlatMap(localConfigs, "apollo.namespace");

        // 如果 app.id 不存在，尝试从应用名称获取
        if (!hasText(appId)) {
            appId = getConfigValueFromFlatMap(localConfigs, "spring.application.name");
        }

        // 如果 app.id 或 meta server 不存在，无法连接
        if (!hasText(appId)) {
            log.warn("Apollo app.id not found in configuration, skip fetching remote config");
            return remoteConfigs;
        }

        if (!hasText(metaServer)) {
            log.warn("Apollo meta server not found in configuration, skip fetching remote config");
            return remoteConfigs;
        }

        // 默认值
        if (!hasText(cluster)) {
            cluster = ConfigConsts.CLUSTER_NAME_DEFAULT; // 默认 cluster
        }
        if (!hasText(namespace)) {
            namespace = ConfigConsts.NAMESPACE_APPLICATION; // 默认 namespace
        }
        if (hasText(profile) && ConfigConsts.NAMESPACE_APPLICATION.equalsIgnoreCase(namespace)) {
            namespace = ConfigConsts.NAMESPACE_APPLICATION + "-" + profile.trim();
        }

        log.info("Fetching config from Apollo: appId={}, meta={}, cluster={}, namespace={}", 
                appId, metaServer, cluster, namespace);

        try {
            // 设置 Apollo 系统属性
            System.setProperty("app.id", appId);
            System.setProperty("apollo.meta", metaServer);
            if (hasText(cluster)) {
                System.setProperty("apollo.cluster", cluster);
            }

            // 获取配置
            Config config = com.ctrip.framework.apollo.ConfigService.getConfig(namespace);

            // 获取所有配置项
            Set<String> propertyNames = config.getPropertyNames();
            for (String key : propertyNames) {
                String value = config.getProperty(key, "");
                remoteConfigs.put(key, value);
            }

            log.info("Successfully fetched {} config items from Apollo", remoteConfigs.size());
        } catch (Exception e) {
            // 连接失败时，记录警告日志但不抛出异常，返回空配置，让检测流程继续使用本地配置
            log.warn("Failed to connect to Apollo (appId={}, meta={}): {}. Will use local config only.", 
                    appId, metaServer, e.getMessage());
            return remoteConfigs;
        }

        return remoteConfigs;
    }

    /**
     * 合并配置：远程配置优先，本地配置作为补充
     * 
     * @param remoteConfigs 远程配置（优先）
     * @param localConfigs 本地配置（补充）
     * @return 合并后的配置
     */
    private Map<String, Object> mergeConfigs(Map<String, Object> remoteConfigs, Map<String, Object> localConfigs) {
        Map<String, Object> merged = new HashMap<>(localConfigs); // 先放入本地配置
        merged.putAll(remoteConfigs); // 远程配置覆盖本地配置（优先）
        return merged;
    }

    /**
     * 从拍平的配置 Map 中获取指定 key 的值（用于配置中心连接信息解析）
     */
    private String getConfigValueFromFlatMap(Map<String, Object> flatMap, String key) {
        if (flatMap == null || key == null) {
            return null;
        }
        Object value = flatMap.get(key);
        return value != null ? String.valueOf(value) : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    /**
     * 将多层 Map 递归拍平为以点号拼接的扁平键（用于解析配置中心的配置内容）
     */
    private void flattenConfigMap(Map<String, Object> target, Map<?, ?> src, String prefix) {
        for (Map.Entry<?, ?> entry : src.entrySet()) {
            String key = prefix.isEmpty() ? String.valueOf(entry.getKey()) : prefix + "." + entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Map<?, ?>) {
                flattenConfigMap(target, (Map<?, ?>) value, key);
            } else {
                target.put(key, value);
            }
        }
    }

    private static class ConfigContext {
        private final Map<String, Object> configs;
        private final String activeProfile;

        ConfigContext(Map<String, Object> configs, String activeProfile) {
            this.configs = configs;
            this.activeProfile = activeProfile;
        }

        Map<String, Object> getConfigs() {
            return configs;
        }

        String getActiveProfile() {
            return activeProfile;
        }
    }

   
    /**
     * 将 Map 格式的检测结果转换为 DetectResponse DTO（统一格式）
     * 
     * @param resultMap 检测结果 Map（来自 detectSingleModule 或 detectMultiModule）
     * @return DetectResponse DTO
     */
    @SuppressWarnings("unchecked")
    private DetectResponse convertToDetectResponse(Map<String, Object> resultMap) {
        DetectResponse response = new DetectResponse();
        
        // 基本信息
        response.setAuditId((String) resultMap.get("auditId"));
        response.setProjectType((String) resultMap.get("projectType"));
        response.setOverallRiskLevel((String) resultMap.get("overallRiskLevel"));
        response.setOverallAction((String) resultMap.get("overallAction"));
        
        // 兼容旧格式（单体项目可能使用 riskLevel 和 action）
        if (response.getOverallRiskLevel() == null) {
            response.setOverallRiskLevel((String) resultMap.get("riskLevel"));
        }
        if (response.getOverallAction() == null) {
            response.setOverallAction((String) resultMap.get("action"));
        }
        
        // 统计信息
        Object moduleCountObj = resultMap.get("moduleCount");
        if (moduleCountObj != null) {
            response.setModuleCount(moduleCountObj instanceof Integer ? (Integer) moduleCountObj : Integer.valueOf(moduleCountObj.toString()));
        } else {
            response.setModuleCount(1); // 单体项目默认为1
        }
        
        Object totalComponentsObj = resultMap.get("totalComponents");
        if (totalComponentsObj != null) {
            response.setTotalComponents(totalComponentsObj instanceof Integer ? (Integer) totalComponentsObj : Integer.valueOf(totalComponentsObj.toString()));
        } else {
            // 单体项目：从 detectedComponents 计算
            List<Map<String, Object>> detectedComponents = (List<Map<String, Object>>) resultMap.get("detectedComponents");
            response.setTotalComponents(detectedComponents != null ? detectedComponents.size() : 0);
        }
        
        Object totalViolationsObj = resultMap.get("totalViolations");
        if (totalViolationsObj != null) {
            response.setTotalViolations(totalViolationsObj instanceof Integer ? (Integer) totalViolationsObj : Integer.valueOf(totalViolationsObj.toString()));
        } else {
            // 单体项目：从 violationResults 计算
            List<Map<String, Object>> violations = (List<Map<String, Object>>) resultMap.get("violationResults");
            response.setTotalViolations(violations != null ? violations.size() : 0);
        }
        
        // 模块结果列表
        List<Map<String, Object>> moduleResultsMap = (List<Map<String, Object>>) resultMap.get("moduleResults");
        if (moduleResultsMap != null) {
            List<DetectResponse.ModuleResult> moduleResults = new ArrayList<>();
            for (Map<String, Object> moduleMap : moduleResultsMap) {
                DetectResponse.ModuleResult moduleResult = new DetectResponse.ModuleResult();
                moduleResult.setModuleName((String) moduleMap.get("moduleName"));
                moduleResult.setModulePath((String) moduleMap.get("modulePath"));
                moduleResult.setRiskLevel((String) moduleMap.get("riskLevel"));
                moduleResult.setAction((String) moduleMap.get("action"));
                
                Object componentCountObj = moduleMap.get("componentCount");
                if (componentCountObj != null) {
                    moduleResult.setComponentCount(componentCountObj instanceof Integer ? (Integer) componentCountObj : Integer.valueOf(componentCountObj.toString()));
                }
                
                Object violationCountObj = moduleMap.get("violationCount");
                if (violationCountObj != null) {
                    moduleResult.setViolationCount(violationCountObj instanceof Integer ? (Integer) violationCountObj : Integer.valueOf(violationCountObj.toString()));
                }
                
                // 转换组件列表
                List<Map<String, Object>> componentsMap = (List<Map<String, Object>>) moduleMap.get("components");
                if (componentsMap == null) {
                    componentsMap = (List<Map<String, Object>>) moduleMap.get("detectedComponents");
                }
                if (componentsMap != null) {
                    List<DetectResponse.ComponentInfo> components = new ArrayList<>();
                    for (Map<String, Object> compMap : componentsMap) {
                        DetectResponse.ComponentInfo component = new DetectResponse.ComponentInfo();
                        component.setName((String) compMap.get("name"));
                        component.setVersion((String) compMap.get("version"));
                        component.setSource((String) compMap.get("source"));
                        component.setModule((String) compMap.get("module"));
                        components.add(component);
                    }
                    moduleResult.setComponents(components);
                }
                
                // 转换违规项列表
                List<Map<String, Object>> violationsMap = (List<Map<String, Object>>) moduleMap.get("violations");
                if (violationsMap == null) {
                    violationsMap = (List<Map<String, Object>>) moduleMap.get("violationResults");
                }
                if (violationsMap != null) {
                    List<DetectResponse.ViolationInfo> violations = new ArrayList<>();
                    for (Map<String, Object> violMap : violationsMap) {
                        DetectResponse.ViolationInfo violation = new DetectResponse.ViolationInfo();
                        violation.setRuleId((String) violMap.get("ruleId"));
                        violation.setConfigKey((String) violMap.get("configKey"));
                        violation.setExpectedValue((String) violMap.get("expectedValue"));
                        violation.setActualValue((String) violMap.get("actualValue"));
                        violation.setRiskLevel((String) violMap.get("riskLevel"));
                        violation.setViolationDesc((String) violMap.get("violationDesc"));
                        violation.setModule((String) violMap.get("module"));
                        violation.setComponentName((String) violMap.get("componentName"));
                        violations.add(violation);
                    }
                    moduleResult.setViolations(violations);
                }
                
                moduleResults.add(moduleResult);
            }
            response.setModuleResults(moduleResults);
        } else {
            // 单体项目：从 detectedComponents 和 violationResults 构建单个模块结果
            DetectResponse.ModuleResult moduleResult = new DetectResponse.ModuleResult();
            moduleResult.setModuleName("root");
            moduleResult.setRiskLevel(response.getOverallRiskLevel());
            moduleResult.setAction(response.getOverallAction());
            moduleResult.setComponentCount(response.getTotalComponents());
            moduleResult.setViolationCount(response.getTotalViolations());
            
            // 转换组件列表
            List<Map<String, Object>> detectedComponents = (List<Map<String, Object>>) resultMap.get("detectedComponents");
            if (detectedComponents != null) {
                List<DetectResponse.ComponentInfo> components = new ArrayList<>();
                for (Map<String, Object> compMap : detectedComponents) {
                    DetectResponse.ComponentInfo component = new DetectResponse.ComponentInfo();
                    component.setName((String) compMap.get("name"));
                    component.setVersion((String) compMap.get("version"));
                    component.setSource((String) compMap.get("source"));
                    components.add(component);
                }
                moduleResult.setComponents(components);
            }
            
            // 转换违规项列表
            List<Map<String, Object>> violations = (List<Map<String, Object>>) resultMap.get("violationResults");
            if (violations != null) {
                List<DetectResponse.ViolationInfo> violationInfos = new ArrayList<>();
                for (Map<String, Object> violMap : violations) {
                    DetectResponse.ViolationInfo violation = new DetectResponse.ViolationInfo();
                    violation.setRuleId((String) violMap.get("ruleId"));
                    violation.setConfigKey((String) violMap.get("configKey"));
                    violation.setExpectedValue((String) violMap.get("expectedValue"));
                    violation.setActualValue((String) violMap.get("actualValue"));
                    violation.setRiskLevel((String) violMap.get("riskLevel"));
                    violation.setViolationDesc((String) violMap.get("violationDesc"));
                    violation.setComponentName((String) violMap.get("componentName"));
                    violationInfos.add(violation);
                }
                moduleResult.setViolations(violationInfos);
            }
            
            response.setModuleResults(List.of(moduleResult));
        }
        
        return response;
    }
}
