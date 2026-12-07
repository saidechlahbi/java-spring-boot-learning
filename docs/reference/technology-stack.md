# Technology stack

> **Back to:** [documentation home](../README.md) · **Related:** [glossary](technical-glossary.md) · [repository map](repository-map.md)

Versions come from:
- [`src/frontend/package.json`](../../src/frontend/package.json)
- [`src/backend/nestJS/package.json`](../../src/backend/nestJS/package.json)
- [`pom.xml`](../../src/backend/spring-realtime/pom.xml)
- the Dockerfiles
- [`docker-compose.yml`](../../src/docker-compose.yml)

`^` means "this version or a newer compatible one".

## Summary by layer

| Layer | Technology | Version | Why it is used here |
| --- | --- | --- | --- |
| UI library | React (JSX, no TypeScript) | ^19.3 | Component-based UI |
| Routing | React Router DOM | ^7.18 | Client-side routes, protected routes, nested workspace routes |
| Styling | Tailwind CSS (+ `@tailwindcss/vite`) | ^4.3.3 | Utility classes with a custom "sage" colour theme in [`index.css`](../../src/frontend/src/index.css) |
| Icons | lucide-react | ^1.47 | Icon set |
| Calendar | react-calendar | ^6.0 | The Calendar page |
| Build tool | Vite (+ `@vitejs/plugin-react`) | ^8.3 | Dev server and production bundle |
| Lint (frontend) | ESLint + react-hooks / react-refresh plugins | ^10.10 | Code quality |
| Web server / proxy | Nginx (`nginx:stable-alpine`) | stable | Serves the bundle, terminates TLS, reverse-proxies `/api` and `/ws` |
| Main API | NestJS (`@nestjs/*`, Express platform) | ^12 | REST API, all business rules |
| Validation | class-validator / class-transformer | ^0.15 / ^0.5 | DTO validation through the global `ValidationPipe` |
| Auth (NestJS) | `@nestjs/jwt`, `@nestjs/passport`, passport-jwt, cookie-parser | ^12 / ^4 | Signs the JWT and reads it from the cookie |
| Password hashing | bcryptjs | ^3.0 | Password hashes (`bcrypt` ^6 is also installed but unused) |
| Uploads | multer + file-type | ^2.5 / ^22.3 | Avatar upload and checking the real file type |
| ORM | Prisma client + `@prisma/adapter-pg` + `pg` | ^7.10 | Type-safe queries, migrations, raw SQL for row locks |
| Env loading | `@nestjs/config` (app), `dotenv` (Prisma CLI config) | ^12 / ^18 | Loads `src/.env` or `src/.env.test` |
| Tests (NestJS) | Vitest, supertest, `@vitest/coverage-v8` | ^4.1 / ^7 | Unit and end-to-end tests |
| Lint / format (NestJS) | oxlint, Prettier | ^1.58 / ^3.4 | Code quality |
| Language (NestJS) | TypeScript | ^6.0 | |
| Runtime (Node) | Node.js (`node:24-alpine`) | 24 | Runs NestJS and builds the frontend |
| Real-time service | Spring Boot (`webmvc`, `websocket`) | 4.1.1 | Raw WebSocket server, presence, rooms, internal HTTP API |
| Language (Spring) | Java (Eclipse Temurin 25 JDK/JRE, Alpine) | 25 | |
| JWT (Spring) | `com.auth0:java-jwt` | 4.6.2 | Checks the same JWT as NestJS |
| JSON (Spring) | Jackson 3 (`tools.jackson`, via Spring Boot 4) | — | Reads and writes WebSocket frames |
| Build (Spring) | Maven wrapper | — | `./mvnw verify` runs the tests during the Docker build |
| Database | PostgreSQL | 18 | The only data store |
| Metrics | Prometheus | v3.15.1 | Scrapes the exporters and evaluates alert rules |
| Probes | Blackbox exporter | v0.29.1 | Checks HTTP health endpoints |
| Host metrics | Node exporter | v1.12.1 | CPU, memory, disk |
| DB metrics | postgres-exporter | v0.20.1 | PostgreSQL metrics, through a read-only role |
| Dashboards | Grafana | 13.3.0 | The `collablab-overview` dashboard |
| Status page | Uptime Kuma | 2.5.9 | Runs, but no monitors are provisioned |
| Backups | Custom image on `postgres:18` + [`backup.sh`](../../src/backup/backup.sh) | — | Periodic `pg_dump` with verification and rotation |
| Orchestration | Docker Compose | — | 14 services, one command |
| CI | GitHub Actions | — | [`main.yml`](../../.github/workflows/main.yml) |

## Installed but not used

| Package | Where | Note |
| --- | --- | --- |
| `@excalidraw/excalidraw` ^0.18 | frontend | Leftover from the removed whiteboard feature |
| `@tailwindcss/node`, `@tailwindcss/oxide` | frontend `dependencies` | Normally pulled in by `@tailwindcss/vite`; they do not need to be direct dependencies |
| `bcrypt` ^6 | NestJS | Only `bcryptjs` is imported |
| `@nestjs/observe` ^0.3 | NestJS | An `ObserveModule` exists but `AppModule` does not import it |

## What is **not** in the stack

These are often expected in similar projects. They are **absent** here, so do not look for them:
- a frontend state library (Redux, Zustand, React Query)
- STOMP or SockJS
- Redis or another cache or message broker
- an OpenAPI or Swagger generator
- OAuth (removed in migration `20261206120000_remove_oauth_identity`)
- a rate limiter
- an application metrics library (Micrometer, `prom-client`)
- Alertmanager
