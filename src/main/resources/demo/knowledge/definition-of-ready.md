---
title: Definition of Ready
type: PROCESS_GUIDELINE
status: CONFIRMED
version: 1.4
---

# Definition of Ready

A user story may enter a sprint only when it meets the Definition of Ready. The product owner checks
the criteria before refinement ends; the team can refuse a story that does not meet them.

## Story content

- The story is written as "As a role, I want capability, so that benefit" and names a real user role.
- The story has at least one acceptance criterion written as Given / When / Then.
- Every acceptance criterion describes observable, verifiable behaviour. Vague words such as "fast",
  "simple" or "user-friendly" are replaced by measurable statements.
- The story is small enough to be finished within one sprint.

## Business rules and open questions

- Every business rule the story depends on is recorded in the business rules document or in a
  confirmed user story.
- Quantities the behaviour depends on, such as rates, limits, periods, thresholds and amounts, are
  decided by the business owner and written down. A story that leaves such a value open is not ready.
- Open questions are answered, or explicitly deferred with an owner and a due date.
- Stories with the status `DRAFT` are not ready: their content is a proposal, not an agreement.
- Changes to monetary amounts, such as prices, discounts, refunds or stored customer value, need a
  sign-off from the finance team before the story is ready.

## Dependencies and impact

- Interactions with other feature areas are identified, in particular checkout, payment, refunds
  and discount codes, and the owners of those areas have reviewed the story.
- New or changed APIs follow the API conventions.
- Personal data processed by the story has been reviewed by the data protection officer.
- The test approach is agreed according to the QA standards, including test data.
