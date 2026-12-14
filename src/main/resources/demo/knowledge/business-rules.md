---
title: Business rules
type: BUSINESS_RULES
status: CONFIRMED
version: 2.3
---

# Business rules

This document records the business rules of the online shop that product management has approved.
A rule is binding only when it is written here or in a confirmed user story. Proposals and ideas
that are still under discussion are not business rules.

## Customer accounts

Visitors can buy as guests or as registered customers. A registered customer has an account with
an email address and a password and can see the history of their orders.

A guest provides an email address and a delivery address for each order. Guest orders are not
linked to a customer account, and the shop does not create an account automatically.

## Orders and checkout

The checkout summary lists every item with its quantity, unit price and line total. The order
total equals the sum of the line totals plus shipping costs minus applied discounts.

An order is confirmed only after the payment has been authorised. The customer then receives an
order confirmation email with the order number, the ordered items and the order total.

### Order statuses

- `PENDING_PAYMENT`: the order has been placed, the payment is not yet authorised.
- `PAID`: the payment service provider has authorised the payment.
- `SHIPPED`: the parcel has been handed over to the carrier.
- `CANCELLED`: the order was cancelled before shipment.
- `REFUNDED`: the full amount paid has been refunded.
- `PARTIALLY_REFUNDED`: the amount for some returned items has been refunded.

A declined payment leaves the order unpaid; the customer can retry with another payment method.

## Discount codes

Discount codes are issued by marketing campaigns. Only one discount code can be applied per order.
A code must be valid and active when it is applied; an expired or unknown code is rejected with an
error message and the order total stays unchanged.

An applied discount is shown as a separate line in the checkout summary. Discount codes cannot be
exchanged for cash.

## Payments

Customers pay online by credit or debit card or with a supported digital wallet. Card data is
handled only by the external payment service provider; the shop never stores card numbers.

## Cancellations, returns and refunds

A paid order can be cancelled until it is shipped. For a cancelled order, customer service refunds
the full amount paid to the original payment method. When the payment service provider confirms the
refund, the order status changes to `REFUNDED` and the customer is notified by email.

Customers can return items within 30 days of delivery. Customer service refunds only the amount for
the returned items, and the order status changes to `PARTIALLY_REFUNDED`. Refunds always go to the
original payment method.

## Loyalty programme

Registered customers can join the loyalty programme from their account settings. Membership is free
of charge and requires accepting the programme terms. Guests cannot join without creating an
account, and placing a guest order never creates a membership.

A loyalty member can see their current loyalty points balance in the loyalty section of their
account. A new member who has not collected any points yet sees a balance of zero points.

How members collect points and how points are used are still being defined. Open decisions recorded
by the product owner: the earning rate has not been decided yet, and how points convert into a
discount is still to be defined with the finance team. Until these decisions are recorded here, no
other loyalty rule is approved.
