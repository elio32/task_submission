package com.example.orders;

import java.math.BigDecimal;
import java.time.Instant;

public sealed interface OrderEvent {
    String orderId();

    Instant at();

    record Created(String orderId, Instant at, BigDecimal total) implements OrderEvent {
    }

    record Paid(String orderId, Instant at, String paymentId, BigDecimal amount) implements OrderEvent {
    }

    record Shipped(String orderId, Instant at, String trackingNumber) implements OrderEvent {
    }

    // refundId and refundedAmount are null when nothing was charged through the payment provider
    record Cancelled(String orderId, Instant at, String refundId, BigDecimal refundedAmount) implements OrderEvent {
    }
}
