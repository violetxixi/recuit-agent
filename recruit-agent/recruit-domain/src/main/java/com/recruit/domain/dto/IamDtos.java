package com.recruit.domain.dto;

import jakarta.validation.constraints.NotBlank;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * IAM（用户、角色、权限、部门）DTO。对应 SSD 6.3.7。
 */
public final class IamDtos {

    private IamDtos() {
    }

    public record UserVO(Long id, String username, String nickname, Long deptId, String status,
                         Set<String> roles, LocalDateTime lastLoginTime) {
    }

    public record UserSaveRequest(@NotBlank String username, String nickname, String password,
                                  Long deptId, String status, List<String> roleCodes) {
    }

    public record UserUpdateRequest(String nickname, Long deptId, String status, List<String> roleCodes) {
    }

    public record PasswordResetRequest(@NotBlank String password) {
    }

    public record RoleVO(Long id, String roleCode, String roleName, String dataScope,
                         String status, List<String> permCodes) {
    }

    public record RolePermRequest(List<String> permCodes) {
    }

    public record PermissionVO(Long id, String permCode, String permName, String permType,
                               Integer menuId, Long parentId) {
    }

    public record DeptVO(Long id, Long parentId, String deptName, String status) {
    }
}
