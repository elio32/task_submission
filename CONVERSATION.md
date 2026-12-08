# Task 10: cancel order (conversation and work log)

Date: 2026-12-08

## The request

> Here I want to do a task. Here is what it requires:
>
> **Your task:** Add order cancellation to an existing service.
> Download the starter files: a small order service with its own conventions and tests. Add the ability to cancel an order: only pending or paid orders can be cancelled, cancelling a paid order must trigger a refund, and a cancelled order can't change status again. Follow the existing patterns and add tests.
>
> Once you finish, please save the whole conversation and what you did in an .md file inside this folder.

## What I read first

- `Order.java` holds the state machine (`ALLOWED_TRANSITIONS`, `canTransition`, `transition`), which throws `OrderException(INVALID_TRANSITION)`.
- `OrderService` follows one pattern for each action: `clock.instant()`, `load`, `transition`, `repo.save`, then `events.publish(...)`.
- `OrderEvent` is a sealed interface with one record per action.
- `PaymentGateway.refund(paymentId, amount)` returns a refund id. Its comment says money only goes back through `refund()`.
- When a payment uses **store credit**, only `amountPaid` is charged through `paymentId`, and `storeCreditUsed` covers the rest.
- The test file already had a `Refund` record and a fake gateway that records refunds. Nothing used them yet, so they were waiting for this feature.

## What I changed

| File | Change |
|---|---|
| `OrderStatus.java` | Added `CANCELLED`. |
| `Order.java` | `PENDING` and `PAID` can now move to `CANCELLED`. Added `CANCELLED -> Set.of()`. Without that entry, `canTransition` would throw a NullPointerException instead of a clean `INVALID_TRANSITION`. |
| `OrderEvent.java` | Added the `Cancelled(orderId, at, refundId, refundedAmount)` event. The refund fields are `null` when nothing was refunded. |
| `OrderService.java` | Added `cancel(orderId)`, which follows the same pattern as `pay` and `ship`. |
| `OrderServiceTest.java` | Added 7 tests. |

### `cancel()` rules

1. The state machine checks the transition first, so a cancel from `SHIPPED`, `DELIVERED` or `CANCELLED` fails with `INVALID_TRANSITION` and nothing happens.
2. For a **paid** order, the refund is `amountPaid` and **not** `total`. Store credit never went through the payment provider, so the gateway must not pay it back as cash.
3. If store credit covered the whole order (`amountPaid` = 0), the gateway is not called.
4. The refund happens **before** the order is saved. If the provider fails, the exception propagates and the order stays `PAID`, so you never get a "cancelled but not refunded" order.
5. A second cancel is refused by the state machine, so a customer can't be refunded twice.

## Tests added

- `cancelsAPendingOrderWithoutARefund`
- `cancellingAPaidOrderRefundsThePayment` (refund 44.99, event carries `ref_1`)
- `refundsOnlyTheChargedPartWhenStoreCreditWasUsed` (10 store credit, refund 34.99)
- `doesNotCallTheGatewayWhenStoreCreditCoveredEverything`
- `refusesToCancelAShippedOrder`
- `aCancelledOrderCannotChangeStatusAgain` (cancel, pay and ship all refused, one refund only)
- `leavesThePaidOrderUntouchedWhenTheRefundFails`

## Result

`mvn test` result: **15 tests run, 0 failures, 0 errors** (8 existing and 7 new).

## Open points (not built, outside the brief)

- **Giving store credit back:** the service has no store-credit API, so a cancelled order's `storeCreditUsed` is not returned to the customer here. The `Order` still records the amount, so whoever owns store credit can return it from the `Cancelled` event.
- **Saving the refund id on `Order`:** it is in the event only. Adding a field to the record would change every constructor call. Add it if something needs to read the refund back from the order.
- `NOTES.md` was left as it was, because the task asks for nothing written there.
