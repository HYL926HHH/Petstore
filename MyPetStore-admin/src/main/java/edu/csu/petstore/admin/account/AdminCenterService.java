package edu.csu.petstore.admin.account;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AdminCenterService {

    private final JdbcTemplate jdbcTemplate;

    public AdminCenterService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Profile load(long adminId) {
        try {
            return jdbcTemplate.query(
                    "SELECT username, display_name, email, phone, status FROM store_user "
                            + "WHERE id = ? AND role = 'ADMIN'",
                    rs -> rs.next() ? toProfile(rs.getString("username"), rs.getString("display_name"),
                            rs.getString("email"), rs.getString("phone"), rs.getString("status")) : null,
                    adminId);
        } catch (DataAccessException ex) {
            return null;
        }
    }

    public String save(long adminId, String rawName, String rawEmail, String rawPhone) {
        String name = rawName == null ? "" : rawName.trim();
        String email = rawEmail == null ? "" : rawEmail.trim();
        String phone = rawPhone == null ? "" : rawPhone.trim();
        if (name.isEmpty() || name.length() > 50) {
            return "请填写显示名称";
        }
        if (!email.isEmpty() && (email.length() > 100 || email.indexOf('@') < 1 || email.contains(" "))) {
            return "请填写正确的邮箱";
        }
        if (phone.length() > 30) {
            return "手机号太长了";
        }
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE store_user SET display_name = ?, email = ?, phone = ? "
                            + "WHERE id = ? AND role = 'ADMIN' AND status = 'ENABLED'",
                    name, email.isEmpty() ? null : email, phone.isEmpty() ? null : phone, adminId);
            return updated == 1 ? null : "个人资料没有保存";
        } catch (DataAccessException ex) {
            return "个人资料没有保存";
        }
    }

    private static Profile toProfile(String username, String displayName, String email, String phone, String status) {
        return new Profile(
                username,
                displayName == null ? "" : displayName,
                email == null ? "" : email,
                phone == null ? "" : phone,
                "ENABLED".equals(status) ? "启用" : "停用");
    }

    public record Profile(String username, String displayName, String email, String phone, String statusLabel) {
    }
}
