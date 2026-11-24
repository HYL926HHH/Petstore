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
}
