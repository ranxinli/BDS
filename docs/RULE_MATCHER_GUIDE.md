# RuleMatcher 规则数据初始化指南

本文档结合 `RuleMatcher.java` 的实现，说明 `baseline_rule.match_type` 与 `match_param` 在数据库中的存储要求，并提供示例 SQL，方便初始化测试或正式基线数据。

> **字段说明**
>
> - `check_type = component`：用于组件版本/依赖校验 (`component_name` = artifactId)。
> - `check_type = config`：用于配置项校验 (`config_key` = 点号路径)。
> - `match_param` 字段类型为 **JSON**，因此必须写入合法 JSON 值：可以是 JSON 对象、数组或字符串。  
>   - 写入 JSON 字符串时，推荐使用 `JSON_QUOTE('原始字符串')`，避免转义错误。

---

## 1. EQUALS

- **用途**：实际值与期望值相等（支持大小写敏感/不敏感）。
- **`match_param` 格式**：
  1. 简单 JSON 字符串：`"prod"`、`"true"` 等。
  2. JSON 对象：`{"expected":"prod","caseSensitive":false}`。
- **示例 SQL**
```sql
INSERT INTO baseline_rule (...)
VALUES ('RULE_EQ_PROFILE', 'medium', 'config', 'common', 'spring.profiles.active',
        'EQUALS', '{"expected":"prod","caseSensitive":false}', 'system');
```

## 2. REGEX

- **用途**：正则匹配（Java `Pattern` 语法）。
- **`match_param` 格式**：
  1. JSON 字符串：`".*"`、`"^2\\\\.7\\\\..*$"` 等。
  2. JSON 对象：`{"pattern":".*\\\\.log$","flags":"im"}`。`flags` 支持 `i/m/s`。
  3. 对象写法推荐使用 `JSON_OBJECT('pattern', '...', 'flags', '...')` 生成。
- **示例 SQL**
```sql
INSERT INTO baseline_rule (...)
VALUES ('RULE_REGEX_LOG', 'medium', 'config', 'common', 'logging.file.name',
        'REGEX', JSON_OBJECT('pattern', '.*\\\\.log$', 'flags', 'i'), 'system');
```

## 3. IN_LIST

- **用途**：值必须包含在列表中。
- **`match_param` 格式**：
  1. JSON 数组：`["INFO","WARN","ERROR"]`。
  2. JSON 字符串（内容为数组）：`JSON_QUOTE('["dev","test","prod"]')`。
- **示例 SQL**
```sql
INSERT INTO baseline_rule (...)
VALUES ('RULE_LIST_LOG_LEVEL', 'high', 'config', 'common', 'logging.level.root',
        'IN_LIST', '["INFO","WARN","ERROR"]', 'system');
```

## 4. RANGE

- **用途**：数值区间匹配（支持最小/最大、是否包含边界）。
- **`match_param` 格式**：
  1. JSON 对象：`{"min":8000,"max":9000,"inclusiveMin":true,"inclusiveMax":false}`。
  2. JSON 字符串：`JSON_QUOTE('{"min":1,"max":10}')`。
- **示例 SQL**
```sql
INSERT INTO baseline_rule (...)
VALUES ('RULE_RANGE_PORT', 'medium', 'config', 'common', 'server.port',
        'RANGE', '{"min":8000,"max":9000,"inclusiveMin":true,"inclusiveMax":true}', 'system');
```

## 5. VERSION_RANGE

- **用途**：语义版本范围匹配。支持格式：`[min,)`、`(min,)`、`[,max]`、`[,max)`、`[min,max]` 等。
- **`match_param` 格式**：
  1. 纯字符串（推荐 JSON 字符串形式）：`"[2.2.0,3.0.0)"`。
  2. JSON 对象：`{"range":"[2.0.0,)"}`
- **示例 SQL**
```sql
INSERT INTO baseline_rule (...)
VALUES ('RULE_VER_SBOOT', 'high', 'component', 'spring-boot-starter-parent', NULL,
        'VERSION_RANGE', '"[2.7.5,3.1.0)"', 'system');
```

## 6. CUSTOM

- **用途**：自定义逻辑。当前 `RuleMatcher` 仅记录警告，需根据业务扩展。
- **`match_param` 格式**：建议使用 JSON 对象，约定自定义字段。
- **示例 SQL**
```sql
INSERT INTO baseline_rule (...)
VALUES ('RULE_CUSTOM_PORT', 'medium', 'config', 'common', 'server.port',
        'CUSTOM', '{"type":"portCheck","required":true,"allowRange":[8000,9000]}', 'system');
```

---

## 7. 常见问题 & 建议

1. **非法 JSON**：MySQL 报错 `Invalid JSON text` 多因未正确转义引号或反斜杠。  
   - 避免手写多层 `\`，优先使用 `JSON_OBJECT` / `JSON_ARRAY` / `JSON_QUOTE`。
2. **match_param 为空**：`RuleMatcher` 会直接判定不匹配并输出警告，初始化时必须填写。
3. **组件规则默认匹配类型**：若 `match_type` 为空，`RuleMatcher` 在组件检查中会默认为 `VERSION_RANGE`，建议在数据侧明确填写。
4. **配置规则默认大小写**：`EQUALS` 在未指定 `caseSensitive` 时默认区分大小写；若需要忽略大小写请显式设置。
5. **自定义类型**：`CUSTOM` 未实现匹配逻辑，但 `match_param` 仍建议使用 JSON 对象，便于后期扩展。

---

## 8. 快速校验

- 可通过以下 SQL 快速验证 JSON 是否合法：
```sql
SELECT JSON_VALID(match_param) FROM baseline_rule WHERE rule_id = 'RULE_ID';
```
- 若返回 `0`，说明 `match_param` 存在语法问题，请使用 `JSON_OBJECT/JSON_QUOTE` 重新写入。

---

通过以上约定，可以一致地初始化基线规则，确保 `RuleMatcher` 在检测流程中正常解析、匹配并输出结果。若需要更多示例，可参考 `baseline-bds/src/main/resources/db/schema.sql` 中的测试数据区段。


