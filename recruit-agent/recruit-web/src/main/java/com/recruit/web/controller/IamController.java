package com.recruit.web.controller;

import com.recruit.app.service.IamService;
import com.recruit.common.api.PageResult;
import com.recruit.common.api.R;
import com.recruit.domain.dto.IamDtos;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * IAM：用户、角色、权限与部门。
 */
@RestController
@RequestMapping("/recruit/iam")
@RequiredArgsConstructor
public class IamController {

    private final IamService iamService;

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('recruit:user:list')")
    public R<PageResult<IamDtos.UserVO>> users(@RequestParam(required = false) String keyword,
                                               @RequestParam(defaultValue = "1") Integer pageNum,
                                               @RequestParam(defaultValue = "10") Integer pageSize) {
        return R.ok(iamService.pageUsers(keyword, pageNum, pageSize));
    }

    @PostMapping("/users")
    @PreAuthorize("hasAuthority('recruit:user:edit')")
    public R<IamDtos.UserVO> createUser(@Valid @RequestBody IamDtos.UserSaveRequest request) {
        return R.ok(iamService.createUser(request));
    }

    @PutMapping("/users/{id}")
    @PreAuthorize("hasAuthority('recruit:user:edit')")
    public R<IamDtos.UserVO> updateUser(@PathVariable Long id,
                                        @RequestBody IamDtos.UserUpdateRequest request) {
        return R.ok(iamService.updateUser(id, request));
    }

    @PutMapping("/users/{id}/password")
    @PreAuthorize("hasAuthority('recruit:user:edit')")
    public R<Void> resetPassword(@PathVariable Long id,
                                 @Valid @RequestBody IamDtos.PasswordResetRequest request) {
        iamService.resetPassword(id, request.password());
        return R.ok();
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('recruit:role:list')")
    public R<List<IamDtos.RoleVO>> roles() {
        return R.ok(iamService.listRoles());
    }

    @PutMapping("/roles/{id}/permissions")
    @PreAuthorize("hasAuthority('recruit:role:edit')")
    public R<IamDtos.RoleVO> updateRolePermissions(@PathVariable Long id,
                                                   @RequestBody IamDtos.RolePermRequest request) {
        return R.ok(iamService.updateRolePermissions(id, request.permCodes()));
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAuthority('recruit:role:list')")
    public R<List<IamDtos.PermissionVO>> permissions() {
        return R.ok(iamService.listPermissions());
    }

    @GetMapping("/depts")
    @PreAuthorize("hasAuthority('recruit:user:list')")
    public R<List<IamDtos.DeptVO>> depts() {
        return R.ok(iamService.listDepts());
    }
}
