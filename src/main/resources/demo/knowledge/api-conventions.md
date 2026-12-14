---
title: API conventions
type: TECHNICAL_GUIDELINE
status: CONFIRMED
version: 3.0
---

# API conventions

These conventions apply to every HTTP API of the online shop, internal and public. Deviations need
the approval of the architecture board.

## Resources and versioning

- APIs are RESTful and resource-oriented: plural nouns (`/orders`, `/customers/{customerId}/orders`),
  no verbs in paths.
- The major version is part of the path, e.g. `/api/v1/orders`. Breaking changes require a new
  major version; the previous version stays available for at least 6 months after the deprecation
  notice.
- JSON field names use camelCase. Enumerations are upper case with underscores, e.g. `PAID`.

## Data formats

- Monetary amounts are objects with a decimal string and an ISO 4217 currency code:
  `{"amount": "49.90", "currency": "EUR"}`. Floating point numbers are never used for money.
- Timestamps are ISO 8601 in UTC, e.g. `2026-03-01T14:30:00Z`.
- Identifiers are opaque strings. Clients must not derive meaning from them.

## Errors

- Errors are returned as RFC 9457 problem details (`application/problem+json`) with `type`, `title`,
  `status` and, where helpful, `detail`.
- Validation errors use status 400 and list the invalid fields without echoing the rejected values.
- Status 404 is used for unknown resources, 409 for conflicts with the current state of a resource
  and 422 for requests that are well-formed but violate a business rule.

## Idempotency and concurrency

- Requests that create orders, payments or refunds require an `Idempotency-Key` header. The server
  stores the key for 24 hours and returns the original response for a repeated request.
- Updates of existing resources use optimistic locking: the response carries an `ETag`, and a
  `PUT` or `PATCH` must send it in `If-Match`. A stale version is rejected with 412.
- Callbacks from external providers, such as payment confirmations, can arrive more than once and
  out of order; their handlers must be idempotent.

## Lists and pagination

- Collections are paginated with `page` (zero-based) and `size` (default 20, maximum 100).
- Responses include `totalElements` and `totalPages`.

## Security and personal data

- All endpoints require TLS. Authenticated endpoints accept OAuth 2.0 bearer tokens only.
- Card data never passes through the shop's APIs; payments are handled by the external payment
  service provider.
- Personal data, such as email addresses, must not appear in URLs, query strings or logs.
