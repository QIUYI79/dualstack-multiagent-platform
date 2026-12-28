package com.qiuyi.javaservice.config;

import com.qiuyi.javaservice.mapper.SysPermissionMapper;
import com.qiuyi.javaservice.security.CurrentUser;
import com.qiuyi.javaservice.security.JwtUtil;
import com.qiuyi.javaservice.security.RequirePermission;
import com.qiuyi.javaservice.security.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AuthInterceptorTest {

    private final JwtUtil jwtUtil = new JwtUtil("test-secret-key-at-least-32-bytes-long!!", 24);
    private final CurrentUser member = new CurrentUser(2L, 1L, 2L, "member1");

    static class DummyController {
        @RequirePermission("kb:upload")
        public void upload() {}
    }

    private AuthInterceptor interceptorWithCodes(List<String> codes) {
        SysPermissionMapper fakeMapper = (SysPermissionMapper) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class[]{SysPermissionMapper.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("selectCodesByRoleId")) return codes;
                    throw new UnsupportedOperationException(method.getName());
                });
        return new AuthInterceptor(jwtUtil, fakeMapper);
    }

    private HandlerMethod uploadHandler() throws Exception {
        return new HandlerMethod(new DummyController(),
                DummyController.class.getMethod("upload"));
    }

    private MockHttpServletRequest requestWithToken(CurrentUser user) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + jwtUtil.createToken(user));
        return request;
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void forbidden403_leavesNoIdentityInThreadLocal() throws Exception {
        AuthInterceptor interceptor = interceptorWithCodes(List.of("chat:use"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(requestWithToken(member), response, uploadHandler());

        assertFalse(passed);
        assertEquals(403, response.getStatus());
        assertNull(TenantContext.get(), "403 后 ThreadLocal 不能残留身份");
    }

    @Test
    void noToken401_leavesNoIdentityInThreadLocal() throws Exception {
        AuthInterceptor interceptor = interceptorWithCodes(List.of("kb:upload"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean passed = interceptor.preHandle(new MockHttpServletRequest(), response, uploadHandler());

        assertFalse(passed);
        assertEquals(401, response.getStatus());
        assertNull(TenantContext.get());
    }

    @Test
    void permittedRequest_setsIdentity_thenAfterCompletionClears() throws Exception {
        AuthInterceptor interceptor = interceptorWithCodes(List.of("chat:use", "kb:upload"));
        MockHttpServletRequest request = requestWithToken(member);
        MockHttpServletResponse response = new MockHttpServletResponse();
        HandlerMethod handler = uploadHandler();

        boolean passed = interceptor.preHandle(request, response, handler);

        assertTrue(passed);
        assertEquals(member, TenantContext.get());

        interceptor.afterCompletion(request, response, handler, null);
        assertNull(TenantContext.get());
    }
}