package com.example.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-01T12:00:00Z");
    private static final List<OrderLine> LINES = List.of(
            new OrderLine("MUG-01", 2, new BigDecimal("12.5")),
            new OrderLine("TEE-M", 1, new BigDecimal("19.99")));

    private record Refund(String paymentId, BigDecimal amount) {
    }

    private InMemoryOrderRepository repo;
    private List<OrderEvent> published;
    private List<Refund> refunds;
    private OrderService service;

    @BeforeEach
    void setUp() {
        repo = new InMemoryOrderRepository();
        published = new ArrayList<>();
        refunds = new ArrayList<>();
        PaymentGateway payments = (paymentId, amount) -> {
            refunds.add(new Refund(paymentId, amount));
            return "ref_" + refunds.size();
        };
        service = new OrderService(repo, published::add, payments, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private OrderEvent lastEvent() {
        return published.get(published.size() - 1);
    }

    @Test
    void createsAPendingOrderWithTheComputedTotal() {
        Order order = service.create("cust-1", LINES);
        assertEquals(OrderStatus.PENDING, order.status());
        assertEquals(new BigDecimal("44.99"), order.total());
        assertEquals(order, repo.findById(order.id()).orElseThrow());
        assertEquals(List.of(new OrderEvent.Created(order.id(), NOW, new BigDecimal("44.99"))), published);
    }

    @Test
    void rejectsAnOrderWithoutLines() {
        OrderException error = assertThrows(OrderException.class, () -> service.create("cust-1", List.of()));
        assertEquals(OrderException.Code.INVALID_ORDER, error.code());
    }

    @Test
    void paysAPendingOrderAndPublishesOrderPaid() {
        String id = service.create("cust-1", LINES).id();
        Order paid = service.pay(id, "pay_123");
        assertEquals(OrderStatus.PAID, paid.status());
        assertEquals("pay_123", paid.paymentId());
        assertEquals(new OrderEvent.Paid(id, NOW, "pay_123", new BigDecimal("44.99")), lastEvent());
    }

    @Test
    void chargesOnlyWhatStoreCreditDoesNotCover() {
        String id = service.create("cust-1", LINES).id();
        Order paid = service.pay(id, "pay_123", new BigDecimal("10"));
        assertEquals(new BigDecimal("10"), paid.storeCreditUsed());
        assertEquals(new BigDecimal("34.99"), paid.amountPaid());
        assertEquals(new BigDecimal("34.99"), ((OrderEvent.Paid) lastEvent()).amount());
    }

    @Test
    void shipsAPaidOrderAndPublishesOrderShipped() {
        String id = service.create("cust-1", LINES).id();
        service.pay(id, "pay_123");
        Order shipped = service.ship(id, "TRK-9");
        assertEquals(OrderStatus.SHIPPED, shipped.status());
        assertEquals("TRK-9", shipped.trackingNumber());
        assertEquals(new OrderEvent.Shipped(id, NOW, "TRK-9"), lastEvent());
    }

    @Test
    void refusesToShipAnUnpaidOrder() {
        String id = service.create("cust-1", LINES).id();
        OrderException error = assertThrows(OrderException.class, () -> service.ship(id, "TRK-9"));
        assertEquals(OrderException.Code.INVALID_TRANSITION, error.code());
        assertEquals(OrderStatus.PENDING, repo.findById(id).orElseThrow().status());
    }

    @Test
    void refusesToPayTwice() {
        String id = service.create("cust-1", LINES).id();
        service.pay(id, "pay_123");
        OrderException error = assertThrows(OrderException.class, () -> service.pay(id, "pay_456"));
        assertEquals(OrderException.Code.INVALID_TRANSITION, error.code());
        assertEquals(1, published.stream().filter(OrderEvent.Paid.class::isInstance).count());
    }

    @Test
    void cancelsAPendingOrderWithoutARefund() {
        String id = service.create("cust-1", LINES).id();
        Order cancelled = service.cancel(id);
        assertEquals(OrderStatus.CANCELLED, cancelled.status());
        assertEquals(cancelled, repo.findById(id).orElseThrow());
        assertEquals(List.of(), refunds);
        assertEquals(new OrderEvent.Cancelled(id, NOW, null, null), lastEvent());
    }

    @Test
    void cancellingAPaidOrderRefundsThePayment() {
        String id = service.create("cust-1", LINES).id();
        service.pay(id, "pay_123");
        Order cancelled = service.cancel(id);
        assertEquals(OrderStatus.CANCELLED, cancelled.status());
        assertEquals(List.of(new Refund("pay_123", new BigDecimal("44.99"))), refunds);
        assertEquals(new OrderEvent.Cancelled(id, NOW, "ref_1", new BigDecimal("44.99")), lastEvent());
    }

    @Test
    void refundsOnlyTheChargedPartWhenStoreCreditWasUsed() {
        String id = service.create("cust-1", LINES).id();
        service.pay(id, "pay_123", new BigDecimal("10"));
        service.cancel(id);
        assertEquals(List.of(new Refund("pay_123", new BigDecimal("34.99"))), refunds);
    }

    @Test
    void doesNotCallTheGatewayWhenStoreCreditCoveredEverything() {
        String id = service.create("cust-1", LINES).id();
        service.pay(id, "pay_123", new BigDecimal("44.99"));
        Order cancelled = service.cancel(id);
        assertEquals(OrderStatus.CANCELLED, cancelled.status());
        assertEquals(List.of(), refunds);
    }

    @Test
    void refusesToCancelAShippedOrder() {
        String id = service.create("cust-1", LINES).id();
        service.pay(id, "pay_123");
        service.ship(id, "TRK-9");
        OrderException error = assertThrows(OrderException.class, () -> service.cancel(id));
        assertEquals(OrderException.Code.INVALID_TRANSITION, error.code());
        assertEquals(OrderStatus.SHIPPED, repo.findById(id).orElseThrow().status());
        assertEquals(List.of(), refunds);
    }

    @Test
    void aCancelledOrderCannotChangeStatusAgain() {
        String id = service.create("cust-1", LINES).id();
        service.pay(id, "pay_123");
        service.cancel(id);
        assertEquals(OrderException.Code.INVALID_TRANSITION,
                assertThrows(OrderException.class, () -> service.cancel(id)).code());
        assertEquals(OrderException.Code.INVALID_TRANSITION,
                assertThrows(OrderException.class, () -> service.pay(id, "pay_456")).code());
        assertEquals(OrderException.Code.INVALID_TRANSITION,
                assertThrows(OrderException.class, () -> service.ship(id, "TRK-9")).code());
        assertEquals(1, refunds.size());
        assertEquals(OrderStatus.CANCELLED, repo.findById(id).orElseThrow().status());
    }

    @Test
    void leavesThePaidOrderUntouchedWhenTheRefundFails() {
        PaymentGateway failing = (paymentId, amount) -> {
            throw new IllegalStateException("provider down");
        };
        service = new OrderService(repo, published::add, failing, Clock.fixed(NOW, ZoneOffset.UTC));
        String id = service.create("cust-1", LINES).id();
        service.pay(id, "pay_123");
        assertThrows(IllegalStateException.class, () -> service.cancel(id));
        assertEquals(OrderStatus.PAID, repo.findById(id).orElseThrow().status());
        assertEquals(0, published.stream().filter(OrderEvent.Cancelled.class::isInstance).count());
    }

    @Test
    void throwsOrderNotFoundForAnUnknownId() {
        OrderException error = assertThrows(OrderException.class, () -> service.pay("missing", "pay_1"));
        assertEquals(OrderException.Code.ORDER_NOT_FOUND, error.code());
    }
}
