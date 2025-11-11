CREATE DATABASE IF NOT EXISTS baseline CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE baseline;

CREATE TABLE baseline_rule (
  rule_id VARCHAR(64) PRIMARY KEY COMMENT '规则唯一标识',
  rule_level VARCHAR(32) COMMENT '规则级别/风险等级：high/medium/low',
  component_name VARCHAR(128) COMMENT '组件名称（artifactId），component 类型用于匹配依赖',
  version_range VARCHAR(64) COMMENT '版本范围（如 [2.17.0,)），用于组件或版本型匹配',
  check_type VARCHAR(32) COMMENT '检查类型：component(组件版本)/config(配置项)',
  config_key VARCHAR(128) COMMENT '配置键（拍平后的点号路径）',
  config_value TEXT COMMENT '配置期望值（match_type=EQUALS 时使用）',
  -- 匹配类型：EQUALS（默认）/REGEX/IN_LIST/RANGE/VERSION_RANGE/自定义类型
  match_type VARCHAR(32) COMMENT '匹配类型：EQUALS/REGEX/IN_LIST/RANGE/VERSION_RANGE/自定义',
  -- 匹配参数：按 match_type 解析；REGEX=正则表达式；IN_LIST=JSON数组；RANGE=区间JSON；自定义类型可自定义JSON
  match_param TEXT COMMENT '匹配参数：按 match_type 解析（REGEX/IN_LIST/RANGE/自定义JSON）',
  create_user VARCHAR(64) COMMENT '创建人',
  create_time DATETIME COMMENT '创建时间',
  update_user VARCHAR(64) COMMENT '更新人',
  update_time DATETIME COMMENT '更新时间'
);

CREATE TABLE user_info (
  user_id VARCHAR(64) PRIMARY KEY COMMENT '用户ID',
  user_name VARCHAR(64) COMMENT '用户名',
  pass_word VARCHAR(256) COMMENT '密码（MD5摘要）',
  phone VARCHAR(32) COMMENT '手机号',
  role VARCHAR(32) COMMENT '角色（如 ADMIN/USER）',
  create_time DATETIME COMMENT '创建时间',
  create_user VARCHAR(64) COMMENT '创建人'
);

CREATE TABLE detection_result (
  result_id VARCHAR(64) PRIMARY KEY COMMENT '检测结果ID',
  project_id VARCHAR(64) COMMENT '项目ID/检测对象ID',
  env VARCHAR(32) COMMENT '环境标识（如 dev/uat/prod）',
  audit_id VARCHAR(64) COMMENT '审计ID（一次检测的唯一编号）',
  risk_level VARCHAR(16) COMMENT '整体风险等级（high/medium/low/none）',
  detect_time DATETIME COMMENT '检测时间',
  trigger_user VARCHAR(64) COMMENT '触发用户',
  trigger_type VARCHAR(32) COMMENT '触发类型（如 CI/Manual）'
);

CREATE TABLE violation_detail (
  detail_id VARCHAR(64) PRIMARY KEY COMMENT '违规明细ID',
  result_id VARCHAR(64) COMMENT '关联的检测结果ID',
  rule_id VARCHAR(64) COMMENT '命中的规则ID',
  config_key VARCHAR(128) COMMENT '配置键/检查项',
  expected_value TEXT COMMENT '期望值/版本范围',
  actual_value TEXT COMMENT '实际值/实际版本',
  violation_desc TEXT COMMENT '违规描述'
);

CREATE TABLE detected_component (
  component_id VARCHAR(64) PRIMARY KEY COMMENT '组件记录ID',
  project_id VARCHAR(64) COMMENT '项目ID/检测对象ID',
  component_name VARCHAR(128) COMMENT '组件名称（artifactId）',
  version VARCHAR(64) COMMENT '组件版本',
  source VARCHAR(128) COMMENT '来源（如 Maven POM）',
  detect_time DATETIME COMMENT '识别时间'
);



-- Seed test users (BCrypt passwords)
-- Password for both users: admin123 / user123 respectively
INSERT INTO user_info (user_id, user_name, pass_word, phone, role, create_time, create_user) VALUES
  ('u-admin-001', 'admin', 'e10adc3949ba59abbe56e057f20f883e', '13800000000', 'ADMIN', NOW(), 'system'),
  ('u-user-001', 'user', 'e10adc3949ba59abbe56e057f20f883e', '13900000000', 'USER', NOW(), 'system');

-- Baseline rules samples
-- 1) Redis must enable TLS
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-redis-001', 'high', 'redis', NULL, 'config', 'redis.tls.enabled', 'true', 'system', NOW());

-- 2) Spring Boot actuator must be disabled in prod
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-sb-001', 'medium', 'spring-boot', NULL, 'config', 'management.endpoints.web.exposure.include', 'none', 'system', NOW());

-- 3) log4j2 dependency version range (example)
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-log4j-001', 'high', 'log4j-core', '[2.17.0,)', 'component', NULL, NULL, 'system', NOW());


-- Common component baseline rules (market popular versions)
-- Spring Boot starters >= 3.0.0
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-sb-web-001', 'medium', 'spring-boot-starter-web', '[3.0.0,)', 'component', NULL, NULL, 'system', NOW());

-- Spring Boot Validation
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-sb-val-001', 'medium', 'spring-boot-starter-validation', '[3.0.0,)', 'component', NULL, NULL, 'system', NOW());

-- Spring Security
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-sb-sec-001', 'medium', 'spring-boot-starter-security', '[3.0.0,)', 'component', NULL, NULL, 'system', NOW());

-- Spring Cloud 2022.0.3 and above
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-sc-lb-001', 'medium', 'spring-cloud-loadbalancer', '[2022.0.3,)', 'component', NULL, NULL, 'system', NOW());

-- Spring Cloud Alibaba Nacos Discovery >= 2022.0.0.0-RC2
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-sca-nacos-001', 'medium', 'spring-cloud-starter-alibaba-nacos-discovery', '[2022.0.0.0-RC2,)', 'component', NULL, NULL, 'system', NOW());

-- MyBatis-Plus >= 3.5.3.1
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-mp-001', 'medium', 'mybatis-plus-boot-starter', '[3.5.3.1,)', 'component', NULL, NULL, 'system', NOW());

-- MySQL Connector/J >= 8.0.33
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-mysql-001', 'high', 'mysql-connector-j', '[8.0.33,)', 'component', NULL, NULL, 'system', NOW());

-- Redisson Spring Boot Starter >= 3.23.0
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-redisson-001', 'medium', 'redisson-spring-boot-starter', '[3.23.0,)', 'component', NULL, NULL, 'system', NOW());

-- Fastjson2 >= 2.0.36
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-fjson2-001', 'high', 'fastjson2', '[2.0.36,)', 'component', NULL, NULL, 'system', NOW());

-- ShardingSphere JDBC Core >= 5.3.2
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-ss-001', 'medium', 'shardingsphere-jdbc-core', '[5.3.2,)', 'component', NULL, NULL, 'system', NOW());

-- JJWT >= 0.11.5
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-jjwt-001', 'medium', 'jjwt-api', '[0.11.5,)', 'component', NULL, NULL, 'system', NOW());

-- Config baselines
-- Springdoc API docs disabled in prod
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-sd-docs-001', 'low', NULL, NULL, 'config', 'springdoc.api-docs.enabled', 'false', 'system', NOW());

-- Actuator health/open endpoints not exposed by default
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-actuator-002', 'medium', NULL, NULL, 'config', 'management.endpoints.web.exposure.include', 'none', 'system', NOW());

-- Disable JPA Open-In-View (if applicable)
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('rule-jpa-oiv-001', 'low', NULL, NULL, 'config', 'spring.jpa.open-in-view', 'false', 'system', NOW());

-- MyBatis-Plus 配置项规则示例
-- 注意：version_range 字段的使用说明：
-- 1. 对于 checkType = "component" 的规则，version_range 表示组件版本要求
-- 2. 对于 checkType = "config" 的规则：
--    - 如果 version_range 不为空，表示该配置项规则仅适用于该版本范围的组件
--    - 如果 version_range 为空，表示该配置项规则适用于所有版本（版本通用）

-- MyBatis-Plus 配置项规则（版本特定：仅适用于 3.5.3 及以上版本）
-- 关闭控制台 Banner（仅适用于 3.5.3+）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1001', 'low', 'mybatis-plus-boot-starter', '[3.5.3,)', 'config', 'mybatis-plus.global-config.banner', 'false', 'system', NOW());

-- 驼峰与下划线自动映射（适用于 3.5.3+）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1002', 'medium', 'mybatis-plus-boot-starter', '[3.5.3,)', 'config', 'mybatis-plus.configuration.map-underscore-to-camel-case', 'true', 'system', NOW());

-- 关闭二级缓存（适用于 3.5.3+）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1003', 'medium', 'mybatis-plus-boot-starter', '[3.5.3,)', 'config', 'mybatis-plus.configuration.cache-enabled', 'false', 'system', NOW());

-- 主键策略统一为 ASSIGN_ID（适用于 3.5.3+）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1004', 'medium', 'mybatis-plus-boot-starter', '[3.5.3,)', 'config', 'mybatis-plus.global-config.db-config.id-type', 'assign_id', 'system', NOW());

-- 逻辑删除字段约定（适用于 3.5.3+）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1005', 'low', 'mybatis-plus-boot-starter', '[3.5.3,)', 'config', 'mybatis-plus.global-config.db-config.logic-delete-field', 'deleted', 'system', NOW());

-- 逻辑删除值（适用于 3.5.3+）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1006', 'low', 'mybatis-plus-boot-starter', '[3.5.3,)', 'config', 'mybatis-plus.global-config.db-config.logic-delete-value', '1', 'system', NOW());

-- 逻辑未删除值（适用于 3.5.3+）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1007', 'low', 'mybatis-plus-boot-starter', '[3.5.3,)', 'config', 'mybatis-plus.global-config.db-config.logic-not-delete-value', '0', 'system', NOW());

-- Mapper XML 位置约定（版本通用，适用于所有版本）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1008', 'low', 'mybatis-plus-boot-starter', NULL, 'config', 'mybatis-plus.mapper-locations', 'classpath*:mapper/**/*.xml', 'system', NOW());

-- 生产环境关闭 SQL 日志（版本通用）
INSERT INTO baseline_rule (rule_id, rule_level, component_name, version_range, check_type, config_key, config_value, create_user, create_time)
VALUES ('mp-rule-1009', 'low', 'mybatis-plus-boot-starter', NULL, 'config', 'mybatis-plus.configuration.log-impl', 'org.apache.ibatis.logging.nologging.NoLoggingImpl', 'system', NOW());

