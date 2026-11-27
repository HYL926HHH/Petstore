package com.mypetstore.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderMapper {
    String LIST_FILTER = """
            FROM sales_order
            WHERE user_id = #{userId}
            <if test="query.status() != 'ALL'">AND status = #{query.status}</if>
            <if test="query.orderNo() != ''">AND order_no = #{query.orderNo}</if>
            """;

    @Insert("""
            INSERT INTO sales_order (order_no, user_id, status, total_amount,
                                     receiver_name, receiver_phone, receiver_address, created_at, updated_at)
            VALUES (#{orderNo}, #{userId}, 'PENDING_PAYMENT', #{totalAmount},
                    #{shipping.receiverName}, #{shipping.receiverPhone}, #{shipping.receiverAddress},
                    #{createdAt}, #{createdAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertPending(PendingOrder order);

    @Insert("""
            INSERT INTO sales_order_item (order_id, product_id, sku_snapshot, product_name_snapshot,
                                          cover_image_snapshot, unit_price, quantity, line_amount)
            VALUES (#{orderId}, #{item.productId}, #{item.sku}, #{item.name}, #{item.coverImage},
                    #{item.unitPrice}, #{item.quantity}, #{item.lineAmount})
            """)
    int insertItem(@Param("orderId") long orderId, @Param("item") Item item);

    @Select("<script>SELECT COUNT(*) " + LIST_FILTER + "</script>")
    @Options(useCache = false)
    long countOwnedOrders(@Param("userId") long userId, @Param("query") OrderListQuery query);

    @Select("""
            <script>
            SELECT id, order_no AS orderNo, status, total_amount AS totalAmount, created_at AS createdAt
            """ + LIST_FILTER + """
            ORDER BY created_at DESC, id DESC
            LIMIT #{query.pageSize} OFFSET #{offset}
            </script>
            """)
    @Options(useCache = false)
    List<Summary> selectOwnedOrders(@Param("userId") long userId, @Param("query") OrderListQuery query,
                                   @Param("offset") long offset);

    @Select("""
            SELECT id, order_no AS orderNo, status, total_amount AS totalAmount,
                   receiver_name AS receiverName, receiver_phone AS receiverPhone, receiver_address AS receiverAddress,
                   created_at AS createdAt, payment_method AS paymentMethod, payment_no AS paymentNo,
                   paid_at AS paidAt, cancelled_at AS cancelledAt, shipped_at AS shippedAt, completed_at AS completedAt
            FROM sales_order
            WHERE user_id = #{userId} AND id = #{orderId}
            """)
    @Options(useCache = false)
    Detail selectOwnedOrder(@Param("userId") long userId, @Param("orderId") long orderId);

    @Select("""
            SELECT i.product_id AS productId, i.sku_snapshot AS sku, i.product_name_snapshot AS name,
                   i.cover_image_snapshot AS coverImage, i.unit_price AS unitPrice, i.quantity, i.line_amount AS lineAmount
            FROM sales_order_item i
            JOIN sales_order o ON o.id = i.order_id
            WHERE o.user_id = #{userId} AND o.id = #{orderId}
            ORDER BY i.id
            """)
    @Options(useCache = false)
    List<Item> selectOwnedItems(@Param("userId") long userId, @Param("orderId") long orderId);

    @Select("""
            SELECT status, created_at AS createdAt
            FROM sales_order
            WHERE id = #{orderId} AND user_id = #{userId}
            FOR UPDATE
            """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    CancellationState lockOwnedOrder(@Param("userId") long userId, @Param("orderId") long orderId);

    @Update("""
            UPDATE sales_order
            SET status = 'CANCELLED', cancelled_at = #{cancelledAt}, updated_at = #{cancelledAt}
            WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING_PAYMENT'
            """)
    int cancelPendingOrder(@Param("userId") long userId, @Param("orderId") long orderId,
                           @Param("cancelledAt") LocalDateTime cancelledAt);

    @Update("""
            UPDATE sales_order
            SET status = 'PAID',
                payment_method = 'MOCK',
                payment_no = #{paymentNo},
                paid_at = #{paidAt},
                updated_at = #{paidAt}
            WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING_PAYMENT'
            """)
    int markPendingOrderPaid(@Param("userId") long userId, @Param("orderId") long orderId,
                             @Param("paymentNo") String paymentNo, @Param("paidAt") LocalDateTime paidAt);

    @Getter
    @RequiredArgsConstructor
    final class PendingOrder {
        @Setter
        private Long id;
        private final long userId;
        private final String orderNo;
        private final BigDecimal totalAmount;
        private final ShippingInput shipping;
        private final LocalDateTime createdAt;
    }

    record Summary(long id, String orderNo, OrderStatus status, BigDecimal totalAmount, LocalDateTime createdAt) {
    }

    record CancellationState(OrderStatus status, LocalDateTime createdAt) {
    }

    record Detail(long id, String orderNo, OrderStatus status, BigDecimal totalAmount, String receiverName,
                  String receiverPhone, String receiverAddress, LocalDateTime createdAt, String paymentMethod,
                  String paymentNo, LocalDateTime paidAt, LocalDateTime cancelledAt, LocalDateTime shippedAt,
                  LocalDateTime completedAt) {
        public String amountLabel() {
            return switch (status) {
                case PENDING_PAYMENT -> "应付";
                case CANCELLED -> "订单总额";
                case PAID, SHIPPED, COMPLETED -> "已模拟支付";
            };
        }
    }

    record Item(long productId, String sku, String name, String coverImage, BigDecimal unitPrice,
                int quantity, BigDecimal lineAmount) {
    }
}
