# Configuration reference

> **Back to:** [documentation home](../README.md) · **Related:** [10. Deployment and operations](../architecture/10-deployment-and-operations.md)

> 🔒 This page lists variable **names and readers only**. It never shows values. Real values live in `src/.env`, which is git-ignored. Copy [`src/.env.example`](../../src/.env.example) and fill it in.

## Environment variables

| Variable | Secret? | Read by | Purpose |
| --- | --- | --- | --- |
| `FRONTEND_URL` | no | Passed by Compose to Spring, **but no code reads it** | Intended allowed origin. Today origins are hard-coded (see [review I17](../architecture/11-architecture-review.md#113-important-improvements)). |
| `VITE_API_URL` | no | Frontend **build argument** (`import.meta.env.VITE_API_URL`) | Base URL of the API, e.g. `https://localhost:8443/api`. The WebSocket URL is derived from it. Fixed into the bundle at build time. |
| `NEST_PORT`, `SPRING_PORT`, `PROMETHEUS_PORT`, `GRAFANA_PORT`, `STATUS_PORT` | no | [`docker-compose.yml`](../../src/docker-compose.yml) port mappings | Host ports on `127.0.0.1` |
| `POSTGRES_DB`, `POSTGRES_USER` | no | `db`, `backups`, `monitoring-db-init`, `postgres-exporter` | Database name and owner |
| `POSTGRES_PASSWORD` | **yes** | same as above | Owner password |
| `DATABASE_URL` | **yes** (contains the password) | NestJS [`prisma.service.ts`](../../src/backend/nestJS/src/prisma/prisma.service.ts), `prisma-migrate`, [`prisma.config.ts`](../../src/backend/nestJS/prisma.config.ts) | PostgreSQL connection string |
| `JWT_SECRET` | **yes** | NestJS [`auth.module.ts`](../../src/backend/nestJS/src/auth/auth.module.ts) and [`jwt.strategy.ts`](../../src/backend/nestJS/src/auth/strategies/jwt.strategy.ts); Spring [`JwtTokenValidator.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/security/JwtTokenValidator.java) | HMAC key used to sign and verify the JWT. **Must be identical** in both backends. |
| `REALTIME_INTERNAL_SECRET` | **yes** | NestJS [`realtime-internal.guard.ts`](../../src/backend/nestJS/src/workspaces/guards/realtime-internal.guard.ts) and [`realtime.service.ts`](../../src/backend/nestJS/src/realtime/realtime.service.ts); Spring [`RealtimeInternalSecretValidator.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/internal/RealtimeInternalSecretValidator.java) and the three NestJS clients | Shared secret in the `X-Realtime-Internal-Secret` header. **Must be identical** in both. |
| `SPRING_INTERNAL_URL` | no | NestJS `realtime.service.ts` | Where NestJS calls Spring, e.g. `http://backend-spring:8080` |
| `NEST_INTERNAL_URL` | no | Spring `WorkspaceAccessClient`, `WorkspaceMessageClient`, `DirectMessageClient` | Where Spring calls NestJS. Has a default in code (`http://backend-nestjs:3000`); not in `.env.example`. |
| `GRAFANA_ADMIN_PASSWORD` | **yes** | Grafana | Admin login |
| `MONITORING_DB_PASSWORD` | **yes** | [`init-monitoring.sh`](../../src/monitoring/postgres/init-monitoring.sh), `postgres-exporter` | Password of the read-only monitoring role |
| `BACKUP_INTERVAL_SECONDS`, `BACKUP_KEEP_COUNT` | no | [`backup.sh`](../../src/backup/backup.sh) | How often to back up, and how many dumps to keep |
| `AVATAR_VOLUME` | no | Compose | Name of the Docker volume that holds avatars |
| `PORT` | no | NestJS `main.ts` (through `ConfigService`) | Listening port inside the container |
| `SERVER_PORT` | no | Spring Boot (standard property binding) | Listening port inside the container |
| `NODE_ENV` | no | NestJS [`app.module.ts`](../../src/backend/nestJS/src/app.module.ts), `prisma.config.ts` | `test` → load `../../.env.test` instead of `../../.env` |
| `PGHOST`, `PGUSER`, `PGPASSWORD`, `PGDATABASE` | `PGPASSWORD` yes | `backup.sh` | Standard `libpq` variables, set by Compose from the `POSTGRES_*` values |

The test environment ([`src/.env.test.example`](../../src/.env.test.example)) uses only:
- `DATABASE_URL`
- `JWT_SECRET`
- `REALTIME_INTERNAL_SECRET`
- `SPRING_INTERNAL_URL`
- `FRONTEND_URL`

## Configuration files

| File | Tool | What it configures |
| --- | --- | --- |
| [`src/docker-compose.yml`](../../src/docker-compose.yml) | Docker Compose | All 14 services, networks, volumes, health checks, ports |
| [`Makefile`](../../Makefile) | make | Targets such as `build`, `up`, `down`, `logs`, `clean`, `fclean`, `migration`, `db-backup`, `db-restore`, `backup-init`, `monitoring-init` ([10.4](../architecture/10-deployment-and-operations.md#104-make-commands)) |
| [`.github/workflows/main.yml`](../../.github/workflows/main.yml) | GitHub Actions | CI jobs ([10.7](../architecture/10-deployment-and-operations.md#107-continuous-integration)) |
| [`src/frontend/nginx.conf`](../../src/frontend/nginx.conf) | Nginx | TLS on container port 443 (published as `127.0.0.1:8443`), a port-80 block that redirects to HTTPS (port 80 is not published), `/api` → NestJS, `/ws` and `/realtime/presence/` → Spring, `/uploads/avatars/`, SPA fallback |
| [`src/frontend/vite.config.js`](../../src/frontend/vite.config.js) | Vite | React and Tailwind plugins |
| [`src/frontend/eslint.config.js`](../../src/frontend/eslint.config.js) | ESLint | Frontend lint rules |
| [`src/backend/nestJS/nest-cli.json`](../../src/backend/nestJS/nest-cli.json) | Nest CLI | Build settings |
| [`tsconfig.json`](../../src/backend/nestJS/tsconfig.json), [`tsconfig.build.json`](../../src/backend/nestJS/tsconfig.build.json) | TypeScript | Compiler options |
| [`.oxlintrc.json`](../../src/backend/nestJS/.oxlintrc.json), [`.prettierrc`](../../src/backend/nestJS/.prettierrc) | oxlint, Prettier | NestJS lint and format |
| [`vitest.config.ts`](../../src/backend/nestJS/vitest.config.ts), [`vitest.config.e2e.ts`](../../src/backend/nestJS/vitest.config.e2e.ts) | Vitest | Unit and end-to-end test runs |
| [`test/compose.yml`](../../src/backend/nestJS/test/compose.yml) | Docker Compose | Test database for e2e tests |
| [`prisma.config.ts`](../../src/backend/nestJS/prisma.config.ts), [`schema.prisma`](../../src/backend/nestJS/prisma/schema.prisma) | Prisma | Schema, migrations folder, connection URL |
| [`pom.xml`](../../src/backend/spring-realtime/pom.xml) | Maven | Spring Boot 4.1.1, Java 25, dependencies |
| [`application.properties`](../../src/backend/spring-realtime/src/main/resources/application.properties) | Spring | Only `spring.application.name`; everything else comes from environment variables |
| [`src/monitoring/prometheus/prometheus.yml`](../../src/monitoring/prometheus/prometheus.yml) | Prometheus | Scrape targets |
| [`src/monitoring/prometheus/rules/alerts.yml`](../../src/monitoring/prometheus/rules/alerts.yml) | Prometheus | Alert rules (tested by [`tests/monitoring-rules.yml`](../../tests/monitoring-rules.yml)) |
| [`src/monitoring/blackbox/blackbox.yml`](../../src/monitoring/blackbox/blackbox.yml) | Blackbox exporter | HTTP probe modules |
| [`src/monitoring/grafana/`](../../src/monitoring/grafana) | Grafana | Provisioned data source and the `collablab-overview` dashboard |
| Each `Dockerfile` | Docker | Image builds ([10.3](../architecture/10-deployment-and-operations.md#103-how-each-image-is-built)) |

## Values that are hard-coded (not configurable)

| Value | Where |
| --- | --- |
| CORS origins (dev server) | [`main.ts`](../../src/backend/nestJS/src/main.ts) |
| WebSocket allowed origins | [`WebSocketConfig.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/WebSocketConfig.java) |
| JWT lifetime (`1d`) and cookie options (`maxAge` 24 h) | [`auth.module.ts`](../../src/backend/nestJS/src/auth/auth.module.ts), [`auth.controller.ts`](../../src/backend/nestJS/src/auth/auth.controller.ts) |
| Real-time retries (3 × 3 s, 1 s pause) | [`realtime.service.ts`](../../src/backend/nestJS/src/realtime/realtime.service.ts) |
| Spring → NestJS HTTP timeouts (2 s connect, 3 s read) | The three Spring clients |
| Avatar limit (2 MB, JPEG, PNG or WebP) | [`profiles.controller.ts`](../../src/backend/nestJS/src/profiles/profiles.controller.ts) |
| Invitation lifetime (7 days) | [`invitations.service.ts`](../../src/backend/nestJS/src/invitations/invitations.service.ts) |
| Due-date time zone `Africa/Casablanca` | [`tasks.service.ts`](../../src/backend/nestJS/src/tasks/tasks.service.ts) |
