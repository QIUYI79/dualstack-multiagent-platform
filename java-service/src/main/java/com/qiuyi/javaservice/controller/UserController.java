package com.qiuyi.javaservice.controller;

import com.qiuyi.javaservice.common.ApiResponse;
import com.qiuyi.javaservice.dto.CreateUserRequest;
import com.qiuyi.javaservice.security.RequirePermission;
import com.qiuyi.javaservice.service.UserService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @RequirePermission("user:manage")
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@Valid @RequestBody CreateUserRequest req) {
        return ApiResponse.ok(userService.createUser(req));
    }
}