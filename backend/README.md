# TraceNest Backend

TraceNest Backend is a high-performance REST API service built with Java 21, Spring Boot 3.3, and PostgreSQL via Spring Data JPA.

## Package Architecture

```
com.tracenest
    ├── TraceNestApplication.java          # Spring Boot entry point
    ├── config/                            # Configuration beans (CORS, Scheduling)
    │   ├── CorsConfig.java
    │   └── SchedulingConfig.java
    ├── controller/                        # REST API controllers
    │   ├── DemoTraceController.java
    │   ├── HealthController.java
    │   ├── ServiceController.java
    │   └── TraceController.java
    ├── service/                           # Business logic services
    │   └── ServiceManagementService.java
    ├── analysis/                          # Step 6: Trace Analysis Engine
    │   ├── analyzer/                      # Stateless domain analyzers (Streams & trees)
    │   │   ├── ErrorAnalyzer.java
    │   │   ├── ExecutionTimeAnalyzer.java
    │   │   └── TraceHierarchyAnalyzer.java
    │   ├── controller/                    # Analysis REST API controller
    │   │   └── AnalysisController.java
    │   ├── dto/                           # Public API analysis response DTOs
    │   │   ├── ErrorAnalysisResponse.java
    │   │   ├── ServicePerformanceResponse.java
    │   │   ├── SpanAnalysisResponse.java
    │   │   └── TraceAnalysisResponse.java
    │   ├── model/                         # JPQL aggregates & hierarchy tree models
    │   │   ├── ExecutionTimeMetrics.java
    │   │   ├── GlobalSpanErrorAggregate.java
    │   │   ├── GlobalTraceErrorAggregate.java
    │   │   ├── ServiceSpanAggregate.java
    │   │   ├── ServiceTraceAggregate.java
    │   │   ├── SpanHierarchyNode.java
    │   │   ├── TraceErrorMetrics.java
    │   │   └── TraceHierarchyResult.java
    │   └── service/                       # Analysis orchestration service
    │       └── TraceAnalysisService.java
    ├── criticalpath/                      # Step 7: Critical Path Analysis Engine
    │   ├── algorithm/                     # Interval-sweep critical path calculator
    │   │   └── CriticalPathCalculator.java
    │   ├── analyzer/                      # Validated DAG graph builder
    │   │   └── ExecutionGraphBuilder.java
    │   ├── controller/                    # Critical path & bottleneck REST controller
    │   │   └── CriticalPathController.java
    │   ├── dto/                           # Public critical path response DTOs
    │   │   ├── BottleneckAnalysisResponse.java
    │   │   ├── CriticalPathResponse.java
    │   │   └── CriticalSpanDto.java
    │   ├── model/                         # Graph vertices, DAG, & execution mode models
    │   │   ├── CriticalPathResult.java
    │   │   ├── CriticalSpanContribution.java
    │   │   ├── ExecutionGraph.java
    │   │   ├── ExecutionMode.java
    │   │   └── SpanGraphNode.java
    │   └── service/                       # Critical path orchestration service
    │       └── CriticalPathAnalysisService.java
    ├── anomaly/                           # Step 8: Anomaly Detection Engine
    │   ├── algorithm/                     # Moving average, StdDev, Z-score & dedup helpers
    │   │   └── StatisticalBaselineCalculator.java
    │   ├── controller/                    # Anomaly REST API controller
    │   │   └── AnomalyController.java
    │   ├── detector/                      # Latency, ErrorRate, Traffic & Span detectors
    │   │   ├── AnomalyDetectionContext.java
    │   │   ├── AnomalyDetector.java
    │   │   ├── ErrorRateAnomalyDetector.java
    │   │   ├── LatencyAnomalyDetector.java
    │   │   ├── SpanDurationAnomalyDetector.java
    │   │   └── TrafficAnomalyDetector.java
    │   ├── dto/                           # Anomaly API DTOs
    │   │   ├── AnomalyResponse.java
    │   │   ├── AnomalySummaryResponse.java
    │   │   └── DetectionRunResponse.java
    │   ├── model/                         # Enums, baseline stats & @ConfigurationProperties
    │   │   ├── AnomalyDetectionProperties.java
    │   │   ├── AnomalySeverity.java
    │   │   ├── AnomalyType.java
    │   │   ├── BaselineStats.java
    │   │   └── DetectedAnomalyCandidate.java
    │   ├── scheduler/                     # Fixed-delay background scheduler
    │   │   └── AnomalyDetectionScheduler.java
    │   └── service/                       # Detection orchestration & query services
    │       ├── AnomalyDetectionService.java
    │       └── AnomalyQueryService.java
    ├── rca/                               # Step 9: Intelligent Root Cause Analysis (RCA)
    │   ├── analyzer/                      # Trace & critical-path evidence collection
    │   │   └── TraceEvidenceCollector.java
    │   ├── controller/                    # RCA & Incident REST API controller
    │   │   └── RcaController.java
    │   ├── correlation/                   # Multi-signal anomaly & dependency correlation
    │   │   └── AnomalyCorrelationEngine.java
    │   ├── dto/                           # RootCauseAnalysisResponse DTO
    │   │   └── RootCauseAnalysisResponse.java
    │   ├── engine/                        # Weighted evidence scoring & ranking
    │   │   └── RootCauseScoringEngine.java
    │   ├── model/                         # Incident status, metrics & RCA properties
    │   │   ├── CandidateMetrics.java
    │   │   ├── CorrelationResult.java
    │   │   ├── IncidentStatus.java
    │   │   ├── RcaProperties.java
    │   │   ├── ScoredRootCauseCandidate.java
    │   │   └── TraceEvidenceBundle.java
    │   └── service/                       # Incident grouping & RCA orchestration
    │       └── RootCauseAnalysisService.java
    ├── tracing/                           # OpenTelemetry Distributed Tracing
    │   ├── collector/                     # Telemetry ingestion & retrieval services
    │   │   ├── TraceDataCollector.java
    │   │   └── TraceRetrievalService.java
    │   ├── config/                        # W3C Context propagation & OpenTelemetry configuration
    │   │   └── OpenTelemetryConfig.java
    │   ├── mapper/                        # Telemetry model to JPA entity mappers
    │   │   └── TraceTelemetryMapper.java
    │   ├── model/                         # Telemetry DTOs & API response models
    │   │   ├── DemoTraceResponse.java
    │   │   ├── SpanModel.java
    │   │   ├── SpanResponse.java
    │   │   ├── TraceDetailResponse.java
    │   │   └── TraceSummaryResponse.java
    │   └── processor/                     # OpenTelemetry SpanProcessor
    │       └── TraceNestSpanProcessor.java
    ├── repository/                        # Spring Data JPA repositories
    │   ├── ServiceRepository.java
    │   ├── TraceRepository.java
    │   └── SpanRepository.java
    ├── entity/                            # JPA domain entities
    │   ├── ServiceEntity.java
    │   ├── TraceEntity.java
    │   └── SpanEntity.java
    ├── dto/                               # Data Transfer Objects & Records
    │   ├── HealthResponse.java
    │   ├── ServiceCreateRequest.java
    │   ├── ServiceUpdateRequest.java
    │   └── ServiceResponse.java
    ├── exception/                         # Centralized global exception handling
    │   ├── DuplicateResourceException.java
    │   ├── GlobalExceptionHandler.java
    │   └── ResourceNotFoundException.java
    └── health/                            # Custom Spring Actuator health indicators
        └── TraceNestHealthIndicator.java
```

---

## Prerequisites

- **Java:** JDK 21+
- **Build Tool:** Apache Maven 3.9+ (or use the bundled `mvnw` / `mvnw.cmd` wrapper)
- **Database:** PostgreSQL 16+ (or use default `local` in-memory H2 profile)

---

## PostgreSQL Database Setup

### 1. Installation Requirements
- Download and install PostgreSQL 16+ from [postgresql.org](https://www.postgresql.org/download/) or via a package manager (`winget install PostgreSQL.PostgreSQL` on Windows, `brew install postgresql@16` on macOS, `apt install postgresql` on Ubuntu/Debian).
- Ensure the PostgreSQL server is running on port `5432`.

### 2. Database & User Creation
Run the following SQL commands using `psql` or pgAdmin:

```sql
-- Connect to postgres superuser
-- psql -U postgres

-- 1. Create database
CREATE DATABASE tracenest;

-- 2. Create application user (replace 'your_strong_password' with a secure password)
CREATE USER tracenest_user WITH ENCRYPTED PASSWORD 'your_strong_password';

-- 3. Grant privileges
GRANT ALL PRIVILEGES ON DATABASE tracenest TO tracenest_user;

-- In PostgreSQL 15+, grant schema usage on public schema:
\c tracenest
GRANT ALL ON SCHEMA public TO tracenest_user;
```

---

## Environment Variable Configuration

TraceNest follows cloud-native 12-factor application principles. Database credentials and connection parameters are injected via environment variables and are **never** hardcoded into the source code:

| Variable | Description | Default | Required for Prod |
|---|---|---|:---:|
| `DB_HOST` | Hostname / IP of PostgreSQL server | `localhost` | Yes |
| `DB_PORT` | Port of PostgreSQL server | `5432` | Yes |
| `DB_NAME` | PostgreSQL database name | `tracenest` | Yes |
| `DB_USERNAME` | PostgreSQL database username | `tracenest_user` | Yes |
| `DB_PASSWORD` | PostgreSQL database password | *(empty)* | Yes |
| `SPRING_PROFILES_ACTIVE` | Active profile (`default` for Postgres, `local` for H2) | `local` | Yes |
| `HIBERNATE_DDL_AUTO` | Hibernate schema management (`update`, `validate`, `none`) | `update` | No |
| `CORS_ALLOWED_ORIGINS` | Permitted frontend origins | `http://localhost:5173` | No |

---

## How to Run

### Option A: Local Development (Default – In-Memory H2, No PostgreSQL Required)
By default, the `local` profile is active. You can run the backend immediately without standing up an external database:

```bash
# Windows (PowerShell / CMD)
.\mvnw.cmd spring-boot:run
# or with installed Maven:
mvn spring-boot:run

# Linux / macOS
./mvnw spring-boot:run
```

The server starts on port `8080` with the context path `/api`.

### Option B: Running with PostgreSQL
Set the environment variables and switch to the standard profile:

**Windows (PowerShell):**
```powershell
$env:SPRING_PROFILES_ACTIVE = "default"
$env:DB_HOST = "localhost"
$env:DB_PORT = "5432"
$env:DB_NAME = "tracenest"
$env:DB_USERNAME = "tracenest_user"
$env:DB_PASSWORD = "your_strong_password"

.\mvnw.cmd spring-boot:run
```

**Linux / macOS:**
```bash
export SPRING_PROFILES_ACTIVE=default
export DB_HOST=localhost
export DB_PORT=5432
export DB_NAME=tracenest
export DB_USERNAME=tracenest_user
export DB_PASSWORD=your_strong_password

./mvnw spring-boot:run
```

### Running Tests
```bash
# Windows
.\mvnw.cmd test

# Linux / macOS
./mvnw test
```

---

## Database Schema (JPA Entities)

1. **`services`** table:
   - `id`: UUID (Primary Key)
   - `service_name`: VARCHAR(100) (Unique, Indexed, Not Null)
   - `service_description`: VARCHAR(500)
   - `service_status`: VARCHAR(50) (Indexed, Not Null)
   - `created_at`: TIMESTAMP WITH TIME ZONE (Not Null, Auto-generated)

2. **`traces`** table:
   - `id`: UUID (Primary Key)
   - `trace_id`: VARCHAR(64) (Indexed, Not Null)
   - `service_name`: VARCHAR(100) (Indexed, Not Null)
   - `endpoint`: VARCHAR(255) (Not Null)
   - `http_method`: VARCHAR(10) (Not Null)
   - `status_code`: INTEGER (Indexed, Not Null)
   - `duration_ms`: BIGINT (Not Null)
   - `timestamp`: TIMESTAMP WITH TIME ZONE (Indexed, Not Null)

3. **`spans`** table:
   - `id`: UUID (Primary Key)
   - `span_id`: VARCHAR(64) (Indexed, Not Null)
   - `parent_span_id`: VARCHAR(64) (Indexed)
   - `trace_id`: VARCHAR(64) (Indexed, Not Null)
   - `service_name`: VARCHAR(100) (Indexed, Not Null)
   - `operation_name`: VARCHAR(255) (Not Null)
   - `start_time`: TIMESTAMP WITH TIME ZONE (Indexed, Not Null)
   - `end_time`: TIMESTAMP WITH TIME ZONE (Not Null)
   - `duration_ms`: BIGINT (Indexed, Not Null)
   - `status`: VARCHAR(20) (Indexed, Nullable – `OK` / `ERROR`)
   - `trace_entity_id`: UUID (Foreign Key referencing `traces.id`)

---

## API Endpoints

### Health Check
- **Endpoint:** `GET /api/v1/health`
- **Response:** `200 OK`
```json
{
  "application": "TraceNest",
  "status": "UP",
  "message": "TraceNest backend is running successfully"
}
```

### Spring Actuator Health
- **Endpoint:** `GET /api/actuator/health`
- **Response:** `200 OK`

---

## Microservice Registry API (`/api/v1/services`)

### 1. Register a Service
- **Method / Endpoint:** `POST /api/v1/services`
- **Request Body:**
```json
{
  "serviceName": "payment-service",
  "serviceDescription": "Handles credit card and UPI transactions",
  "serviceStatus": "ACTIVE"
}
```
- **Responses:**
  - `201 Created` with `Location: /api/v1/services/{id}`:
```json
{
  "id": "76ec2a0c-3543-41ea-bd2d-425867383637",
  "serviceName": "payment-service",
  "serviceDescription": "Handles credit card and UPI transactions",
  "serviceStatus": "ACTIVE",
  "createdAt": "2026-11-30T17:15:07.134342Z"
}
```
  - `400 Bad Request` (Invalid payload or blank service name)
  - `409 Conflict` (Service name already registered)

### 2. Get All Services
- **Method / Endpoint:** `GET /api/v1/services`
- **Response:** `200 OK`
```json
[
  {
    "id": "76ec2a0c-3543-41ea-bd2d-425867383637",
    "serviceName": "payment-service",
    "serviceDescription": "Handles credit card and UPI transactions",
    "serviceStatus": "ACTIVE",
    "createdAt": "2026-11-30T17:15:07.134342Z"
  }
]
```

### 3. Get Service by ID
- **Method / Endpoint:** `GET /api/v1/services/{id}`
- **Responses:**
  - `200 OK` (Returns the single service object)
  - `404 Not Found` (Service with ID does not exist)

### 4. Update Service
- **Method / Endpoint:** `PUT /api/v1/services/{id}`
- **Request Body:**
```json
{
  "serviceName": "payment-service-v2",
  "serviceDescription": "Next-gen payment orchestrator",
  "serviceStatus": "DEGRADED"
}
```
- **Responses:**
  - `200 OK` (Returns updated service object)
  - `400 Bad Request` (Validation errors)
  - `404 Not Found` (Service with ID does not exist)
  - `409 Conflict` (Updated name conflicts with an existing service)

### 5. Delete Service
- **Method / Endpoint:** `DELETE /api/v1/services/{id}`
- **Responses:**
  - `204 No Content` (Service successfully deleted)
  - `404 Not Found` (Service with ID does not exist)

---

## Distributed Tracing with OpenTelemetry

### 1. OpenTelemetry Tracing Architecture
```
Application Request
        ↓
Spring Boot Web Instrumentation (Micrometer Tracing Bridge OTel)
        ↓
OpenTelemetry Tracer (W3C traceparent / tracestate propagation)
        ↓
TraceNestSpanProcessor (Intercepts finished spans)
        ↓
TraceDataCollector (Assembles traces & spans)
        ↓
PostgreSQL / JPA Repositories (Persists `traces` and `spans` tables)
```

### 2. Core Tracing Concepts
- **Trace:** Represents an end-to-end distributed execution path across microservices, identified by a globally unique 32-character hexadecimal `traceId`.
- **Span:** A single timed segment or unit of work within a trace, identified by a 16-character hexadecimal `spanId`.
- **Parent Span ID:** Points to the enclosing caller span, establishing a directed acyclic execution tree (root spans have `parentSpanId = null`).
- **Context Propagation:** W3C standard `traceparent` headers allow passing trace context across HTTP network boundaries.

### 3. Tracing Configuration
```yaml
management:
  tracing:
    sampling:
      probability: 1.0    # 100% trace sampling rate
```

### 4. How to Generate a Demo Trace
Trigger a demonstration traced request that creates an instrumented root HTTP span and an explicit internal child calculation span:

```bash
curl -X GET http://localhost:8080/api/v1/demo/trace
```

**Response (`200 OK`):**
```json
{
  "status": "SUCCESS",
  "message": "Demonstration trace generated and observed successfully",
  "traceId": "e19b60b5e9497b828c7ff3d0f5eb93f5",
  "activeSpanId": "6ae5342346f51a82",
  "demoOperation": "demo-calculation-task"
}
```

### 5. How to Retrieve Stored Traces

#### List Traces (Paginated)
```bash
curl -X GET "http://localhost:8080/api/v1/traces?page=0&size=20"
```

**Response (`200 OK`):**
```json
{
  "content": [
    {
      "id": "6de1a257-9ddd-4872-896c-f7fc0c6644b3",
      "traceId": "e19b60b5e9497b828c7ff3d0f5eb93f5",
      "serviceName": "tracenest-backend",
      "endpoint": "/v1/demo/trace",
      "httpMethod": "GET",
      "statusCode": 200,
      "durationMs": 14,
      "timestamp": "2026-11-30T17:41:13.300Z",
      "spanCount": 2
    }
  ],
  "totalElements": 1,
  "totalPages": 1,
  "size": 20,
  "number": 0
}
```

#### Get Detailed Trace with All Child Spans
```bash
curl -X GET "http://localhost:8080/api/v1/traces/e19b60b5e9497b828c7ff3d0f5eb93f5"
```

**Response (`200 OK`):**
```json
{
  "id": "6de1a257-9ddd-4872-896c-f7fc0c6644b3",
  "traceId": "e19b60b5e9497b828c7ff3d0f5eb93f5",
  "serviceName": "tracenest-backend",
  "endpoint": "/v1/demo/trace",
  "httpMethod": "GET",
  "statusCode": 200,
  "durationMs": 14,
  "timestamp": "2026-11-30T17:41:13.300Z",
  "spans": [
    {
      "id": "3bb82417-eb63-448f-9a99-5fa093ccecf7",
      "spanId": "6ae5342346f51a82",
      "parentSpanId": "97fb363fccfe4fc0",
      "traceId": "e19b60b5e9497b828c7ff3d0f5eb93f5",
      "serviceName": "tracenest-backend",
      "operationName": "demo-calculation-task",
      "startTime": "2026-11-30T17:41:13.305Z",
      "endTime": "2026-11-30T17:41:13.308Z",
      "durationMs": 3
    },
    {
      "id": "8c4eb5e7-2f5a-4952-b883-9b876a337c76",
      "spanId": "97fb363fccfe4fc0",
      "parentSpanId": null,
      "traceId": "e19b60b5e9497b828c7ff3d0f5eb93f5",
      "serviceName": "tracenest-backend",
      "operationName": "http get /v1/demo/trace",
      "startTime": "2026-11-30T17:41:13.300Z",
      "endTime": "2026-11-30T17:41:13.314Z",
      "durationMs": 14
    }
  ]
}
```

---

## Trace Analysis Engine (`/api/v1/analysis`)

### 1. Analysis Engine Architecture

```
REST Request (/api/v1/analysis/*)
        ↓
AnalysisController (Parameter validation, bounded pagination/sorting)
        ↓
TraceAnalysisService (@Transactional(readOnly = true))
   ├── Single-Trace Flow ──▶ TraceRepository + SpanRepository (indexed traceId lookup)
   │                              ├── ExecutionTimeAnalyzer (Java Streams timing metrics)
   │                              ├── ErrorAnalyzer (HTTP >= 400 & span error status)
   │                              └── TraceHierarchyAnalyzer (Tree reconstruction & orphan/cycle checks)
   └── Fleet-Wide Flows  ──▶ PostgreSQL/JPQL Aggregate & Paginated Queries
                                  ├── TraceRepository.aggregateServicePerformance(...)
                                  ├── TraceRepository.getGlobalTraceErrorSummary()
                                  ├── SpanRepository.getGlobalSpanErrorSummary()
                                  └── SpanRepository.findAllBy / findByDurationMsGreaterThanEqual
```

### 2. Performance & Error Metrics Computed

- **Execution Time Analysis:**
  - `totalDurationMs`: Maximum of recorded trace duration and actual `[min(startTime), max(endTime)]` span window.
  - `averageSpanDurationMs`, `minSpanDurationMs`, `maxSpanDurationMs`: Single-pass `LongSummaryStatistics` via Java Streams.
  - `slowestSpan` & `slowestService`: Slowest individual span and service with highest cumulative execution time.
  - `percentageOfTraceDuration`: Span's share of total trace duration (guarded against division by zero).
- **Error Analysis:**
  - Failed HTTP requests: Traces with `statusCode >= 400`.
  - Error spans: Spans with `status = 'ERROR'` (or legacy root spans tied to failed HTTP traces).
  - Error percentages: Guarded against zero denominators (`total == 0 -> 0.0%`).
- **Service Performance:**
  - Per-registered-service `totalRequests`, `averageResponseTimeMs`, `minResponseTimeMs`, `maxResponseTimeMs`, `errorCount`, and `errorPercentage` computed directly in SQL/JPQL (`GROUP BY serviceName`).
- **Trace Relationship Analysis:**
  - Reconstructs parent-child span execution trees (`spanHierarchy`), computes `maxDepth`, detects `missingParentSpanIds`, flags `orphanedSpanIds`, safely breaks parent-child cycles, and marks `traceComplete`.

### 3. Analysis API Endpoints & Example JSON Responses

#### A. Detailed Trace Analysis
```bash
curl -X GET "http://localhost:8080/api/v1/analysis/traces/e19b60b5e9497b828c7ff3d0f5eb93f5"
```

**Response (`200 OK`):**
```json
{
  "traceId": "e19b60b5e9497b828c7ff3d0f5eb93f5",
  "serviceName": "tracenest-backend",
  "endpoint": "/v1/demo/trace",
  "httpMethod": "GET",
  "statusCode": 200,
  "failedRequest": false,
  "timestamp": "2026-11-30T17:41:13.300Z",
  "totalDurationMs": 14,
  "spanCount": 2,
  "averageSpanDurationMs": 8.5,
  "minSpanDurationMs": 3,
  "maxSpanDurationMs": 14,
  "slowestSpan": {
    "spanId": "97fb363fccfe4fc0",
    "serviceName": "tracenest-backend",
    "operationName": "http get /v1/demo/trace",
    "durationMs": 14,
    "status": "OK",
    "error": false,
    "percentageOfTraceDuration": 100.0,
    "orphan": false
  },
  "slowestService": "tracenest-backend",
  "serviceExecutionTimeMs": {
    "tracenest-backend": 17
  },
  "errorSpanCount": 0,
  "errorPercentage": 0.0,
  "errorsByService": {},
  "traceComplete": true,
  "maxDepth": 1,
  "missingParentSpanIds": [],
  "orphanedSpanIds": [],
  "relationshipIssues": [],
  "spanHierarchy": [
    {
      "spanId": "97fb363fccfe4fc0",
      "parentSpanId": null,
      "serviceName": "tracenest-backend",
      "operationName": "http get /v1/demo/trace",
      "durationMs": 14,
      "status": "OK",
      "error": false,
      "orphan": false,
      "depth": 0,
      "percentageOfTraceDuration": 100.0,
      "children": [
        {
          "spanId": "6ae5342346f51a82",
          "parentSpanId": "97fb363fccfe4fc0",
          "serviceName": "tracenest-backend",
          "operationName": "demo-calculation-task",
          "durationMs": 3,
          "status": "OK",
          "error": false,
          "orphan": false,
          "depth": 1,
          "percentageOfTraceDuration": 21.43,
          "children": []
        }
      ]
    }
  ]
}
```

#### B. Registered Service Performance Statistics
```bash
curl -X GET "http://localhost:8080/api/v1/analysis/services"
```

**Response (`200 OK`):**
```json
[
  {
    "serviceName": "order-service",
    "serviceStatus": "ACTIVE",
    "totalRequests": 42,
    "averageResponseTimeMs": 118.45,
    "minResponseTimeMs": 22,
    "maxResponseTimeMs": 480,
    "errorCount": 2,
    "errorPercentage": 4.76
  }
]
```

#### C. Slowest Spans (Paginated & Sortable)
Query parameters: `page` (default `0`), `size` (default `20`, max `100`), `sortBy` (`durationMs`, `startTime`, `endTime`, `serviceName`, `operationName`, `traceId`), `sortDir` (`desc` | `asc`), `minDurationMs` (optional filter).

```bash
curl -X GET "http://localhost:8080/api/v1/analysis/slow-spans?page=0&size=10&sortBy=durationMs&sortDir=desc"
```

**Response (`200 OK`):**
```json
{
  "content": [
    {
      "id": "8c4eb5e7-2f5a-4952-b883-9b876a337c76",
      "spanId": "97fb363fccfe4fc0",
      "parentSpanId": null,
      "traceId": "e19b60b5e9497b828c7ff3d0f5eb93f5",
      "serviceName": "tracenest-backend",
      "operationName": "http get /v1/demo/trace",
      "startTime": "2026-11-30T17:41:13.300Z",
      "endTime": "2026-11-30T17:41:13.314Z",
      "durationMs": 14,
      "status": "OK",
      "error": false,
      "percentageOfTraceDuration": 0.0,
      "orphan": false
    }
  ],
  "totalElements": 1,
  "totalPages": 1,
  "size": 10,
  "number": 0
}
```

#### D. System & Per-Service Error Statistics
```bash
curl -X GET "http://localhost:8080/api/v1/analysis/errors?limit=10"
```

**Response (`200 OK`):**
```json
{
  "totalTraces": 50,
  "failedTraceCount": 4,
  "traceErrorPercentage": 8.0,
  "totalSpans": 140,
  "errorSpanCount": 5,
  "spanErrorPercentage": 3.57,
  "serviceErrors": [
    {
      "serviceName": "payment-service",
      "totalRequests": 20,
      "failedRequests": 4,
      "requestErrorPercentage": 20.0,
      "totalSpans": 60,
      "errorSpans": 5,
      "spanErrorPercentage": 8.33
    }
  ],
  "recentFailedTraces": [
    {
      "traceId": "a1b2c3d4e5f60718293a4b5c6d7e8f90",
      "serviceName": "payment-service",
      "endpoint": "/v1/payments",
      "httpMethod": "POST",
      "statusCode": 502,
      "durationMs": 450,
      "timestamp": "2026-12-01T12:00:10Z"
    }
  ],
  "recentErrorSpans": []
}
```

---

## Critical Path Analysis Engine (`/api/v1/analysis/traces/{traceId}/...`)

### 1. Critical Path Architecture

```
Persisted TraceEntity + SpanEntity Records (PostgreSQL)
        ↓
ExecutionGraphBuilder (DAG construction + validation + cycle breaking)
        ↓
CriticalPathCalculator (Sibling parallelism classification + backward interval sweep)
        ↓
CriticalPathAnalysisService (Metrics attribution & bottleneck ranking)
        ↓
CriticalPathController (/critical-path & /bottlenecks)
```

### 2. Graph Representation & Validation

Each [`SpanEntity`](src/main/java/com/tracenest/entity/SpanEntity.java) is materialized as a [`SpanGraphNode`](src/main/java/com/tracenest/criticalpath/model/SpanGraphNode.java) vertex containing `spanId`, `parentSpanId`, `serviceName`, `operationName`, raw and normalized start/end timestamps, effective duration, children list, and validation diagnostics. Parent-child directed edges are built using `parentSpanId -> spanId`.

Before traversal, [`ExecutionGraphBuilder`](src/main/java/com/tracenest/criticalpath/analyzer/ExecutionGraphBuilder.java) validates the graph without silently dropping records:
- **Duplicate `spanId`s:** Retained in `duplicateNodes` with disambiguated keys (`#dup-N`) and explicit warnings.
- **Missing parent spans:** Orphaned subtrees are preserved and promoted to top-level entry nodes with warnings.
- **Incomplete or inverted timestamps / negative durations:** Recovered deterministically from complementary bounds and flagged in `analysisWarnings`.
- **Circular relationships:** Detected via 3-color DFS (`UNVISITED`, `VISITING`, `VISITED`); self-loops and cycle back-edges are broken before DAG execution.

### 3. Critical Path Algorithm & Parallel Execution Handling

1. **Sequential vs. Parallel Classification:** At every parent level, sibling intervals `[effectiveStartMs, effectiveEndMs]` are compared pairwise. Overlapping spans (`a.start < b.end && b.start < a.end`) are marked `PARALLEL`; non-overlapping spans are marked `SEQUENTIAL`.
2. **Backward Interval Sweep (No Parallel Double-Counting):** Starting from `[windowStart, windowEnd]`, a cursor sweeps backward from `windowEnd` toward `windowStart`, selecting the child ending closest to `cursor` with `child.end <= cursor` (tie-breaking on longest duration).
   - **Parallel fan-out:** Faster siblings shadowed behind the slowest concurrent sibling's end window are excluded from critical path summation and tracked under `parallelWorkShadowedMs`.
   - **Nested parent-child calls:** Only unshadowed gaps (before, between, and after critical children) count toward a parent's exclusive `criticalContributionMs`, preventing double-counting of synchronous wait time.
   - **Iterative work stack:** Uses an explicit `Deque` stack (`O(N log N)` time, `O(N)` heap) so deep trace graphs never trigger JVM stack overflow.

### 4. API Examples

#### A. Critical Execution Path
```bash
curl -X GET "http://localhost:8080/api/v1/analysis/traces/cp-int-trace-001/critical-path"
```

**Response (`200 OK`):**
```json
{
  "traceId": "cp-int-trace-001",
  "totalTraceDurationMs": 300,
  "criticalPathDurationMs": 300,
  "criticalPathSpans": [
    {
      "spanId": "cp-root",
      "parentSpanId": null,
      "serviceName": "api-gateway",
      "operationName": "POST /v1/checkout",
      "totalSpanDurationMs": 300,
      "criticalContributionMs": 60,
      "contributionPercentage": 20.0,
      "executionMode": "ROOT",
      "depth": 0
    },
    {
      "spanId": "cp-pay",
      "parentSpanId": "cp-root",
      "serviceName": "payment-service",
      "operationName": "processCard",
      "totalSpanDurationMs": 240,
      "criticalContributionMs": 50,
      "contributionPercentage": 16.67,
      "executionMode": "PARALLEL",
      "depth": 1,
      "parallelWithSpanIds": ["cp-inv"]
    },
    {
      "spanId": "cp-db",
      "parentSpanId": "cp-pay",
      "serviceName": "ledger-db",
      "operationName": "INSERT payment_txn",
      "totalSpanDurationMs": 190,
      "criticalContributionMs": 190,
      "contributionPercentage": 63.33,
      "executionMode": "SEQUENTIAL",
      "depth": 2
    }
  ],
  "slowestService": "ledger-db",
  "slowestOperation": "INSERT payment_txn",
  "bottleneckDurationMs": 190,
  "latencyContributionPercentage": 63.33,
  "analysisWarnings": [],
  "sequentialSpanIds": ["cp-root", "cp-db"],
  "parallelSpanIds": ["cp-inv", "cp-pay"],
  "serviceLatencyContributionsMs": {
    "ledger-db": 190,
    "api-gateway": 60,
    "payment-service": 50
  }
}
```

#### B. Ranked Bottlenecks & Parallelism Breakdown
```bash
curl -X GET "http://localhost:8080/api/v1/analysis/traces/cp-int-trace-001/bottlenecks"
```

**Response (`200 OK`):**
```json
{
  "traceId": "cp-int-trace-001",
  "totalTraceDurationMs": 300,
  "criticalPathDurationMs": 300,
  "primaryBottleneck": {
    "spanId": "cp-db",
    "serviceName": "ledger-db",
    "operationName": "INSERT payment_txn",
    "criticalContributionMs": 190,
    "totalSpanDurationMs": 190,
    "latencyContributionPercentage": 63.33,
    "severity": "CRITICAL",
    "executionMode": "SEQUENTIAL"
  },
  "serviceBottlenecks": [
    {
      "serviceName": "ledger-db",
      "criticalLatencyMs": 190,
      "latencyContributionPercentage": 63.33,
      "criticalSpanCount": 1
    }
  ],
  "parallelSpans": [
    {
      "spanId": "cp-inv",
      "serviceName": "inventory-service",
      "operationName": "checkAvailability",
      "durationMs": 60,
      "onCriticalPath": false,
      "concurrentWithSpanIds": ["cp-pay"]
    },
    {
      "spanId": "cp-pay",
      "serviceName": "payment-service",
      "operationName": "processCard",
      "durationMs": 240,
      "onCriticalPath": true,
      "concurrentWithSpanIds": ["cp-inv"]
    }
  ],
  "parallelWorkShadowedMs": 60,
  "analysisWarnings": []
}
```

### 5. Assumptions & Known Limitations

- **Clock Synchronization:** Parallel interval accuracy relies on synchronized host clocks across distributed services; clock skew causing a child span to finish after its parent triggers a clamping warning and bounds the child's synchronous contribution to the parent's completion window.
- **Asynchronous Fire-and-Forget Work:** Background tasks completing after the HTTP root span closes do not block client response latency and are capped to the parent's end timestamp during critical path summation.
- **Sibling-Only Causality:** Because `SpanEntity` stores tree links (`parentSpanId -> spanId`) rather than fine-grained OpenTelemetry span-link or semaphore edges, fork-join synchronization is inferred strictly from `parentSpanId` containment and overlapping `[startTime, endTime]` timestamps.
- **Millisecond Granularity:** Durations are stored in milliseconds (`durationMs`); sub-millisecond operations appear as `0ms`.

---

## Anomaly Detection Engine (`/api/v1/anomalies`)

### 1. Detection Architecture

```
Spring @Scheduled Trigger (AnomalyDetectionScheduler)
        ↓ (overlap-guarded, exception-isolated, incremental check)
AnomalyDetectionService (single indexed query over [baselineStart, referenceTime])
        ↓
Shared AnomalyDetectionContext (grouped by serviceName & service+operation)
        ├── LatencyAnomalyDetector      (Z-score on trace durations)
        ├── ErrorRateAnomalyDetector    (HTTP >= 400 surge vs baseline)
        ├── TrafficAnomalyDetector      (aligned bucket volume spikes & drops)
        └── SpanDurationAnomalyDetector (Z-score per service + operation)
        ↓
Deduplication & Persistence (AnomalyEntity via aligned event-bucket key)
        ↓
AnomalyController (GET /api/v1/anomalies, /{id}, /services/{serviceName}, /summary)
```

### 2. Detection Algorithms & Baseline Calculation

- **Baseline Isolation & Data Hygiene:**
  - Traces are grouped strictly by `serviceName`; spans are grouped strictly by `(serviceName, operationName)`.
  - Missing or `null` durations are excluded rather than treated as `0`.
  - Traffic baselines align historical buckets starting from each service's first observed request in the window, avoiding zero-padding prior to service startup.
  - Requires at least `minObservations` (default `5`) historical samples (`minTrafficBuckets = 3` for volume detection); insufficient history skips detection cleanly rather than guessing.
- **Statistical Formulas:**
  - **Moving Average & Sample Standard Deviation:** $\mu = \frac{1}{N}\sum x_i$, $s = \sqrt{\frac{1}{N-1}\sum (x_i - \mu)^2}$.
  - **Floor-Guarded Z-Score:** $Z = \frac{x - \mu}{\max(s,\; \max(\sigma_{\min},\; |\mu|\cdot f))}$ prevents division-by-zero when all historical observations are identical.
- **Severity Classification:**
  - Z-score detectors (`LATENCY_SPIKE`, `TRAFFIC_SPIKE`, `TRAFFIC_DROP`, `SPAN_DURATION_ANOMALY`): `|Z| >= 5.0` → `CRITICAL`, `>= 3.5` → `HIGH`, `>= 2.5` → `MEDIUM`, otherwise `LOW`.
  - `HIGH_ERROR_RATE`: `>= 50%` → `CRITICAL`, `>= 30%` → `HIGH`, `>= 15%` → `MEDIUM`, otherwise `LOW`.
- **Alert Deduplication:** Each anomaly builds a unique `deduplication_key` (`TYPE:service:operation:alignedBucketIndex`) anchored to the event timestamp bucket. Repeated scheduler passes update `lastSeenAt`, increment `occurrenceCount`, escalate `severity`/`observedValue` if worsened, and merge `relatedTraceIds` without creating duplicate alerts.

### 3. Scheduler Configuration (`application.yml`)

| Property / Env Var | Default | Description |
|---|---|---|
| `tracenest.anomaly.scheduler.enabled` (`ANOMALY_SCHEDULER_ENABLED`) | `true` | Enable/disable periodic detection (`false` in `test` profile) |
| `tracenest.anomaly.scheduler.fixed-delay-ms` (`ANOMALY_SCHEDULER_FIXED_DELAY_MS`) | `60000` | Delay after previous run completes |
| `tracenest.anomaly.scheduler.initial-delay-ms` (`ANOMALY_SCHEDULER_INITIAL_DELAY_MS`) | `15000` | Startup delay before first scheduled run |
| `tracenest.anomaly.baseline.window-minutes` | `60` | Historical baseline lookback duration |
| `tracenest.anomaly.baseline.evaluation-window-minutes` | `5` | Recent evaluation window length |
| `tracenest.anomaly.baseline.min-observations` | `5` | Minimum samples required before flagging |

### 4. Anomaly REST APIs

- `GET /api/v1/anomalies` — Paginated & filterable (`page`, `size`, `sortBy`, `sortDir`, `serviceName`, `severity`, `type`)
- `GET /api/v1/anomalies/{id}` — Retrieve single anomaly detail by UUID (`404` if missing)
- `GET /api/v1/anomalies/services/{serviceName}` — Paginated & filterable anomalies for one service
- `GET /api/v1/anomalies/summary` — SQL-aggregated anomaly counts by `severity`, `anomalyType`, and `serviceName`

### 5. Known Limitations

- **Univariate Baselines:** Assumes stationary latency/traffic patterns within the configured lookback window (`window-minutes`) without day-of-week seasonality modeling.
- **Cold Start Suppression:** Newly registered services with fewer than `min-observations` (`5`) historical requests or fewer than `min-traffic-buckets` (`3`) time buckets will not raise alerts until sufficient baseline accumulates.
- **Single-Node Overlap Guard:** Overlap prevention uses an in-JVM `AtomicBoolean` lock plus unique DB `deduplication_key`; clustered multi-instance deployments would benefit from ShedLock/distributed locks in a future step.

---

## Intelligent Root Cause Analysis (RCA) Engine (`/api/v1/rca`)

### 1. RCA Architecture & Investigation Workflow

```
Trigger: POST /api/v1/rca/analyze/{anomalyId}
        ↓
AnomalyCorrelationEngine (Time-window, shared traceId & span dependency correlation)
        ↓
TraceEvidenceCollector (Reuses Steps 6 & 7: TraceAnalysisService + CriticalPathAnalysisService)
   ├── Distinguishes leaf failures from upstream propagated caller errors
   └── Collects critical-path contribution %, span failures & service edges
        ↓
RootCauseScoringEngine (5-factor weighted scoring + inconclusive threshold guard)
        ↓
IncidentEntity Persistence (Deduplicated incident grouping linked to AnomalyEntity.incidentId)
```

### 2. Evidence Scoring Formula (0–100 Points)

Each `(serviceName, operationName)` candidate is scored deterministically across five evidence dimensions:

| Factor | Max Weight | Formula / Rule |
|---|---:|---|
| **Critical Path Latency** | `30` | `30 * min(1.0, avgCriticalPathSharePct / 80.0)` |
| **Latency Deviation** | `20` | `20 * min(1.0, maxAnomalyZScore / 6.0)` (or baseline duration excess ratio) |
| **Error Evidence** | `25` | Leaf error spans earn `15–25` pts; propagated caller errors with failing children are discounted to `8` pts |
| **Anomaly Correlation** | `15` | `min(15.0, distinctCorrelatedAnomalyTypes * 5.0)` |
| **Cross-Trace Recurrence** | `10` | `10 * min(1.0, anomalousTraces / examinedTraces)` (capped at `4.0` for single trace) |

`confidenceScore = min(0.95, totalScore / 100.0)` — deliberately capped at `0.95` because telemetry evidence identifies the strongest contributing factor without overclaiming mathematical proof.

### 3. Confidence Score Interpretation

| Score Range | Level | Status | Interpretation |
|---|---|---|---|
| `0.75 – 0.95` | `HIGH` | `OPEN` | Strong multi-signal convergence (critical path, deviation, and/or leaf failure) |
| `0.50 – 0.74` | `MODERATE` | `OPEN` | Credible telemetry hypothesis supported by trace/span evidence |
| `0.35 – 0.49` | `LOW` | `OPEN` | Partial evidence; verify alongside service logs |
| `< 0.35` (or 0 traces) | `INCONCLUSIVE` | `INCONCLUSIVE` | Insufficient corroborating telemetry; TraceNest refuses to invent a cause |

### 4. Incident Grouping & Deduplication

- Correlated anomalies within `correlation-window-minutes` (`15m`) sharing `serviceName`, `traceId`, or caller-callee span dependencies are grouped into one [`IncidentEntity`](src/main/java/com/tracenest/entity/IncidentEntity.java).
- Each grouped anomaly stores `incident_id` (`AnomalyEntity.incidentId`), paired with a unique `incident_key` on `incidents`, guaranteeing re-analyzing the same anomaly or analyzing another correlated anomaly in the cluster updates the single existing incident without duplicates.

### 5. RCA REST APIs

- `POST /api/v1/rca/analyze/{anomalyId}` — Trigger/refresh RCA for an anomaly (`200 OK`, `404` if anomaly missing)
- `GET /api/v1/rca/anomalies/{anomalyId}` — Retrieve existing RCA result for an anomaly (`404` if unanalyzed or missing)
- `GET /api/v1/rca/incidents` — Paginated & filterable incidents (`page`, `size`, `sortBy`, `sortDir`, `status`, `severity`)
- `GET /api/v1/rca/incidents/{incidentId}` — Retrieve full incident details (`404` if missing)

### 6. Known Limitations

- **Telemetry Boundary:** RCA reasons strictly over persisted HTTP traces, spans, and anomaly records; infrastructure events outside OpenTelemetry instrumentation (e.g., host OOM kills, DNS/BGP drops without child spans) require log/metric correlation in future steps.
- **No Unbounded Trace Scans:** Analysis inspects up to `max-traces-to-investigate` (`15`) traces per incident to guarantee bounded API latency.
- **Correlation vs. Causation:** Scores surface highest-ranked statistical and structural hypotheses; operational confirmation (logs/profiles) remains recommended before automated remediation.
