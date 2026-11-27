package edu.csu.petstore.admin.order;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class OrderAdminService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcTemplate jdbcTemplate;

    public OrderAdminService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Board load() {
        try {
            List<Shipment> orders = jdbcTemplate.query(
                    "SELECT o.order_no, o.status, o.total_amount, o.receiver_name, o.receiver_phone, "
                            + "o.receiver_address, o.created_at, o.shipped_at, "
                            + "(SELECT GROUP_CONCAT(CONCAT(i.product_name_snapshot, ' × ', i.quantity) "
                            + "ORDER BY i.id SEPARATOR '、') FROM sales_order_item i WHERE i.order_id = o.id) AS items "
                            + "FROM sales_order o "
                            + "WHERE o.status IN ('PAID', 'SHIPPED', 'COMPLETED') "
                            + "ORDER BY CASE o.status WHEN 'PAID' THEN 0 WHEN 'SHIPPED' THEN 1 ELSE 2 END, "
                            + "o.created_at DESC, o.id DESC",
                    (rs, row) -> toShipment(
                            rs.getString("order_no"),
                            rs.getString("status"),
                            rs.getString("items"),
                            rs.getString("receiver_name"),
                            rs.getString("receiver_phone"),
                            rs.getString("receiver_address"),
                            rs.getBigDecimal("total_amount"),
                            rs.getTimestamp("created_at"),
                            rs.getTimestamp("shipped_at")));
            int waiting = (int) orders.stream().filter(Shipment::waiting).count();
            return new Board(true, waiting, orders.size() - waiting, orders);
        } catch (DataAccessException ex) {
            return Board.unavailable();
        }
    }

    public String ship(String rawOrderNo) {
        String orderNo = rawOrderNo == null ? "" : rawOrderNo.trim();
        if (orderNo.isEmpty() || orderNo.length() > 40) {
            return "请选择订单";
        }
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE sales_order SET status = 'SHIPPED', shipped_at = NOW() "
                            + "WHERE order_no = ? AND status = 'PAID' AND shipped_at IS NULL",
                    orderNo);
            return updated == 1 ? null : "只有未发货的订单可以发货";
        } catch (DataAccessException ex) {
            return "订单没有发出去";
        }
    }

    private static Shipment toShipment(String orderNo, String status, String items, String receiver, String phone,
                                       String address, BigDecimal amount, Timestamp createdAt, Timestamp shippedAt) {
        boolean waiting = "PAID".equals(status);
        return new Shipment(
                orderNo,
                items == null || items.isBlank() ? "未填写商品" : items,
                receiver,
                phone,
                address,
                money(amount),
                time(createdAt),
                time(shippedAt),
                waiting,
                waiting ? "未发货" : "已发货",
                buyerLabel(status));
    }

    private static String buyerLabel(String status) {
        return switch (status) {
            case "PAID" -> "买家端显示待发货";
            case "SHIPPED" -> "买家端显示待收货";
            case "COMPLETED" -> "买家端显示已完成";
            default -> "";
        };
    }

    private static String money(BigDecimal amount) {
        return amount == null ? "0.00" : amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String time(Timestamp timestamp) {
        return timestamp == null ? "" : TIME.format(timestamp.toLocalDateTime());
    }

    public record Shipment(String orderNo, String items, String receiver, String phone, String address,
                           String amount, String createdAt, String shippedAt, boolean waiting,
                           String shipLabel, String buyerLabel) {
    }

    public record Board(boolean available, int waiting, int shipped, List<Shipment> orders) {
        static Board unavailable() {
            return new Board(false, 0, 0, List.of());
        }
    }
}
