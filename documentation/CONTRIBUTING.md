# Contributing to TraceNest

Thank you for helping improve **TraceNest – Intelligent API Monitoring & Failure Diagnosis Platform**.

## Development Setup

### Prerequisites
- Java 21 (JDK 21+)
- Node.js 20+ and npm
- PostgreSQL 16 (optional for local development; Spring Boot `local` profile runs against H2 in PostgreSQL mode)
- Docker & Docker Compose v2 (optional for containerized deployment)

### Running Backend Locally
```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=local   # Windows: .\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=local
```

### Running Frontend Locally
```bash
cd frontend
npm ci
npm run dev
```

## Code Quality & Testing Expectations

Before opening a pull request, please verify:

1. **Backend tests**:
   ```bash
   cd backend
   ./mvnw clean verify   # Windows: .\mvnw.cmd clean verify
   ```
   - Keep `db/migration/*.sql` (PostgreSQL) and `db/h2/*.sql` (H2) in schema parity (`MigrationParityTest` enforces matching tables and columns).
   - Never use `HIBERNATE_DDL_AUTO=update` in production; add a new numbered Flyway migration (`V4__...`) instead.

2. **Frontend lint, tests, and production build**:
   ```bash
   cd frontend
   npm run lint
   npm test
   npm run build
   ```

3. **Security Hygiene**:
   - Never commit `.env`, API keys, tokens, or private credentials.
   - Never log secret header values (`x-tracenest-api-key`, `x-tracenest-admin-key`) or bake keys into frontend `VITE_*` variables.
   - Keep SSRF safeguards active on health-check targets.
