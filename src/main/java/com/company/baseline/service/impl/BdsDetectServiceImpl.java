package com.company.baseline.service.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.company.baseline.Executors.BaselineThreadPool;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.entity.DetectedComponent;
import com.company.baseline.entity.DetectionResult;
import com.company.baseline.entity.ViolationDetail;
import com.company.baseline.mapper.BaselineRuleMapper;
import com.company.baseline.mapper.DetectedComponentMapper;
import com.company.baseline.mapper.DetectionResultMapper;
import com.company.baseline.mapper.ViolationDetailMapper;
import com.company.baseline.service.BdsDetectService;
import com.company.baseline.dto.DetectResponse;
import com.company.baseline.util.RuleMatcher;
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
     * 入参：gitPath 可以是远程 Git 地址，也可以是本地目录路径
     * 流程：
     *  - 准备仓库（本地目录则直接使用；远程地址则克隆到临时目录）
     *  - 解析 pom.xml 获取依赖列表（artifactId/version）
     *  - 解析全局 YAML 配置，拍平成 key->value 方便按 configKey 定位
     *  - 从 DB 加载基线规则，逐条与依赖/配置对比，收集违规项
     *  - 汇总整体风险等级并决定动作（阻断/告警/通过）
     *  - 将检测结果写入 detection_result/detected_component/violation_detail
     *  - 返回前端需要的检测摘要
     */
    @Override
    public DetectResponse detect(String gitPath, String branch) {
        String auditId = "audit-" + System.currentTimeMillis();
        String projectId = UUID.randomUUID().toString();
        Path workDir = null;
        boolean isTempDir = false; // 标记是否为临时目录，只有临时目录才需要删除
        try {
            // 1) 准备仓库目录（可能是克隆出来的临时目录，也可能是传入的本地路径）
            RepoPathInfo repoInfo = prepareRepo(gitPath, branch);
            workDir = repoInfo.path;
            isTempDir = repoInfo.isTemp;
            
            // 2) 判断是单体项目还是多模块项目
            File rootPom = workDir.resolve("pom.xml").toFile();
            boolean isMultiModule = isMultiModuleProject(rootPom);
            
            if (isMultiModule) {
                log.info("Detected multi-module project, processing each module separately");
                Map<String, Object> result = detectMultiModule(workDir, auditId, projectId);
                return convertToDetectResponse(result);
            } else {
                log.info("Detected single module project");
                Map<String, Object> result = detectSingleModule(workDir, auditId, projectId);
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
    private Map<String, Object> detectSingleModule(Path workDir, String auditId, String projectId) throws Exception {
        // 2) 解析 POM 依赖
        List<Map<String, String>> dependencies = parsePomDependencies(workDir.resolve("pom.xml").toFile());
        // 3) 解析本地配置文件（YAML 和 Properties），并拍平为点号分隔的键
        Map<String, Object> localConfigs = parseLocalConfigs(workDir.toFile());
        
        // 3.1) 检测是否使用了配置中心，如果使用了则连接到待检测项目的配置中心获取远程配置并合并（远程优先）
        // 注意：这里连接的是待检测项目的配置中心，而不是检测项目自身的配置中心
        String configCenterType = detectConfigCenter(dependencies);
        if (configCenterType != null) {
            log.info("Detected config center: {} in target project, fetching remote configurations from target project's config center", configCenterType);
            Map<String, Object> remoteConfigs = fetchRemoteConfig(configCenterType, localConfigs);
            // 合并配置：远程配置优先，本地配置作为补充
            localConfigs = mergeConfigs(remoteConfigs, localConfigs);
            log.info("Merged {} remote config items from target project's config center with local configs, total: {}", remoteConfigs.size(), localConfigs.size());
        }

        // 4) 加载基线规则
        List<BaselineRule> allRules = baselineRuleMapper.selectList(null);
        
        // 5) 筛选规则：只保留项目中实际使用的组件对应的规则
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
                    return projectComponents.contains(rule.getComponentName().toLowerCase());
                })
                .collect(Collectors.toList());
        
        log.debug("Loaded {} rules from DB, filtered to {} rules for project components", 
                allRules.size(), filteredRules.size());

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
                    
                    // 如果 matchType 为空，默认使用 VERSION_RANGE
                    String matchType = rule.getMatchType();
                    if (matchType == null || matchType.isBlank()) {
                        matchType = "VERSION_RANGE";
                    }
                    
                    // 如果 matchType 不是 VERSION_RANGE，需要临时创建一个规则用于版本匹配
                    BaselineRule versionRule = new BaselineRule();
                    versionRule.setRuleId(rule.getRuleId());
                    versionRule.setMatchType("VERSION_RANGE");
                    versionRule.setMatchParam(rule.getMatchParam());
                    
                    // 如果 matchParam 为空，无法进行版本检查
                    if (rule.getMatchParam() == null || rule.getMatchParam().isBlank()) {
                        log.warn("Component rule {} has empty matchParam, cannot check version", rule.getRuleId());
                        continue;
                    }
                    
                    if (!RuleMatcher.matches(versionRule, actualVersion)) {
                        Map<String, Object> v = violation(rule, "version", getExpectedValue(rule), actualVersion, "组件版本不满足基线", matchedComponentName);
                        log.debug("Component violation created: ruleId={}, componentName={}, actualVersion={}", 
                                rule.getRuleId(), matchedComponentName, actualVersion);
                        violations.add(v);
                    }
                }
            }
            if (rule.getCheckType() != null && rule.getCheckType().equalsIgnoreCase("config")) {
                // 配置项检查：根据 matchType 进行匹配
                // 如果配置项规则有关联的组件名称，需要先检查组件是否存在
                if (rule.getComponentName() != null && !rule.getComponentName().isBlank()) {
                    Optional<Map<String, String>> componentMatch = dependencies.stream()
                            .filter(d -> rule.getComponentName().equalsIgnoreCase(d.get("artifactId")))
                            .findFirst();
                    
                    if (!componentMatch.isPresent()) {
                        // 组件不存在，跳过该规则
                        log.debug("Skipping config rule {} - component {} not found in dependencies", 
                                rule.getRuleId(), rule.getComponentName());
                        continue;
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
    private Map<String, Object> detectMultiModule(Path workDir, String auditId, String projectId) throws Exception {
        // 1) 获取所有模块路径
        List<ModuleInfo> modules = getModulePaths(workDir);
        log.info("Found {} modules in multi-module project", modules.size());

        // 2) 加载基线规则
        List<BaselineRule> allRules = baselineRuleMapper.selectList(null);

        // 3) 并行检测各模块
        List<Map<String, Object>> moduleResults = new ArrayList<>();
        List<Map<String, Object>> allViolations = new ArrayList<>();
        List<Map<String, Object>> allDetectedComponents = new ArrayList<>();

        List<CompletableFuture<Map<String, Object>>> futures = modules.stream()
                .map(module -> CompletableFuture.supplyAsync(() -> {
                    log.debug("Processing module: {} at path: {}", module.name, module.path);
                    try {
                        return detectModule(module, allRules, workDir);
                    } catch (Exception ex) {
                        log.error("Module detection failed: {} at path {}", module.name, module.path, ex);
                        // 返回空结果，避免中断其他模块
                        Map<String, Object> emptyResult = new HashMap<>();
                        emptyResult.put("moduleName", module.name);
                        emptyResult.put("modulePath", module.path);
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
     * 模块信息封装类
     */
    private static class ModuleInfo {
        final String name;
        final Path path;
        final File pomFile;

        ModuleInfo(String name, Path path, File pomFile) {
            this.name = name;
            this.path = path;
            this.pomFile = pomFile;
        }
    }

    /**
     * 检测单个模块
     */
    private Map<String, Object> detectModule(ModuleInfo module, List<BaselineRule> allRules, Path rootDir) throws Exception {
        // 1) 解析父工程的 POM（如果存在）以获取 properties 和 dependencyManagement
        File parentPom = rootDir.resolve("pom.xml").toFile();
        Map<String, String> parentProperties = new HashMap<>();
        Map<String, String> parentDependencyManagement = new HashMap<>();
        String parentVersion = null;
        
        if (parentPom.exists() && !parentPom.equals(module.pomFile)) {
            try {
                MavenXpp3Reader reader = new MavenXpp3Reader();
                Model parentModel;
                try (FileReader fr = new FileReader(parentPom)) {
                    parentModel = reader.read(fr);
                }
                parentProperties = extractProperties(parentModel);
                parentDependencyManagement = extractDependencyManagement(parentModel, parentProperties);

                // 展开父工程 dependencyManagement 中 import 的 BOM
                try {
                    DependencyManagement parentDm = parentModel.getDependencyManagement();
                    if (parentDm != null && parentDm.getDependencies() != null) {
                        for (Dependency d : parentDm.getDependencies()) {
                            if ("pom".equalsIgnoreCase(d.getType()) && "import".equalsIgnoreCase(d.getScope())) {
                                String bomVersion = resolveVersionVariable(d.getVersion(), parentProperties);
                                BomData bom = loadBomFromLocalRepo(d.getGroupId(), d.getArtifactId(), bomVersion);
                                if (bom != null) {
                                    for (Map.Entry<String, String> e : bom.properties.entrySet()) {
                                        parentProperties.putIfAbsent(e.getKey(), e.getValue());
                                    }
                                    for (Map.Entry<String, String> e : bom.managedVersions.entrySet()) {
                                        parentDependencyManagement.putIfAbsent(e.getKey(), e.getValue());
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    log.debug("Skip loading parent BOM due to {}", e.getMessage());
                }

                Parent parent = parentModel.getParent();
                if (parent != null) {
                    parentVersion = parent.getVersion();
                }
                if (parentVersion == null) {
                    parentVersion = parentModel.getVersion();
                }
                log.debug("Loaded parent POM properties: {} entries, dependencyManagement: {} entries", 
                        parentProperties.size(), parentDependencyManagement.size());
            } catch (Exception e) {
                log.warn("Failed to parse parent POM: {}", parentPom, e);
            }
        }
        
        // 2) 解析模块的 POM 依赖（传入父工程的 properties 和 dependencyManagement）
        List<Map<String, String>> dependencies = parsePomDependencies(module.pomFile, parentProperties, parentDependencyManagement, parentVersion);
        
        // 3) 解析模块的本地配置文件（YAML 和 Properties），从模块目录开始
        Map<String, Object> localConfigs = parseLocalConfigs(module.path.toFile());
        
        // 3.1) 检测是否使用了配置中心，如果使用了则连接到待检测项目的配置中心获取远程配置并合并（远程优先）
        // 注意：这里连接的是待检测项目的配置中心，而不是检测项目自身的配置中心
        String configCenterType = detectConfigCenter(dependencies);
        if (configCenterType != null) {
            log.info("Module {} detected config center: {} in target project, fetching remote configurations from target project's config center", 
                    module.name, configCenterType);
            Map<String, Object> remoteConfigs = fetchRemoteConfig(configCenterType, localConfigs);
            // 合并配置：远程配置优先，本地配置作为补充
            localConfigs = mergeConfigs(remoteConfigs, localConfigs);
            log.info("Module {} merged {} remote config items from target project's config center with local configs, total: {}", 
                    module.name, remoteConfigs.size(), localConfigs.size());
        }

        // 4) 筛选规则：只保留模块中实际使用的组件对应的规则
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
                    return moduleComponents.contains(rule.getComponentName().toLowerCase());
                })
                .collect(Collectors.toList());

        // 5) 记录解析到的组件
        List<Map<String, Object>> detectedComponents = new ArrayList<>();
        for (Map<String, String> dep : dependencies) {
            detectedComponents.add(Map.of(
                    "name", dep.get("artifactId"),
                    "version", dep.get("version"),
                    "source", "Maven POM",
                    "module", module.name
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
                        v.put("module", module.name);
                        violations.add(v);
                        continue;
                    }
                    
                    // 如果 matchType 为空，默认使用 VERSION_RANGE
                    String matchType = rule.getMatchType();
                    if (matchType == null || matchType.isBlank()) {
                        matchType = "VERSION_RANGE";
                    }
                    
                    // 如果 matchType 不是 VERSION_RANGE，需要临时创建一个规则用于版本匹配
                    BaselineRule versionRule = new BaselineRule();
                    versionRule.setRuleId(rule.getRuleId());
                    versionRule.setMatchType("VERSION_RANGE");
                    versionRule.setMatchParam(rule.getMatchParam());
                    
                    // 如果 matchParam 为空，无法进行版本检查
                    if (rule.getMatchParam() == null || rule.getMatchParam().isBlank()) {
                        log.warn("Module {}: Component rule {} has empty matchParam, cannot check version", module.name, rule.getRuleId());
                        continue;
                    }
                    
                    if (!RuleMatcher.matches(versionRule, actualVersion)) {
                        Map<String, Object> v = violation(rule, "version", getExpectedValue(rule), actualVersion, "组件版本不满足基线", matchedComponentName);
                        v.put("module", module.name);
                        violations.add(v);
                    }
                }
            }
            if (rule.getCheckType() != null && rule.getCheckType().equalsIgnoreCase("config")) {
                // 配置项检查：根据 matchType 进行匹配
                // 如果配置项规则有关联的组件名称，需要先检查组件是否存在
                if (rule.getComponentName() != null && !rule.getComponentName().isBlank()) {
                    Optional<Map<String, String>> componentMatch = dependencies.stream()
                            .filter(d -> rule.getComponentName().equalsIgnoreCase(d.get("artifactId")))
                            .findFirst();
                    
                    if (!componentMatch.isPresent()) {
                        // 组件不存在，跳过该规则
                        log.debug("Module {}: Skipping config rule {} - component {} not found in dependencies", 
                                module.name, rule.getRuleId(), rule.getComponentName());
                        continue;
                    }
                }
                
                // 检查配置项
                String actual = resolveConfigValue(localConfigs, rule.getConfigKey());
                if (actual == null) {
                    // 配置项不存在，视为违规
                    Map<String, Object> v = violation(rule, rule.getConfigKey(), getExpectedValue(rule), null, "配置项不存在");
                    v.put("module", module.name);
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
                    log.warn("Module {}: Config rule {} has empty matchParam, cannot check config value", module.name, rule.getRuleId());
                    continue;
                }
                
                if (!RuleMatcher.matches(rule, actual)) {
                    Map<String, Object> v = violation(rule, rule.getConfigKey(), getExpectedValue(rule), actual, "配置不满足基线");
                    v.put("module", module.name);
                    violations.add(v);
                }
            }
        }

        // 7) 计算模块风险等级
        String moduleRiskLevel = summarizeRisk(violations);

        // 8) 组装模块结果
        Map<String, Object> moduleResult = new HashMap<>();
        moduleResult.put("moduleName", module.name);
        moduleResult.put("modulePath", module.path.toString().replace(File.separator, "/"));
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
     */
    private String persistDetectionResults(String projectId, String auditId, String riskLevel,
                                          List<Map<String, Object>> detectedComponents,
                                          List<Map<String, Object>> violations) {
        String resultId = IdWorker.get32UUID();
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
            dc.setComponentId(IdWorker.get32UUID());
            dc.setProjectId(projectId);
            dc.setComponentName(String.valueOf(comp.get("name")));
            dc.setVersion(String.valueOf(comp.get("version")));
            dc.setSource(String.valueOf(comp.get("source")));
            dc.setDetectTime(LocalDateTime.now());
            detectedComponentMapper.insert(dc);
        }

        for (Map<String, Object> v : violations) {
            ViolationDetail detail = new ViolationDetail();
            detail.setDetailId(IdWorker.get32UUID());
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
     * 仓库路径信息封装类
     */
    private static class RepoPathInfo {
        final Path path;
        final boolean isTemp; // true 表示是临时目录（需要删除），false 表示是本地路径（不删除）

        RepoPathInfo(Path path, boolean isTemp) {
            this.path = path;
            this.isTemp = isTemp;
        }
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
        Git.cloneRepository()
                .setURI(gitPath)
                .setDirectory(tmp.toFile())
                .setBranch(targetBranch)
                .setCloneAllBranches(false)
                .call()
                .close();
        return new RepoPathInfo(tmp, true); // 临时目录，需要删除
    }

    /**
     * 解析 pom.xml 获取依赖列表（重载方法，用于单体项目）
     */
    private List<Map<String, String>> parsePomDependencies(File pomFile) throws Exception {
        return parsePomDependencies(pomFile, null, null, null);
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
        List<Map<String, String>> deps = new ArrayList<>();
        if (!pomFile.exists()) return deps;
        
        // 使用 Maven Model API 解析 pom.xml
        MavenXpp3Reader reader = new MavenXpp3Reader();
        Model model;
        try (FileReader fr = new FileReader(pomFile)) {
            model = reader.read(fr);
        }
        
        // 1) 解析当前模块的 properties 中的变量定义
        Map<String, String> moduleProperties = extractProperties(model);
        
        // 2) 合并 properties：子模块优先，父工程作为后备
        Map<String, String> mergedProperties = new HashMap<>();
        if (parentProperties != null) {
            mergedProperties.putAll(parentProperties);
        }
        mergedProperties.putAll(moduleProperties); // 子模块覆盖父工程
        
        // 3) 解析当前模块的 parent 信息（用于获取继承的版本）
        String moduleParentVersion = null;
        Parent parent = model.getParent();
        if (parent != null) {
            moduleParentVersion = parent.getVersion();
        }
        // 如果当前模块没有 parent version，使用父工程的版本
        if (moduleParentVersion == null) {
            moduleParentVersion = parentVersion;
        }
        
        // 4) 解析当前模块的 dependencyManagement 中的依赖版本定义
        Map<String, String> moduleDependencyManagement = extractDependencyManagement(model, mergedProperties);

        // 4.1) 处理 import 的 BOM（如 spring-boot-dependencies），从本地仓库加载其 POM，合并其 properties 和 managed dependencies
        try {
            DependencyManagement dm = model.getDependencyManagement();
            if (dm != null && dm.getDependencies() != null) {
                for (Dependency d : dm.getDependencies()) {
                    if ("pom".equalsIgnoreCase(d.getType()) && "import".equalsIgnoreCase(d.getScope())) {
                        String bomVersion = resolveVersionVariable(d.getVersion(), mergedProperties);
                        BomData bom = loadBomFromLocalRepo(d.getGroupId(), d.getArtifactId(), bomVersion);
                        if (bom != null) {
                            // BOM 的属性优先级低于模块本身属性（作为后备）
                            for (Map.Entry<String, String> e : bom.properties.entrySet()) {
                                mergedProperties.putIfAbsent(e.getKey(), e.getValue());
                            }
                            // 合并 BOM 的 managed 版本（仅在当前没有时填充）
                            for (Map.Entry<String, String> e : bom.managedVersions.entrySet()) {
                                moduleDependencyManagement.putIfAbsent(e.getKey(), e.getValue());
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.debug("Skip loading BOM due to {}", e.getMessage());
        }
        
        // 5) 合并 dependencyManagement：父工程优先，子模块作为补充（BOM 已经合并进 moduleDependencyManagement）
        Map<String, String> mergedDependencyManagement = new HashMap<>();
        if (parentDependencyManagement != null) {
            mergedDependencyManagement.putAll(parentDependencyManagement);
        }
        mergedDependencyManagement.putAll(moduleDependencyManagement); // 子模块的覆盖父工程的（如果有冲突）
        
        // 6) 解析依赖
        List<Dependency> dependencies = model.getDependencies();
        if (dependencies != null) {
            for (Dependency dependency : dependencies) {
                String groupId = dependency.getGroupId();
                String artifactId = dependency.getArtifactId();
                String version = dependency.getVersion();
                
                if (artifactId != null) {
                    // 处理版本：变量替换、dependencyManagement 或使用默认值
                    String resolvedVersion = resolveVersion(version, mergedProperties, moduleParentVersion, 
                            groupId, artifactId, mergedDependencyManagement);
                    
                    // 如果解析后的版本还是未解析的变量或看起来像项目版本，尝试从 properties 中查找
                    if (resolvedVersion != null) {
                        // 如果版本还是变量（未解析），尝试从 properties 中查找
                        if (resolvedVersion.contains("${")) {
                            // 尝试替换剩余的变量
                            String tempVersion = resolvedVersion;
                            while (tempVersion.contains("${")) {
                                int start = tempVersion.indexOf("${");
                                int end = tempVersion.indexOf("}", start);
                                if (end == -1) break;
                                String varName = tempVersion.substring(start + 2, end);
                                String varValue = mergedProperties.get(varName);
                                if (varValue != null) {
                                    tempVersion = tempVersion.substring(0, start) + varValue + tempVersion.substring(end + 1);
                                } else {
                                    break;
                                }
                            }
                            if (!tempVersion.contains("${")) {
                                resolvedVersion = tempVersion;
                            }
                        }
                        
                        // 如果版本看起来像项目版本（简单格式如 "0.0.1-SNAPSHOT"、"1.0-SNAPSHOT"），尝试从 properties 或 dependencyManagement 查找正确版本
                        if (resolvedVersion != null && isLikelyProjectVersion(resolvedVersion)) {
                            log.debug("Version {} for {}:{} looks like project version, trying to find correct dependency version", 
                                    resolvedVersion, groupId, artifactId);
                            
                            // 1. 尝试从 properties 中查找（如 mysql.version）
                            String propertyKey = findVersionPropertyKey(artifactId, mergedProperties);
                            if (propertyKey != null) {
                                String propertyVersion = mergedProperties.get(propertyKey);
                                if (propertyVersion != null && !isLikelyProjectVersion(propertyVersion)) {
                                    String oldVersion = resolvedVersion;
                                    resolvedVersion = propertyVersion;
                                    log.debug("Resolved version for {}:{} from property {} = {} (was: {})", 
                                            groupId, artifactId, propertyKey, resolvedVersion, oldVersion);
                                }
                            }
                            
                            // 2. 如果还是项目版本，尝试从 dependencyManagement 中再次查找（可能之前没找到是因为 groupId 不匹配）
                            if (isLikelyProjectVersion(resolvedVersion) && mergedDependencyManagement != null) {
                                String key = groupId + ":" + artifactId;
                                String dmVersion = mergedDependencyManagement.get(key);
                                if (dmVersion != null && !isLikelyProjectVersion(dmVersion)) {
                                    String oldVersion = resolvedVersion;
                                    resolvedVersion = dmVersion;
                                    log.debug("Resolved version for {}:{} from dependencyManagement = {} (was: {})", 
                                            groupId, artifactId, resolvedVersion, oldVersion);
                                }
                            }
                            
                            // 3. 如果仍然是项目版本，标记为 unknown（而不是使用错误的项目版本）
                            if (isLikelyProjectVersion(resolvedVersion)) {
                                log.warn("Could not find correct version for {}:{}, resolved version {} looks like project version, marking as unknown", 
                                        groupId, artifactId, resolvedVersion);
                                resolvedVersion = null;
                            }
                        }
                    }
                    
                    deps.add(Map.of(
                        "groupId", groupId != null ? groupId : "", 
                        "artifactId", artifactId, 
                        "version", resolvedVersion != null ? resolvedVersion : "unknown"
                    ));
                }
            }
        }
        
        return deps;
    }
    
    /**
     * BOM 数据（属性与受管依赖版本）
     */
    private static final class BomData {
        final Map<String, String> properties;
        final Map<String, String> managedVersions;
        BomData(Map<String, String> properties, Map<String, String> managedVersions) {
            this.properties = properties;
            this.managedVersions = managedVersions;
        }
    }

    /**
     * 从本地 Maven 仓库加载 BOM 的 POM，并提取 properties 与 dependencyManagement 中的版本
     */
    private BomData loadBomFromLocalRepo(String groupId, String artifactId, String version) {
        if (groupId == null || artifactId == null || version == null) return null;
        try {
            String userHome = System.getProperty("user.home");
            String basePath = userHome + File.separator + ".m2" + File.separator + "repository";
            String groupPath = groupId.replace('.', File.separatorChar);
            File bomPom = new File(basePath + File.separator + groupPath + File.separator + artifactId + File.separator + version
                    + File.separator + artifactId + '-' + version + ".pom");
            if (!bomPom.exists()) {
                log.debug("BOM POM not found locally: {}", bomPom.getAbsolutePath());
                return null;
            }
            MavenXpp3Reader reader = new MavenXpp3Reader();
            Model bomModel;
            try (FileReader fr = new FileReader(bomPom)) {
                bomModel = reader.read(fr);
            }
            Map<String, String> props = extractProperties(bomModel);
            Map<String, String> managed = extractDependencyManagement(bomModel, props);
            log.debug("Loaded BOM {}:{}:{} with {} props and {} managed deps", groupId, artifactId, version, props.size(), managed.size());
            return new BomData(props, managed);
        } catch (Exception e) {
            log.debug("Failed to load BOM {}:{}:{} due to {}", groupId, artifactId, version, e.getMessage());
            return null;
        }
    }

    /**
     * 从 Model 中提取 properties
     */
    private Map<String, String> extractProperties(Model model) {
        Map<String, String> properties = new HashMap<>();
        Properties modelProperties = model.getProperties();
        if (modelProperties != null) {
            for (Object key : modelProperties.keySet()) {
                String keyStr = String.valueOf(key);
                String value = modelProperties.getProperty(keyStr);
                if (value != null) {
                    properties.put(keyStr, value.trim());
                }
            }
        }
        log.debug("Extracted {} properties from Model", properties.size());
        return properties;
    }
    
    /**
     * 从 Model 中提取 dependencyManagement
     */
    private Map<String, String> extractDependencyManagement(Model model, Map<String, String> properties) {
        Map<String, String> depMgmt = new HashMap<>();
        DependencyManagement dependencyManagement = model.getDependencyManagement();
        if (dependencyManagement != null) {
            List<Dependency> managedDependencies = dependencyManagement.getDependencies();
            if (managedDependencies != null) {
                for (Dependency dependency : managedDependencies) {
                    String groupId = dependency.getGroupId();
                    String artifactId = dependency.getArtifactId();
                    String version = dependency.getVersion();
                    
                    if (groupId != null && artifactId != null && version != null) {
                        // 处理变量替换
                        String resolvedVersion = resolveVersionVariable(version, properties);
                        depMgmt.put(groupId + ":" + artifactId, resolvedVersion);
                    }
                }
            }
        }
        log.debug("Extracted {} managed dependencies from dependencyManagement", depMgmt.size());
        return depMgmt;
    }
    
    /**
     * 解析版本变量（简单的变量替换）
     */
    private String resolveVersionVariable(String version, Map<String, String> properties) {
        if (version == null || !version.contains("${")) {
            return version;
        }
        String resolved = version;
        while (resolved.contains("${")) {
            int start = resolved.indexOf("${");
            int end = resolved.indexOf("}", start);
            if (end == -1) break;
            String varName = resolved.substring(start + 2, end);
            String varValue = properties != null ? properties.get(varName) : null;
            if (varValue != null) {
                resolved = resolved.substring(0, start) + varValue + resolved.substring(end + 1);
            } else {
                break;
            }
        }
        return resolved;
    }
    
    /**
     * 判断版本是否看起来像项目版本（而不是依赖版本）
     * 项目版本通常是简单的格式，如 "1.0-SNAPSHOT"、"1.0.0" 等
     * 依赖版本通常更复杂，如 "3.1.4"、"2.7.18"、"2022.0.3" 等
     */
    private boolean isLikelyProjectVersion(String version) {
        if (version == null || version.isBlank()) return false;
        // 如果版本包含 "${"，肯定是未解析的变量
        if (version.contains("${")) return true;
        // 如果版本是简单的数字-SNAPSHOT 格式（如 "1.0-SNAPSHOT"、"0.0.1-SNAPSHOT"），可能是项目版本
        if (version.matches("^\\d+\\.\\d+(-SNAPSHOT)?$")) {
            return true;
        }
        // 如果版本是 0.x.x 格式（如 "0.0.1-SNAPSHOT"、"0.1.0"），通常是项目版本
        if (version.matches("^0\\.\\d+(\\.\\d+)?(-SNAPSHOT)?$")) {
            return true;
        }
        // 如果版本是简单的数字格式（如 "1.0.0"），且看起来不像依赖版本，可能是项目版本
        // 依赖版本通常更复杂，如 "3.1.4"、"2.7.18" 等，但项目版本也可能是 "1.0.0"
        // 这里只判断最简单的格式
        if (version.matches("^\\d+\\.\\d+\\.\\d+$")) {
            // 如果版本是 1.0.0 或类似的简单格式，可能是项目版本
            // 但依赖版本也可能是这个格式，所以这里只是保守判断
            return version.startsWith("1.0.") || version.startsWith("0.");
        }
        return false;
    }

    /**
     * 根据 artifactId 查找对应的版本属性键
     * 例如：spring-boot-starter-web -> spring-boot.version
     *      mybatis-plus-boot-starter -> mybatis-plus.version
     */
    private String findVersionPropertyKey(String artifactId, Map<String, String> properties) {
        if (artifactId == null || properties == null) return null;
        
        // 常见的版本属性键模式匹配
        String lowerArtifactId = artifactId.toLowerCase();
        
        // 优先匹配 Spring Cloud Alibaba（避免被通用的 spring-cloud 命中）
        if (lowerArtifactId.contains("spring-cloud-alibaba") || lowerArtifactId.contains("nacos") || lowerArtifactId.contains("sentinel")) {
            if (properties.containsKey("spring-cloud-alibaba.version")) {
                return "spring-cloud-alibaba.version";
            }
        }

        // Spring Boot 相关
        if (lowerArtifactId.contains("spring-boot") && !lowerArtifactId.contains("spring-cloud")) {
            if (properties.containsKey("spring-boot.version")) {
                return "spring-boot.version";
            }
        }
        
        // Spring Cloud 相关（在 Alibaba 之后判定）
        if (lowerArtifactId.contains("spring-cloud")) {
            if (properties.containsKey("spring-cloud.version")) {
                return "spring-cloud.version";
            }
        }
        
        // MyBatis Plus 相关
        if (lowerArtifactId.contains("mybatis-plus")) {
            if (properties.containsKey("mybatis-plus.version")) {
                return "mybatis-plus.version";
            }
        }
        
        // MyBatis 相关
        if (lowerArtifactId.contains("mybatis") && !lowerArtifactId.contains("plus")) {
            if (properties.containsKey("mybatis-spring-boot-starter.version")) {
                return "mybatis-spring-boot-starter.version";
            }
        }
        
        // ShardingSphere 相关
        if (lowerArtifactId.contains("shardingsphere")) {
            if (properties.containsKey("shardingsphere.version")) {
                return "shardingsphere.version";
            }
        }
        
        // FastJSON 相关
        if (lowerArtifactId.contains("fastjson")) {
            if (properties.containsKey("fastjson2.version") || properties.containsKey("fastjson.version")) {
                return properties.containsKey("fastjson2.version") ? "fastjson2.version" : "fastjson.version";
            }
        }
        
        // MySQL 驱动
        if (lowerArtifactId.contains("mysql-connector-j") || (lowerArtifactId.equals("mysql") || lowerArtifactId.startsWith("mysql-"))) {
            if (properties.containsKey("mysql.version")) {
                return "mysql.version";
            }
        }
        
        // 尝试直接匹配 artifactId + ".version"
        String directKey = artifactId + ".version";
        if (properties.containsKey(directKey)) {
            return directKey;
        }
        
        // 尝试匹配 artifactId（去掉 -starter、-boot 等后缀）+ ".version"
        String baseName = artifactId.replaceAll("(-starter|-boot|-core|-api)$", "");
        String baseKey = baseName + ".version";
        if (properties.containsKey(baseKey)) {
            return baseKey;
        }
        
        return null;
    }


    /**
     * 解析版本字符串，处理变量替换和默认值
     * 
     * @param version 原始版本字符串（可能为 null 或包含 ${xxx}）
     * @param properties properties 变量映射
     * @param parentVersion 父 POM 版本
     * @param groupId 依赖的 groupId（用于从 dependencyManagement 查找）
     * @param artifactId 依赖的 artifactId（用于从 dependencyManagement 查找）
     * @param dependencyManagement dependencyManagement 中的版本映射
     * @return 解析后的版本字符串
     */
    private String resolveVersion(String version, Map<String, String> properties, String parentVersion,
                                   String groupId, String artifactId, Map<String, String> dependencyManagement) {
        // 如果依赖有显式版本，先处理变量替换
        if (version != null && !version.isBlank()) {
            String resolved = version;
            while (resolved.contains("${")) {
                int start = resolved.indexOf("${");
                int end = resolved.indexOf("}", start);
                if (end == -1) break;
                
                String varName = resolved.substring(start + 2, end);
                String varValue = properties.get(varName);
                
                if (varValue != null) {
                    resolved = resolved.substring(0, start) + varValue + resolved.substring(end + 1);
                } else {
                    log.warn("Property variable {} not found in properties, keeping original", varName);
                    break;
                }
            }
            return resolved;
        }
        
        // 如果依赖没有版本，尝试从 dependencyManagement 中查找
        if (groupId != null && artifactId != null && dependencyManagement != null) {
            String key = groupId + ":" + artifactId;
            String dmVersion = dependencyManagement.get(key);
            if (dmVersion != null) {
                log.debug("Found version {} for {}:{} from dependencyManagement", dmVersion, groupId, artifactId);
                return dmVersion;
            }
            
            // 如果 dependencyManagement 中导入了 spring-boot-dependencies，且依赖是 Spring Boot starter
            // 尝试从 properties 中的 spring-boot.version 获取（作为后备方案）
            if (groupId.equals("org.springframework.boot") && properties.containsKey("spring-boot.version")) {
                String springBootVersion = properties.get("spring-boot.version");
                log.debug("Using spring-boot.version {} for Spring Boot starter {}", springBootVersion, artifactId);
                return springBootVersion;
            }

            // 进一步根据 artifactId 猜测属性键（例如 mysql.version），如果存在则使用
            String guessedKey = findVersionPropertyKey(artifactId, properties);
            if (guessedKey != null) {
                String propVer = properties.get(guessedKey);
                if (propVer != null && !propVer.isBlank()) {
                    log.debug("Using property {}={} for {}:{}", guessedKey, propVer, groupId, artifactId);
                    return propVer;
                }
            }
        }
        
        // 如果所有方法都找不到版本，返回 null（不应该使用 parentVersion，因为父 POM 版本是项目版本，不是依赖版本）
        log.warn("Could not resolve version for dependency {}:{}, version will be marked as unknown", groupId, artifactId);
        return null;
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
    private Map<String, Object> parseLocalConfigs(File root) throws Exception {
        Map<String, Object> merged = new HashMap<>();
        
        log.debug("Parsing local configs from directory: {}", root.getAbsolutePath());
        
        // 解析 YAML 文件
        Collection<File> yamlFiles = FileUtils.listFiles(root, new String[]{"yml", "yaml"}, true);
        Yaml yaml = new Yaml();
        for (File f : yamlFiles) {
            try (FileInputStream in = new FileInputStream(f)) {
                Object obj = yaml.load(in);
                if (obj instanceof Map<?, ?> m) {
                    mergeMaps(merged, (Map<?, ?>) m, "");
                    log.debug("Parsed YAML file: {}", f.getAbsolutePath());
                }
            } catch (Exception e) {
                log.warn("Skip yaml {} due to {}", f.getName(), e.getMessage());
            }
        }
        
        // 解析 Properties 文件
        Collection<File> propFiles = FileUtils.listFiles(root, new String[]{"properties"}, true);
        for (File f : propFiles) {
            try (FileInputStream in = new FileInputStream(f)) {
                Properties props = new Properties();
                props.load(in);
                // Properties 文件已经是扁平结构，直接加入
                for (String key : props.stringPropertyNames()) {
                    merged.put(key, props.getProperty(key));
                }
                log.debug("Parsed Properties file: {}", f.getAbsolutePath());
            } catch (Exception e) {
                log.warn("Skip properties {} due to {}", f.getName(), e.getMessage());
            }
        }
        
        log.debug("Parsed {} config items from local configs", merged.size());
        return merged;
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
    private Map<String, Object> fetchRemoteConfig(String configCenterType, Map<String, Object> localConfigs) {
        if (configCenterType == null || localConfigs == null) {
            return new HashMap<>();
        }

        Map<String, Object> remoteConfigs = new HashMap<>();

        try {
            if ("nacos".equalsIgnoreCase(configCenterType)) {
                remoteConfigs = fetchFromNacos(localConfigs);
            } else if ("apollo".equalsIgnoreCase(configCenterType)) {
                remoteConfigs = fetchFromApollo(localConfigs);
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
    private Map<String, Object> fetchFromNacos(Map<String, Object> localConfigs) throws Exception {
        Map<String, Object> remoteConfigs = new HashMap<>();

        // 从待检测项目的配置文件中解析 Nacos 连接配置
        String serverAddr = getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.server-addr");
        String namespace = getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.namespace");
        String group = getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.group");
        String dataId = getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.data-id");
        
        // 如果 data-id 不存在，尝试从应用名称构造
        if (dataId == null || dataId.isBlank()) {
            String appName = getConfigValueFromFlatMap(localConfigs, "spring.application.name");
            if (appName != null && !appName.isBlank()) {
                dataId = appName + ".yml"; // 默认使用 application-name.yml
            } else {
                dataId = "application.yml"; // 默认配置文件名
            }
        }

        // 如果 server-addr 不存在，无法连接
        if (serverAddr == null || serverAddr.isBlank()) {
            log.warn("Nacos server-addr not found in configuration, skip fetching remote config");
            return remoteConfigs;
        }

        // 默认值
        if (namespace == null || namespace.isBlank()) {
            namespace = ""; // 默认 namespace（public）
        }
        if (group == null || group.isBlank()) {
            group = "DEFAULT_GROUP"; // 默认 group
        }

        log.info("Fetching config from Nacos: server={}, namespace={}, group={}, dataId={}", 
                serverAddr, namespace, group, dataId);

        try {
            Properties properties = new Properties();
            properties.put("serverAddr", serverAddr);
            if (!namespace.isBlank()) {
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
    private Map<String, Object> fetchFromApollo(Map<String, Object> localConfigs) throws Exception {
        Map<String, Object> remoteConfigs = new HashMap<>();

        // 从待检测项目的配置文件中解析 Apollo 连接配置
        String appId = getConfigValueFromFlatMap(localConfigs, "app.id");
        String metaServer = getConfigValueFromFlatMap(localConfigs, "apollo.meta");
        String cluster = getConfigValueFromFlatMap(localConfigs, "apollo.cluster");
        String namespace = getConfigValueFromFlatMap(localConfigs, "apollo.namespace");

        // 如果 app.id 不存在，尝试从应用名称获取
        if (appId == null || appId.isBlank()) {
            appId = getConfigValueFromFlatMap(localConfigs, "spring.application.name");
        }

        // 如果 app.id 或 meta server 不存在，无法连接
        if (appId == null || appId.isBlank()) {
            log.warn("Apollo app.id not found in configuration, skip fetching remote config");
            return remoteConfigs;
        }

        if (metaServer == null || metaServer.isBlank()) {
            log.warn("Apollo meta server not found in configuration, skip fetching remote config");
            return remoteConfigs;
        }

        // 默认值
        if (cluster == null || cluster.isBlank()) {
            cluster = ConfigConsts.CLUSTER_NAME_DEFAULT; // 默认 cluster
        }
        if (namespace == null || namespace.isBlank()) {
            namespace = ConfigConsts.NAMESPACE_APPLICATION; // 默认 namespace
        }

        log.info("Fetching config from Apollo: appId={}, meta={}, cluster={}, namespace={}", 
                appId, metaServer, cluster, namespace);

        try {
            // 设置 Apollo 系统属性
            System.setProperty("app.id", appId);
            System.setProperty("apollo.meta", metaServer);
            if (cluster != null && !cluster.isBlank()) {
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

    /**
     * 判断版本是否在指定的版本范围内
     * 
     * 支持的版本范围格式：
     * - [3.5.3,) 表示 >= 3.5.3
     * - (3.5.3,) 表示 > 3.5.3
     * - [,3.5.3] 表示 <= 3.5.3
     * - [,3.5.3) 表示 < 3.5.3
     * - [3.5.3,3.6.0] 表示 3.5.3 <= version <= 3.6.0
     * 
     * 当前实现为简化版本，使用字符串包含判断（适用于大多数情况）
     * 如果需要更精确的语义化版本比较，可以升级为使用专门的版本比较库
     * 
     * @param version 实际版本号
     * @param versionRange 版本范围字符串
     * @return true 表示版本在范围内，false 表示不在范围内
     */
    private boolean isVersionInRange(String version, String versionRange) {
        if (version == null || version.isBlank() || versionRange == null || versionRange.isBlank()) {
            return false;
        }

        // 移除空格
        versionRange = versionRange.trim();
        version = version.trim();

        // 处理 [min,) 格式（>= min）
        if (versionRange.startsWith("[") && versionRange.endsWith(",)")) {
            String minVersion = versionRange.substring(1, versionRange.length() - 2).trim();
            if (minVersion.isBlank()) {
                return true; // [,) 表示所有版本
            }
            // 简化判断：使用字符串包含（适用于大多数情况）
            // 更精确的实现可以使用语义化版本比较
            return compareVersions(version, minVersion) >= 0;
        }

        // 处理 (min,) 格式（> min）
        if (versionRange.startsWith("(") && versionRange.endsWith(",)")) {
            String minVersion = versionRange.substring(1, versionRange.length() - 2).trim();
            if (minVersion.isBlank()) {
                return true;
            }
            return compareVersions(version, minVersion) > 0;
        }

        // 处理 [,max] 格式（<= max）
        if (versionRange.startsWith("[,]") && versionRange.endsWith("]")) {
            String maxVersion = versionRange.substring(3, versionRange.length() - 1).trim();
            if (maxVersion.isBlank()) {
                return true;
            }
            return compareVersions(version, maxVersion) <= 0;
        }

        // 处理 [,max) 格式（< max）
        if (versionRange.startsWith("[,)") && versionRange.endsWith(")") && !versionRange.endsWith(",)")) {
            String maxVersion = versionRange.substring(3, versionRange.length() - 1).trim();
            if (maxVersion.isBlank()) {
                return true;
            }
            return compareVersions(version, maxVersion) < 0;
        }

        // 处理 [min,max] 格式
        if (versionRange.startsWith("[") && versionRange.contains(",") && versionRange.endsWith("]")) {
            String range = versionRange.substring(1, versionRange.length() - 1);
            String[] parts = range.split(",", 2);
            if (parts.length == 2) {
                String minVersion = parts[0].trim();
                String maxVersion = parts[1].trim();
                boolean minOk = minVersion.isBlank() || compareVersions(version, minVersion) >= 0;
                boolean maxOk = maxVersion.isBlank() || compareVersions(version, maxVersion) <= 0;
                return minOk && maxOk;
            }
        }

        // 如果无法解析版本范围格式，使用简单的字符串包含判断（向后兼容）
        log.warn("Unsupported version range format: {}, using simple contains check", versionRange);
        return versionRange.contains(version);
    }

    /**
     * 简单的版本比较方法
     * 比较两个版本号，返回：
     * - 负数：version1 < version2
     * - 0：version1 == version2
     * - 正数：version1 > version2
     * 
     * 这是一个简化实现，适用于大多数常见的版本号格式（如 3.5.3, 2.17.0 等）
     * 对于复杂的版本号格式，建议使用专门的版本比较库（如 org.apache.maven.artifact.versioning.DefaultArtifactVersion）
     */
    private int compareVersions(String version1, String version2) {
        if (version1 == null && version2 == null) return 0;
        if (version1 == null) return -1;
        if (version2 == null) return 1;

        // 移除常见的版本后缀（如 -SNAPSHOT, -RELEASE 等）
        String v1 = version1.replaceAll("-.*$", "");
        String v2 = version2.replaceAll("-.*$", "");

        // 按点号分割版本号
        String[] parts1 = v1.split("\\.");
        String[] parts2 = v2.split("\\.");

        int maxLength = Math.max(parts1.length, parts2.length);
        for (int i = 0; i < maxLength; i++) {
            int part1 = i < parts1.length ? parseVersionPart(parts1[i]) : 0;
            int part2 = i < parts2.length ? parseVersionPart(parts2[i]) : 0;

            if (part1 < part2) return -1;
            if (part1 > part2) return 1;
        }

        return 0;
    }

    /**
     * 解析版本号的单个部分（如 "3"、"17"、"RC2" 等）
     * 尝试解析为数字，如果无法解析则返回 0
     */
    private int parseVersionPart(String part) {
        if (part == null || part.isBlank()) return 0;
        try {
            // 移除非数字字符，只保留数字部分
            String digits = part.replaceAll("[^0-9]", "");
            if (digits.isEmpty()) return 0;
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return 0;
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
                    violationInfos.add(violation);
                }
                moduleResult.setViolations(violationInfos);
            }
            
            response.setModuleResults(List.of(moduleResult));
        }
        
        return response;
    }
}

