package com.company.baseline.service;

import com.company.baseline.dto.LoginRequest;
import com.company.baseline.dto.LoginResponse;

/**
 * 认证相关业务接口。
 */
public interface AuthService {

    /**
     * 执行用户登录流程，返回登录结果。
     *
     * @param request 登录请求参数
     * @return 登录响应数据
     */
    LoginResponse login(LoginRequest request);
}

