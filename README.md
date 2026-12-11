# 🔭 TraceNest

> **Intelligent API Monitoring and Failure Diagnosis Platform**

TraceNest is a full-stack observability, distributed tracing, and automated debugging platform built with Java 21, Spring Boot 3.3, PostgreSQL 16, OpenTelemetry, and React 19.

### Problem Statement
Modern microservice architectures make diagnosing request latency spikes, cascading failures, and intermittent errors difficult when telemetry is fragmented across independent services. TraceNest unifies OpenTelemetry trace ingestion, critical path interval analysis, statistical anomaly detection, evidence-based root cause analysis (RCA), active service health checks, and configurable alerting into a single cohesive platform.

### Key Features
- **Microservice Registry**: Register and manage monitored services with explicit health-check endpoints.
- **Distributed Tracing**: Ingest and correlate multi-service spans using W3C Trace Context (`traceparent`/`tracestate`).
- **Trace Analysis & Explorer**: Interactive waterfall charts, expandable span trees, orphan handling, and side-by-side trace comparison.
- **Critical Path Engine**: Interval-sweep execution graph analysis identifying true latency contributors without double-counting parallel spans.
- **Statistical Anomaly Detection**: Baseline moving averages, Z-score latency/span detectors, error-rate spike detection, and traffic shift alerts.
- **Evidence-Based Root Cause Analysis (RCA)**: Correlates anomalies, errors, and critical path share to rank candidate root causes transparently (reporting `INCONCLUSIVE` when evidence is insufficient).
- **Service Health Monitoring**: Bounded concurrent SSRF-hardened HTTP health probes (`UP`, `DOWN`, `DEGRADED`, `UNKNOWN`).
- **Alerting & Notifications**: Threshold rules (`SERVICE_DOWN`, `SERVICE_DEGRADED`, latency, error rate, `CRITICAL_ANOMALY`), deduplication, cooldown periods, `ACTIVE`/`ACKNOWLEDGED`/`RESOLVED` lifecycle, and in-app notifications.

---

## 📐 System Architecture & Request Flow

```
TraceNest/
├── backend/              # Spring Boot 3.3 REST API, OTel span processor, analysis & alert engines
├── frontend/             # React 19 + Vite 8 + Nginx single-page observability dashboard
├── infrastructure/       # Deployment notes & supporting infrastructure docs
├── documentation/        # Architecture diagrams, API docs, runbooks
├── docker-compose.yml    # Multi-container Postgres + Backend + Frontend orchestration
└── .env.example          # Environment configuration template
```

**How a Request Travels Through TraceNest:**
1. **Instrumentation & Ingestion**: Inbound backend HTTP requests create in-process OpenTelemetry spans (`TraceNestSpanProcessor.onEnd(...)`), while external microservices configured for OTLP/HTTP export send spans to `POST /api/v1/traces` (`OtlpTraceIngestionController` -> `OtlpTraceIngestionService`). Both paths feed `SpanModel` into the shared `TraceDataCollector`, persisting `TraceEntity` / `SpanEntity` records in PostgreSQL (and safely ignoring duplicate `(traceId, spanId)` pairs).
2. **Trace & Critical Path Engines**: On inspection (`GET /api/v1/analysis/traces/{traceId}` and `/critical-path`), `TraceAnalysisService` and `CriticalPathAnalysisService` reconstruct the span DAG, flag missing parents safely, deduplicate overlapping parallel execution intervals, and isolate bottleneck contributors.
3. **Anomaly & RCA Pipeline**: Scheduled `AnomalyDetectionScheduler` compares recent telemetry windows against historical baselines (`AnomalyEntity`); when operators or workflows invoke `POST /api/v1/rca/analyze/{anomalyId}`, `RootCauseAnalysisService` scores multi-factor trace evidence into an `IncidentEntity`.
4. **Health Monitoring & Alerting**: `ServiceHealthScheduler` executes SSRF-validated health probes asynchronously; `AlertEvaluationScheduler` evaluates configured `AlertRuleEntity` thresholds against live health, trace metrics, and unresolved critical anomalies to create deduplicated `AlertEntity` and `NotificationEntity` records.
5. **Dashboard Delivery**: The React dashboard (or Nginx reverse proxy in Docker) consumes `/api/v1/*` REST APIs with pagination, filtering, and interactive trace waterfall visualizations.

---

## 🛠️ Technology Stack

| Layer            | Technology                             |
|------------------|----------------------------------------|
| Language         | Java 21                                |
| Backend          | Spring Boot 3.3.4                      |
| Build Tool       | Apache Maven 3.9+                      |
| Frontend         | React 19 + Vite 8 + Recharts           |
| Database         | PostgreSQL 16 (H2 for local/test mode) |
| Tracing          | Micrometer + OpenTelemetry W3C SDK     |
| Containerization | Docker Multi-Stage + Docker Compose v2 |
| Testing          | JUnit 5, MockMvc, HttpServer, Node Test|

---

## 🚀 Getting Started

### Prerequisites

| Tool       | Minimum Version |
|------------|-----------------|
| Java       | 21              |
| Maven      | 3.9+            |
| Node.js    | 20+             |
| npm        | 10+             |
| PostgreSQL  | 16              |

---

### Backend

```bash
# 1. Navigate to the backend directory
cd backend

# Option A: Quickstart (Local Development with In-Memory H2, no Postgres required)
./mvnw spring-boot:run
# Windows:
mvnw.cmd spring-boot:run

# Option B: With PostgreSQL (using environment variables)
export SPRING_PROFILES_ACTIVE=default
export DB_HOST=localhost
export DB_PORT=5432
export DB_NAME=tracenest
export DB_USERNAME=tracenest_user
export DB_PASSWORD=your_secure_password
./mvnw spring-boot:run
# Windows (PowerShell):
# $env:SPRING_PROFILES_ACTIVE = "default"
# $env:DB_HOST = "localhost"; $env:DB_PORT = "5432"; $env:DB_NAME = "tracenest"
# $env:DB_USERNAME = "tracenest_user"; $env:DB_PASSWORD = "your_secure_password"
# .\mvnw.cmd spring-boot:run
```

The API will be available at: **http://localhost:8080/api**  
Health check: **http://localhost:8080/api/v1/health**  
Actuator health: **http://localhost:8080/api/actuator/health**  
Swagger UI (OpenAPI 3): **http://localhost:8080/api/swagger-ui.html** (OpenAPI JSON: `http://localhost:8080/api/v3/api-docs`)

---

### Frontend

```bash
# 1. Navigate to the frontend directory
cd frontend

# 2. Install dependencies
npm install

# 3. Start the development server
npm run dev
```

The UI will be available at: **http://localhost:5173**

---

## 📡 Sending Traces from External Microservices (OTLP/HTTP)

TraceNest exposes an OpenTelemetry OTLP/HTTP trace receiver at:

- **Exact Endpoint**: `POST /api/v1/traces` (because `server.servlet.context-path` is `/api`)
  - Local backend: `http://localhost:8080/api/v1/traces`
  - Docker frontend proxy: `http://localhost:3000/api/v1/traces`
  - Docker internal network (`tracenest-net`): `http://backend:8080/api/v1/traces`
- **Supported `Content-Type`**: `application/x-protobuf` (preferred) and `application/json` (optional gzip `Content-Encoding: gzip`)
- **Resource & Span Mapping**:
  - `service.name` resource attribute -> `serviceName`
  - `deployment.environment` (or `deployment.environment.name`) resource attribute -> `environment`
  - `traceId`, `spanId`, `parentSpanId`, span `name`, nanosecond timestamps -> `Instant` / `durationMs`, status (`OK`/`ERROR`), `errorMessage` (status message or `exception` event), and sanitized span/resource attributes
  - Duplicate `(traceId, spanId)` spans are safely ignored; empty/malformed payloads return `400 Bad Request`; payloads exceeding `OTLP_MAX_PAYLOAD_BYTES` (default `5242880` bytes / 5 MiB) return `413 Payload Too Large`
- **Optional API Key Protection**: If `OTLP_API_KEY` is set to a non-blank value on TraceNest backend, exporters must supply matching header `x-tracenest-api-key` (requests without a valid key receive `401 Unauthorized`).

> **Important**: External applications (such as `order-service`, `payment-service`, or `inventory-service`) only send spans to TraceNest when explicitly instrumented and configured with OTLP export settings and W3C Trace Context propagation. Unconfigured applications will not emit telemetry to TraceNest.

### Option 1: OpenTelemetry Java Agent (Recommended for Any JVM Microservice)

```bash
export OTEL_SERVICE_NAME=order-service
export OTEL_EXPORTER_OTLP_PROTOCOL=http/protobuf
# Option A (signal-specific full URL):
export OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://localhost:8080/api/v1/traces
# Option B (base URL — SDK appends /v1/traces):
# export OTEL_EXPORTER_OTLP_ENDPOINT=http://localhost:8080/api
export OTEL_RESOURCE_ATTRIBUTES=deployment.environment=production
export OTEL_METRICS_EXPORTER=none
export OTEL_LOGS_EXPORTER=none
# Only required if OTLP_API_KEY is configured on TraceNest:
# export OTEL_EXPORTER_OTLP_HEADERS=x-tracenest-api-key=your-otlp-api-key

java -javaagent:/path/to/opentelemetry-javaagent.jar -jar order-service.jar
```

### Option 2: Spring Boot 3 Micrometer Tracing + OTLP Exporter

In your external Spring Boot microservice (`pom.xml`: `spring-boot-starter-actuator`, `micrometer-tracing-bridge-otel`, `opentelemetry-exporter-otlp`):

```yaml
spring:
  application:
    name: payment-service

management:
  tracing:
    sampling:
      probability: 1.0
  otlp:
    tracing:
      endpoint: ${OTEL_EXPORTER_OTLP_TRACES_ENDPOINT:http://localhost:8080/api/v1/traces}
      # headers:
      #   x-tracenest-api-key: ${OTLP_API_KEY:}
```

When one microservice calls another via `RestClient`, `WebClient`, or `RestTemplate` managed by Spring Boot, W3C `traceparent` headers propagate automatically so spans from `order-service` -> `payment-service` -> `inventory-service` link into a single trace in TraceNest.

### Option 3: Standalone Demo Trace Generator (`order-service`, `payment-service`, `inventory-service`)

Use the standalone zero-dependency Node.js script in `demo/generate-demo-traces.mjs` to send realistic multi-service demo traces (`demo=true`, including successful parallel calls, slow DB queries, and failed payment timeouts) directly through `POST /api/v1/traces` and trigger anomaly detection and alert evaluation:

```bash
# Generate 12 multi-service OTLP traces (36 spans), detect anomalies, and evaluate demo alert rules:
node demo/generate-demo-traces.mjs

# Also register order-service, payment-service & inventory-service and run live health probes (offline targets show honest DOWN/UNKNOWN):
node demo/generate-demo-traces.mjs --register-services

# Send only the OTLP traces without creating demo alert rules or evaluating:
node demo/generate-demo-traces.mjs --traces-only

# End-to-end check (OTLP POST -> GET /v1/traces -> GET /v1/traces/{traceId}/spans -> GET /v1/analytics/summary):
node demo/verify-e2e.mjs

# Run via Docker Compose optional "demo" profile (does NOT run on plain `docker compose up`):
docker compose --profile demo up --build demo-generator

# Custom backend URL or protected OTLP/admin keys:
node demo/generate-demo-traces.mjs --base-url http://localhost:8080/api --api-key "$OTLP_API_KEY" --admin-key "$TRACENEST_ADMIN_API_KEY"

# Delete ONLY demo-tagged data (`demo=true`) without affecting real telemetry:
node demo/generate-demo-traces.mjs --cleanup
```

You can also click **Generate Demo Data** / **Clear Demo Data** on **Overview** or **Traces**, or **Register Demo Services** on the **Services** page; all demo traces and spans display a `DEMO DATA` badge.

---

## 🗄️ Database Setup & Safe Production Migrations

```sql
-- Run once against your PostgreSQL instance
CREATE DATABASE tracenest;
CREATE USER tracenest_user WITH ENCRYPTED PASSWORD 'your_secure_password';
GRANT ALL PRIVILEGES ON DATABASE tracenest TO tracenest_user;
```

### Safe Production Database Migration Practices
- **Avoid `HIBERNATE_DDL_AUTO=update` in production**: Automatic Hibernate schema mutation is convenient only for initial empty-database bootstrap and local development. It cannot safely drop/rename columns, backfill data, or provide repeatable rollback history.
- **Recommended production workflow**:
  1. Take a pre-deployment snapshot (`pg_dump -Fc -U tracenest_user tracenest > backup.dump`).
  2. Apply reviewed, versioned SQL migrations using **Flyway** (`FLYWAY_BASELINE_ON_MIGRATE` defaults to `false` for safety; if onboarding an existing pre-Flyway database, run a one-off baseline first or temporarily set `FLYWAY_BASELINE_ON_MIGRATE=true` on first startup).
  3. Set `HIBERNATE_DDL_AUTO=validate` in production `.env` / environment secrets so the backend verifies entity mappings against the migrated schema without altering production tables automatically.

---

## 🐳 Docker & Deployment

TraceNest provides production multi-stage Docker images and a `docker-compose.yml` stack running PostgreSQL, the Spring Boot backend, and the Nginx-served React frontend over an isolated bridge network (`tracenest-net`).

### 1. Prerequisites
- Git
- At least 4 GB free RAM for JVM + PostgreSQL + Node image builds
- Docker Engine / Docker Compose v2+

### 2. Installing Docker Desktop
- **Windows / macOS**: Download and install [Docker Desktop](https://www.docker.com/products/docker-desktop/), enable WSL 2 (Windows), and start Docker Desktop until the engine status shows running.
- **Linux**: Install Docker Engine and the `docker-compose-plugin` package, and ensure your user is in the `docker` group (`sudo usermod -aG docker $USER`).
- Verify installation:
  ```bash
  docker --version
  docker compose version
  ```

### 3. Configuring Environment Variables
Copy `.env.example` to `.env` in the repository root and set strong credentials:
```bash
cp .env.example .env
# Edit .env and replace DB_PASSWORD with a strong password
```
**Host URLs vs Container URLs:**
- **Browser / Host machine**:
  - Frontend UI: `http://localhost:3000` (mapped to container port `8080` on `frontend`)
  - Backend API: `http://127.0.0.1:8080/api` (bound strictly to loopback `127.0.0.1:${BACKEND_PORT:-8080}:8080` so `/api/actuator/*` is never exposed on external host interfaces; also proxied by `frontend` at `http://localhost:3000/api`)
- **Container-to-container (`tracenest-net`)**:
  - Backend connects to PostgreSQL at `${DB_HOST:-postgres}:${DB_PORT:-5432}` (never `localhost:5432`)
  - Frontend Nginx proxies `/api/` requests to `http://backend:8080/api/`
  - External containerized services can export OTLP/HTTP traces to `http://backend:8080/api/v1/traces` (using `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://backend:8080/api/v1/traces`), while in-process spans on TraceNest itself are still captured by `TraceNestSpanProcessor`.

> **Exposing the Backend Beyond Localhost:** By default `docker-compose.yml` publishes backend port `8080` only on `127.0.0.1` (`"127.0.0.1:${BACKEND_PORT:-8080}:8080"`). If remote hosts need direct access (for example, external OTLP producers outside the host), place TraceNest behind a TLS reverse proxy that authenticates traffic and restricts `/api/actuator/*`, set `OTLP_API_KEY`, or override the port binding locally in an un-committed `docker-compose.override.yml`.

### 4. Building the Application
```bash
docker compose build
```

### 5. Starting All Containers
```bash
docker compose up -d
```

### 6. Checking Container Status
```bash
docker compose ps
```
Wait until `tracenest-postgres`, `tracenest-backend`, and `tracenest-frontend` report `healthy`.

### 7. Viewing Application Logs
```bash
docker compose logs -f
# Or inspect an individual service:
docker compose logs -f backend
docker compose logs -f frontend
docker compose logs -f postgres
```

### 8. Stopping Containers
```bash
# Stop containers while preserving persistent PostgreSQL volume (`tracenest_pgdata`)
docker compose down
```

### 9. Restarting Containers
```bash
docker compose restart
# Or recreate containers after `.env` / code changes:
docker compose up -d --build
```

### 10. Troubleshooting Common Errors
- **Database connection failure (`DB_PASSWORD must be set in .env`)**: Ensure `.env` exists in the project root with a non-empty `DB_PASSWORD`, and run `docker compose down && docker compose up -d` if PostgreSQL volume was first initialized with a different password.
- **Port conflict on `3000` or `8080`**: Stop local dev processes or override `FRONTEND_PORT` / `BACKEND_PORT` inside `.env`.
- **`frontend` shows `502 Bad Gateway` on `/api/*`**: Check `docker compose ps` and `docker compose logs backend` to ensure `tracenest-backend` passed its `/api/actuator/health` check.
- **Stale Nginx proxy resolution**: Restart frontend after backend recreation (`docker compose restart frontend`).

---

## 🔐 Security Notes

- **Never commit** `.env`, `.env.local`, `*.pem`, or any file containing real passwords/tokens.
- Docker images contain zero credentials or `.env` files (excluded via `.dockerignore`) and run as dedicated non-root users (`tracenest` UID `1001` for backend; `nginx` UID `101` for frontend).
- PostgreSQL port `5432` is intentionally **not published** to the host network in `docker-compose.yml`—only backend containers on `tracenest-net` can reach `postgres:5432`.
- Backend port `8080` is bound strictly to `127.0.0.1:${BACKEND_PORT:-8080}:8080` in `docker-compose.yml` so `/api/actuator/*` and ingestion endpoints are not exposed on public interfaces.
- **Optional Write Protection (`TRACENEST_ADMIN_API_KEY`) & Nginx Proxy Injection**: When non-empty, `POST`/`PUT`/`PATCH`/`DELETE` requests under `/api/v1/**` (excluding OTLP ingestion at `POST /api/v1/traces`, which uses `OTLP_API_KEY` via `x-tracenest-api-key`) require header `x-tracenest-admin-key` (verified in constant time, HTTP `401` on mismatch). `TRACENEST_ADMIN_API_KEY` may contain **only letters, digits, `-`, and `_`** (enforced on frontend container startup so Nginx config cannot break) and is **never** passed via any `VITE_*` variable into the React bundle; instead, [frontend/nginx.conf.template](frontend/nginx.conf.template) injects it server-side on `location /api/` (always overwriting any browser-supplied header, and omitting the header when blank).
  > **Important:** Because Nginx injects `x-tracenest-admin-key` automatically on `/api/*` requests when configured, **anyone who can reach the UI port (`:3000`) can perform write operations**. Always restrict access to the UI port using a VPN, SSO proxy, or Nginx HTTP Basic Auth by setting `UI_BASIC_AUTH_USER` (letters, digits, `-`, and `_` only) and `UI_BASIC_AUTH_PASSWORD` in `.env` (off by default). When UI Basic Auth is enabled, external OTLP senders targeting `http://localhost:3000/api/v1/traces` must include Basic Auth credentials, or services inside the Docker network should send traces directly to `http://backend:8080/api/v1/traces`.
- **Service & Health-Check URL Security (SSRF Protection & Allowlisting)**:
  - **Allowlist (`HEALTH_MONITOR_ALLOWED_HOSTS`)**: Supports comma-separated exact hostnames (`order-service`, `host.docker.internal`), IP addresses (`10.0.1.25`, `192.168.1.50`), subdomain-only wildcards (`*.internal.example.com`, which matches `api.internal.example.com` but **not** `internal.example.com`), and optional `host:port` rules (`metrics-api:9090`). When a host is explicitly allowlisted, it is permitted even if it resolves to private/internal Docker or RFC1918 networks (`10.x`, `172.16-31.x`, `192.168.x`, IPv6 ULA).
  - **Always Blocked**: Cloud metadata hosts/IPs (`169.254.169.254`, `metadata.google.internal`, `100.100.100.200`), link-local addresses (`169.254.0.0/16`, `fe80::/10`), unspecified (`0.0.0.0`) and multicast addresses, non-`http`/`https` schemes, and embedded URL credentials are **always** blocked, even if allowlisted.
  - **Public Hosts Mode (`HEALTH_MONITOR_ALLOW_PUBLIC_HOSTS=true`)**: Default `false`. **For trusted/internal deployments only** — allows any non-private public HTTP/HTTPS host without listing it in `HEALTH_MONITOR_ALLOWED_HOSTS`, while private/internal hosts still must be allowlisted.
  - **Localhost in Docker (`HEALTH_MONITOR_ALLOW_LOCALHOST=true`)**: Inside a container, `localhost` / `127.0.0.1` refers to the **backend container itself**, not the Docker host or other containers. To monitor a service running on your Docker host machine, add `host.docker.internal` to `HEALTH_MONITOR_ALLOWED_HOSTS` (for example: `HEALTH_MONITOR_ALLOWED_HOSTS=backend,order-service,payment-service,inventory-service,host.docker.internal`).
- In production, supply `DB_PASSWORD`, `ALERT_WEBHOOK_URL`, and TLS certificates via an orchestrator secrets manager (e.g., Docker Secrets, AWS Secrets Manager, Vault) behind an HTTPS reverse proxy.

---

## 📋 Roadmap

- [x] **Step 1** – Project initialization (backend + frontend scaffolding)
- [x] **Step 2** – Backend Foundation (Spring Boot, packaging, configuration & health API)
- [x] **Step 3** – PostgreSQL Database Integration (JPA entities, repositories, environment-driven configuration)
- [x] **Step 4** – Microservice Registry API (CRUD operations, DTO validation, centralized exception handling)
- [x] **Step 5** – Distributed Tracing Core Implementation (OpenTelemetry instrumentation, trace collector & retrieval APIs)
- [x] **Step 6** – Trace Analysis Engine (execution time analytics, error rates, service performance aggregations & span hierarchy reconstruction)
- [x] **Step 7** – Critical Path Analysis Engine (DAG builder, timestamp interval sweep, parallel execution deduplication & bottleneck attribution)
- [x] **Step 8** – Anomaly Detection Engine (Z-score latency & span detectors, error-rate & traffic detectors, baseline engine & scheduled alerts)
- [x] **Step 9** – Intelligent Root Cause Analysis (RCA) Engine (anomaly correlation, critical path & error dependency evidence, transparent confidence scoring & grouped incidents)
- [x] **Step 10** – Professional React Dashboard (dark observability UI, overview metrics & Recharts visualizations, service registry, trace waterfall, critical path, anomalies & RCA workbench)
- [x] **Step 11** – Advanced Distributed Trace Visualization (interactive timeline waterfall, expandable span tree with missing-parent protection, span details inspector, backend critical path highlighting, advanced trace filters, and side-by-side trace comparison)
- [x] **Step 12** – Service Health Monitoring (scheduled & manual microservice health checks with bounded concurrency, SSRF-validated health-check URLs, selective DB persistence, health status APIs, and dark-mode Service Health Monitoring UI)
- [x] **Step 13** – Alert and Notification System (configurable alert rules, telemetry-driven evaluation engine, ACTIVE/ACKNOWLEDGED/RESOLVED lifecycle, deduplication & cooldowns, in-app notifications, and dashboard integration)
- [x] **Step 14** – Docker and Deployment (multi-stage non-root Dockerfiles for Spring Boot & React/Nginx, Docker Compose orchestration with persistent PostgreSQL volume & health checks, `.env.example`, and deployment documentation)
- [x] **Step 15** – Complete Testing, Optimization and Final Integration (end-to-end multi-service `Order -> Payment -> Inventory` verification, alert N+1 query elimination, overview real-health integration, frontend tree unit tests, and security/documentation polish)

---

## 📚 API Reference Summary

Base URL: `/api`

| Module | Endpoint | Method | Purpose |
| :--- | :--- | :--- | :--- |
| **Platform Health** | `/api/v1/health` | `GET` | Backend liveness check |
| **Services** | `/api/v1/services` | `GET`, `POST` | List or register microservices |
| **Services** | `/api/v1/services/{id}` | `GET`, `PUT`, `DELETE` | Inspect, update, or remove a service |
| **Traces** | `/api/v1/traces` | `GET`, `POST` | Filter/list traces (`service`, `traceId`, `status`, `environment`, `from`, `to`, `q`) or ingest OTLP/HTTP traces (`POST`, protobuf/JSON) |
| **Traces** | `/api/v1/traces/{traceId}` | `GET` | Trace details and all associated spans |
| **Traces** | `/api/v1/traces/{traceId}/spans` | `GET` | Chronologically ordered flat list of spans for a trace |
| **Trace Comparison** | `/api/v1/traces/compare` | `GET`, `POST` | Compare two traces (wall-clock duration, per-service total span time, op deltas, critical paths, errors & rule-based evidence summary) |
| **Analytics** | `/api/v1/analytics/summary`, `/latency` | `GET` | Dashboard request outcomes, health counts, slowest services & latency trends |
| **Analysis** | `/api/v1/analysis/traces/{traceId}` | `GET` | Latency, errors, and hierarchy analysis |
| **Analysis** | `/api/v1/analysis/services` | `GET` | Per-service performance summary |
| **OpenAPI Docs** | `/api/swagger-ui.html`, `/api/v3/api-docs` | `GET` | Interactive Swagger UI & OpenAPI 3 specification |
| **Critical Path** | `/api/v1/analysis/traces/{traceId}/critical-path` | `GET` | Critical path spans & interval timings |
| **Anomalies** | `/api/v1/anomalies`, `/summary`, `/detect` | `GET`, `POST` | Query anomalies (`GET`) or run detection (`POST /detect`) |
| **Demo Data** | `/api/v1/demo/status`, `/data` | `GET`, `DELETE` | Check demo trace count (`GET`) or delete only `demo=true` telemetry (`DELETE`) |
| **RCA** | `/api/v1/rca/analyze/{anomalyId}` | `POST` | Run evidence-based RCA incident scoring |
| **RCA** | `/api/v1/rca/incidents`, `/{id}` | `GET` | List or inspect RCA incidents |
| **Health Monitor** | `/api/v1/health/services`, `/summary` | `GET` | Monitored service health states & counts |
| **Health Monitor** | `/api/v1/health/services/{id}/history` | `GET` | Persisted probe history (`limit`, `from`, `to`) |
| **Health Monitor** | `/api/v1/health/services/{id}/check`, `/check-all` | `POST` | Manual service health probes |
| **Alert Rules** | `/api/v1/alerts/rules`, `/{id}`, `/{id}/toggle` | `GET`, `POST`, `PUT`, `PATCH`, `DELETE` | Manage threshold & health alert rules |
| **Alerts** | `/api/v1/alerts`, `/summary`, `/evaluate` | `GET`, `POST` | Inspect alerts or run manual evaluation |
| **Alerts** | `/api/v1/alerts/{id}/acknowledge`, `/resolve` | `POST` | Transition alert lifecycle states |
| **Notifications** | `/api/v1/notifications`, `/unread`, `/{id}/read`, `/read-all` | `GET`, `PATCH` | Read & manage in-app notifications |

> **API Prefix Standard & Compatibility Aliases:** All canonical endpoints live under **`/api/v1/*`** (with `/api` as Spring Boot's `server.servlet.context-path`). For convenience, read-only compatibility aliases are also exposed at **`GET /api/health`** (-> `/api/v1/health`) and **`GET /api/alerts`** (-> `/api/v1/alerts`).

---

## 🧪 Testing Instructions

```bash
# Backend unit, repository, security, integration & end-to-end tests
cd backend
./mvnw test        # Windows: .\mvnw.cmd test

# Frontend lint, unit tests & production bundle
cd ../frontend
npm run lint
npm test
npm run build
```

---

## ⚠️ Known Limitations

- **Authentication / RBAC**: REST API endpoints do not enforce built-in user authentication or role-based access control; in production deployments, place TraceNest behind an authenticated reverse proxy / API gateway and restrict `/api/actuator/*`.
- **External Alert Channels**: External webhook delivery (`ALERT_WEBHOOK_ENABLED`) is disabled by default; only in-app PostgreSQL notifications are enabled out of the box.
- **Docker Verification Scope**: Container definitions require Docker Engine / Docker Compose v2 on the target host for execution.

---

## 👥 Contributing

Please read the contributing guidelines in `documentation/CONTRIBUTING.md`
before opening pull requests.

---

## 📄 License

This project is licensed under the MIT License – see `LICENSE` for details.
