package com.example.orders;

public class OrderException extends RuntimeException {
    public enum Code {
        ORDER_NOT_FOUND,
        INVALID_TRANSITION,
        INVALID_ORDER
    }

    private final Code code;

    public OrderException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
