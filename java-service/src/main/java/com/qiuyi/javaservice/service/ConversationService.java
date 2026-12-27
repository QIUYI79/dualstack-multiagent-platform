package com.qiuyi.javaservice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qiuyi.javaservice.common.BizException;
import com.qiuyi.javaservice.dto.CreateConversationRequest;
import com.qiuyi.javaservice.entity.ChatMessage;
import com.qiuyi.javaservice.entity.Conversation;
import com.qiuyi.javaservice.mapper.ChatMessageMapper;
import com.qiuyi.javaservice.mapper.ConversationMapper;
import com.qiuyi.javaservice.security.CurrentUser;
import com.qiuyi.javaservice.security.TenantContext;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ConversationService {

    private final ConversationMapper conversationMapper;
    private final ChatMessageMapper messageMapper;

    public ConversationService(ConversationMapper conversationMapper,
                               ChatMessageMapper messageMapper) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
    }

    public Conversation create(CreateConversationRequest req) {
        CurrentUser me = TenantContext.get();
        Conversation c = new Conversation();
        c.setTenantId(me.tenantId());
        c.setUserId(me.userId());
        c.setTitle(req.title());
        conversationMapper.insert(c);
        return c;
    }

    public List<Conversation> listMine() {
        CurrentUser me = TenantContext.get();
        return conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getTenantId, me.tenantId())
                .eq(Conversation::getUserId, me.userId())
                .orderByDesc(Conversation::getUpdatedAt));
    }

    public void deleteMine(Long id) {
        Conversation c = getMine(id);
        conversationMapper.deleteById(c.getId());
    }

    public ChatMessage sendMessage(Long conversationId, String content) {
        CurrentUser me = TenantContext.get();
        getMine(conversationId);
        ChatMessage m = new ChatMessage();
        m.setTenantId(me.tenantId());
        m.setConversationId(conversationId);
        m.setRole("user");
        m.setContent(content);
        messageMapper.insert(m);
        return m;
    }

    public List<ChatMessage> history(Long conversationId) {
        CurrentUser me = TenantContext.get();
        getMine(conversationId);
        return messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getTenantId, me.tenantId())
                .eq(ChatMessage::getConversationId, conversationId)
                .orderByAsc(ChatMessage::getId));
    }

    private Conversation getMine(Long id) {
        CurrentUser me = TenantContext.get();
        Conversation c = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getId, id)
                .eq(Conversation::getTenantId, me.tenantId())
                .eq(Conversation::getUserId, me.userId()));
        if (c == null) {
            throw new BizException(404, "会话不存在");
        }
        return c;
    }
}