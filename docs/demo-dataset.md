# Demo dataset – ECOMMERCE

Synthetic but realistic requirements of a fictional online shop, used to demonstrate and evaluate
ReqPilot AI. Defined in [`src/main/resources/demo/ecommerce-demo-dataset.sql`](../src/main/resources/demo/ecommerce-demo-dataset.sql).

**Primary demo scenario** (project `ECOMMERCE`, feature area `LOYALTY`):

> Customers should be able to collect loyalty points for purchases and exchange them for discounts.

## Loading

The dataset is **not** a Flyway migration and is never loaded in production.

| How | Effect |
|---|---|
| Start the app with profile `demo` (`--spring.profiles.active=demo`) | Loads at startup (`reqpilot.demo.load-on-startup=true`) |
| `DemoDatasetLoader.load()` (e.g. from tests) | Loads on demand |

Loading is **idempotent and deterministic**: the `ECOMMERCE` project is deleted and re-inserted with
identical content in one transaction. Rows are addressed by business keys; database ids can change
between loads, keys (`US-LOY-01`, `US-LOY-01-AC1`) never do.

## Content

1 project · 3 feature areas · 12 user stories · 18 acceptance criteria (4 stories / 6 criteria per area).

| Area | Story | Title | Status | ACs |
|---|---|---|---|---|
| CHECKOUT | US-CHK-01 | Review cart before placing an order | CONFIRMED | 2 |
| CHECKOUT | US-CHK-02 | Apply a discount code at checkout (one code per order) | CONFIRMED | 2 |
| CHECKOUT | US-CHK-03 | Check out as a guest | CONFIRMED | 1 |
| CHECKOUT | US-CHK-04 | Receive an order confirmation | CONFIRMED | 1 |
| PAYMENT | US-PAY-01 | Pay by card | CONFIRMED | 2 |
| PAYMENT | US-PAY-02 | Pay with a digital wallet | CONFIRMED | 1 |
| PAYMENT | US-PAY-03 | Refund a cancelled order | CONFIRMED | 2 |
| PAYMENT | US-PAY-04 | Partially refund returned items | CONFIRMED | 1 |
| LOYALTY | US-LOY-01 | Join the loyalty programme (registered customers only, free) | CONFIRMED | 2 |
| LOYALTY | US-LOY-02 | View loyalty points balance (new member: zero) | CONFIRMED | 2 |
| LOYALTY | US-LOY-03 | Collect points for purchases | DRAFT | 1 |
| LOYALTY | US-LOY-04 | Exchange points for a discount | DRAFT | 1 |

`DRAFT` stories are written down but not agreed: their content is not a confirmed rule.

### Confirmed loyalty facts

- Only registered customers can join; membership is free; guests get no membership (US-LOY-01).
- A member can see the current points balance; a new member sees zero (US-LOY-02).

## Intentional information gaps

The dataset deliberately does **not** define the following loyalty rules. An analysis of the demo
scenario should raise them as clarification questions or clearly marked assumptions, never as
confirmed requirements. **Do not add them to the dataset without an explicit business decision.**

Recorded as open questions in the dataset:

| Gap | Where |
|---|---|
| Earning rate (points per amount spent) | US-LOY-03, "Open question" |
| Conversion of points into a discount | US-LOY-04, "Open question" |

Not mentioned anywhere (to be discovered by the analysis):

| Gap | Related existing requirements |
|---|---|
| Expiry of points | – |
| Effect of full refunds/cancellations on earned and redeemed points | US-PAY-03 |
| Effect of partial refunds on points | US-PAY-04 |
| When points are credited (payment, shipment, end of return period) | US-PAY-01, US-LOY-03-AC1 |
| Which amount earns points (shipping, discounts, part paid with points) | US-CHK-01-AC2, US-CHK-02 |
| Minimum / maximum points per redemption, maximum discount share | US-LOY-04 |
| Combining a points discount with a discount code | US-CHK-02 ("one discount code per order"), US-LOY-04-AC1 |
| Points for guest orders, e.g. after later registration | US-CHK-03, US-LOY-01-AC2 |
| Rounding of fractional points | – |

## Knowledge base (RAG)

Four synthetic project documents in [`src/main/resources/demo/knowledge`](../src/main/resources/demo/knowledge),
all `CONFIRMED`, ingested for project `ECOMMERCE` on request (see
[local-development.md](local-development.md), section 6):

| Document id | Type | Content |
|---|---|---|
| `business-rules` | `BUSINESS_RULES` | Accounts, checkout and order total, order statuses, discount codes, payments, cancellations/returns/refunds, loyalty programme |
| `definition-of-ready` | `PROCESS_GUIDELINE` | When a story is ready: content, decided business rules and quantities, finance sign-off for monetary values, dependencies |
| `api-conventions` | `TECHNICAL_GUIDELINE` | REST and versioning, money and time formats, problem details, idempotency keys, optimistic locking, pagination, personal data |
| `qa-standards` | `QUALITY_STANDARD` | Scenario rules (pending on open questions), boundary values, concurrency of balances, test data, release criteria |

The documents repeat the confirmed facts of the SQL dataset (one discount code per order, guest
checkout, `PAID`/`REFUNDED`/`PARTIALLY_REFUNDED`, refunds to the original payment method, free
membership for registered customers only, zero balance for new members) and add consistent detail
that the SQL dataset leaves open outside the loyalty programme (e.g. a 30-day return period, the
`PENDING_PAYMENT`/`SHIPPED`/`CANCELLED` statuses, API conventions).

The loyalty section of `business-rules` keeps the same gaps: it records the two open decisions of
US-LOY-03/04 (earning rate; conversion with the finance team) and states that no other loyalty rule
is approved. None of the gaps above is defined in any document. Process and quality documents
point to the gaps without filling them (Definition of Ready: undecided quantities and monetary
changes block readiness; QA standards: concurrency tests for balances such as loyalty points).

Automated guards (`DemoKnowledgeBaseTest`): the four documents parse and are `CONFIRMED`; chunks
stay within 400 tokens; the confirmed SQL facts and the two open decisions are present; no chunk
mentioning loyalty or points contains a digit; no chunk says that points expire, are credited,
earned or deducted.

## SQL dataset guards

Automated guards (`DemoDatasetIntegrationTest`): loyalty stories and criteria contain no digits
(no invented rates, thresholds or periods), US-LOY-03/04 stay `DRAFT` with recorded open questions,
and no other feature area mentions points.
