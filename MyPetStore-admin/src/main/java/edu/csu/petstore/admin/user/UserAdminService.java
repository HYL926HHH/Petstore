package edu.csu.petstore.admin.user;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class UserAdminService {

    private final JdbcTemplate jdbcTemplate;

    public UserAdminService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Board load() {
        try {
            List<Account> accounts = jdbcTemplate.query(
                    "SELECT id, username, display_name, role, status, email, phone "
                            + "FROM store_user ORDER BY CASE role WHEN 'CUSTOMER' THEN 0 ELSE 1 END, id",
                    (rs, row) -> new Account(
                            rs.getLong("id"),
                            rs.getString("username"),
                            blank(rs.getString("display_name")),
                            blank(rs.getString("email")),
                            blank(rs.getString("phone")),
                            "CUSTOMER".equals(rs.getString("role")),
                            "ENABLED".equals(rs.getString("status")),
                            "CUSTOMER".equals(rs.getString("role")) ? "买家" : "管理员",
                            "ENABLED".equals(rs.getString("status")) ? "启用" : "停用"));
            int customers = (int) accounts.stream().filter(Account::customer).count();
            int disabled = (int) accounts.stream().filter(account -> account.customer() && !account.enabled()).count();
            return new Board(true, customers, disabled, accounts);
        } catch (DataAccessException ex) {
            return Board.unavailable();
        }
    }

    public String save(Long userId, String rawName, String rawEmail, String rawPhone) {
        if (userId == null) {
            return "请选择账号";
        }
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
                    "UPDATE store_user SET display_name = ?, email = ?, phone = ? WHERE id = ? AND role = 'CUSTOMER'",
                    name, email.isEmpty() ? null : email, phone.isEmpty() ? null : phone, userId);
            return updated == 1 ? null : "这个账号不能修改";
        } catch (DataAccessException ex) {
            return "资料没有保存";
        }
    }

    public String changeStatus(Long userId, String rawStatus) {
        if (userId == null || (!"ENABLED".equals(rawStatus) && !"DISABLED".equals(rawStatus))) {
            return "请选择账号";
        }
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE store_user SET status = ? WHERE id = ? AND role = 'CUSTOMER'",
                    rawStatus, userId);
            return updated == 1 ? null : "这个账号不能修改";
        } catch (DataAccessException ex) {
            return "状态没有改成";
        }
    }

    private static String blank(String value) {
        return value == null ? "" : value;
    }

    public record Account(long id, String username, String displayName, String email, String phone,
                          boolean customer, boolean enabled, String roleLabel, String statusLabel) {
    }

    public record Board(boolean available, int customers, int disabled, List<Account> accounts) {
        static Board unavailable() {
            return new Board(false, 0, 0, List.of());
        }
    }
}
