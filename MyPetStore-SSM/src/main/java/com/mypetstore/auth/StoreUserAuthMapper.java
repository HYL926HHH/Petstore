package com.mypetstore.auth;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface StoreUserAuthMapper {
    @Select("""
            SELECT id, password_hash AS passwordHash, role, status
            FROM store_user
            WHERE username = #{username}
            """)
    @Options(useCache = false)
    LoginCredentialsRow selectCredentials(@Param("username") String username);

    @Select("""
            SELECT id, display_name AS displayName, role, status
            FROM store_user
            WHERE id = #{id}
            """)
    @Options(useCache = false)
    CustomerStateRow selectCustomerState(@Param("id") long id);
}
