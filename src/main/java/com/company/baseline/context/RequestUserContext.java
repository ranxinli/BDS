package com.company.baseline.context;

import java.util.List;

/**
 * 请求级用户上下文（ThreadLocal 保存）。
 */
public class RequestUserContext {

    private static final ThreadLocal<UserInfo> HOLDER = new ThreadLocal<>();

    public static void set(UserInfo user) {
        HOLDER.set(user);
    }

    public static UserInfo get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    public static class UserInfo {
        private String userId;
        private String username;
        private String role;
        private List<String> authorities;
        private String token;

        public String getUserId() { return userId; }
        public String getUsername() { return username; }
        public String getRole() { return role; }
        public List<String> getAuthorities() { return authorities; }
        public String getToken() { return token; }

        public void setUserId(String userId) { this.userId = userId; }
        public void setUsername(String username) { this.username = username; }
        public void setRole(String role) { this.role = role; }
        public void setAuthorities(List<String> authorities) { this.authorities = authorities; }
        public void setToken(String token) { this.token = token; }
    }
}

