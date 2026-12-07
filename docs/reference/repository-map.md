# Repository map

> **Back to:** [documentation home](../README.md) · **Related:** [project structure (team notes)](../architecture/project-structure.md) · [technology stack](technology-stack.md)

This page shows where everything lives, and which part of the code depends on which. Generated folders are left out: `node_modules`, `dist`, `generated/prisma` and `target`.

## Annotated tree

```text
ft_trans/
├── Makefile                      # one-word commands: make up / down / logs / db-backup …
├── README.md                     # project README (subject requirements, team, how to run)
├── .github/workflows/main.yml    # CI: 5 jobs (repository, database, monitoring, frontend, nestjs)
├── scripts/                      # helper shell scripts used by the Makefile
│   ├── backup-all.sh             #   dump DB + avatars
│   ├── db.sh                     #   backup / restore / test / reset helpers
│   └── create-test-db.sql        #   creates the e2e test database
├── tests/                        # infrastructure tests (run in CI)
│   ├── database-tools.sh         #   backup → restore round-trip
│   ├── backup-service.py         #   backup container behaviour
│   ├── monitoring.py             #   Prometheus / Grafana config checks
│   ├── monitoring-rules.yml      #   promtool unit tests for alert rules
│   ├── user-interactions.sql     #   friendship / DM constraints
│   └── workspace-cascade.sql     #   deferred-FK cascade on workspace delete
├── docs/                         # ← you are here
│   ├── README.md                 #   documentation home
│   ├── architecture/             #   chapters 01–11 + project-structure.md
│   ├── reference/                #   lookup tables (this file, API, WebSocket, DB, config, stack, glossary)
│   ├── contracts/                #   team contracts: rest-api.md, realtime-events.md
│   └── diagrams/                 #   extracted Mermaid sources + render instructions
└── src/
    ├── docker-compose.yml        # the 14 services
    ├── .env.example              # variable names (copy to .env, which is git-ignored)
    ├── .env.test.example         # variables for e2e tests
    ├── frontend/                 # React SPA + Nginx
    │   ├── Dockerfile            #   node:24 build → nginx:stable-alpine
    │   ├── nginx.conf            #   TLS, /api → NestJS, /ws → Spring, /uploads/avatars
    │   └── src/
    │       ├── main.jsx          #   entry: BrowserRouter + <App/>
    │       ├── App.jsx           #   route table; wraps protected routes in the two providers
    │       ├── index.css         #   Tailwind 4 + sage theme tokens
    │       ├── pages/            #   one file per screen (Dashboard, Tasks, Chats, Messages, Friends …)
    │       ├── components/
    │       │   ├── context/      #   WebSocketProvider, DirectMessageProvider (+ contexts)
    │       │   ├── hooks/        #   useCurrentUser, useFriends, useWorkspacePresence, useWorkspaceConnection, useWorkspaceChat, useDirectChat
    │       │   ├── layout/       #   Header, Sidebar
    │       │   ├── ui/           #   Button, Card, Modal, Avatar, Input …
    │       │   ├── tasks/ chat/ friends/ workspaces/ profile/ activity/ statistiques/
    │       │   └── Layout.jsx, WorkspaceLayout.jsx, ProtectedRoute.jsx, AuthLayout.jsx …
    │       └── utils/            #   chat.js (REST helpers), chatTransport.js (socket send), date.js
    ├── backend/
    │   ├── nestJS/               # main API + the only DB access
    │   │   ├── Dockerfile        #   builder → migrate (prisma migrate deploy) → runner
    │   │   ├── prisma/           #   schema.prisma + 15 migrations
    │   │   ├── prisma.config.ts
    │   │   ├── src/
    │   │   │   ├── main.ts       #   bootstrap: cookie-parser, CORS, ValidationPipe
    │   │   │   ├── app.module.ts #   root module
    │   │   │   ├── auth/         #   register / login / me / logout, JWT strategy + guard
    │   │   │   ├── profiles/     #   profile, search, avatar
    │   │   │   ├── workspaces/   #   workspaces, members, roles + RealtimeInternalGuard + access endpoint
    │   │   │   ├── invitations/  #   invite / accept / decline
    │   │   │   ├── tasks/        #   task CRUD with row locks
    │   │   │   ├── friends/      #   friend requests and list
    │   │   │   ├── messages/     #   chat + DM history, internal save endpoints
    │   │   │   ├── realtime/     #   RealtimeService: HTTP client to Spring
    │   │   │   ├── prisma/       #   PrismaService (pg adapter)
    │   │   │   └── health/       #   /health, /health/database
    │   │   └── test/             #   21 Vitest files (*.spec.ts unit, *.e2e-spec.ts end-to-end) + helpers
    │   └── spring-realtime/      # WebSocket + presence service
    │       ├── Dockerfile        #   temurin 25 JDK (mvnw verify) → JRE
    │       ├── pom.xml
    │       └── src/main/java/com/collablab/realtime/
    │           ├── SpringRealtimeApplication.java
    │           ├── websocket/    #   WebSocketConfig, EchoWebSocketHandler (the event router)
    │           ├── security/     #   JwtHandshakeInterceptor, JwtTokenValidator
    │           ├── presence/     #   PresenceRegistry, WorkspaceRoomRegistry, PresenceController
    │           ├── workspace/    #   WorkspaceAccessClient, WorkspaceMessageClient, WorkspaceAccessFence, records
    │           ├── directmessage/#   DirectMessageClient + records
    │           ├── notification/ #   NotificationChanged records
    │           ├── internal/     #   InternalRealtimeController (called by NestJS) + secret validator
    │           └── health/       #   HealthController
    ├── backup/                   # backup container (Dockerfile + backup.sh)
    └── monitoring/               # Prometheus, Blackbox, Grafana provisioning, monitoring DB role
```

## Where do I start reading?

| I want to understand… | Open first |
| --- | --- |
| Which screens exist | [`App.jsx`](../../src/frontend/src/App.jsx) |
| How a REST request is handled | [`tasks.controller.ts`](../../src/backend/nestJS/src/tasks/tasks.controller.ts) → [`tasks.service.ts`](../../src/backend/nestJS/src/tasks/tasks.service.ts) |
| How real-time events are routed | [`EchoWebSocketHandler.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/EchoWebSocketHandler.java) |
| How the two backends talk | [`realtime.service.ts`](../../src/backend/nestJS/src/realtime/realtime.service.ts) and [`InternalRealtimeController.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/internal/InternalRealtimeController.java) |
| The data model | [`schema.prisma`](../../src/backend/nestJS/prisma/schema.prisma) |
| How it all starts | [`docker-compose.yml`](../../src/docker-compose.yml) |

## Dependency map

### NestJS modules

`ConfigModule` is global and used by everyone, so the diagram leaves it out.

```mermaid
---
title: NestJS module dependencies
---
%% id: nestjs-module-dependencies
flowchart LR
    App[AppModule]:::nestc
    Auth[AuthModule]:::nestc
    Prof[ProfilesModule]:::nestc
    WS[WorkspacesModule]:::nestc
    Inv[InvitationsModule]:::nestc
    Task[TasksModule]:::nestc
    Fr[FriendsModule]:::nestc
    Msg[MessagesModule]:::nestc
    Health[HealthModule]:::nestc
    RT[RealtimeModule<br/>HTTP client to Spring]:::springc
    PR[PrismaModule<br/>DB access]:::datac
    App --> Auth & Prof & WS & Inv & Task & Fr & Msg & Health & RT & PR
    Prof & WS & Inv & Task & Fr & Msg --> Auth
    Auth & Prof & WS & Inv & Task & Fr & Msg & Health --> PR
    WS & Inv & Task & Fr --> RT
    Msg -. "imports RealtimeInternalGuard file" .-> WS
    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef datac fill:#FEF0C7,stroke:#B54708,color:#4A2604
```

- `MessagesModule` does **not** import `RealtimeModule`. It never calls Spring: Spring calls it.
- The dotted arrow is a file import, not a module import.

### Spring packages

```mermaid
---
title: Spring package dependencies
---
%% id: spring-package-dependencies
flowchart LR
    websocket[websocket<br/>handler + config]:::springc
    internal[internal<br/>controller for NestJS]:::springc
    presence[presence]:::springc
    security[security]:::springc
    workspace[workspace<br/>clients, fence, records]:::springc
    dm[directmessage]:::springc
    notif[notification]:::springc
    health[health]:::springc
    websocket --> security & presence & workspace & dm & notif & internal
    internal --> websocket & workspace & notif
    presence --> security & workspace
    workspace -. HTTP .-> Nest[(NestJS)]:::nestc
    dm -. HTTP .-> Nest
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
```

`websocket` ↔ `internal` is a **two-way package dependency**:
- the internal controller calls the handler to broadcast;
- the handler uses types from `internal`.

It works, but it is the first place to split if the handler grows.

### Frontend

```mermaid
---
title: Frontend dependencies (simplified)
---
%% id: frontend-dependencies
flowchart TB
    main[main.jsx]:::client --> App[App.jsx routes]:::client
    App -- "protected routes" --> WSP[WebSocketProvider]:::client --> DMP[DirectMessageProvider]:::client --> Pages[pages/*]:::client
    App -- "public routes" --> Pages
    Pages --> Hooks[components/hooks/*]:::client
    Pages --> Comp[components/* UI]:::client
    Hooks --> Utils[utils/chat.js, chatTransport.js]:::client
    Pages -- "fetch VITE_API_URL" --> API[(NestJS via /api)]:::nestc
    WSP -- "WebSocket /ws" --> RT[(Spring)]:::springc
    Hooks -- "second socket (chat)" --> RT
    classDef client fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
```

## Unused or leftover files

| File | Status |
| --- | --- |
| [`src/frontend/src/pages/Settings.jsx`](../../src/frontend/src/pages/Settings.jsx) | Not imported by any route |
| [`src/frontend/src/components/activity/ActivityCard.jsx`](../../src/frontend/src/components/activity/ActivityCard.jsx) | Not imported |
| [`src/frontend/README.md`](../../src/frontend/README.md) | Default Vite template text |
