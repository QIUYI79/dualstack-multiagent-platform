package com.qiuyi.javaservice.controller;

import com.qiuyi.javaservice.common.ApiResponse;
import com.qiuyi.javaservice.security.CurrentUser;
import com.qiuyi.javaservice.security.RequirePermission;
import com.qiuyi.javaservice.security.TenantContext;
import com.qiuyi.javaservice.service.AgentClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/kb")
public class KbController {

    private final AgentClient agentClient;

    public KbController(AgentClient agentClient) {
        this.agentClient = agentClient;
    }

    @RequirePermission("kb:upload")
    @PostMapping("/upload")
    public ApiResponse<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) {
        CurrentUser user = TenantContext.get();
        return ApiResponse.ok(agentClient.ingest(user.tenantId(), file));
    }
}