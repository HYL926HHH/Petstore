package com.mypetstore.order;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;

import com.mypetstore.cart.CartItemRow;
import com.mypetstore.cart.CartMapper;
import com.mypetstore.catalog.CatalogImageResolver;

@Service
public class CheckoutService {
    private final CartMapper carts;
    private final CatalogImageResolver images;

    public CheckoutService(CartMapper carts, CatalogImageResolver images) {
        this.carts = carts;
        this.images = images;
    }

    public Preparation prepare(long userId) {
        List<CartItemRow> rows = carts.selectItems(userId);
        List<Line> lines = rows.stream().map(this::toLine).toList();
        long totalQuantity = lines.stream().mapToLong(Line::quantity).sum();
        BigDecimal total = lines.stream().map(Line::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        String problem = checkoutProblem(lines, total);

        CheckoutConfirmation confirmation = null;
        if (problem == null) {
            confirmation = new CheckoutConfirmation(userId, rows.stream().map(row -> new CheckoutConfirmation.Line(
                    row.itemId(), row.productId(), row.quantity(), row.version(), row.price())).toList());
        }
        return new Preparation(lines, totalQuantity, total, problem, confirmation);
    }

    private Line toLine(CartItemRow row) {
        BigDecimal subtotal = row.price().multiply(BigDecimal.valueOf(row.quantity()));
        return new Line(row.itemId(), row.name(), images.resolve(row.coverImage()), row.quantity(), row.price(),
                subtotal, lineProblem(row.status(), row.stock(), row.quantity(), row.price(), subtotal));
    }

    static String lineProblem(String status, int stock, int quantity, BigDecimal price, BigDecimal subtotal) {
        if (!"ON_SALE".equals(status)) {
            return "已下架";
        }
        if (stock == 0) {
            return "售罄";
        }
        if (quantity < 1 || quantity > 99) {
            return "数量须在 1–99 件之间";
        }
        if (stock < quantity) {
            return "库存不足，当前可用 " + stock + " 件";
        }
        if (!OrderAmounts.isStorable(price) || !OrderAmounts.isStorable(subtotal)) {
            return "商品金额超出订单金额范围";
        }
        return null;
    }

    private static String checkoutProblem(List<Line> lines, BigDecimal total) {
        if (lines.isEmpty()) {
            return "购物车为空，无法结算。";
        }
        if (lines.stream().anyMatch(line -> line.problem() != null)) {
            return "购物车有商品无法结算，请返回购物车处理。";
        }
        if (!OrderAmounts.isStorable(total)) {
            return "商品合计超出订单金额范围。";
        }
        return null;
    }

    public record Preparation(List<Line> lines, long totalQuantity, BigDecimal total, String problem,
                              CheckoutConfirmation confirmation) {
        public boolean hasUnavailableLines() {
            return lines.stream().anyMatch(line -> line.problem() != null);
        }
    }

    public record Line(long itemId, String name, String imagePath, int quantity, BigDecimal unitPrice,
                       BigDecimal subtotal, String problem) {
    }
}
