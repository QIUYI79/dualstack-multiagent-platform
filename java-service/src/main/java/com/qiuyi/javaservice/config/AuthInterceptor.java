package com.qiuyi.javaservice.config;

import com.qiuyi.javaservice.mapper.SysPermissionMapper;
import com.qiuyi.javaservice.security.CurrentUser;
import com.qiuyi.javaservice.security.JwtUtil;
import com.qiuyi.javaservice.security.RequirePermission;
import com.qiuyi.javaservice.security.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;
    private final SysPermissionMapper permissionMapper;

    public AuthInterceptor(JwtUtil jwtUtil, SysPermissionMapper permissionMapper) {
        this.jwtUtil = jwtUtil;
        this.permissionMapper = permissionMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) throws Exception {
        TenantContext.clear();
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return reject(response, 401, "未登录");
        }
        CurrentUser user;
        try {
            user = jwtUtil.parseToken(header.substring(7));
        } catch (Exception e) {
            return reject(response, 401, "token 无效或已过期");
        }
        if (handler instanceof HandlerMethod hm) {
            RequirePermission ann = hm.getMethodAnnotation(RequirePermission.class);
            if (ann != null) {
                List<String> codes = permissionMapper.selectCodesByRoleId(user.roleId());
                if (!codes.contains(ann.value())) {
                    return reject(response, 403, "无权限: " + ann.value());
                }
            }
        }
        TenantContext.set(user);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        TenantContext.clear();
    }

    private boolean reject(HttpServletResponse response, int code, String message) throws Exception {
        response.setStatus(code);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":" + code + ",\"message\":\"" + message + "\",\"data\":null}");
        return false;
    }
}