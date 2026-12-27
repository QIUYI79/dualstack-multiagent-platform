package com.qiuyi.javaservice.security;

public record CurrentUser(Long userId, Long tenantId, Long roleId, String username) {
}