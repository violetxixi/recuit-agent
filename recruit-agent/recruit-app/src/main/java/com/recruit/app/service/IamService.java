package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.recruit.common.api.PageResult;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.domain.dto.IamDtos;
import com.recruit.domain.entity.Dept;
import com.recruit.domain.entity.Permission;
import com.recruit.domain.entity.Role;
import com.recruit.domain.entity.User;
import com.recruit.infra.mapper.DeptMapper;
import com.recruit.infra.mapper.IamMapper;
import com.recruit.infra.mapper.PermissionMapper;
import com.recruit.infra.mapper.RoleMapper;
import com.recruit.infra.mapper.UserMapper;
import com.recruit.infra.security.UserAuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * IAM：用户、角色、权限与部门。角色/权限变更后主动失效权限快照。
 */
@Service
@RequiredArgsConstructor
public class IamService {

    private final UserMapper userMapper;
    private final RoleMapper roleMapper;
    private final PermissionMapper permissionMapper;
    private final DeptMapper deptMapper;
    private final IamMapper iamMapper;
    private final PasswordEncoder passwordEncoder;
    private final UserAuthService userAuthService;

    public PageResult<IamDtos.UserVO> pageUsers(String keyword, int pageNum, int pageSize) {
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<User>()
                .eq(User::getDelFlag, "0")
                .and(StringUtils.hasText(keyword), w -> w.like(User::getUsername, keyword)
                        .or().like(User::getNickname, keyword))
                .orderByAsc(User::getId);
        Page<User> page = userMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<IamDtos.UserVO> rows = new ArrayList<>();
        for (User user : page.getRecords()) {
            rows.add(toVo(user));
        }
        return PageResult.of(rows, page.getTotal(), pageNum, pageSize);
    }

    @Transactional
    public IamDtos.UserVO createUser(IamDtos.UserSaveRequest request) {
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, request.username()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.CONFLICT, "用户名已存在");
        }
        String password = StringUtils.hasText(request.password()) ? request.password() : "Admin@123";
        if (password.length() < 8) {
            throw new BizException(ErrorCode.BAD_REQUEST, "密码长度至少 8 位");
        }
        User user = new User();
        user.setUsername(request.username());
        user.setNickname(StringUtils.hasText(request.nickname()) ? request.nickname() : request.username());
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setDeptId(request.deptId());
        user.setStatus(StringUtils.hasText(request.status()) ? request.status() : "ENABLED");
        user.setDelFlag("0");
        userMapper.insert(user);
        replaceRoles(user.getId(), request.roleCodes());
        return toVo(userMapper.selectById(user.getId()));
    }

    @Transactional
    public IamDtos.UserVO updateUser(Long id, IamDtos.UserUpdateRequest request) {
        User user = requireUser(id);
        if (StringUtils.hasText(request.nickname())) {
            user.setNickname(request.nickname());
        }
        if (request.deptId() != null) {
            user.setDeptId(request.deptId());
        }
        if (StringUtils.hasText(request.status())) {
            user.setStatus(request.status());
        }
        userMapper.updateById(user);
        if (request.roleCodes() != null) {
            replaceRoles(id, request.roleCodes());
        }
        userAuthService.evict(id);
        return toVo(userMapper.selectById(id));
    }

    public void resetPassword(Long id, String password) {
        User user = requireUser(id);
        if (!StringUtils.hasText(password) || password.length() < 8) {
            throw new BizException(ErrorCode.BAD_REQUEST, "密码长度至少 8 位");
        }
        user.setPasswordHash(passwordEncoder.encode(password));
        userMapper.updateById(user);
    }

    public List<IamDtos.RoleVO> listRoles() {
        return roleMapper.selectList(new LambdaQueryWrapper<Role>()
                        .orderByAsc(Role::getId))
                .stream()
                .map(role -> new IamDtos.RoleVO(role.getId(), role.getRoleCode(), role.getRoleName(),
                        role.getDataScope(), role.getStatus(),
                        iamMapper.selectPermCodesByRole(role.getId())))
                .toList();
    }

    @Transactional
    public IamDtos.RoleVO updateRolePermissions(Long roleId, List<String> permCodes) {
        Role role = roleMapper.selectById(roleId);
        if (role == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        iamMapper.deleteRolePermissions(roleId);
        for (String code : permCodes == null ? List.<String>of() : permCodes) {
            Long permId = iamMapper.selectPermIdByCode(code);
            if (permId != null) {
                iamMapper.insertRolePermission(roleId, permId);
            }
        }
        for (Long userId : iamMapper.selectUserIdsByRole(roleId)) {
            userAuthService.evict(userId);
        }
        return new IamDtos.RoleVO(role.getId(), role.getRoleCode(), role.getRoleName(),
                role.getDataScope(), role.getStatus(), iamMapper.selectPermCodesByRole(roleId));
    }

    public List<IamDtos.PermissionVO> listPermissions() {
        return permissionMapper.selectList(new LambdaQueryWrapper<Permission>()
                        .eq(Permission::getStatus, "ENABLED").orderByAsc(Permission::getId))
                .stream()
                .map(p -> new IamDtos.PermissionVO(p.getId(), p.getPermCode(), p.getPermName(),
                        p.getPermType(), p.getMenuId(), p.getParentId()))
                .toList();
    }

    public List<IamDtos.DeptVO> listDepts() {
        return deptMapper.selectList(new LambdaQueryWrapper<Dept>()
                        .eq(Dept::getStatus, "ENABLED").orderByAsc(Dept::getOrderNum))
                .stream()
                .map(d -> new IamDtos.DeptVO(d.getId(), d.getParentId(), d.getDeptName(), d.getStatus()))
                .toList();
    }

    private void replaceRoles(Long userId, List<String> roleCodes) {
        if (roleCodes == null) {
            return;
        }
        iamMapper.deleteUserRoles(userId);
        for (String code : roleCodes) {
            Long roleId = iamMapper.selectRoleIdByCode(code);
            if (roleId == null) {
                throw new BizException(ErrorCode.BAD_REQUEST, "角色不存在：" + code);
            }
            iamMapper.insertUserRole(userId, roleId);
        }
        userAuthService.evict(userId);
    }

    private User requireUser(Long id) {
        User user = userMapper.selectById(id);
        if (user == null || !"0".equals(user.getDelFlag())) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    private IamDtos.UserVO toVo(User user) {
        Set<String> roles = userMapper.selectRoleCodes(user.getId());
        return new IamDtos.UserVO(user.getId(), user.getUsername(), user.getNickname(), user.getDeptId(),
                user.getStatus(), roles, user.getLastLoginTime());
    }
}
