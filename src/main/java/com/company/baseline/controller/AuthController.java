package com.company.baseline.controller;

import com.company.baseline.config.JwtUtil;
import com.company.baseline.dto.ApiResponse;
import com.company.baseline.dto.LoginRequest;
import com.company.baseline.dto.LoginResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;

    public AuthController(AuthenticationManager authenticationManager, JwtUtil jwtUtil) {
        this.authenticationManager = authenticationManager;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 用户登录接口
     * 支持 JSON body 方式传递用户名和密码
     * 返回格式：{ code: 200, msg: "success", data: { token, username, authorities } }
     */
    @PostMapping(value = "/login", produces = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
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
            LoginResponse response = new LoginResponse(token, request.getUsername(), authorities);
            return ApiResponse.ok(response);
        } catch (BadCredentialsException e) {
            return new ApiResponse<LoginResponse>(500, "用户名或密码错误", null);
        } catch (Exception e) {
            return new ApiResponse<LoginResponse>(500, "登录失败: " + e.getMessage(), null);
        }
    }
}

