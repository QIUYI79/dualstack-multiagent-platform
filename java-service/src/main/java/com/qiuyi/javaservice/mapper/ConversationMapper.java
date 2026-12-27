package com.qiuyi.javaservice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qiuyi.javaservice.entity.Conversation;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ConversationMapper extends BaseMapper<Conversation> {
}