# CollabLab — architecture and technical documentation

**CollabLab** is the team's ft_transcendence project: a web app where small teams share **workspaces**, plan **tasks** on a board, **chat** in real time, see who is **online**, send **direct messages** and manage **friends**.

These pages explain **how the system is built and why**. They are written for:
- developers who join the project;
- evaluators who need to find evidence quickly;
- the team itself.

Everything here comes from the code at commit `2cd9e89` (branch `backend/SpringBoot`, December 2026). Things that are **not** built are clearly marked as *proposed* or *future*.

## The system in one picture

```mermaid
---
title: CollabLab at a glance
---
%% id: overview-at-a-glance
flowchart LR
    U(["👤 User<br/>browser"]):::client
    subgraph Edge["Nginx — HTTPS :8443"]
        SPA["React SPA<br/>static files"]:::client
    end
    N["NestJS API<br/>auth · workspaces · tasks<br/>invitations · friends · messages"]:::nestc
    S["Spring Boot<br/>WebSocket /ws<br/>rooms · presence · push"]:::springc
    DB[("PostgreSQL<br/>8 tables")]:::datac
    M["Monitoring + backups<br/>Prometheus · Grafana · pg_dump"]:::opsc

    U -- "HTTPS pages" --> SPA
    U -- "REST /api/* + cookie JWT" --> N
    U <-- "WebSocket /ws + cookie JWT" --> S
    N -- "Prisma (only writer)" --> DB
    S -- "access checks, save messages" --> N
    N -- "push events, revoke access" --> S
    M -. watches .-> N & S & DB

    classDef client fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef datac fill:#FEF0C7,stroke:#B54708,color:#4A2604
    classDef opsc fill:#F2F4F3,stroke:#64776B,color:#22342A
    style Edge fill:#ECEBF5,stroke:#5B5B7A,color:#24243A
```

**The key idea:**
- **NestJS owns the data and every business rule.**
- **Spring owns live connections.**
- Spring never touches the database. It asks NestJS.
- The browser uses one login (a JWT in an HttpOnly cookie) for both.

## Stack summary

| Layer | Technology |
| --- | --- |
| Frontend | React 19 (JSX), React Router 7, Tailwind CSS 4, Vite 8 |
| Edge | Nginx (TLS, reverse proxy, static files) |
| Main API | NestJS 12, Prisma 7, class-validator, Passport JWT |
| Real time | Spring Boot 4.1.1, Java 25, raw WebSocket, java-jwt |
| Database | PostgreSQL 18 |
| Operations | Docker Compose (14 services), Prometheus, Grafana, Blackbox, exporters, Uptime Kuma, backup container, GitHub Actions |

Details: [technology stack](reference/technology-stack.md).

## Reading order

New to the project? Read in this order. Each chapter has a "Next" link at the top.

| # | Chapter | You will learn |
| --- | --- | --- |
| 1 | [Project overview](architecture/01-project-overview.md) | What the product does, its users, features, rules and roles |
| 2 | [System context](architecture/02-system-context.md) | What is inside and outside the system, trust boundaries |
| 3 | [High-level architecture](architecture/03-high-level-architecture.md) | **The multi-backend design**: who owns what, how the backends talk, shared auth, failure modes |
| 4 | [Backend — NestJS](architecture/04-backend-nestjs.md) | Modules, request life cycle, validation, transactions, real-time publishing |
| 5 | [Backend — Spring real-time](architecture/05-backend-spring-realtime.md) | WebSocket handler, rooms, presence, access fence, internal API |
| 6 | [Frontend](architecture/06-frontend-architecture.md) | Routes, layouts, state, sockets, API calls |
| 7 | [Database](architecture/07-database-design.md) | ER diagram, constraints, delete rules, life cycles, migrations |
| 8 | [Communication](architecture/08-communication-architecture.md) | Auth flow, WebSocket protocol, event publication, sequence diagrams |
| 9 | [Feature workflows](architecture/09-feature-workflows.md) | 14 features end to end, each with a sequence diagram |
| 10 | [Deployment and operations](architecture/10-deployment-and-operations.md) | Containers, startup, monitoring, backups, CI, local dev |
| 11 | [Architecture review](architecture/11-architecture-review.md) | Strengths, critical / important / minor issues, proposals |

**Short on time?** Read chapters 1 and 3, then the review in chapter 11.

## Reference (lookup tables)

| Page | Contents |
| --- | --- |
| [HTTP API](reference/api-reference.md) | Every endpoint: method, URL, auth, body, response, side effects; which page calls which |
| [WebSocket](reference/websocket-reference.md) | Every client and server event, payloads, audiences, error codes |
| [Database](reference/database-reference.md) | Every table and column, enums, indexes, delete rules |
| [Configuration](reference/configuration-reference.md) | Environment variables (names only) and configuration files |
| [Technology stack](reference/technology-stack.md) | Versions and why each tool is used; unused dependencies |
| [Repository map](reference/repository-map.md) | Annotated folder tree and dependency maps |
| [Technical glossary](reference/technical-glossary.md) | 30+ concepts explained with real code from this repo |

The team's **contracts** (written before and during development) are kept as they were:
- [REST API contract](contracts/rest-api.md)
- [Real-time events contract](contracts/realtime-events.md)
- [Project structure notes](architecture/project-structure.md)

Where a contract and the code differ, the reference pages follow the code. See [review I18](architecture/11-architecture-review.md#113-important-improvements).

## Diagrams

All diagrams are written in **Mermaid** inside the chapters. GitHub and VS Code (with a Mermaid extension) render them directly.

| Diagram type | Where |
| --- | --- |
| System context, trust boundaries | [Chapter 2](architecture/02-system-context.md) |
| High-level / unified multi-backend, component | [Chapter 3](architecture/03-high-level-architecture.md) |
| Backend modules and classes, request life cycle | [Chapters 4](architecture/04-backend-nestjs.md), [5](architecture/05-backend-spring-realtime.md) |
| Frontend routes, auth, sockets | [Chapter 6](architecture/06-frontend-architecture.md) |
| Entity–relationship, state machines | [Chapter 7](architecture/07-database-design.md) |
| Authentication, WebSocket, event sequences | [Chapter 8](architecture/08-communication-architecture.md) |
| One sequence diagram per feature | [Chapter 9](architecture/09-feature-workflows.md) |
| Deployment, startup, monitoring, backups, CI | [Chapter 10](architecture/10-deployment-and-operations.md) |
| Use cases, user journey, feature map | [Chapter 1](architecture/01-project-overview.md) |
| Dependency maps | [Repository map](reference/repository-map.md) |

Each diagram is also saved as a separate `.mmd` file in [`diagrams/source/`](diagrams/source). The [diagrams README](diagrams/README.md) explains how to render them to SVG.

### Colour legend (same in every diagram)

| Colour | Meaning |
| --- | --- |
| 🟦 Blue | Browser / frontend |
| 🟥 Red | NestJS |
| 🟩 Green | Spring real-time |
| 🟨 Amber | Database / stored data |
| 🟪 Lavender | Nginx / edge |
| ⬜ Grey | Operations (monitoring, backups, CI) |
| ⬚ Dashed white | Not implemented, unused, or proposed |

## How to run it

```bash
cp src/.env.example src/.env    # then fill in your own values
make up                         # creates the TLS certificate if missing, then builds and starts the services
# open https://localhost:8443
```

More details: [10. Deployment and operations](architecture/10-deployment-and-operations.md).
