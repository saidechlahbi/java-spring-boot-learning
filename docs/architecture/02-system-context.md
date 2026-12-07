# 2. System context

> **Previous:** [1. Project overview](01-project-overview.md) · **Next:** [3. High-level architecture](03-high-level-architecture.md)

This chapter puts CollabLab as a whole in its environment: who uses it, what it talks to, and where its edges are. It treats the whole system as one box. [Chapter 3](03-high-level-architecture.md) opens the box.

## 2.1 Context diagram

```mermaid
---
title: CollabLab system context
---
%% id: system-context
flowchart TB
    user(["👤 Team member<br/>(web browser)"])
    operator(["🛠️ Team operator<br/>(developer on the host)"])
    ci(["⚙️ GitHub Actions<br/>(CI pipeline)"])

    subgraph host["Docker host — one machine, started with make up"]
        system["<b>CollabLab</b><br/>Workspaces · tasks · chat · presence<br/>friends · direct messages"]
        ops["Monitoring and backups<br/>Prometheus · Grafana · backup service"]
    end

    user -- "HTTPS pages and REST API<br/>WSS live events<br/>https://localhost:8443" --> system
    operator -- "make up / make backup / make db-restore" --> host
    operator -- "Grafana http://localhost:3001<br/>Prometheus http://localhost:9090" --> ops
    ops -. "health probes, metrics, daily backups" .-> system
    ci -- "builds images, runs tests<br/>on each pull request to main" --> system

    classDef actor fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef sys fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef ops fill:#F2F4F3,stroke:#64776B,color:#22342A
    class user,operator,ci actor
    class system sys
    class ops ops
```

CollabLab is **self-contained**. While running, it calls **no third-party service**: no OAuth provider (it was removed in December 2026), no email service, no CDN, no web fonts, no analytics. Everything runs as Docker containers on one host. The only outside system is **GitHub Actions**, which tests the code but takes no part in running it.

## 2.2 Actors

| Actor | How they reach the system | What they do |
| --- | --- | --- |
| Team member | A web browser at `https://localhost:8443` | Uses the application: workspaces, tasks, chat, friends |
| Team operator | A shell on the Docker host, plus Grafana and Prometheus in a browser | Starts and stops the stack, takes and restores backups, watches dashboards and alerts |
| GitHub Actions | The workflow [`.github/workflows/main.yml`](../../.github/workflows/main.yml) | Checks every pull request to `main`: lint, unit and end-to-end tests, Docker build, backup and monitoring tests |

## 2.3 System boundary

| Inside the system | Outside the system |
| --- | --- |
| React single-page app served by Nginx | The user's browser |
| NestJS REST API | GitHub (source hosting and CI) |
| Spring Boot real-time server | The operator's shell and the `make` commands |
| PostgreSQL database and avatar files | The self-signed TLS certificate, created by `make certs`; it stays in `src/certs/` and is not committed |
| Monitoring stack and backup service | Secrets, stored in `src/.env` (git-ignored) |

## 2.4 Trust boundaries

A **trust boundary** is a line where data comes from a source the system does not fully trust, so it must be checked.

```mermaid
---
title: Trust boundaries
---
%% id: trust-boundaries
flowchart LR
    subgraph internet["Untrusted zone: the browser"]
        B[Browser / React app]
    end
    subgraph edge["Edge: TLS ends here"]
        N[Nginx :443]
    end
    subgraph private["Private Docker network: services trust each other via a shared secret"]
        API[NestJS API]
        RT[Spring real-time server]
        DB[(PostgreSQL)]
    end
    B -- "1 · JWT cookie checked<br/>on every REST request" --> N
    B -- "2 · JWT cookie checked once,<br/>at the WebSocket handshake" --> N
    N --> API
    N --> RT
    API -- "3 · X-Realtime-Internal-Secret" --> RT
    RT -- "3 · X-Realtime-Internal-Secret" --> API
    API -- "4 · database user and password" --> DB

    classDef untrusted fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef edgec fill:#ECEBF5,stroke:#5B5B7A,color:#24243A
    classDef trusted fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    class B untrusted
    class N edgec
    class API,RT,DB trusted
```

1. **Browser → NestJS:** every protected REST route checks the `access_token` JWT cookie (`JwtAuthGuard`) and validates the request body (`ValidationPipe` with `whitelist` and `forbidNonWhitelisted`).
2. **Browser → Spring:** the JWT is checked **once**, when the WebSocket connection opens (`JwtHandshakeInterceptor`). After that, every message on the socket is validated, and workspace access is checked against NestJS.
3. **NestJS ↔ Spring:** each service calls the other's `/internal/...` routes with the shared header `X-Realtime-Internal-Secret`. Both sides compare it in constant time.
4. **NestJS → PostgreSQL:** only NestJS (through Prisma) connects with the application database user. Spring **never** connects to the database.

> **Known gaps at these boundaries.** NestJS, Spring, PostgreSQL, Prometheus, Grafana and Uptime Kuma are also published on `127.0.0.1` ports over plain HTTP, which skips Nginx. NestJS's `/internal/...` routes can also be reached from the browser at `/api/internal/...`, where only the secret protects them. [Chapter 11](11-architecture-review.md) explains both.

## 2.5 What the system depends on at runtime

| Dependency | Used for | What breaks if it is missing |
| --- | --- | --- |
| Docker Engine and Compose v2 | Running every service | Everything |
| `src/.env` | Secrets and configuration | Compose refuses to start (`:?` checks in [`docker-compose.yml`](../../src/docker-compose.yml)) |
| `src/certs/server.crt` and `server.key` | HTTPS in Nginx | The site cannot be served over HTTPS |
| External Docker volumes `collablab_backups`, `collablab_status`, `collablab_prometheus`, `collablab_grafana` | Data kept between rebuilds | `make up` creates them first (`backup-init`, `status-init`, `monitoring-init`) |
