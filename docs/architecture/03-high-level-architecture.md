# 3. High-level architecture

> **Previous:** [2. System context](02-system-context.md) · **Next:** [4. NestJS backend](04-backend-nestjs.md)

This chapter is the **mental model** of CollabLab. If you read only one chapter, read this one. It shows every running part, what each part owns, how the parts talk, and what happens when one of them fails.

## 3.1 The unified architecture

```mermaid
---
title: CollabLab — unified runtime architecture
---
%% id: unified-architecture
flowchart LR
    subgraph browser["Browser"]
        SPA["React 19 SPA<br/>pages · hooks · contexts"]
        GWS["Global WebSocket<br/>(WebSocketProvider)"]
        CWS["Chat WebSocket<br/>(useWorkspaceConnection)"]
        LS[("localStorage<br/>DM conversation list")]
        SPA --- GWS & CWS
        SPA --- LS
    end

    subgraph edge["frontend container — Nginx"]
        NG80["Nginx :80<br/>/healthz · 308 → HTTPS"]
        NG443["Nginx :443 TLS<br/>static files · reverse proxy"]
    end

    subgraph nest["backend-nestjs — NestJS 12 :3000"]
        REST["REST controllers<br/>auth · profiles · workspaces<br/>invitations · tasks · friends · messages"]
        NINT["Internal controllers<br/>/internal/realtime/*<br/>RealtimeInternalGuard"]
        RTS["RealtimeService<br/>HTTP client → Spring"]
        PRISMA["PrismaService<br/>Prisma 7 + pg adapter"]
        REST --> PRISMA
        NINT --> PRISMA
        REST --> RTS
    end

    subgraph spring["backend-spring — Spring Boot 4 :8080"]
        WSH["WebSocket handler /ws<br/>(EchoWebSocketHandler)"]
        MEM[("In-memory state<br/>sessions · presence · rooms<br/>access fence")]
        SINT["Internal REST controller<br/>/internal/realtime/*"]
        CLI["RestClients → NestJS<br/>access · workspace msg · DM"]
        PRES["PresenceController<br/>/realtime/presence/*"]
        WSH --- MEM
        SINT --> WSH
        WSH --> CLI
        PRES --- MEM
    end

    subgraph data["Data"]
        PG[("PostgreSQL 18<br/>volume postgres_data")]
        AV[("Avatar files<br/>volume avatar_uploads")]
    end

    subgraph ops["Operations"]
        BK["backups<br/>pg_dump + tar, daily"]
        BV[("collablab_backups")]
        PROM["Prometheus"]
        GRAF["Grafana"]
        EXP["exporters<br/>blackbox · postgres · backup"]
        KUMA["Uptime Kuma<br/>(not configured)"]
    end

    SPA -- "HTTPS /api/* (REST, JSON, cookie)" --> NG443
    SPA -- "HTTPS /uploads/avatars/*" --> NG443
    GWS -- "WSS /ws (cookie at handshake)" --> NG443
    CWS -- "WSS /ws" --> NG443
    NG443 -- "HTTP, /api prefix removed" --> REST
    NG443 -- "HTTP static files" --> AV
    NG443 -- "HTTP Upgrade: websocket" --> WSH
    NG443 -- "HTTP" --> PRES

    RTS -- "POST events · revoke · notify<br/>X-Realtime-Internal-Secret" --> SINT
    CLI -- "GET access · POST messages<br/>X-Realtime-Internal-Secret" --> NINT

    PRISMA -- "SQL over TCP 5432" --> PG
    REST -- "write / delete files" --> AV

    BK -- "pg_dump" --> PG
    BK -- "read-only" --> AV
    BK --> BV
    EXP -. "probe /health" .-> NG80 & REST & WSH
    EXP -. "pg_monitor" .-> PG
    PROM -. "scrape" .-> EXP
    GRAF -. "PromQL" .-> PROM

    classDef client fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef datac fill:#FEF0C7,stroke:#B54708,color:#4A2604
    classDef edgec fill:#ECEBF5,stroke:#5B5B7A,color:#24243A
    classDef opsc fill:#F2F4F3,stroke:#64776B,color:#22342A
    classDef unused fill:#FFFFFF,stroke:#8A8A8A,stroke-dasharray:5 4,color:#555555
    class SPA,GWS,CWS,LS client
    class REST,NINT,RTS,PRISMA nestc
    class WSH,MEM,SINT,CLI,PRES springc
    class PG,AV,BV datac
    class NG80,NG443 edgec
    class BK,PROM,GRAF,EXP opsc
    class KUMA unused
```

**How to read it.**
- The browser talks to **one origin only**, Nginx at `https://localhost:8443`.
- Nginx sends `/api/*` and `/uploads/avatars/*` to **NestJS**, and `/ws` and `/realtime/presence/*` to **Spring Boot**.
- The two backends call each other directly on the private Docker network. Each call carries a shared secret.
- Only NestJS touches PostgreSQL and the avatar files. Spring keeps its state **in memory only**.
- Dotted arrows are monitoring traffic. Uptime Kuma is dashed because it runs but starts with no monitors configured.

**Colour legend (used in every diagram):**

| Colour | Meaning |
| --- | --- |
| Blue | Browser / frontend |
| Red | NestJS |
| Green | Spring Boot |
| Amber | Stored data |
| Purple | Edge (Nginx) |
| Gray | Operations |
| Dashed outline | Not implemented, not used, or only proposed |

## 3.2 The containers

Docker Compose ([`src/docker-compose.yml`](../../src/docker-compose.yml)) starts 14 services. Six of them carry the application. The others are one-shot jobs, monitoring and backups.

| Service | Image or build | Role | Long-running? |
| --- | --- | --- | --- |
| `frontend` | build [`src/frontend`](../../src/frontend/Dockerfile) → `nginx:stable-alpine` | Serves the built React app, ends TLS, reverse proxy | yes |
| `backend-nestjs` | build [`src/backend/nestJS`](../../src/backend/nestJS/Dockerfile) → `node:24-alpine` | REST API, business rules, owns the database | yes |
| `backend-spring` | build [`src/backend/spring-realtime`](../../src/backend/spring-realtime/Dockerfile) → `eclipse-temurin:25-jre-alpine` | WebSocket server: presence, rooms, live delivery | yes |
| `db` | `postgres:18` | The only database | yes |
| `prisma-migrate` | same build as NestJS, stage `migrate` | Applies database migrations, then exits | one-shot |
| `backups` | build [`src/backup`](../../src/backup/Dockerfile) | Backs up the database and avatars every 24 h, keeps 7 | yes |
| `monitoring-db-init` | `postgres:18` | Creates the read-only `collablab_monitor` database role | one-shot |
| `postgres-exporter` | `prometheuscommunity/postgres-exporter:v0.20.1` | Database metrics | yes |
| `blackbox-exporter` | `prom/blackbox-exporter:v0.29.1` | HTTP health probes | yes |
| `backup-exporter` | `prom/node-exporter:v1.12.1` | Publishes the backup metrics file | yes |
| `prometheus` | `prom/prometheus:v3.15.1` | Stores metrics, evaluates alert rules | yes |
| `grafana` | `grafana/grafana:13.3.0` | Dashboards | yes |
| `status-page` | `louislam/uptime-kuma:2.5.9` | Status page; starts empty | yes |

The deployment details (ports, volumes, startup order) are in [chapter 10](10-deployment-and-operations.md).

## 3.3 Component architecture

The diagram below goes one level deeper: the main **components** inside each application container and the dependencies between them.

```mermaid
---
title: Main components and their dependencies
---
%% id: component-architecture
flowchart TB
    subgraph FE["Frontend (React)"]
        direction TB
        Router["App.jsx routes"] --> PR["ProtectedRoute<br/>useCurrentUser → /auth/me"]
        PR --> WSP["WebSocketProvider<br/>global socket + subscribe()"]
        WSP --> DMP["DirectMessageProvider<br/>conversations, unread count"]
        DMP --> Layouts["Layout / WorkspaceLayout<br/>Header · Sidebar"]
        Layouts --> Pages["Pages<br/>Dashboard · Workspaces · Tasks · Chats<br/>Members · Messages · Friends · Notifications · Profile"]
        Pages --> Hooks["Hooks<br/>useWorkspacePresence · useWorkspaceChat<br/>useWorkspaceConnection · useDirectChat · useFriends"]
        Pages --> UI["UI kit<br/>Button · Input · Modal · Avatar · Badge …"]
    end

    subgraph BE1["NestJS"]
        direction TB
        Auth["AuthModule<br/>JwtStrategy · JwtAuthGuard"]
        Feat["Feature modules<br/>Profiles · Workspaces · Invitations<br/>Tasks · Friends · Messages · Health"]
        RtMod["RealtimeModule<br/>RealtimeService"]
        PrMod["PrismaModule<br/>PrismaService"]
        Guard["RealtimeInternalGuard"]
        Feat --> Auth
        Feat --> PrMod
        Feat --> RtMod
        Feat --> Guard
    end

    subgraph BE2["Spring Boot"]
        direction TB
        Cfg["WebSocketConfig"] --> Hs["JwtHandshakeInterceptor<br/>→ JwtTokenValidator"]
        Cfg --> H["EchoWebSocketHandler"]
        H --> PRg["PresenceRegistry"]
        H --> RRg["WorkspaceRoomRegistry"]
        H --> Fence["WorkspaceAccessFence"]
        H --> Clients["WorkspaceAccessClient<br/>WorkspaceMessageClient<br/>DirectMessageClient"]
        IC["InternalRealtimeController<br/>→ RealtimeInternalSecretValidator"] --> H
        PC["PresenceController"] --> PRg
    end

    Pages -- "fetch() REST" --> Feat
    Pages -- "fetch() REST" --> Auth
    Hooks -- "WebSocket JSON frames" --> H
    RtMod -- "internal HTTP" --> IC
    Clients -- "internal HTTP" --> Guard

    classDef client fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    class Router,PR,WSP,DMP,Layouts,Pages,Hooks,UI client
    class Auth,Feat,RtMod,PrMod,Guard nestc
    class Cfg,Hs,H,PRg,RRg,Fence,Clients,IC,PC springc
```

| Component | Responsibility | Depends on |
| --- | --- | --- |
| `ProtectedRoute` | Blocks private pages until `/auth/me` confirms the session | NestJS `AuthModule` |
| `WebSocketProvider` | Opens **one** socket per logged-in user, reconnects every 3 s, lets components `subscribe()` | Spring `/ws` |
| `DirectMessageProvider` | Keeps the conversation list and unread count | `WebSocketProvider`, `localStorage`, `/profiles/:id` |
| Feature modules (NestJS) | Business rules, validation, database transactions | `PrismaModule`, `AuthModule`, `RealtimeModule` |
| `RealtimeService` | Tells Spring about changes (events, revocations, notifications) | Spring internal API |
| `RealtimeInternalGuard` | Protects NestJS internal routes with the shared secret | `ConfigService` |
| `EchoWebSocketHandler` | Routes every WebSocket frame, rooms, presence, broadcasting | registries, fence, clients |
| `PresenceRegistry` | "Which sessions does user X have?" (global online state) | — |
| `WorkspaceRoomRegistry` | "Which sessions joined workspace W?" (room presence) | — |
| `WorkspaceAccessFence` | Rejects a join whose access check became out of date (see [chapter 5](05-backend-spring-realtime.md)) | — |
| Spring clients | Ask NestJS about membership, and ask it to save messages | NestJS internal API |

## 3.4 Who owns what — the multi-backend split

CollabLab has **two backends with different jobs**. The rule comes from [`docs/architecture/project-structure.md`](project-structure.md) and the code follows it:

> **NestJS owns the data and the business rules. Spring Boot owns live connections and live delivery. Spring never touches the database.**

### 3.4.1 Domain ownership

| Domain | Owner | Where it lives | How the other backend uses it |
| --- | --- | --- | --- |
| Users, credentials, profiles | NestJS | `User` table | Spring validates the **JWT** that NestJS signed; it never reads users |
| Avatar files | NestJS | Volume `avatar_uploads` → `/app/uploads/avatars` | — |
| Workspaces, membership, roles | NestJS | `Workspace`, `WorkspaceMember` | Spring asks `GET /internal/realtime/workspaces/{w}/users/{u}/access` |
| Invitations | NestJS | `Invitation` | NestJS asks Spring to send `notification.changed` |
| Tasks | NestJS | `Task` | NestJS asks Spring to broadcast `task.*` |
| Friendships | NestJS | `Friendship` | NestJS asks Spring to send `notification.changed` |
| Saved chat and direct messages | NestJS | `Message`, `DirectMessage` | **Spring asks NestJS to save** each message, then delivers it |
| Open WebSocket sessions | Spring | memory: `sessionsById` | — |
| Global "is user online" | Spring | memory: `PresenceRegistry` | Not shared with NestJS (see 3.9) |
| Workspace rooms and room presence | Spring | memory: `WorkspaceRoomRegistry` | — |
| Notifications | nobody stores them | — | Only a "something changed" **signal**; the data is read from REST |

### 3.4.2 Which backend does what, per feature

| Feature | Browser → NestJS (REST) | NestJS → Spring | Spring → NestJS | Spring → browser (WS) |
| --- | --- | --- | --- | --- |
| Register / login / logout | ✅ issues and clears the cookie | — | — | — |
| Profile, avatar, user search | ✅ | — | — | — |
| Workspaces CRUD | ✅ | revoke whole workspace on delete | — | `workspace.deleted` |
| Members: leave / remove | ✅ | revoke one member | — | `workspace.access_revoked`, `user.offline` |
| Invitations | ✅ | notify invitee | — | `notification.changed` |
| Tasks | ✅ | publish `task.*` event | access check per recipient | `task.created/updated/deleted` *(not consumed by the UI)* |
| Friends | ✅ | notify on new request | — | `notification.changed` |
| Workspace presence | — | — | access check on join | `workspace.presence.snapshot`, `user.online/offline` |
| Workspace chat | history `GET` | — | save message + access checks | `workspace.message.created` |
| Direct messages | history `GET` | — | save message | `direct-message.created` |

## 3.5 How the backends talk to each other

There are exactly **seven** internal HTTP calls. All of them go over the private Docker network, use JSON, and carry the header `X-Realtime-Internal-Secret: <REALTIME_INTERNAL_SECRET>`.

| # | Direction | Call | Caller (file) | Purpose |
| --- | --- | --- | --- | --- |
| 1 | NestJS → Spring | `POST /internal/realtime/events` | [`realtime.service.ts`](../../src/backend/nestJS/src/realtime/realtime.service.ts) `publishEvent` | Broadcast `task.created/updated/deleted` to a workspace room |
| 2 | NestJS → Spring | `POST /internal/realtime/workspaces/{w}/users/{u}/revoke` | `revokeWorkspaceAccess` | Remove a user from a room after leave/remove |
| 3 | NestJS → Spring | `POST /internal/realtime/workspaces/{w}/revoke` | `revokeWorkspace` | Empty a room after the workspace is deleted |
| 4 | NestJS → Spring | `POST /internal/realtime/users/{u}/notifications` | `notifyUser` | Send `notification.changed` to all of a user's sessions |
| 5 | Spring → NestJS | `GET /internal/realtime/workspaces/{w}/users/{u}/access` | [`WorkspaceAccessClient`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/workspace/WorkspaceAccessClient.java) | "Is this user an active member?" `200 {authorized:true}` or `403` |
| 6 | Spring → NestJS | `POST /internal/realtime/workspaces/{w}/messages` | [`WorkspaceMessageClient`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/workspace/WorkspaceMessageClient.java) | Save a workspace chat message |
| 7 | Spring → NestJS | `POST /internal/realtime/direct-messages` | [`DirectMessageClient`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/directmessage/DirectMessageClient.java) | Save a direct message |

**Timeouts and retries.**
- **NestJS → Spring:** each request has a 3 s timeout. NestJS retries up to 3 times with a 1 s pause, and does not retry a `4xx`. The call is made **after** the database transaction has committed, so an event is never sent for a change that was rolled back. Callers catch the error, so a failed notification never fails the user's request.
- **Spring → NestJS:** 2 s to connect, 3 s to read, **no retry**.

## 3.6 Authentication across services

There is **one** login, done by NestJS. Both backends trust the same token because they share the same `JWT_SECRET`.

```mermaid
---
title: One JWT, two verifiers
---
%% id: shared-jwt
flowchart LR
    L["POST /api/auth/login"] --> N["NestJS AuthService<br/>bcrypt.compare → jwtService.sign<br/>{sub: userId, username}, HS256, exp 1 day"]
    N -- "Set-Cookie: access_token=…; HttpOnly; SameSite=Lax; Path=/" --> B["Browser cookie jar"]
    B -- "Cookie on every /api request" --> V1["NestJS JwtStrategy<br/>reads req.cookies.access_token"]
    B -- "Cookie on the /ws handshake" --> V2["Spring JwtTokenValidator<br/>java-jwt, HMAC256, requires sub, username, exp"]
    S[("JWT_SECRET<br/>in src/.env")] -.-> N & V1 & V2

    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef client fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef datac fill:#FEF0C7,stroke:#B54708,color:#4A2604
    class L,N,V1 nestc
    class V2 springc
    class B client
    class S datac
```

- The cookie works for both backends because the browser sees **one origin** (Nginx). The browser attaches the cookie to `/api/...` requests and to the `/ws` upgrade request alike.
- **NestJS checks the token on every protected request.** Spring checks it **only when the socket opens** and then stores `AuthenticatedUser(userId, username)` in the session attributes. An open socket therefore stays authenticated after logout or token expiry, until it closes.
- Neither backend keeps a list of revoked tokens. The JWT is **stateless**, so logout only deletes the cookie.

## 3.7 How permissions are validated

| Question | Who answers | How |
| --- | --- | --- |
| "Is this a logged-in user?" (REST) | NestJS | `JwtAuthGuard` on the route or controller |
| "Is this a logged-in user?" (WebSocket) | Spring | `JwtHandshakeInterceptor` answers `401` before the upgrade |
| "Is this user an active member / admin / owner?" | NestJS | Database queries in each service, often inside a transaction with row locks |
| "Can this socket join workspace W?" | Spring, **asking NestJS** | `WorkspaceAccessClient.checkAccess` → `ALLOWED`, `DENIED` or `UNAVAILABLE` |
| "Should this socket still receive events for W?" | Spring, **asking NestJS** | `broadcastToWorkspace` checks access **again, for every recipient, for every event**; a `DENIED` recipient is removed from the room |
| "Is this caller another CollabLab service?" | Both | Shared-secret header, compared in constant time (`timingSafeEqual` / `MessageDigest.isEqual`) |

Spring keeps **no copy** of membership data. It asks NestJS every time, so membership changes take effect immediately, at the cost of extra HTTP calls (see [chapter 11](11-architecture-review.md)).

## 3.8 How HTTP and WebSocket work together

CollabLab follows one simple rule:

> **REST is the source of truth. WebSocket says "something happened".**

| Pattern | Used for | Example |
| --- | --- | --- |
| **Command over REST, event over WS** | Tasks, invitations, friends, membership | `PATCH /tasks/:id` → NestJS commits → Spring broadcasts `task.updated` |
| **Command over WS, saved through REST** | Chat and direct messages | Browser sends `workspace.message.send` → Spring → NestJS saves → Spring broadcasts the saved message |
| **Signal, then re-read** | Notifications | `notification.changed {type}` carries no data; the Header and Notifications page then call `GET /invitations/me` and `GET /friends/requests` |
| **Re-read after reconnect** | Everything that is live | The `realtime-connected` and `realtime-reconnected` browser events trigger REST reloads; chat reloads its history after each successful join |
| **Polling fallback** | Friends page | [`useFriends.js`](../../src/frontend/src/components/hooks/useFriends.js) reloads every 30 s while the tab is visible |

Live messages may arrive **twice** (from history and from the socket) or **out of order**. The frontend merges them **by message id** and sorts them by `(createdAt, id)` ([`useWorkspaceChat.js`](../../src/frontend/src/components/hooks/useWorkspaceChat.js), [`useDirectChat.js`](../../src/frontend/src/components/hooks/useDirectChat.js)).

## 3.9 Implemented vs. proposed integrations

| Integration | Status |
| --- | --- |
| JWT shared between NestJS and Spring | ✅ Implemented |
| Spring → NestJS membership check (join and broadcast) | ✅ Implemented |
| Spring → NestJS save chat / direct messages | ✅ Implemented |
| NestJS → Spring task events | ✅ Backend implemented · ❌ **frontend does not subscribe** (`Tasks.jsx` reloads only on page load) |
| NestJS → Spring revocations (leave, remove, delete) | ✅ Implemented (`workspace.deleted` is handled only by the chat socket) |
| NestJS → Spring user notifications (invitation, friend request) | ✅ Implemented and consumed (Header, Dashboard, Notifications) |
| Friend accept / decline / remove → live update for the other user | ❌ Not implemented (the other user sees it on the next 30 s poll) |
| Friends' online status (Spring presence ↔ NestJS friendships) | ❌ Not implemented — proposed design in [chapter 11](11-architecture-review.md#115-future-architectural-possibilities) |
| Spring `GET /realtime/presence/connected-members` | ✅ Implemented · ❌ not used by the frontend (the dashboard card is commented out) |
| Uptime Kuma status page | ⚠️ Container runs, no monitors configured |

## 3.10 What happens when one part is unavailable

| Part down | What users see | Why |
| --- | --- | --- |
| **Spring Boot** | REST features keep working. Chat cannot send ("reconnecting"). Presence and live counters stop. The browser retries the socket every 3 s. **Each task, workspace, invitation or friend change waits up to ~11 s** before it answers. | `RealtimeService` makes 3 attempts with a 3 s timeout and 1 s pauses. The change is already committed, and the error is only logged. |
| **NestJS** | Every page fails to load data. `ProtectedRoute` shows "Cannot reach the server". Over the socket: joins fail with `workspace_access_check_unavailable`, chat sends fail with `message_save_failed`, and **no live event is delivered** (not even presence). | Spring cannot check membership, so it skips every recipient whose check returns `UNAVAILABLE`. |
| **PostgreSQL** | REST calls fail with `500`. Health probes for `database_access` fail, and the `ServiceUnavailable` and `PostgresUnavailable` alerts fire after 2 minutes. | Only NestJS uses the database. |
| **Nginx (frontend)** | Nothing is reachable. | It is the only public entry point. |
| **Spring restarts** | Everyone appears offline briefly, then the sockets reconnect and rejoin. | Presence is **in memory**, so it is lost on restart and rebuilt as clients reconnect. |
| **A revocation call fails** (Spring down during leave/remove) | The removed user may keep receiving room events until the next broadcast. | The next broadcast re-checks access per recipient, sees `DENIED`, and removes them from the room. Nothing re-checks access while no events are sent. |

## 3.11 Architectural style in one paragraph

CollabLab is a **small distributed system** with two backends: a **modular monolith** in NestJS for the business domain, and a **stateful real-time gateway** in Spring Boot. Both sit behind a **reverse proxy** that also serves a **single-page application**.

- The backends communicate **synchronously** over internal REST calls with a shared secret. There is no message broker.
- Real-time behaviour is **event notification**: the event says something changed, and REST stays the source of truth.
- There is a single database, owned by one service, so there are no distributed transactions.
- The design is simple to run on one machine. The trade-off: Spring cannot run more than one instance (its state is in memory), and live features depend on both backends being up.
