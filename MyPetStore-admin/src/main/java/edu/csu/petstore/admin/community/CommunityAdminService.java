package edu.csu.petstore.admin.community;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class CommunityAdminService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcTemplate jdbcTemplate;

    public CommunityAdminService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Board load() {
        try {
            List<Comment> comments = jdbcTemplate.query(
                    "SELECT c.id, c.parent_id, c.thread_id, c.content, c.created_at, "
                            + "u.username, u.display_name "
                            + "FROM community_comment c JOIN store_user u ON u.id = c.user_id "
                            + "ORDER BY c.created_at DESC, c.id DESC",
                    (rs, row) -> new Comment(
                            rs.getLong("id"),
                            rs.getObject("parent_id") == null ? null : rs.getLong("parent_id"),
                            rs.getObject("thread_id") == null ? null : rs.getLong("thread_id"),
                            rs.getString("username"),
                            rs.getString("display_name"),
                            rs.getString("content"),
                            time(rs.getTimestamp("created_at")),
                            rs.getObject("parent_id") == null ? "评论" : "回复"));
            return new Board(true, comments);
        } catch (org.springframework.dao.DataAccessException ex) {
            return Board.unavailable();
        }
    }

    @Transactional
    public String delete(Long commentId) {
        if (commentId == null || commentId <= 0) {
            return "请选择要处理的评论";
        }
        Integer exists = jdbcTemplate.query(
                "SELECT 1 FROM community_comment WHERE id = ?",
                rs -> rs.next() ? 1 : 0,
                commentId);
        if (exists == null || exists == 0) {
            return "这条评论已经不在了";
        }
        deleteTree(commentId);
        return null;
    }

    private void deleteTree(long commentId) {
        List<Long> children = jdbcTemplate.query(
                "SELECT id FROM community_comment WHERE parent_id = ?",
                (rs, row) -> rs.getLong("id"),
                commentId);
        for (Long child : children) {
            deleteTree(child);
        }
        // 主题评论的 thread_id 指向自身；外键限制下必须先断开，才能删掉这一行。
        jdbcTemplate.update("UPDATE community_comment SET thread_id = NULL WHERE id = ? OR thread_id = ?",
                commentId, commentId);
        jdbcTemplate.update("DELETE FROM community_comment WHERE id = ?", commentId);
    }

    private static String time(Timestamp timestamp) {
        return timestamp == null ? "" : TIME.format(timestamp.toLocalDateTime());
    }

    public record Board(boolean available, List<Comment> comments) {
        static Board unavailable() {
            return new Board(false, List.of());
        }
    }

    public record Comment(long id, Long parentId, Long threadId, String username, String displayName,
                          String content, String createdAt, String kind) {
    }
}
