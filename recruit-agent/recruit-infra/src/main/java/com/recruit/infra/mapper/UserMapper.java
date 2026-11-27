package com.recruit.infra.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.recruit.domain.entity.User;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Set;

public interface UserMapper extends BaseMapper<User> {

    @Select("""
            SELECT r.role_code FROM t_recruit_role r
            JOIN t_recruit_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND r.status = 'ENABLED' AND r.del_flag = '0'
            """)
    Set<String> selectRoleCodes(@Param("userId") Long userId);

    @Select("""
            SELECT DISTINCT r.data_scope FROM t_recruit_role r
            JOIN t_recruit_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND r.status = 'ENABLED' AND r.del_flag = '0'
            """)
    Set<String> selectDataScopes(@Param("userId") Long userId);

    @Select("""
            SELECT DISTINCT p.perm_code FROM t_recruit_permission p
            JOIN t_recruit_role_permission rp ON rp.permission_id = p.id
            JOIN t_recruit_user_role ur ON ur.role_id = rp.role_id
            WHERE ur.user_id = #{userId} AND p.status = 'ENABLED'
            """)
    Set<String> selectPermCodes(@Param("userId") Long userId);

    @Select("""
            SELECT DISTINCT p.id, p.perm_code, p.perm_name, p.perm_type, p.menu_id, p.parent_id,
                   p.route_path, p.component, p.icon, p.order_num, p.status
            FROM t_recruit_permission p
            JOIN t_recruit_role_permission rp ON rp.permission_id = p.id
            JOIN t_recruit_user_role ur ON ur.role_id = rp.role_id
            WHERE ur.user_id = #{userId} AND p.perm_type = 'MENU' AND p.status = 'ENABLED'
            ORDER BY p.order_num
            """)
    List<com.recruit.domain.entity.Permission> selectMenus(@Param("userId") Long userId);
}
