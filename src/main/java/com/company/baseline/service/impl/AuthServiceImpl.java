package com.company.baseline.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.company.baseline.config.JwtUtil;
import com.company.baseline.dto.LoginRequest;
import com.company.baseline.dto.LoginResponse;
import com.company.baseline.entity.UserInfo;
import com.company.baseline.exception.BusinessException;
import com.company.baseline.exception.ErrorCode;
import com.company.baseline.mapper.UserInfoMapper;
import com.company.baseline.service.AuthService;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/**
 * 认证相关业务实现（精简版：不引入 Spring Security 认证流程）。
 * 步骤：
 * 1) 根据用户名查询用户
 * 2) 使用 BCrypt 校验密码
 * 3) 签发 JWT
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AuthServiceImpl implements AuthService {

    private final UserInfoMapper userInfoMapper;
    private final JwtUtil jwtUtil;

    @Override
    public LoginResponse login(LoginRequest request) {
        // 1) 加载用户
        UserInfo user = userInfoMapper.selectOne(
                Wrappers.lambdaQuery(UserInfo.class).eq(UserInfo::getUserName, request.getUsername()));
        if (user == null) {
            throw new BusinessException(ErrorCode.AUTH_FAILED, "用户不存在");
        }

        // 2) 校验密码（DB 中存储为 MD5 摘要）
        String rawPassword = request.getPassword();
        String encodedPassword = user.getPassWord();
        if (encodedPassword == null || encodedPassword.isBlank()) {
            throw new BusinessException(ErrorCode.AUTH_FAILED, "用户未设置密码");
        }

        String rawMd5 = md5(rawPassword);
        if (!encodedPassword.equalsIgnoreCase(rawMd5)) {
            throw new BusinessException(ErrorCode.AUTH_FAILED, "用户名或密码错误");
        }

        // 3) 生成 JWT
        String role = Objects.requireNonNullElse(user.getRole(), "USER");
        List<String> authorities = List.of(role);
        String token = jwtUtil.generateToken(user.getUserName(), user.getUserName(), role, authorities);

        return new LoginResponse(token, user.getUserName(), authorities);
    }

    private String md5(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                String hex = Integer.toHexString((b & 0xff));
                if (hex.length() == 1) sb.append('0');
                sb.append(hex);
            }
            return sb.toString();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SERVER_ERROR, "密码加密失败");
        }
    }
}
