CREATE DATABASE IF NOT EXISTS baseline CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE baseline;

CREATE TABLE baseline_rule (
  rule_id VARCHAR(64) PRIMARY KEY COMMENT '规则唯一标识',
  rule_level VARCHAR(32) COMMENT '规则级别：high / medium / low',
  check_type VARCHAR(32) COMMENT '检查类型：component(组件版本) / config(配置项)',
  component_name VARCHAR(128) COMMENT '组件名称（artifactId），component检查使用',
  config_key VARCHAR(256) COMMENT '配置项键名（点号路径），config检查使用',

  match_type VARCHAR(32) COMMENT '匹配类型：EQUALS / REGEX / IN_LIST / RANGE / VERSION_RANGE / CUSTOM',
  match_param JSON COMMENT '匹配参数（格式随 match_type 而变）',

  create_user VARCHAR(64),
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_user VARCHAR(64),
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) COMMENT='组件与配置基线规则表';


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
  trigger_type VARCHAR(32) COMMENT '触发类型（如 CI/Manual）',
  git_path VARCHAR(500) COMMENT 'Git路径（用于历史记录查询）',
  branch VARCHAR(100) COMMENT '分支名（用于历史记录查询）'
);

-- 添加索引以优化查询性能
CREATE INDEX idx_git_path ON detection_result(git_path);
CREATE INDEX idx_detect_time ON detection_result(detect_time);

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

-- 插入测试用户数据
-- admin 密码: 123456 (MD5: e10adc3949ba59abbe56e057f20f883e)
-- user 密码: user123 (MD5: 6ad14ba9986e3615423dfca256d04e3f)
INSERT INTO user_info (user_id, user_name, pass_word, phone, role, create_time, create_user) VALUES
  ('u-admin-001', 'admin', 'e10adc3949ba59abbe56e057f20f883e', '13800000000', 'ADMIN', NOW(), 'system'),
  ('u-user-001', 'user', '6ad14ba9986e3615423dfca256d04e3f', '13900000000', 'USER', NOW(), 'system');


INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178305', 'high', 'config', 'log', 'ranxin.cn', 'EQUALS', '\"abc\"', 'admin', '2025-11-21 10:05:03', NULL, '2025-11-21 02:05:03');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178306', 'high', 'config', 'common', 'management.endpoints.web.exposure.include', 'IN_LIST', '\"[\\\"health\\\",\\\"info\\\",\\\"health,info\\\",\\\"*\\\"]\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-20 00:39:03');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178307', 'medium', 'config', 'common', 'server.port', 'RANGE', '{\"max\": 9000, \"min\": 8000, \"inclusiveMax\": true, \"inclusiveMin\": true}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 09:13:59');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178308', 'low', 'config', 'common', 'gateway.whitelist', 'CUSTOM', '{\"type\": \"urlListCheck\", \"required\": true}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178309', 'medium', 'config', 'common', 'spring.datasource.driver-class-name', 'EQUALS', '\"com.mysql.jdbc.Driver\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-20 00:39:22');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178310', 'medium', 'config', 'common', 'spring.datasource.hikari.maximum-pool-size', 'RANGE', '{\"max\": 50, \"min\": 10, \"inclusiveMax\": true, \"inclusiveMin\": true}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178311', 'low', 'config', 'common', 'spring.datasource.hikari.minimum-idle', 'RANGE', '{\"max\": 20, \"min\": 5, \"inclusiveMax\": true, \"inclusiveMin\": true}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178312', 'medium', 'config', 'common', 'spring.datasource.url', 'REGEX', '{\"flags\": \"i\", \"pattern\": \"jdbc:mysql://.+(:3306)/.+\"}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178313', 'medium', 'config', 'common', 'management.endpoints.web.exposure.exclude', 'REGEX', '{\"flags\": \"i\", \"pattern\": \".*(env|beans).*\"}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178314', 'high', 'config', 'common', 'security.jwt.secret', 'REGEX', '{\"flags\": \"\", \"pattern\": \"^[A-Za-z0-9]{32,}$\"}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178315', 'high', 'config', 'common', 'logging.level.root', 'IN_LIST', '[\"INFO\", \"WARN\", \"ERROR\"]', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178316', 'medium', 'config', 'common', 'logging.pattern.console', 'REGEX', '{\"flags\": \"s\", \"pattern\": \"%d{yyyy-MM-dd HH:mm:ss}.+\"}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178317', 'medium', 'config', 'common', 'mq.type', 'IN_LIST', '\"[\\\"rocketmq\\\",\\\"kafka\\\",\\\"rabbitmq\\\"]\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178318', 'medium', 'config', 'common', 'spring.profiles.group.prod', 'IN_LIST', '\"[\\\"prod\\\",\\\"prod,gray\\\"]\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178319', 'high', 'config', 'common', 'spring.profiles.active', 'EQUALS', '\"dev\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 09:18:24');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178320', 'low', 'config', 'common', 'spring.redis.ssl', 'EQUALS', '\"true\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178321', 'medium', 'config', 'common', 'spring.redis.timeout', 'RANGE', '{\"max\": 15000, \"min\": 2000, \"inclusiveMax\": true, \"inclusiveMin\": true}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178322', 'medium', 'config', 'common', 'server.port', 'RANGE', '{\"max\": 8999, \"min\": 8000, \"inclusiveMax\": true, \"inclusiveMin\": true}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178323', 'low', 'config', 'common', 'spring.task.execution.pool.core-size', 'RANGE', '{\"max\": 32, \"min\": 4, \"inclusiveMax\": true, \"inclusiveMin\": true}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178324', 'low', 'config', 'common', 'spring.task.execution.pool.max-size', 'RANGE', '{\"max\": 64, \"min\": 8, \"inclusiveMax\": true, \"inclusiveMin\": true}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178325', 'low', 'component', 'guava', NULL, 'IN_LIST', '[\"31.1-jre\", \"32.1.2-jre\", \"33.0.0-jre\", \"31.0.1-jre\"]', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-20 00:40:57');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178326', 'medium', 'component', 'kafka-clients', NULL, 'VERSION_RANGE', '\"[3.3.1,3.5.0)\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178327', 'medium', 'component', 'mysql-connector-java', NULL, 'VERSION_RANGE', '{\"range\": \"[8.0.28,)\"}', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178328', 'low', 'component', 'lettuce-core', NULL, 'VERSION_RANGE', '\"[6.2.0,)\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178329', 'high', 'component', 'spring-boot-starter-parent', NULL, 'VERSION_RANGE', '\"[2.7.5,3.1.0)\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178330', 'medium', 'component', 'sentry', NULL, 'VERSION_RANGE', '\"[6.0.0,7.0.0)\"', 'arch_bot', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178331', 'medium', 'config', 'common', 'spring.profiles.active', 'EQUALS', '{\"expected\": \"dev\", \"caseSensitive\": false}', 'qa_user', '2025-11-19 08:55:36', 'admin', '2025-11-21 09:10:29');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178332', 'low', 'config', 'common', 'app.feature.enabled', 'EQUALS', '\"true\"', 'qa_user', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178333', 'high', 'config', 'common', 'logging.level.root', 'IN_LIST', '[\"INFO\", \"WARN\", \"ERROR\"]', 'qa_user', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178334', 'medium', 'config', 'common', 'spring.profiles.active', 'IN_LIST', '\"[\\\"dev\\\",\\\"test\\\",\\\"prod\\\"]\"', 'qa_user', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178335', 'medium', 'config', 'common', 'server.port', 'RANGE', '{\"max\": 9000, \"min\": 8000, \"inclusiveMax\": false, \"inclusiveMin\": true}', 'qa_user', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178336', 'low', 'config', 'common', 'spring.threads.core', 'RANGE', '\"{\\\"min\\\":1,\\\"max\\\":10,\\\"inclusiveMin\\\":true,\\\"inclusiveMax\\\":true}\"', 'qa_user', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178337', 'medium', 'config', 'common', 'logging.file.name', 'REGEX', '{\"flags\": \"i\", \"pattern\": \".*\\\\\\\\.log$\"}', 'qa_user', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178338', 'medium', 'component', 'fastjson2', NULL, 'VERSION_RANGE', '{\"range\": \"[2.0.60,)\"}', 'qa_user', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');
INSERT INTO `baseline_rule`(`rule_id`, `rule_level`, `check_type`, `component_name`, `config_key`, `match_type`, `match_param`, `create_user`, `create_time`, `update_user`, `update_time`) VALUES ('1991689281134178339', 'high', 'component', 'spring-boot-starter-web', NULL, 'VERSION_RANGE', '\"[2.2.0,3.0.0)\"', 'qa_user', '2025-11-19 08:55:36', NULL, '2025-11-19 08:55:36');

