package com.qiuyi.javaservice.controller;

import com.qiuyi.javaservice.common.ApiResponse;
import com.qiuyi.javaservice.dto.CreateConversationRequest;
import com.qiuyi.javaservice.dto.SendMessageRequest;
import com.qiuyi.javaservice.entity.ChatMessage;
import com.qiuyi.javaservice.entity.Conversation;
import com.qiuyi.javaservice.security.RequirePermission;
import com.qiuyi.javaservice.service.ConversationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationService conversationService;

    public ConversationController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    @RequirePermission("chat:use")
    @PostMapping
    public ApiResponse<Conversation> create(@Valid @RequestBody CreateConversationRequest req) {
        return ApiResponse.ok(conversationService.create(req));
    }

    @RequirePermission("chat:use")
    @GetMapping
    public ApiResponse<List<Conversation>> list() {
        return ApiResponse.ok(conversationService.listMine());
    }

    @RequirePermission("chat:use")
    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable Long id) {
        conversationService.deleteMine(id);
        return ApiResponse.ok(Map.of("deleted", id));
    }

    @RequirePermission("chat:use")
    @PostMapping("/{id}/messages")
    public ApiResponse<ChatMessage> send(@PathVariable Long id,
                                         @Valid @RequestBody SendMessageRequest req) {
        return ApiResponse.ok(conversationService.sendMessage(id, req.content()));
    }

    @RequirePermission("chat:use")
    @GetMapping("/{id}/messages")
    public ApiResponse<List<ChatMessage>> history(@PathVariable Long id) {
        return ApiResponse.ok(conversationService.history(id));
    }
}