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

-- 插入测试用户数据
-- admin 密码: 123456 (MD5: e10adc3949ba59abbe56e057f20f883e)
-- user 密码: user123 (MD5: 6ad14ba9986e3615423dfca256d04e3f)
INSERT INTO user_info (user_id, user_name, pass_word, phone, role, create_time, create_user) VALUES
  ('u-admin-001', 'admin', 'e10adc3949ba59abbe56e057f20f883e', '13800000000', 'ADMIN', NOW(), 'system'),
  ('u-user-001', 'user', '6ad14ba9986e3615423dfca256d04e3f', '13900000000', 'USER', NOW(), 'system');

INSERT INTO baseline_rule (
    rule_id, rule_level, check_type, component_name, match_type, match_param, create_user
) VALUES
      ('rule_comp_log4j', 'high', 'component', 'log4j-core', 'VERSION_RANGE', '"[2.17.0,)"', 'admin'),
      ('rule_comp_fastjson', 'high', 'component', 'fastjson', 'VERSION_RANGE', '"[1.2.83,)"', 'admin'),
      ('rule_comp_spring', 'medium', 'component', 'spring-boot', 'VERSION_RANGE', '"[2.7.0,3.2.0)"', 'admin');


INSERT INTO baseline_rule (
    rule_id, rule_level, check_type, config_key, match_type, match_param, create_user
) VALUES
      ('rule_cfg_log_level', 'medium', 'config', 'logging.level.root', 'IN_LIST', '["INFO","WARN","ERROR"]', 'admin'),
      ('rule_cfg_debug', 'low', 'config', 'app.debug', 'EQUALS', '"false"', 'admin'),
      ('rule_cfg_server_port', 'medium', 'config', 'server.port', 'RANGE', '{"min":8080,"max":9000}', 'admin'),
      ('rule_cfg_datasource_url', 'high', 'config', 'spring.datasource.url', 'REGEX', '"jdbc:mysql://.+"', 'admin');


INSERT INTO baseline_rule (
    rule_id, rule_level, check_type, component_name, config_key, match_type, match_param, create_user
) VALUES
-- ✅ 精确匹配（配置项，要求 app.debug=false）
('cfg_001', 'low', 'config', NULL, 'app.debug', 'EQUALS', '"false"', 'admin'),

-- ✅ 正则匹配（配置项，日志文件路径）
('cfg_002', 'medium', 'config', NULL, 'logging.file.name', 'REGEX', '".*\\.log$"', 'admin'),

-- ✅ 枚举匹配（配置项，日志级别）
('cfg_003', 'medium', 'config', NULL, 'logging.level.root', 'IN_LIST', '["INFO","WARN","ERROR"]', 'admin'),

-- ✅ 数值范围（配置项，端口范围）
('cfg_004', 'medium', 'config', NULL, 'server.port', 'RANGE', '{"min":8000,"max":9000}', 'admin'),

-- ✅ 版本范围（组件）
('comp_001', 'high', 'component', 'log4j-core', NULL, 'VERSION_RANGE', '"[2.17.0,)"', 'admin'),

-- ✅ 自定义匹配（配置项，自定义类型端口检测）
('cfg_005', 'custom', 'config', NULL, 'server.port', 'CUSTOM', '{"type":"portCheck","allowRange":[8080,9000],"required":true}', 'admin');
