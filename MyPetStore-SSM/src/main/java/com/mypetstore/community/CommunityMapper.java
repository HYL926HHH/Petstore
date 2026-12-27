package com.mypetstore.community;

import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CommunityMapper {
    @Select("""
            SELECT c.id, c.parent_id AS parentId, c.thread_id AS threadId, c.user_id AS userId,
                   u.display_name AS displayName, c.content, c.created_at AS createdAt
            FROM community_comment c
            JOIN store_user u ON u.id = c.user_id
            ORDER BY c.created_at DESC, c.id DESC
            """)
    @Options(useCache = false)
    List<CommunityCommentRow> selectAll();

    @Select("""
            SELECT c.id, c.parent_id AS parentId, c.thread_id AS threadId, c.user_id AS userId,
                   u.display_name AS displayName, c.content, c.created_at AS createdAt
            FROM community_comment c
            JOIN store_user u ON u.id = c.user_id
            WHERE c.id = #{id}
            """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    CommunityCommentRow selectById(@Param("id") long id);

    @Insert("""
            INSERT INTO community_comment (user_id, parent_id, thread_id, content)
            VALUES (#{userId}, #{parentId}, #{threadId}, #{content})
            """)
    int insertComment(@Param("userId") long userId, @Param("parentId") Long parentId,
                      @Param("threadId") Long threadId, @Param("content") String content);

    @Select("SELECT LAST_INSERT_ID()")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    long lastInsertId();

    @Update("UPDATE community_comment SET thread_id = id WHERE id = #{id} AND parent_id IS NULL")
    int assignThread(@Param("id") long id);
}
