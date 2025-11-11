package com.company.baseline.service.impl;

import com.company.baseline.config.JwtUtil;
import com.company.baseline.dto.LoginRequest;
import com.company.baseline.dto.LoginResponse;
import com.company.baseline.exception.BusinessException;
import com.company.baseline.exception.ErrorCode;
import com.company.baseline.service.AuthService;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

/**
 * 认证相关业务实现。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AuthServiceImpl implements AuthService {

    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;

    @Override
    public LoginResponse login(LoginRequest request) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword()));

            UserDetails userDetails = (UserDetails) authentication.getPrincipal();
            List<String> authorities = userDetails.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toList());
            String role = authorities.stream()
                    .filter(a -> a.startsWith("ROLE_"))
                    .findFirst()
                    .orElse("ROLE_USER")
                    .replace("ROLE_", "");

            String token = jwtUtil.generateToken(request.getUsername(), request.getUsername(), role, authorities);
            return new LoginResponse(token, request.getUsername(), authorities);
        } catch (Exception e) {
            // 将认证相关异常转为业务异常，交由全局异常处理
            throw new BusinessException(ErrorCode.AUTH_FAILED);
        }
    }
}

