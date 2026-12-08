package com.example.orders;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record Order(
        String id,
        String customerId,
        List<OrderLine> lines,
        BigDecimal total,
        OrderStatus status,
        Instant createdAt,
        Instant updatedAt,
        String paymentId,
        // Store credit can cover part of the total; the rest is charged through paymentId
        BigDecimal storeCreditUsed,
        BigDecimal amountPaid,
        String trackingNumber) {

    public static final Map<OrderStatus, Set<OrderStatus>> ALLOWED_TRANSITIONS = Map.of(
            OrderStatus.PENDING, Set.of(OrderStatus.PAID, OrderStatus.CANCELLED),
            OrderStatus.PAID, Set.of(OrderStatus.SHIPPED, OrderStatus.CANCELLED),
            OrderStatus.SHIPPED, Set.of(OrderStatus.DELIVERED),
            OrderStatus.DELIVERED, Set.of(),
            OrderStatus.CANCELLED, Set.of());

    public Order {
        lines = List.copyOf(lines);
    }

    public static Order pending(String id, String customerId, List<OrderLine> lines, Instant at) {
        return new Order(id, customerId, lines, total(lines), OrderStatus.PENDING, at, at, null, null, null, null);
    }

    public static boolean canTransition(OrderStatus from, OrderStatus to) {
        return ALLOWED_TRANSITIONS.get(from).contains(to);
    }

    public static BigDecimal total(List<OrderLine> lines) {
        return lines.stream()
                .map(l -> l.unitPrice().setScale(2, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    public Order transition(OrderStatus to, Instant at) {
        if (!canTransition(status, to)) {
            throw new OrderException(
                    OrderException.Code.INVALID_TRANSITION,
                    "Order " + id + " cannot move from " + status + " to " + to);
        }
        return new Order(id, customerId, lines, total, to, createdAt, at,
                paymentId, storeCreditUsed, amountPaid, trackingNumber);
    }

    public Order withPayment(String paymentId, BigDecimal storeCreditUsed, BigDecimal amountPaid) {
        return new Order(id, customerId, lines, total, status, createdAt, updatedAt,
                paymentId, storeCreditUsed, amountPaid, trackingNumber);
    }

    public Order withTrackingNumber(String trackingNumber) {
        return new Order(id, customerId, lines, total, status, createdAt, updatedAt,
                paymentId, storeCreditUsed, amountPaid, trackingNumber);
    }
}
