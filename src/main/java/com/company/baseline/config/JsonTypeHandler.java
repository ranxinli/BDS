package com.company.baseline.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * JSON 类型处理器
 * 用于处理 MySQL JSON 类型字段与 Java String 之间的转换
 * 
 * 功能：
 * 1. 验证传入的字符串是否为有效的 JSON
 * 2. 如果不是有效 JSON，尝试规范化（如简单字符串包装为 JSON 字符串）
 * 3. 确保存储到数据库的是有效的 JSON 格式
 */
@MappedTypes(String.class)
@Slf4j
public class JsonTypeHandler extends BaseTypeHandler<String> {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
            throws SQLException {
        // 规范化 JSON 字符串，确保是有效的 JSON 格式
        String normalizedJson = normalizeJson(parameter);
        // MySQL 的 JSON 类型可以直接接受字符串
        // MySQL JDBC 驱动会自动将字符串转换为 JSON 类型
        ps.setString(i, normalizedJson);
    }

    /**
     * 规范化 JSON 字符串，确保是有效的 JSON 格式
     * 
     * @param input 输入的字符串
     * @return 规范化的 JSON 字符串
     */
    private String normalizeJson(String input) {
        if (input == null || input.isBlank()) {
            return "null";
        }

        String trimmed = input.trim();

        // 如果已经是有效的 JSON（对象或数组），验证后返回
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            // JSON 对象
            try {
                objectMapper.readTree(trimmed);
                return trimmed;
            } catch (Exception e) {
                log.warn("Invalid JSON object: {}, will wrap as string", trimmed);
                // 无效的 JSON 对象，包装为字符串
                return wrapAsJsonString(trimmed);
            }
        }

        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            // JSON 数组
            try {
                objectMapper.readTree(trimmed);
                return trimmed;
            } catch (Exception e) {
                log.warn("Invalid JSON array: {}, will wrap as string", trimmed);
                // 无效的 JSON 数组（如版本范围表达式 [3.0.0,)），包装为字符串
                return wrapAsJsonString(trimmed);
            }
        }

        // 如果已经是 JSON 字符串格式（以双引号开头和结尾）
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            // 验证是否是有效的 JSON 字符串
            try {
                // 尝试解析整个字符串作为 JSON（包括引号）
                objectMapper.readTree(trimmed);
                return trimmed;
            } catch (Exception e) {
                // 可能是转义问题，尝试解析内容
                try {
                    String content = trimmed.substring(1, trimmed.length() - 1);
                    objectMapper.readTree("\"" + content + "\"");
                    return trimmed;
                } catch (Exception e2) {
                    log.warn("Invalid JSON string format: {}, will re-wrap", trimmed);
                    return wrapAsJsonString(trimmed.substring(1, trimmed.length() - 1));
                }
            }
        }

        // 尝试解析为 JSON 原始值（数字、布尔值、null）
        try {
            objectMapper.readTree(trimmed);
            return trimmed;
        } catch (Exception e) {
            // 不是有效的 JSON，将其包装为 JSON 字符串
            return wrapAsJsonString(trimmed);
        }
    }

    /**
     * 将字符串包装为 JSON 字符串格式，并转义特殊字符
     */
    private String wrapAsJsonString(String str) {
        // 转义特殊字符
        String escaped = str
                .replace("\\", "\\\\")  // 先转义反斜杠
                .replace("\"", "\\\"")  // 转义双引号
                .replace("\n", "\\n")    // 转义换行符
                .replace("\r", "\\r")    // 转义回车符
                .replace("\t", "\\t")    // 转义制表符
                .replace("\b", "\\b")    // 转义退格符
                .replace("\f", "\\f");   // 转义换页符
        return "\"" + escaped + "\"";
    }


    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        // 从 JSON 类型字段读取字符串
        String json = rs.getString(columnName);
        return json;
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        // 从 JSON 类型字段读取字符串
        String json = rs.getString(columnIndex);
        return json;
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        // 从 JSON 类型字段读取字符串
        String json = cs.getString(columnIndex);
        return json;
    }
}

