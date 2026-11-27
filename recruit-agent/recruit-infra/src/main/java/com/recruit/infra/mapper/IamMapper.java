package com.recruit.infra.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 用户-角色、角色-权限关系维护（IAM 自建，独立于任何外部账号体系）。
 */
@Mapper
public interface IamMapper {

    @Select("SELECT role_id FROM t_recruit_user_role WHERE user_id = #{userId}")
    List<Long> selectRoleIds(@Param("userId") Long userId);

    @Delete("DELETE FROM t_recruit_user_role WHERE user_id = #{userId}")
    int deleteUserRoles(@Param("userId") Long userId);

    @Insert("INSERT IGNORE INTO t_recruit_user_role(user_id, role_id) VALUES(#{userId}, #{roleId})")
    int insertUserRole(@Param("userId") Long userId, @Param("roleId") Long roleId);

    @Select("SELECT id FROM t_recruit_role WHERE role_code = #{roleCode} AND del_flag = '0' LIMIT 1")
    Long selectRoleIdByCode(@Param("roleCode") String roleCode);

    @Select("SELECT user_id FROM t_recruit_user_role WHERE role_id = #{roleId}")
    List<Long> selectUserIdsByRole(@Param("roleId") Long roleId);

    @Select("""
            SELECT p.perm_code FROM t_recruit_permission p
            JOIN t_recruit_role_permission rp ON rp.permission_id = p.id
            WHERE rp.role_id = #{roleId}
            """)
    List<String> selectPermCodesByRole(@Param("roleId") Long roleId);

    @Select("SELECT id FROM t_recruit_permission WHERE perm_code = #{permCode} LIMIT 1")
    Long selectPermIdByCode(@Param("permCode") String permCode);

    @Delete("DELETE FROM t_recruit_role_permission WHERE role_id = #{roleId}")
    int deleteRolePermissions(@Param("roleId") Long roleId);

    @Insert("INSERT IGNORE INTO t_recruit_role_permission(role_id, permission_id) "
            + "VALUES(#{roleId}, #{permissionId})")
    int insertRolePermission(@Param("roleId") Long roleId, @Param("permissionId") Long permissionId);
}
