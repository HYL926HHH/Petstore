package com.mypetstore.order;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.mypetstore.order.OrderPaymentRejected.Reason.ORDER_UNAVAILABLE;
import static com.mypetstore.order.OrderPaymentRejected.Reason.STATE_CONFLICT;

@Service
public class OrderPaymentService {
    private final OrderMapper orders;
    private final PaymentNumberGenerator paymentNumbers;
    private final Clock clock;

    public OrderPaymentService(OrderMapper orders, PaymentNumberGenerator paymentNumbers, Clock clock) {
        this.orders = orders;
        this.paymentNumbers = paymentNumbers;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OrderMapper.Detail loadForPayment(long userId, long orderId) {
        OrderMapper.Detail order = orders.selectOwnedOrder(userId, orderId);
        if (order == null) {
            throw new OrderPaymentRejected(ORDER_UNAVAILABLE);
        }
        if (order.status() != OrderStatus.PENDING_PAYMENT) {
            throw new OrderPaymentRejected(STATE_CONFLICT);
        }
        return order;
    }

    @Transactional
    public PaymentResult submit(long userId, long orderId, PaymentOutcome outcome) {
        // 与取消订单共用 sales_order.PRIMARY 排他行锁，先锁再按当前读最新状态决策
        var order = orders.lockOwnedOrder(userId, orderId);
        if (order == null) {
            throw new OrderPaymentRejected(ORDER_UNAVAILABLE);
        }
        if (order.status() == OrderStatus.PENDING_PAYMENT) {
            if (outcome == PaymentOutcome.FAILURE) {
                return PaymentResult.FAILED;
            }
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
            LocalDateTime paidAt = now.isBefore(order.createdAt()) ? order.createdAt() : now;
            String paymentNo = paymentNumbers.nextPaymentNo();
            requireOne(orders.markPendingOrderPaid(userId, orderId, paymentNo, paidAt));
            return PaymentResult.PAID;
        }
        if (order.status() == OrderStatus.PAID && outcome == PaymentOutcome.SUCCESS) {
            return PaymentResult.ALREADY_PAID;
        }
        throw new OrderPaymentRejected(STATE_CONFLICT);
    }

    private static void requireOne(int affected) {
        if (affected != 1) {
            throw new IllegalStateException("模拟支付写入行数异常");
        }
    }
}
