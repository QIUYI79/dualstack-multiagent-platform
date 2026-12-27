package com.qiuyi.javaservice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qiuyi.javaservice.entity.ChatMessage;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {
}