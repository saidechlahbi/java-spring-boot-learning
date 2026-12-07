# 8. Communication architecture

> **Previous:** [7. Database design](07-database-design.md) · **Next:** [9. Feature workflows](09-feature-workflows.md)

This chapter explains **how bytes move**: through which proxy, with which protocol, carrying which credentials, and what happens when they fail.

## 8.1 All communication channels

| # | From → To | Protocol | Port | Credentials | Format |
| --- | --- | --- | --- | --- | --- |
| 1 | Browser → Nginx | HTTPS (TLS 1.2/1.3) | 8443 on host → 443 | `access_token` cookie | HTML/JS/CSS, JSON |
| 2 | Browser → Nginx | WSS (WebSocket over TLS) | 8443 → 443 | cookie, **at handshake only** | JSON text frames |
| 3 | Nginx → NestJS | HTTP/1.1 | 3000 | cookie forwarded | JSON, multipart (avatar), static files |
| 4 | Nginx → Spring | HTTP/1.1 + `Upgrade: websocket` | 8080 | cookie forwarded | JSON frames |
| 5 | NestJS → Spring | HTTP/1.1 (`fetch`) | 8080 | `X-Realtime-Internal-Secret` | JSON |
| 6 | Spring → NestJS | HTTP/1.1 (`RestClient`) | 3000 | `X-Realtime-Internal-Secret` | JSON |
| 7 | NestJS → PostgreSQL | PostgreSQL wire protocol | 5432 | `DATABASE_URL` user/password | SQL |
| 8 | Monitoring → services | HTTP (probes, scrapes) | various | none (private network), `collablab_monitor` for PostgreSQL | Prometheus text format |

Channels 3–8 travel only on the **private Docker network** (Compose's default network, where services find each other by name, e.g. `backend-nestjs`).

## 8.2 Nginx — the single entry point

[`src/frontend/nginx.conf`](../../src/frontend/nginx.conf) defines two servers:

| Listener | Path | Action |
| --- | --- | --- |
| `:80` (host `127.0.0.1:8081`) | `= /healthz` | `200` if `index.html` exists (used by Docker and Prometheus) |
| `:80` | everything else | `308` redirect to `https://localhost:8443…` |
| `:443` (host `127.0.0.1:8443`) | host is `127.0.0.1` | `308` redirect to `https://localhost:8443…`, so the cookie always belongs to one host name |
| `:443` | `/api/…` | strips `/api` (`rewrite ^/api/(.*)$ /$1`) → `http://backend-nestjs:3000` |
| `:443` | `/uploads/avatars/…` | → NestJS (path kept) |
| `:443` | `/realtime/presence/…` | → `http://backend-spring:8080` |
| `:443` | `= /ws` | → Spring, `proxy_read_timeout 3600s` |
| `:443` | `/` | static file, else `index.html` (so React Router can handle deep links) |

Shared settings:
- `client_max_body_size 3m`.
- `resolver 127.0.0.11 valid=5s` (Docker's DNS). Backend addresses are looked up again after a container is rebuilt.
- Every proxied request gets `Host`, `X-Forwarded-*`, `Upgrade` and `Connection` headers. `Connection` is set to `upgrade` only when the browser asked for a WebSocket, via the `map $http_upgrade`.

## 8.3 REST request and response conventions

- **URL:** the browser calls `/api/<route>`. NestJS sees `/<route>`. The [API reference](../reference/api-reference.md) always shows the NestJS route.
- **Body:** JSON. Unknown properties are **rejected** with `400` (`forbidNonWhitelisted`).
- **IDs** in the path are parsed by `ParseIntPipe`, and many routes also check the range `1..2147483647`.
- **Success:** the result is wrapped in an object. The wrapper key changes from route to route: `{workspace}`, `{workspaces}`, `{tasks}`, `{task}`, `{updatedTask}`, `{modifiedWorkspace}`, `{updaterole}`, `{friendShip}`, `{accepted}`, `{declined}`, `{cancelRequest}`, `{updateUser}`, `{message: "..."}`. `GET /auth/me` and the internal message routes return the object **without** a wrapper.
- **Status codes:** `200` for GET/PATCH/DELETE; **`201` for every POST** except `/auth/login` and `/workspaces/:id/leave` (both `200`), including actions such as `/invitations/:id/accept` and `/auth/logout`.

**Error body** (produced by NestJS's default exception filter):

```json
{ "statusCode": 409, "message": "User already has a pending invitation", "error": "Conflict" }
```

For DTO validation errors, `message` is an **array** of strings. The frontend joins them with `", "`.

| Code | Meaning in CollabLab |
| --- | --- |
| 400 | Invalid body, id or file; expired invitation; due date in the past |
| 401 | No or invalid cookie; wrong password; wrong internal secret |
| 403 | Logged in but not allowed (not admin, not owner, not creator…) |
| 404 | Not found, **or not a member** (`GET /workspaces/:id` hides workspaces you are not in) |
| 409 | Duplicate, or the state changed meanwhile (already pending, no longer pending, already a member) |
| 500 | Unexpected error (for example, database down) |

## 8.4 Authentication and authorization flow

```mermaid
---
title: Authentication flow across both backends
---
%% id: auth-flow
sequenceDiagram
    autonumber
    actor U as User
    box rgb(220,235,247) Browser
    participant B as React app
    end
    box rgb(236,235,245) Edge
    participant N as Nginx
    end
    box rgb(253,231,228) NestJS
    participant A as AuthController / Service
    participant G as JwtAuthGuard
    end
    box rgb(220,242,228) Spring
    participant I as JwtHandshakeInterceptor
    end
    participant DB as PostgreSQL

    U->>B: types username/email + password
    B->>N: POST /api/auth/login {identifier, password}
    N->>A: POST /auth/login
    A->>DB: SELECT user WHERE email = ? OR username = ?
    A->>A: bcrypt.compare(password, password_hash)
    A-->>B: 200 · Set-Cookie access_token = JWT(sub, username, exp +1 day), HttpOnly, SameSite=Lax
    Note over B: JavaScript cannot read the cookie.<br/>The browser attaches it automatically.

    B->>N: GET /api/workspaces (Cookie)
    N->>G: GET /workspaces
    G->>G: verify HS256 signature + exp with JWT_SECRET
    G-->>B: 200 data (or 401 → ProtectedRoute redirects to /login)

    B->>N: GET /ws, Upgrade: websocket (Cookie)
    N->>I: same request
    I->>I: read access_token, verify with the same JWT_SECRET,<br/>require sub > 0, username, exp
    alt valid
        I-->>B: 101 Switching Protocols
        Note over I: session attribute authenticatedUser = {userId, username}<br/>no more JWT checks on this socket
    else invalid / missing
        I-->>B: 401 (browser fires onerror + onclose)
    end

    B->>N: POST /api/auth/logout
    N->>A: POST /auth/logout
    A-->>B: 201 · cookie cleared (the JWT itself stays valid until exp)
```

**Authorization** (what a known user may do) is not decided by the token. The token only proves *who* the user is. Every NestJS service then loads the user's membership or role from the database. Spring asks NestJS (see [3.7](03-high-level-architecture.md#37-how-permissions-are-validated)).

## 8.5 WebSocket communication

```mermaid
---
title: WebSocket communication — frames in both directions
---
%% id: websocket-communication
sequenceDiagram
    autonumber
    participant A as Alice's browser
    participant S as Spring handler
    participant N as NestJS
    participant B as Bob's browser (same room)

    A->>S: {"event":"workspace.join","workspaceId":2}
    S->>N: GET /internal/realtime/workspaces/2/users/alice/access
    N-->>S: 200 {"authorized":true}
    S-->>A: workspace.presence.snapshot {users:[Bob, Alice]}
    S->>N: access check for each room member (Bob, Alice)
    S-->>B: user.online {userId: Alice}
    S-->>A: user.online {userId: Alice}

    A->>S: {"event":"workspace.message.send","workspaceId":2,"data":{"text":"Hi"}}
    S->>N: POST /internal/realtime/workspaces/2/messages {senderUserId, text}
    N-->>S: 201 {id: 91, createdAt, …}
    S->>N: access check for each room member
    S-->>A: workspace.message.created {message: {id: 91, …}}
    S-->>B: workspace.message.created {message: {id: 91, …}}

    Note over N,S: Later, Bob changes a task over REST
    N->>S: POST /internal/realtime/events {event:"task.updated", workspaceId:2, data:{task}}
    S-->>A: task.updated
    S-->>B: task.updated

    A->>S: {"event":"workspace.leave","workspaceId":2}
    S-->>B: user.offline {userId: Alice}
```

**Frame format.**
- Every frame is one JSON object with an `event` field.
- Workspace frames also carry `workspaceId`, and most carry `data`.
- Errors are flat: `{"event":"error","code":"…","message":"…"}`.
- Every event and its payload are listed in the [WebSocket reference](../reference/websocket-reference.md).

**There is no heartbeat** (no ping/pong frames from the application). Nginx closes a `/ws` connection after **1 hour** with no data from Spring. The browser then reconnects automatically: the global socket after 3 s, the chat socket with backoff.

**Delivery guarantees.** Delivery is **at most once**. If a recipient is offline, has not joined the room, or its access check returns `UNAVAILABLE`, the event is lost for that recipient. This is why the frontend **re-reads REST data** after every (re)connection and merges by id.

## 8.6 Service-to-service communication

The seven internal calls are listed in [3.5](03-high-level-architecture.md#35-how-the-backends-talk-to-each-other). The diagram below shows the most complex one: NestJS publishing a task event.

```mermaid
---
title: NestJS publishes an event — Spring re-checks every recipient
---
%% id: event-publication
sequenceDiagram
    autonumber
    participant TS as TasksService (NestJS)
    participant IC as InternalRealtimeController
    participant H as EchoWebSocketHandler
    participant AC as WorkspaceAccessClient
    participant NI as NestJS /internal/.../access
    participant R as Room sessions
    TS->>IC: POST /internal/realtime/events + secret
    IC->>IC: secret OK? event in task.created/updated/deleted? data is an object?
    IC->>H: broadcastWorkspaceEvent(event)
    loop each session in room W
        H->>AC: checkAccess(W, user)
        AC->>NI: GET … (2 s connect, 3 s read)
        NI-->>AC: 200 authorized / 403 / error
        alt ALLOWED
            H->>R: send JSON (under lock, if still subscribed and fence unchanged)
        else DENIED
            H->>R: workspace.access_revoked to that user, remove from room
        else UNAVAILABLE
            H->>H: skip this recipient
        end
    end
    IC-->>TS: 200 {event, workspaceId, accepted: true}
```

**Security of internal calls.**
- The secret is compared in constant time on both sides, so response timing cannot reveal it.
- NestJS rejects a missing secret with `401`. Spring answers `401 {error: "unauthorized"}`.
- Spring's internal routes are not proxied by Nginx. NestJS's internal routes **are** reachable as `/api/internal/...`, where only the secret protects them.

## 8.7 Error handling across layers

| Layer | How errors are produced | How they are handled |
| --- | --- | --- |
| NestJS validation | `ValidationPipe`, `ParseIntPipe`, `ParseFilePipe` | `400` with `message` array |
| NestJS business rules | `throw new ForbiddenException(...)` etc. | Built-in exception filter → JSON |
| Prisma | `P2002` (unique), `P2025` (no row matched) | Converted to `409` by services; others become `500` |
| NestJS → Spring | `RealtimeService` throws after retries | Caught and logged with `console.error`; the user request still succeeds |
| Spring frame errors | `sendError(session, code, message)` | `error` frame to that session only |
| Spring → NestJS | `RestClientException` | `message_save_failed` / `direct_message_save_failed` / access `UNAVAILABLE` |
| Spring send failures | `IOException` in `sendJson` | Ignored; other recipients are unaffected |
| Frontend REST | `!response.ok` | `ErrorMessage` component with the server's `message`, or a generic text |
| Frontend 401 | `ProtectedRoute` / `useCurrentUser` | Redirect to `/login` |
| Frontend 403/404 in a workspace | `WorkspaceLayout` | Redirect to `/workspaces` with "You no longer have access…" |
| Frontend chat errors | `useWorkspaceConnection`, `useDirectChat` | Reconnect, or stop with a clear message; failed sends keep the draft |

## 8.8 Timeouts and retries

| Where | Timeout | Retry |
| --- | --- | --- |
| NestJS → Spring | 3 s per attempt | 3 attempts, 1 s apart; no retry on `4xx` |
| Spring → NestJS | connect 2 s, read 3 s | none |
| Nginx → NestJS / Spring (HTTP) | Nginx default (60 s) | none |
| Nginx → Spring (`/ws`) | 3600 s of silence | — |
| Global socket reconnect | — | every 3 s, forever |
| Chat socket reconnect | join must answer in 10 s | backoff 1, 2, 4, 8, 15 s |
| Chat and DM send confirmation | 15 s | none; the user is told "Delivery was not confirmed" |
| Friends list polling | — | every 30 s while the tab is visible |
| Docker healthchecks | 5 s | 3–5 retries |
| Prometheus probes | 5 s (Blackbox module) | every 30 s |
