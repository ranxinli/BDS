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


-- ===========================================================
-- 规则类型 matchParam JSON 格式专项测试数据（6 种匹配类型全覆盖）
-- ===========================================================
INSERT INTO baseline_rule (
    rule_id, rule_level, check_type, component_name, config_key, match_type, match_param, create_user
) VALUES
    -- 1) EQUALS：JSON 对象 & 简单字符串
    ('RULE_JSON_EQ_OBJ', 'medium', 'config', 'common', 'spring.profiles.active', 'EQUALS',
        '{"expected":"prod","caseSensitive":false}', 'qa_user'),
    ('RULE_JSON_EQ_STR', 'low', 'config', 'common', 'app.feature.enabled', 'EQUALS',
        '"true"', 'qa_user'),

    -- 2) REGEX：JSON 对象（含 flags）
    ('RULE_JSON_REGEX_OBJ', 'medium', 'config', 'common', 'logging.file.name', 'REGEX',
        JSON_OBJECT('pattern', '.*\\\\.log$', 'flags', 'i'), 'qa_user'),

    -- 3) IN_LIST：JSON 数组 + JSON 字符串（使用 JSON_QUOTE）
    ('RULE_JSON_INLIST_ARR', 'high', 'config', 'common', 'logging.level.root', 'IN_LIST',
        '["INFO","WARN","ERROR"]', 'qa_user'),
    ('RULE_JSON_INLIST_STR', 'medium', 'config', 'common', 'spring.profiles.active', 'IN_LIST',
        JSON_QUOTE('["dev","test","prod"]'), 'qa_user'),

    -- 4) RANGE：JSON 对象 + JSON 字符串
    ('RULE_JSON_RANGE_OBJ', 'medium', 'config', 'common', 'server.port', 'RANGE',
        '{"min":8000,"max":9000,"inclusiveMin":true,"inclusiveMax":false}', 'qa_user'),
    ('RULE_JSON_RANGE_STR', 'low', 'config', 'common', 'spring.threads.core', 'RANGE',
        JSON_QUOTE('{"min":1,"max":10,"inclusiveMin":true,"inclusiveMax":true}'), 'qa_user'),

    -- 5) VERSION_RANGE：JSON 字符串 + JSON 对象
    ('RULE_JSON_VER_STR', 'high', 'component', 'spring-boot-starter-web', NULL, 'VERSION_RANGE',
        '"[2.2.0,3.0.0)"', 'qa_user'),
    ('RULE_JSON_VER_OBJ', 'medium', 'component', 'fastjson2', NULL, 'VERSION_RANGE',
        '{"range":"[2.0.60,)"}', 'qa_user'),

    -- 6) CUSTOM：JSON 对象（可扩展自定义逻辑）
    ('RULE_JSON_CUSTOM', 'medium', 'config', 'common', 'server.port', 'CUSTOM',
        '{"type":"portCheck","required":true,"allowRange":[8080,9000]}', 'qa_user');


-- ===========================================================
-- 常用组件版本 / 配置项基线示例（用于模拟真实场景）
-- ===========================================================
INSERT INTO baseline_rule (
    rule_id, rule_level, check_type, component_name, config_key, match_type, match_param, create_user
) VALUES
    -- 组件版本：Spring Boot、MySQL、Redis 等
    ('RULE_COMP_SBOOT_PARENT', 'high', 'component', 'spring-boot-starter-parent', NULL, 'VERSION_RANGE',
        '"[2.7.5,3.1.0)"', 'arch_bot'),
    ('RULE_COMP_MYSQL_DRIVER', 'medium', 'component', 'mysql-connector-java', NULL, 'VERSION_RANGE',
        '{"range":"[8.0.28,)"}', 'arch_bot'),
    ('RULE_COMP_REDIS_CLIENT', 'low', 'component', 'lettuce-core', NULL, 'VERSION_RANGE',
        '"[6.2.0,)"', 'arch_bot'),
    ('RULE_COMP_KAFKA_CLIENT', 'medium', 'component', 'kafka-clients', NULL, 'VERSION_RANGE',
        '"[3.3.1,3.5.0)"', 'arch_bot'),
    ('RULE_COMP_GUAVA', 'low', 'component', 'guava', NULL, 'IN_LIST',
        '["31.1-jre","32.1.2-jre","33.0.0-jre"]', 'arch_bot'),
    ('RULE_COMP_SENTRY', 'medium', 'component', 'sentry', NULL, 'VERSION_RANGE',
        '"[6.0.0,7.0.0)"', 'arch_bot'),

    -- 通用配置：日志、线程池、数据库、缓存等
    ('RULE_CFG_LOG_PATTERN', 'medium', 'config', 'common', 'logging.pattern.console', 'REGEX',
        '{"pattern":"%d{yyyy-MM-dd HH:mm:ss}.+","flags":"s"}', 'arch_bot'),
    ('RULE_CFG_LOG_LEVEL', 'high', 'config', 'common', 'logging.level.root', 'IN_LIST',
        '["INFO","WARN","ERROR"]', 'arch_bot'),
    ('RULE_CFG_SERVER_PORT', 'medium', 'config', 'common', 'server.port', 'RANGE',
        '{"min":8000,"max":8999,"inclusiveMin":true,"inclusiveMax":true}', 'arch_bot'),
    ('RULE_CFG_THREAD_POOL_CORE', 'low', 'config', 'common', 'spring.task.execution.pool.core-size', 'RANGE',
        '{"min":4,"max":32,"inclusiveMin":true,"inclusiveMax":true}', 'arch_bot'),
    ('RULE_CFG_THREAD_POOL_MAX', 'low', 'config', 'common', 'spring.task.execution.pool.max-size', 'RANGE',
        '{"min":8,"max":64,"inclusiveMin":true,"inclusiveMax":true}', 'arch_bot'),
    ('RULE_CFG_DATASOURCE_URL', 'medium', 'config', 'common', 'spring.datasource.url', 'REGEX',
        '{"pattern":"jdbc:mysql://.+(:3306)/.+","flags":"i"}', 'arch_bot'),
    ('RULE_CFG_DATASOURCE_DRIVER', 'medium', 'config', 'common', 'spring.datasource.driver-class-name', 'EQUALS',
        '"com.mysql.cj.jdbc.Driver"', 'arch_bot'),
    ('RULE_CFG_DATASOURCE_HIKARI_MIN', 'low', 'config', 'common', 'spring.datasource.hikari.minimum-idle', 'RANGE',
        '{"min":5,"max":20,"inclusiveMin":true,"inclusiveMax":true}', 'arch_bot'),
    ('RULE_CFG_DATASOURCE_HIKARI_MAX', 'medium', 'config', 'common', 'spring.datasource.hikari.maximum-pool-size', 'RANGE',
        '{"min":10,"max":50,"inclusiveMin":true,"inclusiveMax":true}', 'arch_bot'),
    ('RULE_CFG_REDIS_TIMEOUT', 'medium', 'config', 'common', 'spring.redis.timeout', 'RANGE',
        '{"min":2000,"max":15000,"inclusiveMin":true,"inclusiveMax":true}', 'arch_bot'),
    ('RULE_CFG_REDIS_SSL', 'low', 'config', 'common', 'spring.redis.ssl', 'EQUALS',
        '"true"', 'arch_bot'),
    ('RULE_CFG_MQ_TYPE', 'medium', 'config', 'common', 'mq.type', 'IN_LIST',
        JSON_QUOTE('["rocketmq","kafka","rabbitmq"]'), 'arch_bot'),

    -- profile 相关：保证生产环境参数
    ('RULE_CFG_PROFILE_PROD', 'high', 'config', 'common', 'spring.profiles.active', 'EQUALS',
        '{"expected":"prod","caseSensitive":false}', 'arch_bot'),
    ('RULE_CFG_PROFILE_LIST', 'medium', 'config', 'common', 'spring.profiles.group.prod', 'IN_LIST',
        JSON_QUOTE('["prod","prod,gray"]'), 'arch_bot'),

    -- 安全类配置
    ('RULE_CFG_ACTUATOR_EXPOSED', 'high', 'config', 'common', 'management.endpoints.web.exposure.include', 'IN_LIST',
        JSON_QUOTE('["health","info","health,info"]'), 'arch_bot'),
    ('RULE_CFG_ENDPOINTS_SECURED', 'medium', 'config', 'common', 'management.endpoints.web.exposure.exclude', 'REGEX',
        '{"pattern":".*(env|beans).*","flags":"i"}', 'arch_bot'),
    ('RULE_CFG_JWT_SECRET', 'high', 'config', 'common', 'security.jwt.secret', 'REGEX',
        '{"pattern":"^[A-Za-z0-9]{32,}$","flags":""}', 'arch_bot'),

    -- 自定义检查示例
    ('RULE_CFG_CUSTOM_PORT', 'medium', 'config', 'common', 'server.port', 'CUSTOM',
        '{"type":"portCheck","required":true,"allowRange":[8000,9000]}', 'arch_bot'),
    ('RULE_CFG_CUSTOM_URL', 'low', 'config', 'common', 'gateway.whitelist', 'CUSTOM',
        '{"type":"urlListCheck","required":true}', 'arch_bot');

