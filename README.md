# ReqPilot AI

Proof of Concept of a **multi-agent requirements engineering assistant**. ReqPilot AI turns an
incomplete business feature description into structured, source-grounded engineering requirements:
business requirements, user stories, acceptance criteria (Given-When-Then), test scenarios,
clarification questions, assumptions and technical risks, with a requirements traceability matrix
and a report status decided by deterministic Java checks.

AI-generated content is always kept apart from confirmed source facts, and every report status still
requires human review. The PoC is not a product: see [Known limitations](#known-limitations).

## Architecture overview

A modular monolith (package by feature) in which **Java controls the workflow** and the LLM performs
the semantic analysis. PostgreSQL is the source of truth.

```
POST /api/v1/analyses ─► report.AnalysisService (stores the run: PENDING → RUNNING → COMPLETED | FAILED)
   └─► analysis.AnalysisOrchestrator (sequential, typed handoffs, no DB transaction during LLM calls)
         1. Context Discovery Agent   SQL requirements (RequirementCatalog) + RAG chunks (pgvector)
                                      → confirmed facts (verbatim-checked), gaps, assumptions, questions
         2. Business Analyst Agent    → business requirements, user stories, acceptance criteria
         3. Technical & QA Agent      → Given-When-Then test scenarios, blocked criteria, risks
         4. Quality Reviewer Agent    → advisory findings (never changes artifacts)
   └─► EngineeringReportAssembler + quality gate (Java) → report status, traceability matrix
   └─► stored as canonical JSON; Markdown rendered from it (MarkdownReportRenderer, no LLM)
```

| Module | Responsibility |
|---|---|
| `requirement` | Projects, feature areas, existing stories and acceptance criteria (SQL), demo dataset loader |
| `knowledge` | Markdown knowledge documents: chunking, embeddings, pgvector similarity search (RAG) |
| `agent` | The four agents: versioned prompts, structured output, deterministic validation |
| `analysis` | Workflow orchestration, stage timing, token usage, metrics |
| `report` | Report assembly, quality gate, persistence of runs and reports, REST API, Markdown export |
| `integration.dial` | EPAM AI DIAL adapters (chat, embeddings) behind provider-independent ports |
| `shared` | LLM ports, provenance, database diagnostics |

Details: [docs/architecture.md](docs/architecture.md) · priorities: [docs/implementation-roadmap.md](docs/implementation-roadmap.md).

## Technology stack

Java 21 · Spring Boot 4.2.0 · Spring AI 2.1.0 (OpenAI client in Azure/Foundry mode for EPAM AI DIAL) ·
Spring Web MVC · JdbcClient · PostgreSQL 17 + pgvector (`pgvector/pgvector:0.8.2-pg17-trixie`) · Flyway ·
springdoc OpenAPI / Swagger UI · Actuator + Micrometer · JUnit 5, Mockito, WireMock, Testcontainers · Maven.

Models (through DIAL): chat `anthropic.claude-sonnet-5-5` (primary, configurable with
`DIAL_CHAT_MODEL`), embeddings `text-embedding-3-small-1` (1536 dimensions). Each agent can use its
own chat model: `reqpilot.agents.models.*` in `src/main/resources/application.yaml` (see below).

## Setup (Windows, IntelliJ IDEA)

Prerequisites: JDK 21, Docker Desktop (Compose v2), IntelliJ IDEA, access to an EPAM AI DIAL host and
an API key. Full details: [docs/local-development.md](docs/local-development.md).

### 1. Database with Docker Compose

```powershell
Copy-Item .env.example .env     # edit .env: set a local POSTGRES_PASSWORD (never commit .env)
docker compose up -d
docker compose ps               # STATUS must show "(healthy)"
```

Flyway creates the whole schema (including pgvector) at application startup.

### 2. Environment variables of the Java process

`.env` is read by Docker Compose only, **not** by the JVM.

| Variable | Required | Purpose |
|---|---|---|
| `DIAL_BASE_URL` | yes | DIAL host root, e.g. `https://dial.example.com` (without `/openai`) |
| `DIAL_API_KEY` | yes | DIAL API key (`Api-Key` header) |
| `DIAL_CHAT_MODEL` | no | Chat deployment, default `anthropic.claude-sonnet-5-5` |
| `DIAL_CONTEXT_DISCOVERY_MODEL`, `DIAL_BUSINESS_ANALYST_MODEL`, `DIAL_TECHNICAL_QA_MODEL`, `DIAL_QUALITY_REVIEWER_MODEL` | no | Chat deployment of one agent; default `DIAL_CHAT_MODEL` |
| `DIAL_EMBEDDING_MODEL` | no | Embedding deployment, default `text-embedding-3-small-1` (must produce 1536 dimensions) |
| `REQPILOT_DB_URL` / `REQPILOT_DB_USERNAME` / `REQPILOT_DB_PASSWORD` | when Compose support is off | Datasource; otherwise Spring Boot takes it from the running Compose container |
| `DIAL_LIVE_TESTS` | no | `true` enables the live DIAL tests (real requests, real cost) |
| `REQPILOT_EVALUATION` | no | `true` enables the golden-dataset evaluation (real requests, real cost) |

**IntelliJ:** *Run → Edit Configurations… → ReqpilotAiApplication → Modify options → Environment
variables*, e.g. `DIAL_BASE_URL=...;DIAL_API_KEY=...`, and *Active profiles* `demo`. Do not commit run
configurations containing secrets.

**PowerShell:**

```powershell
$env:DIAL_BASE_URL = "<DIAL host root>"
$env:DIAL_API_KEY  = "<your key>"
```

### Chat model per agent

Every agent uses the default chat model unless `application.yaml` says otherwise. Replace a value to
give one agent another DIAL deployment (or set its environment variable from the table above):

```yaml
reqpilot:
  agents:
    models:
      context-discovery: ${DIAL_CONTEXT_DISCOVERY_MODEL:${spring.ai.openai.chat.model}}
      business-analyst: ${DIAL_BUSINESS_ANALYST_MODEL:${spring.ai.openai.chat.model}}
      technical-qa: ${DIAL_TECHNICAL_QA_MODEL:${spring.ai.openai.chat.model}}
      quality-reviewer: gpt-6.2-sol-2026-11-17     # example: a different model for the reviewer
```

A value is a deployment name (letters, digits and `. _ : @ -`); an invalid one stops the startup.
A change needs a restart. The startup log shows the effective models
(`Agent chat models: context-discovery=…`), every DIAL call logs its deployment, and each stored run
records the model per stage (`GET /api/v1/analyses/{id}` → `stages[].usage.models`; the demo page
shows it on each agent). The deployment must exist on the DIAL host and the key must have access to
it (otherwise `502 AI service access denied`).

### 3. Demo data and knowledge base (first start)

The `demo` profile loads the synthetic ECOMMERCE requirements ([docs/demo-dataset.md](docs/demo-dataset.md)).
The knowledge base is embedded once, explicitly (a normal start never calls the embedding model):

```powershell
./mvnw spring-boot:run "-Dspring-boot.run.profiles=demo" "-Dspring-boot.run.arguments=--reqpilot.knowledge.demo.ingest-on-startup=true"
```

Later starts: `./mvnw spring-boot:run "-Dspring-boot.run.profiles=demo"` (chunks stay in the database
volume; unchanged documents are not embedded again).

### 4. Use it

| What | Where |
|---|---|
| Swagger UI | <http://localhost:8080/swagger-ui.html> (OpenAPI: `/v3/api-docs`) |
| Demo page (visual workflow, report, Markdown) | <http://localhost:8080/> |
| Health / metrics | `/actuator/health`, `/actuator/metrics` (e.g. `reqpilot.analysis.stage`) |

API: `POST /api/v1/analyses` (201 with the report and `Location`), `GET /api/v1/analyses/{id}` (run
status, stages, failure), `GET /api/v1/analyses/{id}/report` (JSON, canonical),
`GET /api/v1/analyses/{id}/report/markdown` (Markdown with anchors and traceability links).

## Tests

```powershell
./mvnw verify
```

- Needs Docker (Testcontainers with the pinned pgvector image). Needs **no** DIAL credentials and makes
  no LLM calls: the `test` profile disables the AI models; DIAL is tested against WireMock.
- **Live AI tests** (opt-in, real DIAL requests and cost):

  ```powershell
  $env:DIAL_LIVE_TESTS = "true"
  ./mvnw test "-Dtest=DialLiveSmokeTest"          # chat + embeddings, no Docker needed
  ./mvnw test "-Dtest=AnalysisApiLiveTest"        # full four-agent workflow, needs Docker
  Remove-Item env:DIAL_LIVE_TESTS
  ```

- **Evaluation** on the golden dataset (opt-in, see [docs/evaluation-results.md](docs/evaluation-results.md)):

  ```powershell
  $env:REQPILOT_EVALUATION = "true"
  ./mvnw test "-Dtest=GoldenDatasetEvaluationLiveTest"    # results in target/evaluation/
  Remove-Item env:REQPILOT_EVALUATION
  ```

## Demo

The 3-5 minute script is in [docs/demo-script.md](docs/demo-script.md). Demo request:

```json
{
  "projectId": "ECOMMERCE",
  "featureArea": "LOYALTY",
  "featureBrief": "Customers should be able to collect loyalty points for purchases and exchange them for discounts."
}
```

## Known limitations

- **Synchronous analysis:** one request runs four LLM calls (typically minutes; worst case about
  4 minutes per stage with one retry). No async job API, no progress updates.
- **Human review required:** report statuses are decided by deterministic checks of structure,
  references and coverage. Reference existence is not proof of semantic correctness; keyword-based
  evaluation metrics are proxies.
- **No correction loop:** an agent output that fails validation fails the run (no automatic retry
  with the validation errors); only transient HTTP failures are retried once by the SDK.
- **Single instance:** startup recovery marks unfinished runs of earlier processes as `INTERRUPTED`.
  Every POST creates a new run (no idempotency key). No authentication or multi-tenancy.
- **Demo data only:** one synthetic project; no Jira/Confluence integration; the demo page is a
  minimal static page, not a frontend product.
- **Token usage** is shown only when the provider reports it; no costs are computed.
- **Evaluation:** the golden dataset has eight cases; results are not statistically significant and
  depend on the model version. No measured results are published yet (see
  [docs/evaluation-results.md](docs/evaluation-results.md)).
- **Model comparison** (e.g. `gpt-6.2-sol-2026-11-17`, `gemini-3.8-flash`), for all agents
  (`DIAL_CHAT_MODEL`) or per agent (`reqpilot.agents.models.*`), is possible but has not been run;
  prompts were tuned with the primary model only, and other models may break the JSON contract more often.
