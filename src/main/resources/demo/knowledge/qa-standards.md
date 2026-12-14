---
title: QA standards
type: QUALITY_STANDARD
status: CONFIRMED
version: 2.1
---

# QA standards

These standards define how features of the online shop are specified for testing and verified
before release. They apply to every team.

## Test specification

- Every acceptance criterion is covered by at least one test scenario before development starts.
- Test scenarios are written as Given / When / Then and state one observable expected result.
- A scenario whose expected result depends on an open business decision is marked as pending and
  names the open question. Testers never invent an expected value.
- Negative scenarios cover invalid input, missing permissions and rejected operations.

## Test design techniques

- Business rules with numeric values are tested with boundary value analysis: the boundary itself,
  the values directly below and above it, zero and the largest allowed value.
- Rules with several conditions are tested with a decision table that covers every combination
  that changes the outcome.
- Status transitions, such as the order statuses, are tested for every allowed transition and for
  rejected transitions.

## Money, balances and concurrency

- Calculations of order totals, discounts and refunds are tested with rounding cases and with
  amounts that cannot be represented exactly in binary floating point.
- Any feature that changes a stored customer balance, for example loyalty points, is tested for
  simultaneous operations on the same balance and for repeated requests with the same idempotency
  key. The balance must never become inconsistent with the recorded transactions.
- Refund scenarios cover full and partial refunds and their effect on every value derived from the
  order.

## Test data and environments

- Only synthetic test data is used. Real customer data must not be copied into test environments.
- Card payments are tested with the test cards of the payment service provider; real card numbers
  are never used.
- Email notifications are verified with a mail catcher in test environments.

## Release criteria

- All test scenarios of the release pass, or the remaining failures are accepted by the product
  owner and documented.
- Automated regression tests of checkout and payment run for every change that touches order
  totals, discounts or refunds.
- Line coverage of new code is at least 80 percent; critical calculation code is covered by unit
  tests for every business rule.
- No open defect of severity critical or high remains.
