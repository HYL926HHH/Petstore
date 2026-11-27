package edu.csu.petstore.admin.stock;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class StockAdminService {

    private final JdbcTemplate jdbcTemplate;

    public StockAdminService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Board load() {
        try {
            List<Item> items = jdbcTemplate.query(
                    "SELECT p.id, p.sku, p.name, p.stock, p.version, p.status, c.name AS category_name "
                            + "FROM product p JOIN category c ON c.id = p.category_id "
                            + "ORDER BY p.stock ASC, p.id ASC",
                    (rs, row) -> new Item(
                            rs.getLong("id"),
                            rs.getString("sku"),
                            rs.getString("name"),
                            rs.getString("category_name"),
                            rs.getInt("stock"),
                            rs.getLong("version"),
                            "ON_SALE".equals(rs.getString("status")) ? "在售" : "未上架"));
            int empty = (int) items.stream().filter(item -> item.stock() == 0).count();
            return new Board(true, empty, items);
        } catch (DataAccessException ex) {
            return Board.unavailable();
        }
    }

    public String restock(Long productId, String rawVersion, String rawQuantity) {
        if (productId == null) {
            return "请选择商品";
        }
        Long version = whole(rawVersion);
        Integer quantity = wholeInt(rawQuantity);
        if (version == null || version < 0) {
            return "商品已发生变化，请刷新后重试";
        }
        if (quantity == null || quantity < 1 || quantity > 999) {
            return "请填写 1 到 999 的补货数量";
        }
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE product SET stock = stock + ?, version = version + 1 "
                            + "WHERE id = ? AND version = ?",
                    quantity, productId, version);
            return updated == 1 ? null : "商品已发生变化，请刷新后重试";
        } catch (DataAccessException ex) {
            return "库存没有补上";
        }
    }

    private static Long whole(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Integer wholeInt(String raw) {
        Long value = whole(raw);
        if (value == null || value > Integer.MAX_VALUE) {
            return null;
        }
        return value.intValue();
    }

    public record Item(long id, String sku, String name, String categoryName, int stock, long version, String statusLabel) {
    }

    public record Board(boolean available, int empty, List<Item> items) {
        static Board unavailable() {
            return new Board(false, 0, List.of());
        }
    }
}
