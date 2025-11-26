package com.company.baseline.filter;

import com.company.baseline.config.JwtUtil;
import com.company.baseline.context.RequestUserContext;
import com.company.baseline.context.RequestUserInfo;
import com.company.baseline.dto.ApiResponse;
import com.company.baseline.exception.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 简单的 JWT 过滤器：校验 token，解析用户信息并放入 ThreadLocal。
 * 非登录接口要求必须携带有效 token。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // 定义需要放行的路径（支持 Ant 风格通配符，如 /**/public/*）
    private static final List<String> EXCLUDE_PATHS = Arrays.asList(
            "/**/login",          // 登录接口
            "/**/register",       // 注册接口
            "/public/**",         // 所有公共接口
            "/swagger-ui/**",      // Swagger 文档接口（如果有）
            "/**/bds/**"      // 检测接口
    );

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestPath  = request.getRequestURI();
        try {
            // 1. 预检请求（CORS）直接放行
            if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
                filterChain.doFilter(request, response);
                return;
            }
            // 2. 判断是否需要放行
            boolean isExcluded = EXCLUDE_PATHS.stream()
                    .anyMatch(path -> new AntPathMatcher().match(path, requestPath ));

            if (isExcluded) {
                // 放行：直接执行下一个过滤器，不进行 JWT 验证
                filterChain.doFilter(request, response);
                return;
            }

            // 从 Authorization: Bearer xxx 或 X-Token 取 token
            String authHeader = request.getHeader("Authorization");
            String token = null;
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                token = authHeader.substring(7);
            }
            if (token == null || token.isBlank()) {
                String xToken = request.getHeader("X-Token");
                if (xToken != null && !xToken.isBlank()) {
                    token = xToken;
                }
            }
            if (token == null || token.isBlank()) {
                writeUnauthorized(response, "未提供认证令牌");
                return;
            }

            // 解析并校验
            Jws<Claims> jws = jwtUtil.parseToken(token);
            Claims claims = jws.getBody();
            String userId = claims.getSubject();
            String username = claims.get("username", String.class);
            String role = claims.get("role", String.class);
            @SuppressWarnings("unchecked")
            List<String> authorities = (List<String>) claims.get("authorities");

            // 写入 ThreadLocal
            RequestUserInfo info = new RequestUserInfo();
            info.setUserId(userId);
            info.setUsername(username);
            info.setRole(Objects.requireNonNullElse(role, "USER"));
            info.setAuthorities(authorities);
            info.setToken(token);
            RequestUserContext.set(info);

            filterChain.doFilter(request, response);
        } catch (Exception e) {
            log.debug("JWT validation failed: {}", e.getMessage());
            writeUnauthorized(response, "无效的认证令牌");
        } finally {
            // 清理 ThreadLocal
            RequestUserContext.clear();
        }
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiResponse<String> body = new ApiResponse<String>(ErrorCode.AUTH_FAILED.getCode(), message, null);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}

