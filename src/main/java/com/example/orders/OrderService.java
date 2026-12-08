package com.example.orders;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class OrderService {
    private final OrderRepository repo;
    private final EventPublisher events;
    private final PaymentGateway payments;
    private final Clock clock;

    public OrderService(OrderRepository repo, EventPublisher events, PaymentGateway payments) {
        this(repo, events, payments, Clock.systemUTC());
    }

    public OrderService(OrderRepository repo, EventPublisher events, PaymentGateway payments, Clock clock) {
        this.repo = repo;
        this.events = events;
        this.payments = payments;
        this.clock = clock;
    }

    public Order create(String customerId, List<OrderLine> lines) {
        if (lines.isEmpty() || lines.stream().anyMatch(l -> l.quantity() <= 0)) {
            throw new OrderException(
                    OrderException.Code.INVALID_ORDER, "An order needs at least one line with a positive quantity");
        }
        Instant at = clock.instant();
        Order order = Order.pending(UUID.randomUUID().toString(), customerId, lines, at);
        repo.save(order);
        events.publish(new OrderEvent.Created(order.id(), at, order.total()));
        return order;
    }

    public Order pay(String orderId, String paymentId) {
        return pay(orderId, paymentId, BigDecimal.ZERO);
    }

    public Order pay(String orderId, String paymentId, BigDecimal storeCredit) {
        Instant at = clock.instant();
        Order pending = load(orderId);
        Order paid = pending.transition(OrderStatus.PAID, at);
        if (storeCredit == null || storeCredit.signum() < 0 || storeCredit.compareTo(pending.total()) > 0) {
            throw new OrderException(
                    OrderException.Code.INVALID_ORDER, "Store credit must be between 0 and the order total");
        }
        BigDecimal amountPaid = pending.total().subtract(storeCredit.setScale(2, RoundingMode.HALF_UP));
        Order order = paid.withPayment(paymentId, storeCredit, amountPaid);
        repo.save(order);
        events.publish(new OrderEvent.Paid(orderId, at, paymentId, amountPaid));
        return order;
    }

    public Order ship(String orderId, String trackingNumber) {
        Instant at = clock.instant();
        Order order = load(orderId).transition(OrderStatus.SHIPPED, at).withTrackingNumber(trackingNumber);
        repo.save(order);
        events.publish(new OrderEvent.Shipped(orderId, at, trackingNumber));
        return order;
    }

    public Order cancel(String orderId) {
        Instant at = clock.instant();
        Order current = load(orderId);
        Order cancelled = current.transition(OrderStatus.CANCELLED, at);
        String refundId = null;
        BigDecimal refunded = null;
        // Only the part charged through paymentId goes back via the gateway; store credit never passed through it.
        if (current.status() == OrderStatus.PAID && current.amountPaid().signum() > 0) {
            refunded = current.amountPaid();
            refundId = payments.refund(current.paymentId(), refunded);
        }
        repo.save(cancelled);
        events.publish(new OrderEvent.Cancelled(orderId, at, refundId, refunded));
        return cancelled;
    }

    private Order load(String orderId) {
        return repo.findById(orderId).orElseThrow(
                () -> new OrderException(OrderException.Code.ORDER_NOT_FOUND, "Order " + orderId + " not found"));
    }
}
