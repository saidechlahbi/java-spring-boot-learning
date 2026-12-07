# 11. Architecture review

> **Previous:** [10. Deployment and operations](10-deployment-and-operations.md) · **Back to:** [documentation home](../README.md)

This is an **independent review** of the code at commit `2cd9e89`.
- Sections 11.1–11.3 describe what **exists**.
- Section 11.4 describes what **could** be built. Everything there is a **proposal** and is labelled as such.

Severity levels:
- **Critical:** a security weakness, or a requirement that is not met.
- **Important:** a real risk to correctness, performance or maintainability.
- **Minor:** cleanliness and consistency.

## 11.1 Good architectural decisions

| # | Decision | Why it is good | Evidence |
| --- | --- | --- | --- |
| G1 | **One owner for the data.** Only NestJS touches PostgreSQL; Spring asks NestJS. | No duplicated business rules, no distributed transactions, a single place to enforce permissions. | [`project-structure.md`](project-structure.md), Spring has no database driver in [`pom.xml`](../../src/backend/spring-realtime/pom.xml) |
| G2 | **JWT in an `HttpOnly` cookie**, verified by both backends with one shared secret. | JavaScript (and therefore an XSS bug) cannot read the token; one login works for REST and WebSocket. | [`auth.controller.ts`](../../src/backend/nestJS/src/auth/auth.controller.ts), [`JwtHandshakeInterceptor.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/security/JwtHandshakeInterceptor.java) |
| G3 | **The database enforces the important invariants**: composite foreign keys (an assignee or chat author must be a member of *that* workspace), the ordered friendship pair with `CHECK`s, deferred keys for clean cascades. | Bugs in application code cannot create inconsistent data. | [chapter 7](07-database-design.md), [`tests/*.sql`](../../tests) |
| G4 | **Concurrency is handled explicitly**: row locks, conditional updates (`P2025 → 409`), the Spring access fence. | Races between leave, remove, delete, invite and edit are closed, and concurrency tests prove it. | [`tasks.service.ts`](../../src/backend/nestJS/src/tasks/tasks.service.ts), [`WorkspaceAccessFence.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/workspace/WorkspaceAccessFence.java), `*-concurrency.e2e-spec.ts` |
| G5 | **Events are sent after commit, and REST stays the source of truth.** The frontend re-reads on reconnect and merges by id. Chat confirms delivery. | Lost or duplicated events never corrupt what the user sees. | [3.8](03-high-level-architecture.md#38-how-http-and-websocket-work-together) |
| G6 | **Defence in depth on input**: DTO whitelist + `forbidNonWhitelisted`, ID range checks, avatar magic-byte check, membership re-checked by NestJS when saving messages and by Spring when broadcasting. | A missing check in one layer is caught by another. | [`main.ts`](../../src/backend/nestJS/src/main.ts), [`profiles.service.ts`](../../src/backend/nestJS/src/profiles/profiles.service.ts) |
| G7 | **Operations are treated seriously**: healthchecks, Prometheus with **tested** alert rules, verified and atomic backups with metrics, CI that restores a backup, non-root containers, ports bound to `127.0.0.1`. | Failures are visible, and data can be recovered. | [chapter 10](10-deployment-and-operations.md) |
| G8 | **A single origin through Nginx.** | No CORS in production, one cookie for everything, WebSocket and REST behind the same TLS certificate. | [`nginx.conf`](../../src/frontend/nginx.conf) |

## 11.2 Critical issues

| # | Finding | Evidence | Impact | Suggested fix |
| --- | --- | --- | --- | --- |
| C1 | **Backends and tools are published over plain HTTP**: NestJS `:3000`, Spring `:8080`, PostgreSQL `:5433`, Prometheus `:9090`, Grafana `:3001`, Uptime Kuma `:3002`. | `ports:` in [`docker-compose.yml`](../../src/docker-compose.yml) | Bypasses TLS and Nginx. The subject expects HTTPS for every backend connection. Exposure is limited to `127.0.0.1`. | Remove the backend and database `ports:`, or move them to an optional `docker-compose.debug.yml`. Serve Grafana through Nginx under `/grafana/` (`GF_SERVER_SERVE_FROM_SUB_PATH`). |
| C2 | **The session cookie is sent without the `Secure` flag.** | `secure: false` in [`auth.controller.ts`](../../src/backend/nestJS/src/auth/auth.controller.ts); [`auth-security.spec.ts`](../../src/backend/nestJS/test/auth-security.spec.ts) asserts it | The browser would also send the token over plain HTTP. | Use `secure: true` (keep a test-only switch), and clear the cookie with the same options. |
| C3 | **NestJS internal routes can be reached from the browser** at `/api/internal/...`. | `location /api/` forwards everything in [`nginx.conf`](../../src/frontend/nginx.conf) | Only the shared secret protects them. `POST /internal/realtime/direct-messages` trusts `senderUserId`, so anyone with the secret can **write messages as any user**. | Add `location /api/internal/ { return 404; }` in Nginx. Spring's own internal routes are already unreachable. |

## 11.3 Important improvements

### Real-time and integration

| # | Finding | Evidence | Impact | Suggestion |
| --- | --- | --- | --- | --- |
| I1 | **One NestJS HTTP call per recipient per event.** `broadcastToWorkspace` calls `checkAccess` for every session in the room, for every presence, chat or task event. | [`EchoWebSocketHandler.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/EchoWebSocketHandler.java) | A room of 20 sessions turns each chat message into 20 HTTP calls plus 20 queries. Latency and NestJS load grow with room size. | See F2: cache membership in Spring and invalidate it with the revocation calls that already exist. |
| I2 | **Real-time publication blocks user requests.** NestJS waits for Spring (3 attempts × 3 s + 2 × 1 s) before answering. | [`realtime.service.ts`](../../src/backend/nestJS/src/realtime/realtime.service.ts) | When Spring is down, every task, workspace, invitation or friend action takes up to ~11 s. | Do not `await` the publication (fire-and-forget after the response), or use an outbox (F3). |
| I3 | **Task events are broadcast but not used.** | No `task.` subscriber in [`Tasks.jsx`](../../src/frontend/src/pages/Tasks.jsx) | The board is not collaborative in real time; work and network traffic are wasted. | Subscribe in `Tasks.jsx` and reload or patch the list when `workspaceId` matches. |
| I4 | **Friend events are incomplete**: only *new request* is pushed; accept, decline, cancel and remove are not, and friends' online status is not available. | [`friends.service.ts`](../../src/backend/nestJS/src/friends/friends.service.ts) | Lists are up to 30 s stale (polling); the "online friends" feature is missing. | See F1. |
| I5 | **Two WebSocket clients in the frontend.** The chat page opens a second socket with its own join, backoff and timeouts, while the global socket has already joined the same room. | [`useWorkspaceConnection.js`](../../src/frontend/src/components/hooks/useWorkspaceConnection.js) vs [`WebSocketProvider.jsx`](../../src/frontend/src/components/context/WebSocketProvider.jsx) | Duplicated logic, two reconnect strategies, two sessions per user in a room. | Reuse the global socket for chat (its delivery-confirmation logic can stay), or document why two are needed. |
| I6 | **The global socket reconnects forever**, every 3 s, even when the cookie has expired. | `onclose` in `WebSocketProvider.jsx` | Endless failed handshakes and console errors after the session expires. | Exponential backoff; after a close, check the session and go to `/login` if it is gone. |
| I7 | **Single, in-memory Spring instance.** | `PresenceRegistry`, `WorkspaceRoomRegistry` | Spring cannot scale horizontally, and a restart makes everyone briefly offline. Acceptable today, but it limits growth. | See F4. |
| I19 | **`workspace.deleted` only reaches the chat page.** `WorkspaceLayout` redirects on `workspace.access_revoked` but ignores `workspace.deleted`. | [`WorkspaceLayout.jsx`](../../src/frontend/src/components/WorkspaceLayout.jsx) | A member on the Tasks or Members page of a deleted workspace stays there until a request fails with `404`. | Handle both events in `WorkspaceLayout`. |

### Security and data

| # | Finding | Evidence | Impact | Suggestion |
| --- | --- | --- | --- | --- |
| I8 | **Logout does not end the session on the server.** The JWT stays valid until it expires (24 h), and open sockets stay authenticated after logout. | [`auth.controller.ts`](../../src/backend/nestJS/src/auth/auth.controller.ts), handshake-only check in Spring | A stolen token cannot be revoked. | A short-lived access token + a refresh token stored in the database (F8); close sockets on logout. |
| I9 | **No rate limiting** on login and registration. | No throttler in NestJS or Nginx | Password guessing is not slowed down. | `@nestjs/throttler`, or `limit_req` in Nginx for `/api/auth/`. |
| I10 | **Validation is inconsistent.** Registration accepts any non-empty name (profile editing requires 3–20 characters); task titles accept spaces only and have no maximum; invitation usernames are not lowercased. | [`register.dto.ts`](../../src/backend/nestJS/src/auth/dto/register.dto.ts), [`updateprofile.dto.ts`](../../src/backend/nestJS/src/profiles/dto/updateprofile.dto.ts), [`create-task.dto.ts`](../../src/backend/nestJS/src/tasks/dto/create-task.dto.ts), [`create-invitation.dto.ts`](../../src/backend/nestJS/src/invitations/dto/create-invitation.dto.ts) | Users can register names they later cannot keep when editing; blank tasks are possible; `Bob` does not find `bob`. | Shared patterns for names and usernames; `@Transform(trim)` + `@MaxLength` on task fields; lowercase the invitation username. |
| I11 | **Direct messages to anyone.** No friendship, shared-workspace or blocking check. | [`messages.service.ts`](../../src/backend/nestJS/src/messages/messages.service.ts) | Possible spam or harassment channel. | Decide the product rule (friends only? block list?) and enforce it in `createDirectMessage`. |
| I12 | **Accounts cannot be deleted**, and personal data cannot be exported. | No endpoint; `RESTRICT` foreign keys ([7.4](07-database-design.md#74-delete-behaviour)) | Conflicts with the privacy policy expectations (GDPR-style rights). | Define an anonymisation strategy (keep messages, anonymise the author) and add `DELETE /profiles/me`. |
| I13 | **No pagination.** Chat, DM, task and friend lists return every row. | `findMany` without `take` in the services | Large histories become slow to load and to render. | Cursor pagination on `(createdAt, id)`; the indexes already exist ([7.5](07-database-design.md#75-indexes)). |

### Frontend, operations and documentation

| # | Finding | Evidence | Impact | Suggestion |
| --- | --- | --- | --- | --- |
| I14 | **Repeated and N+1 requests.** `/auth/me` runs in several places per page; `/profiles/me` in Header, Sidebar and Messages; the Dashboard fetches tasks once per workspace; chat fetches each unknown author separately. | [6.6](06-frontend-architecture.md#66-authentication-in-the-frontend), [9.13](09-feature-workflows.md#913-dashboard) | Slower pages and more load. | One `CurrentUserContext`; a `GET /dashboard` (or analytics) endpoint; include author data in `GET …/messages`. |
| I15 | **The layout is not responsive** (fixed 256 px sidebar), and there is no 404 route. | [`Sidebar.jsx`](../../src/frontend/src/components/layout/Sidebar.jsx), [`App.jsx`](../../src/frontend/src/App.jsx) | Unusable on phones; unknown URLs show a blank page. | Drawer sidebar under the `md` breakpoint; `<Route path="*">`. |
| I16 | **Weak observability.** No application metrics, `console.*` and `System.out` logging, no request ids, no Alertmanager. | [10.5](10-deployment-and-operations.md#105-monitoring) | Only "up or down" is known; errors inside a running service are invisible, and alerts notify nobody. | Spring Actuator + Micrometer, `prom-client` in NestJS, structured logs, an Alertmanager or Grafana contact point. |
| I17 | **Configuration is hard-coded.** CORS origins and WebSocket origins are in code; `FRONTEND_URL` is passed to Spring but unused; the API URL is fixed at build time. | [`main.ts`](../../src/backend/nestJS/src/main.ts), [`WebSocketConfig.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/WebSocketConfig.java) | Changing the host name needs code changes in three places. | Read the origins from `FRONTEND_URL` in both backends. |
| I18 | **The contracts are partly out of date.** [`realtime-events.md`](../contracts/realtime-events.md) says there is no `workspace.leave` handler, but it exists. [`rest-api.md`](../contracts/rest-api.md) says chat integration is "in progress" and that invitations do not update an open screen, but both now work. | Contract sections "Client request: `workspace.join`" and "Frontend integration status" | New developers get wrong expectations. | Update those sections; the [WebSocket reference](../reference/websocket-reference.md) reflects the current code. |

## 11.4 Minor improvements

| # | Finding | Suggestion |
| --- | --- | --- |
| M1 | `EchoWebSocketHandler` is no longer an echo handler. | Rename it to `RealtimeWebSocketHandler`. |
| M2 | Mixed column naming (`workspace_id` vs `createdById`). Response wrapper keys differ per route (`updatedTask`, `modifiedWorkspace`, `updaterole`, `friendShip`, `updateUser`…). Action POSTs return `201`. | Choose one convention for new code; use `@HttpCode(200)` on action routes. |
| M3 | Dead code and dependencies: unused `ObserveModule`; `bcrypt` (only `bcryptjs` is used); `@excalidraw/excalidraw`; `Settings.jsx`; `ActivityCard.jsx`; the commented `@Bean` in `WebSocketConfig`; a controller comment listing a non-existent `GET /workspaces/:id/invitations`. | Remove them. |
| M4 | Unused schema parts: `Invitation.token_hash`, `Task.position`, `Message.updatedAt`, `InvitationStatus.CANCELLED`. | Remove them, or implement task ordering and invitation cancellation. |
| M5 | Code comments mix French, Darija and English. | Use English for comments that explain behaviour. |
| M6 | The due-date check uses the fixed time zone `Africa/Casablanca`. | Use the user's time zone, or compare in UTC and document it. |
| M7 | `GET /profiles/:id` does not return `id`; the members list does not return `displayName`. | Return both; the frontend works around them. |
| M8 | Non-members get `404` from `GET /workspaces/:id` but `403` from task and message routes. | Prefer `404` everywhere (it does not reveal that the workspace exists). |
| M9 | `sendJson` in Spring ignores send failures without logging. | Log at debug level, with the session id. |
| M10 | The Calendar does not show tasks. | Show `dueAt` from the workspace tasks. |

## 11.5 Future architectural possibilities

> ⚠️ **Everything in this section is a proposal. None of it is implemented.**

### F1 — Friends' online status (proposal)

This proposal connects Spring's presence to NestJS's friendships **without breaking the ownership rule**:
- NestJS gives Spring friend ids.
- Spring gives NestJS "who is online".
- Nobody shares a database.

```mermaid
---
title: PROPOSED — friend presence (not implemented)
---
%% id: proposal-friend-presence
sequenceDiagram
    autonumber
    participant A as Alice's browser
    participant S as Spring
    participant N as NestJS
    participant B as Bob's browser (friend)
    Note over S,N: Proposed endpoints shown in italics in the text below
    A->>S: WebSocket opens (first session of Alice)
    S->>S: PresenceRegistry.connect → became online
    S->>N: GET /internal/realtime/users/alice/friends (proposed)
    N-->>S: {friendIds: [bob, …]}
    S-->>B: friend.presence {userId: alice, online: true} (proposed event)
    B->>N: GET /api/friends
    N->>S: POST /internal/realtime/presence/online {userIds} (proposed)
    S-->>N: {onlineUserIds}
    N-->>B: friends with online: true/false
```

Proposed pieces:
- Spring: an `isOnline` / `onlineAmong` query on `PresenceRegistry`; an internal endpoint *POST `/internal/realtime/presence/online`*; a `FriendsClient`; a single-thread executor so HTTP calls never run under a lock.
- NestJS: *GET `/internal/realtime/users/:id/friends`* behind `RealtimeInternalGuard`; `online` added to `GET /friends`.
- Frontend: `useFriends` subscribes to `friend.presence`.

### F2 — Membership cache in Spring (proposal)

Keep a `Set<(workspaceId, userId)>` of confirmed memberships. Fill it on a successful `workspace.join`. Clear entries on the revocation calls NestJS **already** sends, and use the existing fence to reject out-of-date entries. Broadcasts then need no HTTP calls. This fixes I1.

### F3 — Transactional outbox for events (proposal)

In the same transaction as the change, NestJS writes a row to a new `OutboxEvent` table. A background worker sends the rows to Spring and retries with backoff. User requests no longer wait for Spring (fixes I2), and no event is lost while Spring is down.

### F4 — Horizontal scaling of the real-time layer (proposal)

Move presence and room membership to Redis, and fan events out with Redis Pub/Sub, so several Spring instances can run behind Nginx (with sticky or any routing).

### F5 — Contracts generated from code (proposal)

Generate an OpenAPI document from the NestJS controllers and DTOs (`@nestjs/swagger`). Describe WebSocket events with JSON Schema, and test both backends against it. This prevents the drift described in I18.

### F6 — Server-side analytics (proposal)

Add a `Task.completedAt` column and a `GET /analytics/me?days=…` endpoint with aggregated SQL. It would replace the client-side Dashboard loop (I14) and allow real charts.

### F7 — One multiplexed socket (proposal)

Let one Spring session subscribe to several rooms (`Set<workspaceId>` instead of a single attribute). The frontend would then keep exactly one socket and route events by `workspaceId`. This fixes I5.

### F8 — Revocable sessions (proposal)

Use a 15-minute access JWT plus a refresh token stored in a `Session` table. Logout deletes the session, and Spring closes sockets on a `session.revoked` internal call. This fixes I8.
