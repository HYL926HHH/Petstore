package edu.csu.petstore.admin.dashboard;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Service
public class DashboardService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Map<String, String> STATUS = Map.of(
            "PENDING_PAYMENT", "待支付",
            "PAID", "待发货",
            "SHIPPED", "已发货",
            "COMPLETED", "已完成",
            "CANCELLED", "已取消"
    );

    private final JdbcTemplate jdbcTemplate;

    public DashboardService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Dashboard load() {
        try {
            int categories = count("SELECT COUNT(*) FROM category");
            int products = count("SELECT COUNT(*) FROM product");
            int onSale = count("SELECT COUNT(*) FROM product WHERE status = 'ON_SALE'");
            int orders = count("SELECT COUNT(*) FROM sales_order");
            int pending = count("SELECT COUNT(*) FROM sales_order WHERE status = 'PENDING_PAYMENT'");
            int paid = count("SELECT COUNT(*) FROM sales_order WHERE status = 'PAID'");
            int shipped = count("SELECT COUNT(*) FROM sales_order WHERE status = 'SHIPPED'");
            int completed = count("SELECT COUNT(*) FROM sales_order WHERE status = 'COMPLETED'");
            int cancelled = count("SELECT COUNT(*) FROM sales_order WHERE status = 'CANCELLED'");
            List<StockRow> lowStock = jdbcTemplate.query(
                    "SELECT name, sku, stock, status FROM product ORDER BY stock ASC, id ASC LIMIT 6",
                    (rs, row) -> new StockRow(
                            rs.getString("name"),
                            rs.getString("sku"),
                            rs.getInt("stock"),
                            "ON_SALE".equals(rs.getString("status")) ? "在售" : "未上架"));
            List<OrderRow> recentOrders = jdbcTemplate.query(
                    "SELECT order_no, status, total_amount, receiver_name, created_at "
                            + "FROM sales_order ORDER BY created_at DESC, id DESC LIMIT 8",
                    (rs, row) -> new OrderRow(
                            rs.getString("order_no"),
                            label(rs.getString("status")),
                            money(rs.getBigDecimal("total_amount")),
                            rs.getString("receiver_name"),
                            time(rs.getTimestamp("created_at"))));
            return new Dashboard(true, categories, products, onSale, orders,
                    pending, paid, shipped, completed, cancelled, lowStock, recentOrders);
        } catch (DataAccessException ex) {
            return Dashboard.unavailable();
        }
    }

    public Revenue revenue() {
        try {
            String received = sum("SELECT COALESCE(SUM(total_amount), 0) FROM sales_order WHERE status IN ('PAID', 'SHIPPED', 'COMPLETED')");
            int receivedCount = count("SELECT COUNT(*) FROM sales_order WHERE status IN ('PAID', 'SHIPPED', 'COMPLETED')");
            String pendingAmount = sum("SELECT COALESCE(SUM(total_amount), 0) FROM sales_order WHERE status = 'PENDING_PAYMENT'");
            int pendingCount = count("SELECT COUNT(*) FROM sales_order WHERE status = 'PENDING_PAYMENT'");
            String paidAmount = sum("SELECT COALESCE(SUM(total_amount), 0) FROM sales_order WHERE status = 'PAID'");
            String shippedAmount = sum("SELECT COALESCE(SUM(total_amount), 0) FROM sales_order WHERE status = 'SHIPPED'");
            String completedAmount = sum("SELECT COALESCE(SUM(total_amount), 0) FROM sales_order WHERE status = 'COMPLETED'");
            List<OrderRow> recentPaid = jdbcTemplate.query(
                    "SELECT order_no, status, total_amount, receiver_name, created_at FROM sales_order "
                            + "WHERE status IN ('PAID', 'SHIPPED', 'COMPLETED') "
                            + "ORDER BY created_at DESC, id DESC LIMIT 8",
                    (rs, row) -> new OrderRow(
                            rs.getString("order_no"),
                            label(rs.getString("status")),
                            money(rs.getBigDecimal("total_amount")),
                            rs.getString("receiver_name"),
                            time(rs.getTimestamp("created_at"))));
            return new Revenue(true, received, receivedCount, pendingAmount, pendingCount,
                    paidAmount, shippedAmount, completedAmount, recentPaid);
        } catch (DataAccessException ex) {
            return Revenue.unavailable();
        }
    }

    private int count(String sql) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }

    private String sum(String sql) {
        BigDecimal value = jdbcTemplate.queryForObject(sql, BigDecimal.class);
        return money(value);
    }

    private static String label(String status) {
        return STATUS.getOrDefault(status, status);
    }

    private static String money(BigDecimal amount) {
        return amount == null ? "0.00" : amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String time(Timestamp timestamp) {
        return timestamp == null ? "" : TIME.format(timestamp.toLocalDateTime());
    }

    public record StockRow(String name, String sku, int stock, String statusLabel) {
    }

    public record OrderRow(String orderNo, String statusLabel, String amount, String receiver, String createdAt) {
    }

    public record Dashboard(
            boolean available,
            int categories,
            int products,
            int onSale,
            int orders,
            int pending,
            int paid,
            int shipped,
            int completed,
            int cancelled,
            List<StockRow> lowStock,
            List<OrderRow> recentOrders) {

        static Dashboard unavailable() {
            return new Dashboard(false, 0, 0, 0, 0, 0, 0, 0, 0, 0, List.of(), List.of());
        }
    }

    public record Revenue(
            boolean available,
            String received,
            int receivedCount,
            String pendingAmount,
            int pendingCount,
            String paidAmount,
            String shippedAmount,
            String completedAmount,
            List<OrderRow> recentPaid) {

        static Revenue unavailable() {
            return new Revenue(false, "0.00", 0, "0.00", 0, "0.00", "0.00", "0.00", List.of());
        }
    }
}
