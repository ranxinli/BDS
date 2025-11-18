package com.company.baseline.context;

import java.util.List;
import com.company.baseline.context.RequestUserInfo;

/**
 * 请求级用户上下文（ThreadLocal 保存）。
 */
public class RequestUserContext {

    private static final ThreadLocal<RequestUserInfo> HOLDER = new ThreadLocal<>();

    public static void set(RequestUserInfo user) {
        HOLDER.set(user);
    }

    public static RequestUserInfo get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    
}

