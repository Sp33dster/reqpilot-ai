# ReqPilot AI – Implementation Roadmap

Priorities:

- **P0** – required for a working end-to-end Proof of Concept.
- **P1** – makes the PoC robust, observable and easier to evaluate.
- **P2** – valuable extensions after the PoC is validated.

Implement in priority order. Each item is done when its tests pass in `./mvnw verify` without DIAL
credentials. Architecture: [architecture.md](architecture.md).

## P0 – End-to-end PoC

| # | Item | Module | Status |
|---|---|---|---|
| P0.1 | Infrastructure: PostgreSQL 17 + pgvector (Compose, Testcontainers), Flyway (`V1` vector extension, `V2` `vector_store`), Spring AI pgvector config with schema validation, env-based credentials | `shared` | ✅ done |
| P0.2a | Requirements domain: `Project`, `FeatureArea`, `UserStory`, `AcceptanceCriterion`, `ProjectRequirements` (was `RequirementContext`), `AnalysisRequest`, `SourceReference`, `ClarificationQuestion`, `Assumption`; migrations V3–V5; JdbcClient queries; deterministic ECOMMERCE demo dataset (`demo` profile) | `requirement`, `analysis`, `agent`, `shared` | ✅ done |
| P0.2 | Requirement intake: `POST /api/requirements`, `GET /api/requirements/{id}`, table `requirement`, Bean Validation, OpenAPI docs | `requirement` | ☐ |
| P0.3 | Knowledge ingestion: upload plain text / Markdown source, store `source_document`, chunk, embed, write to `vector_store` with `sourceId`/`chunkId` metadata | `knowledge` | ☐ |
| P0.4 | Knowledge retrieval: similarity search returning document chunks as `ContextSource`s via `AdditionalContextProvider` | `knowledge` | ☐ |
| P0.1b | EPAM AI DIAL integration: `LlmGateway` / `EmbeddingGateway` ports, DIAL adapter on Spring AI (Foundry mode), structured output to records, timeouts, WireMock tests, opt-in live smoke tests | `shared`, `integration` | ✅ done (live run pending credentials) |
| P0.5 | Agent contracts: remaining input/output records for the four agents (`SourceReference`, `ClarificationQuestion`, `Assumption` exist) | `agent`, `shared` | ☐ |
| P0.6 | Prompt templates `v1` for the four agents as resource files | `agent` | ☐ |
| P0.7a | Context Discovery Agent: `Agent` interface, `ContextDiscoveryAgent`, prompt `context-discovery/v1`, typed `RequirementContext`, output validation (unknown references rejected, unsupported facts demoted), `AdditionalContextProvider` extension point, opt-in live test | `agent` | ✅ done (live run pending credentials) |
| P0.7 | Remaining three agents implemented on `LlmGateway.generateStructured`, one call per agent | `agent` | ☐ |
| P0.8 | Deterministic validators: structure, Bean Validation, referential integrity, grounding of excerpts | `analysis` | ☐ |
| P0.9 | Orchestrator: sequential workflow, one bounded retry on validation failure, persistence of `analysis_run` / `analysis_step`, no LLM call inside a transaction | `analysis` | ☐ |
| P0.10 | API: `POST /api/requirements/{id}/analyses` (synchronous), `GET /api/analyses/{id}` | `analysis` | ☐ |
| P0.11 | Report: JSON report separating confirmed facts from generated content, coverage gaps computed in Java | `report` | ☐ |
| P0.12 | Tests: unit tests with mocked agents (`LlmGateway` stubs); end-to-end analysis test with WireMock-stubbed DIAL | all | ☐ |

**P0 exit criterion:** a feature description plus one ingested source document produces a persisted,
validated analysis with requirements, acceptance criteria, test scenarios, questions and risks,
retrievable as a JSON report.

## P1 – Robustness and evaluation

| # | Item | Module |
|---|---|---|
| P1.1 | Automated module boundary test (ArchUnit or Spring Modulith – new dependency, to be justified when added) | all |
| P1.2 | Asynchronous analysis execution (Spring `TaskExecutor`, polling via `GET /api/analyses/{id}`), still Spring MVC | `analysis` |
| P1.3 | Single Java-controlled revision loop when the Quality Reviewer returns `NEEDS_REVISION` (max 1 iteration) | `analysis` |
| P1.4 | Observability: Actuator health for DB/vector store, metrics for LLM latency, token usage and validation failures | `shared`, `analysis` |
| P1.5 | Markdown export of the report | `report` |
| P1.6 | Error model: consistent `ProblemDetail` responses, validation error mapping | `shared` |
| P1.7 | Evaluation dataset: a small set of sample feature descriptions and sources with expected properties, run via the opt-in smoke profile | tests |
| P1.8 | Prompt version management: version recorded per step, simple comparison of runs between prompt versions | `agent`, `analysis` |

## P2 – Extensions

| # | Item | Module |
|---|---|---|
| P2.1 | Import sources from external systems (e.g. Confluence pages, Jira issues), WireMock-tested adapters | `integration` |
| P2.2 | Export results to an issue tracker (e.g. create Jira stories / test cases) | `integration` |
| P2.3 | Human-in-the-loop: answer clarification questions and re-run affected agents | `analysis` |
| P2.4 | Hybrid retrieval (full-text + vector) and metadata filtering | `knowledge` |
| P2.5 | Authentication and per-project data separation | `shared` |
| P2.6 | Simple web UI for submitting requirements and reading reports | – |

## Cross-cutting rules for every item

- No speculative abstractions; add a port only where an adapter is replaceable or a test needs it.
- New tables only via new Flyway migrations.
- AI-generated content stays separate from confirmed source facts.
- Dependency version changes must be explained.
- Verify every Spring AI API against version 2.1.0 before use.
