package com.qiuyi.javaservice.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qiuyi.javaservice.common.ApiResponse;
import com.qiuyi.javaservice.common.BizException;
import com.qiuyi.javaservice.dto.ChatRequest;
import com.qiuyi.javaservice.entity.ChatMessage;
import com.qiuyi.javaservice.entity.Conversation;
import com.qiuyi.javaservice.mapper.ChatMessageMapper;
import com.qiuyi.javaservice.mapper.ConversationMapper;
import com.qiuyi.javaservice.security.CurrentUser;
import com.qiuyi.javaservice.security.RequirePermission;
import com.qiuyi.javaservice.security.TenantContext;
import com.qiuyi.javaservice.service.AgentClient;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final AgentClient agentClient;
    private final ConversationMapper conversationMapper;
    private final ChatMessageMapper chatMessageMapper;

    public ChatController(AgentClient agentClient,
                          ConversationMapper conversationMapper,
                          ChatMessageMapper chatMessageMapper) {
        this.agentClient = agentClient;
        this.conversationMapper = conversationMapper;
        this.chatMessageMapper = chatMessageMapper;
    }

    @RequirePermission("chat:use")
    @PostMapping
    public ApiResponse<Map<String, Object>> chat(@Valid @RequestBody ChatRequest req) {
        CurrentUser user = TenantContext.get();
        Long convId = req.conversationId();
        if (convId == null) {
            Conversation conv = new Conversation();
            conv.setTenantId(user.tenantId());
            conv.setUserId(user.userId());
            conv.setTitle(req.question().substring(0, Math.min(20, req.question().length())));
            conv.setCreatedAt(LocalDateTime.now());
            conv.setUpdatedAt(LocalDateTime.now());
            conversationMapper.insert(conv);
            convId = conv.getId();
        } else {
            Conversation conv = conversationMapper.selectOne(
                    new LambdaQueryWrapper<Conversation>()
                            .eq(Conversation::getId, convId)
                            .eq(Conversation::getTenantId, user.tenantId())
                            .eq(Conversation::getUserId, user.userId()));
            if (conv == null) {
                throw new BizException(404, "会话不存在");
            }
        }
        saveMessage(user.tenantId(), convId, "user", req.question());
        Map<String, Object> result = agentClient.chat(
                req.question(), user.tenantId(), user.userId());
        Map<String, Object> data = (Map<String, Object>) result.get("data");
        saveMessage(user.tenantId(), convId, "assistant", String.valueOf(data.get("answer")));
        result.put("conversationId", convId);
        return ApiResponse.ok(result);
    }

    private void saveMessage(Long tenantId, Long convId, String role, String content) {
        ChatMessage msg = new ChatMessage();
        msg.setTenantId(tenantId);
        msg.setConversationId(convId);
        msg.setRole(role);
        msg.setContent(content);
        msg.setCreatedAt(LocalDateTime.now());
        chatMessageMapper.insert(msg);
    }
}