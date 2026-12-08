package com.example.orders;

public interface EventPublisher {
    void publish(OrderEvent event);
}
