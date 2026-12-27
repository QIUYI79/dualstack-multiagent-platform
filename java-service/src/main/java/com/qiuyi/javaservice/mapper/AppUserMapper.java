package com.qiuyi.javaservice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qiuyi.javaservice.entity.AppUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AppUserMapper extends BaseMapper<AppUser> {
}