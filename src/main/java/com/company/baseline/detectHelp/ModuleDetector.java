package com.company.baseline.detectHelp;

import com.company.baseline.dto.ModuleInfo;
import com.company.baseline.entity.BaselineRule;
import com.company.baseline.executors.BaselineThreadPool;
import com.company.baseline.mapper.BaselineRuleMapper;
import com.company.baseline.util.MavenModelService;
import com.company.baseline.util.RuleMatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.stream.Collectors;

/**
 * 模块检测辅助类
 * 负责检测单体项目和多模块项目，以及单个模块的检测
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ModuleDetector {
    
    // 全局线程池，类加载时初始化，复用整个类生命周期
    private static final ExecutorService executor = BaselineThreadPool.getExecutor();
    
    private final BaselineRuleMapper baselineRuleMapper;
    private final MavenModelService mavenModelService;
    private final ConfigParser configParser;
    private final ConfigCenterHelper configCenterHelper;
    private final RuleProcessor ruleProcessor;
    private final ResultBuilder resultBuilder;
    
    /**
     * 临时目录路径配置
     * 默认使用系统临时目录（可通过 application.yml 中的 baseline.detect.temp-dir 配置）
     * 在 Linux 服务器上，默认通常是 /tmp
     */
    @Value("${baseline.detect.temp-dir:${java.io.tmpdir:/tmp}}")
    private String tempDirPath;
    
    /**
     * 检测单体项目
     * 
     * @param workDir 工作目录
     * @param auditId 审计ID
     * @param projectId 项目ID
     * @param requestedProfile 请求的 profile
     * @param gitPath Git路径（用于历史记录查询）
     * @param branch 分支名（用于历史记录查询）
     * @return 检测结果 Map
     */
    public Map<String, Object> detectSingleModule(Path workDir, String auditId, String projectId, String requestedProfile, String gitPath, String branch) throws Exception {
        // 2) 解析 POM 依赖
        List<Map<String, String>> dependencies = parsePomDependencies(workDir.resolve("pom.xml").toFile());
        // 3) 解析本地配置文件（YAML 和 Properties），并拍平为点号分隔的键
        ConfigParser.ConfigContext configContext = configParser.parseLocalConfigs(workDir.toFile(), requestedProfile);
        Map<String, Object> localConfigs = configContext.getConfigs();
        String effectiveProfile = configContext.getActiveProfile();
        
        // 3.1) 检测是否使用了配置中心，如果使用了则连接到待检测项目的配置中心获取远程配置并合并（远程优先）
        // 注意：这里连接的是待检测项目的配置中心，而不是检测项目自身的配置中心
        String configCenterType = configCenterHelper.detectConfigCenter(dependencies);
        if (configCenterType != null) {
            log.info("Detected config center: {} in target project, fetching remote configurations from target project's config center", configCenterType);
            Map<String, Object> remoteConfigs = configCenterHelper.fetchRemoteConfig(configCenterType, localConfigs, effectiveProfile);
            // 合并配置：远程配置优先，本地配置作为补充
            localConfigs = configCenterHelper.mergeConfigs(remoteConfigs, localConfigs);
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
                        Map<String, Object> v = ruleProcessor.violation(rule, "version", ruleProcessor.getExpectedValue(rule), null, "组件版本为空", matchedComponentName);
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
                        Map<String, Object> v = ruleProcessor.violation(rule, "version", ruleProcessor.getExpectedValue(rule), actualVersion, "组件版本不满足基线", matchedComponentName);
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
                String actual = configParser.resolveConfigValue(localConfigs, rule.getConfigKey());
                if (actual == null) {
                    // 配置项不存在，视为违规
                    violations.add(ruleProcessor.violation(rule, rule.getConfigKey(), ruleProcessor.getExpectedValue(rule), null, "配置项不存在"));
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
                    violations.add(ruleProcessor.violation(rule, rule.getConfigKey(), ruleProcessor.getExpectedValue(rule), actual, "配置不满足基线"));
                }
            }
        }

        // 8) 综合违规项得出整体风险等级
        String riskLevel = ruleProcessor.summarizeRisk(violations);

        // 9) 入库
        String resultId = resultBuilder.persistDetectionResults(projectId, auditId, riskLevel, detectedComponents, violations, gitPath, branch);

        // 10) 组装返回结构（统一格式：将单体项目视为只有一个模块的多模块项目）
        Map<String, Object> resp = new HashMap<>();
        resp.put("resultId", resultId); // 添加 resultId，用于后续查询详情
        resp.put("auditId", auditId);
        resp.put("projectType", "single");
        resp.put("overallRiskLevel", riskLevel);
        resp.put("overallAction", ruleProcessor.actionForRisk(riskLevel));
        resp.put("moduleCount", 1);
        resp.put("totalComponents", detectedComponents.size());
        resp.put("totalViolations", violations.size());
        
        // 构建单个模块结果
        Map<String, Object> moduleResult = new HashMap<>();
        moduleResult.put("moduleName", "root"); // 单体项目使用 "root" 作为模块名
        moduleResult.put("modulePath", workDir.toString());
        moduleResult.put("riskLevel", riskLevel);
        moduleResult.put("action", ruleProcessor.actionForRisk(riskLevel));
        moduleResult.put("componentCount", detectedComponents.size());
        moduleResult.put("violationCount", violations.size());
        moduleResult.put("components", detectedComponents);
        moduleResult.put("violations", violations);
        
        resp.put("moduleResults", List.of(moduleResult));
        return resp;
    }

    /**
     * 检测多模块项目
     * 
     * @param workDir 工作目录
     * @param auditId 审计ID
     * @param projectId 项目ID
     * @param requestedProfile 请求的 profile
     * @param gitPath Git路径（用于历史记录查询）
     * @param branch 分支名（用于历史记录查询）
     * @return 检测结果 Map
     */
    public Map<String, Object> detectMultiModule(Path workDir, String auditId, String projectId, String requestedProfile, String gitPath, String branch, ProjectAnalyzer projectAnalyzer) throws Exception {
        // 1) 获取所有模块路径
        List<ModuleInfo> modules = projectAnalyzer.getModulePaths(workDir);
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
        String overallRiskLevel = ruleProcessor.summarizeRisk(allViolations);

        // 5) 入库（汇总所有模块的结果）
        String resultId = resultBuilder.persistDetectionResults(projectId, auditId, overallRiskLevel, allDetectedComponents, allViolations, gitPath, branch);

        // 6) 组装返回结构（按模块组织）
        Map<String, Object> resp = new HashMap<>();
        resp.put("resultId", resultId); // 添加 resultId，用于后续查询详情
        resp.put("auditId", auditId);
        resp.put("projectType", "multi-module");
        resp.put("moduleCount", modules.size());
        resp.put("moduleResults", moduleResults);
        resp.put("overallRiskLevel", overallRiskLevel);
        resp.put("overallAction", ruleProcessor.actionForRisk(overallRiskLevel));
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
        ConfigParser.ConfigContext configContext = configParser.parseLocalConfigs(module.getPath().toFile(), requestedProfile);
        Map<String, Object> localConfigs = configContext.getConfigs();
        String effectiveProfile = configContext.getActiveProfile();
        
        // 3.1) 检测是否使用了配置中心，如果使用了则连接到待检测项目的配置中心获取远程配置并合并（远程优先）
        // 注意：这里连接的是待检测项目的配置中心，而不是检测项目自身的配置中心
        String configCenterType = configCenterHelper.detectConfigCenter(dependencies);
        if (configCenterType != null) {
            log.info("Module {} detected config center: {} in target project, fetching remote configurations from target project's config center", 
                    module.getName(), configCenterType);
            Map<String, Object> remoteConfigs = configCenterHelper.fetchRemoteConfig(configCenterType, localConfigs, effectiveProfile);
            // 合并配置：远程配置优先，本地配置作为补充
            localConfigs = configCenterHelper.mergeConfigs(remoteConfigs, localConfigs);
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
                        Map<String, Object> v = ruleProcessor.violation(rule, "version", ruleProcessor.getExpectedValue(rule), null, "组件版本为空", matchedComponentName);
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
                        Map<String, Object> v = ruleProcessor.violation(rule, "version", ruleProcessor.getExpectedValue(rule), actualVersion, "组件版本不满足基线", matchedComponentName);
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
                String actual = configParser.resolveConfigValue(localConfigs, rule.getConfigKey());
                if (actual == null) {
                    // 配置项不存在，视为违规
                    Map<String, Object> v = ruleProcessor.violation(rule, rule.getConfigKey(), ruleProcessor.getExpectedValue(rule), null, "配置项不存在");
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
                    Map<String, Object> v = ruleProcessor.violation(rule, rule.getConfigKey(), ruleProcessor.getExpectedValue(rule), actual, "配置不满足基线");
                    v.put("module", module.getName());
                    violations.add(v);
                }
            }
        }

        // 7) 计算模块风险等级
        String moduleRiskLevel = ruleProcessor.summarizeRisk(violations);

        // 8) 组装模块结果
        Map<String, Object> moduleResult = new HashMap<>();
        moduleResult.put("moduleName", module.getName());
        moduleResult.put("modulePath", module.getPath().toString().replace(File.separator, "/"));
        moduleResult.put("components", detectedComponents);
        moduleResult.put("violations", violations);
        moduleResult.put("riskLevel", moduleRiskLevel);
        moduleResult.put("action", ruleProcessor.actionForRisk(moduleRiskLevel));
        moduleResult.put("componentCount", detectedComponents.size());
        moduleResult.put("violationCount", violations.size());

        return moduleResult;
    }
    
    /**
     * 解析 pom.xml 获取依赖列表
     */
    private List<Map<String, String>> parsePomDependencies(File pomFile) throws Exception {
        Path localRepoPath = Path.of(tempDirPath).resolve("local-m2");
        if (!java.nio.file.Files.exists(localRepoPath)) {
            java.nio.file.Files.createDirectories(localRepoPath);
        }
        List<Map<String, String>> deps = mavenModelService.resolveDependencies(pomFile, localRepoPath.toFile());
        return deps;
    }
}

