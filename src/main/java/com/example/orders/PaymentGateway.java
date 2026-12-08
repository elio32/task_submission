package com.example.orders;

import java.math.BigDecimal;

// The payment provider. The checkout charges the customer and passes the payment id to
// OrderService.pay(); money only goes back to the customer through refund().
public interface PaymentGateway {
    /** Returns the provider's refund id. */
    String refund(String paymentId, BigDecimal amount);
}
