package com.qiuyi.javaservice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qiuyi.javaservice.common.BizException;
import com.qiuyi.javaservice.dto.LoginRequest;
import com.qiuyi.javaservice.dto.RegisterRequest;
import com.qiuyi.javaservice.entity.AppUser;
import com.qiuyi.javaservice.entity.SysPermission;
import com.qiuyi.javaservice.entity.SysRole;
import com.qiuyi.javaservice.entity.Tenant;
import com.qiuyi.javaservice.mapper.AppUserMapper;
import com.qiuyi.javaservice.mapper.SysPermissionMapper;
import com.qiuyi.javaservice.mapper.SysRoleMapper;
import com.qiuyi.javaservice.mapper.TenantMapper;
import com.qiuyi.javaservice.security.CurrentUser;
import com.qiuyi.javaservice.security.JwtUtil;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class AuthService {

    private final TenantMapper tenantMapper;
    private final AppUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysPermissionMapper permissionMapper;
    private final JdbcTemplate jdbcTemplate;
    private final JwtUtil jwtUtil;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public AuthService(TenantMapper tenantMapper, AppUserMapper userMapper,
                       SysRoleMapper roleMapper, SysPermissionMapper permissionMapper,
                       JdbcTemplate jdbcTemplate, JwtUtil jwtUtil) {
        this.tenantMapper = tenantMapper;
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.permissionMapper = permissionMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.jwtUtil = jwtUtil;
    }

    @Transactional
    public Map<String, Object> register(RegisterRequest req) {
        Tenant exist = tenantMapper.selectOne(new LambdaQueryWrapper<Tenant>()
                .eq(Tenant::getName, req.tenantName()));
        if (exist != null) {
            throw new BizException(400, "租户名已存在");
        }
        Tenant tenant = new Tenant();
        tenant.setName(req.tenantName());
        tenant.setStatus(1);
        tenantMapper.insert(tenant);

        SysRole admin = createRole(tenant.getId(), "ADMIN", "管理员");
        SysRole member = createRole(tenant.getId(), "MEMBER", "成员");
        List<SysPermission> all = permissionMapper.selectList(null);
        for (SysPermission p : all) {
            jdbcTemplate.update("INSERT INTO sys_role_permission(role_id, permission_id) VALUES (?, ?)",
                    admin.getId(), p.getId());
            if ("chat:use".equals(p.getCode())) {
                jdbcTemplate.update("INSERT INTO sys_role_permission(role_id, permission_id) VALUES (?, ?)",
                        member.getId(), p.getId());
            }
        }

        AppUser user = new AppUser();
        user.setTenantId(tenant.getId());
        user.setRoleId(admin.getId());
        user.setUsername(req.username());
        user.setPasswordHash(encoder.encode(req.password()));
        user.setStatus(1);
        userMapper.insert(user);

        String token = jwtUtil.createToken(new CurrentUser(
                user.getId(), tenant.getId(), admin.getId(), user.getUsername()));
        return Map.of("token", token, "tenantId", tenant.getId(),
                "userId", user.getId(), "role", "ADMIN");
    }

    public Map<String, Object> login(LoginRequest req) {
        Tenant tenant = tenantMapper.selectOne(new LambdaQueryWrapper<Tenant>()
                .eq(Tenant::getName, req.tenantName()));
        if (tenant == null) {
            throw new BizException(401, "租户或账号不存在");
        }
        AppUser user = userMapper.selectOne(new LambdaQueryWrapper<AppUser>()
                .eq(AppUser::getTenantId, tenant.getId())
                .eq(AppUser::getUsername, req.username()));
        if (user == null || !encoder.matches(req.password(), user.getPasswordHash())) {
            throw new BizException(401, "用户名或密码错误");
        }
        SysRole role = roleMapper.selectById(user.getRoleId());
        String token = jwtUtil.createToken(new CurrentUser(
                user.getId(), tenant.getId(), user.getRoleId(), user.getUsername()));
        return Map.of("token", token, "tenantId", tenant.getId(),
                "userId", user.getId(), "role", role.getCode());
    }

    private SysRole createRole(Long tenantId, String code, String name) {
        SysRole role = new SysRole();
        role.setTenantId(tenantId);
        role.setCode(code);
        role.setName(name);
        roleMapper.insert(role);
        return role;
    }
}