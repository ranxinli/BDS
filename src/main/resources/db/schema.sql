CREATE DATABASE IF NOT EXISTS baseline CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE baseline;

CREATE TABLE baseline_rule (
  rule_id VARCHAR(64) PRIMARY KEY,
  rule_level VARCHAR(32),
  component_name VARCHAR(128),
  version_range VARCHAR(64),
  check_type VARCHAR(32),
  config_key VARCHAR(128),
  config_value TEXT,
  create_user VARCHAR(64),
  create_time DATETIME,
  update_user VARCHAR(64),
  update_time DATETIME
);

CREATE TABLE user_info (
  user_id VARCHAR(64) PRIMARY KEY,
  user_name VARCHAR(64),
  pass_word VARCHAR(256),
  phone VARCHAR(32),
  role VARCHAR(32),
  create_time DATETIME,
  create_user VARCHAR(64)
);

CREATE TABLE detection_result (
  result_id VARCHAR(64) PRIMARY KEY,
  project_id VARCHAR(64),
  env VARCHAR(32),
  audit_id VARCHAR(64),
  risk_level VARCHAR(16),
  detect_time DATETIME,
  trigger_user VARCHAR(64),
  trigger_type VARCHAR(32)
);

CREATE TABLE violation_detail (
  detail_id VARCHAR(64) PRIMARY KEY,
  result_id VARCHAR(64),
  rule_id VARCHAR(64),
  config_key VARCHAR(128),
  expected_value TEXT,
  actual_value TEXT,
  violation_desc TEXT
);

CREATE TABLE detected_component (
  component_id VARCHAR(64) PRIMARY KEY,
  project_id VARCHAR(64),
  component_name VARCHAR(128),
  version VARCHAR(64),
  source VARCHAR(128),
  detect_time DATETIME
);

CREATE TABLE audit_log (
  log_id VARCHAR(64) PRIMARY KEY,
  operate_type VARCHAR(64),
  operate_user VARCHAR(64),
  operate_content TEXT,
  operate_time DATETIME,
  ip VARCHAR(64)
);

-- Seed test users (BCrypt passwords)
-- Password for both users: admin123 / user123 respectively
INSERT INTO user_info (user_id, user_name, pass_word, phone, role, create_time, create_user) VALUES
  ('u-admin-001', 'admin', '$2a$10$Q9vM3qv6d2s2p8c5p9o8lO4qkqVn2T0x1wGxw8yQpNw3Cj7bW1b5y', '13800000000', 'ADMIN', NOW(), 'system'),
  ('u-user-001', 'user', '$2a$10$k0xVQdWQ1sK8iOQzv8eGNeY8kKxwXh7g1Gzqz2m7S8b9n4LhJ5FZ2', '13900000000', 'USER', NOW(), 'system');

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

