package com.qiuyi.javaservice.controller;

import com.qiuyi.javaservice.common.ApiResponse;
import com.qiuyi.javaservice.security.RequirePermission;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/kb")
public class KbController {

    @RequirePermission("kb:upload")
    @PostMapping("/upload")
    public ApiResponse<Map<String, Object>> upload() {
        return ApiResponse.ok(Map.of("status", "placeholder"));
    }
}