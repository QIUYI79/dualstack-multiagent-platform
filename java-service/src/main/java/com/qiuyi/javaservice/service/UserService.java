package com.qiuyi.javaservice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qiuyi.javaservice.common.BizException;
import com.qiuyi.javaservice.dto.CreateUserRequest;
import com.qiuyi.javaservice.entity.AppUser;
import com.qiuyi.javaservice.entity.SysRole;
import com.qiuyi.javaservice.mapper.AppUserMapper;
import com.qiuyi.javaservice.mapper.SysRoleMapper;
import com.qiuyi.javaservice.security.CurrentUser;
import com.qiuyi.javaservice.security.TenantContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class UserService {

    private final AppUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public UserService(AppUserMapper userMapper, SysRoleMapper roleMapper) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
    }

    public Map<String, Object> createUser(CreateUserRequest req) {
        CurrentUser me = TenantContext.get();
        if (!"ADMIN".equals(req.roleCode()) && !"MEMBER".equals(req.roleCode())) {
            throw new BizException(400, "roleCode 只能是 ADMIN 或 MEMBER");
        }
        SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                .eq(SysRole::getTenantId, me.tenantId())
                .eq(SysRole::getCode, req.roleCode()));
        if (role == null) {
            throw new BizException(400, "角色不存在");
        }
        Long count = userMapper.selectCount(new LambdaQueryWrapper<AppUser>()
                .eq(AppUser::getTenantId, me.tenantId())
                .eq(AppUser::getUsername, req.username()));
        if (count > 0) {
            throw new BizException(400, "用户名已存在");
        }
        AppUser user = new AppUser();
        user.setTenantId(me.tenantId());
        user.setRoleId(role.getId());
        user.setUsername(req.username());
        user.setPasswordHash(encoder.encode(req.password()));
        user.setStatus(1);
        userMapper.insert(user);
        return Map.of("userId", user.getId(), "username", user.getUsername(),
                "role", req.roleCode());
    }
}