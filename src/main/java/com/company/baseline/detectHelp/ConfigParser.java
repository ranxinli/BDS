package com.company.baseline.detectHelp;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 配置解析辅助类
 * 负责解析本地配置文件（YAML 和 Properties），并拍平成扁平键值对
 */
@Component
@Slf4j
public class ConfigParser {
    
    /**
     * 配置上下文内部类
     */
    public static class ConfigContext {
        private final Map<String, Object> configs;
        private final String activeProfile;

        public ConfigContext(Map<String, Object> configs, String activeProfile) {
            this.configs = configs;
            this.activeProfile = activeProfile;
        }

        public Map<String, Object> getConfigs() {
            return configs;
        }

        public String getActiveProfile() {
            return activeProfile;
        }
    }
    
    /**
     * 递归解析待检测项目中所有配置文件（YAML 和 Properties），并拍平成 key->value 的 Map
     * 例如：{ redis: { tls: { enabled: true } } } 拍平为 "redis.tls.enabled" -> true
     * 
     * 注意：此方法只解析待检测项目的配置文件，不会解析检测项目（baseline-bds）自身的配置
     * 
     * @param root 待检测项目的根目录（或模块目录）
     * @param requestedProfile 请求的 profile
     * @return 拍平后的配置键值对 Map
     */
    public ConfigContext parseLocalConfigs(File root, String requestedProfile) throws Exception {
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
            if (val instanceof Map<?, ?>) {
                mergeMaps(target, (Map<?, ?>) val, key);
            } else {
                target.put(key, val);
            }
        }
    }

    /**
     * 在拍平后的配置 Map 中读取指定 key 的值
     */
    public String resolveConfigValue(Map<String, Object> flatMap, String key) {
        if (flatMap == null || key == null) return null;
        return flatMap.containsKey(key) ? String.valueOf(flatMap.get(key)) : null;
    }
    
    /**
     * 从拍平的配置 Map 中获取指定 key 的值（用于配置中心连接信息解析）
     */
    public String getConfigValueFromFlatMap(Map<String, Object> flatMap, String key) {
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
     * 构建默认的 Nacos DataId
     */
    public String buildDefaultNacosDataId(Map<String, Object> localConfigs, String profile) {
        String appName = getConfigValueFromFlatMap(localConfigs, "spring.application.name");
        String baseName = hasText(appName) ? appName : "application";
        if (hasText(profile)) {
            return baseName + "-" + profile.trim() + ".yml";
        }
        return baseName + ".yml";
    }
    
    /**
     * 将多层 Map 递归拍平为以点号拼接的扁平键（用于解析配置中心的配置内容）
     */
    public void flattenConfigMap(Map<String, Object> target, Map<?, ?> src, String prefix) {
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
}

