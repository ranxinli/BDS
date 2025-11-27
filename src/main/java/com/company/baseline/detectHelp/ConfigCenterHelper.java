package com.company.baseline.detectHelp;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import com.ctrip.framework.apollo.Config;
import com.ctrip.framework.apollo.core.ConfigConsts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.util.*;

/**
 * 配置中心辅助类
 * 负责检测项目是否使用配置中心，并从配置中心获取远程配置
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ConfigCenterHelper {
    
    private final ConfigParser configParser;
    
    /**
     * 检测项目是否使用了配置中心（Nacos 或 Apollo）
     * 通过检查依赖列表中是否包含配置中心相关依赖
     * 
     * @param dependencies 项目依赖列表
     * @return 配置中心类型："nacos"、"apollo" 或 null
     */
    public String detectConfigCenter(List<Map<String, String>> dependencies) {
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
     * @param profile 当前 profile
     * @return 从配置中心获取的配置内容（拍平后的键值对）
     */
    public Map<String, Object> fetchRemoteConfig(String configCenterType, Map<String, Object> localConfigs, String profile) {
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
     * @param profile 当前 profile
     * @return 从 Nacos 获取的配置内容（拍平后的键值对）
     */
    private Map<String, Object> fetchFromNacos(Map<String, Object> localConfigs, String profile) throws Exception {
        Map<String, Object> remoteConfigs = new HashMap<>();

        // 从待检测项目的配置文件中解析 Nacos 连接配置
        String serverAddr = configParser.getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.server-addr");
        String namespace = configParser.getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.namespace");
        String group = configParser.getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.group");
        String dataId = configParser.getConfigValueFromFlatMap(localConfigs, "spring.cloud.nacos.config.data-id");
        
        // 如果 data-id 不存在，尝试从应用名称构造
        if (!hasText(dataId)) {
            dataId = configParser.buildDefaultNacosDataId(localConfigs, profile);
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
                    configParser.flattenConfigMap(remoteConfigs, (Map<?, ?>) configObj, "");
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
     * @param profile 当前 profile
     * @return 从 Apollo 获取的配置内容（拍平后的键值对）
     */
    private Map<String, Object> fetchFromApollo(Map<String, Object> localConfigs, String profile) throws Exception {
        Map<String, Object> remoteConfigs = new HashMap<>();

        // 从待检测项目的配置文件中解析 Apollo 连接配置
        String appId = configParser.getConfigValueFromFlatMap(localConfigs, "app.id");
        String metaServer = configParser.getConfigValueFromFlatMap(localConfigs, "apollo.meta");
        String cluster = configParser.getConfigValueFromFlatMap(localConfigs, "apollo.cluster");
        String namespace = configParser.getConfigValueFromFlatMap(localConfigs, "apollo.namespace");

        // 如果 app.id 不存在，尝试从应用名称获取
        if (!hasText(appId)) {
            appId = configParser.getConfigValueFromFlatMap(localConfigs, "spring.application.name");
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
    public Map<String, Object> mergeConfigs(Map<String, Object> remoteConfigs, Map<String, Object> localConfigs) {
        Map<String, Object> merged = new HashMap<>(localConfigs); // 先放入本地配置
        merged.putAll(remoteConfigs); // 远程配置覆盖本地配置（优先）
        return merged;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}

