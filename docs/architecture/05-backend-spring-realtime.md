# 5. Spring Boot backend — the real-time gateway

> **Previous:** [4. NestJS backend](04-backend-nestjs.md) · **Next:** [6. Frontend](06-frontend-architecture.md)
> **Code:** [`src/backend/spring-realtime/`](../../src/backend/spring-realtime) · **Event payloads:** [WebSocket reference](../reference/websocket-reference.md)

## 5.1 Responsibility

Spring Boot keeps the **live connections** with browsers. It:
- accepts WebSocket connections at `/ws`, **only** with a valid login cookie;
- knows who is online, globally and per workspace room;
- delivers live events: presence, chat messages, direct messages, task changes, notification signals, access revocations;
- receives chat messages from browsers and asks **NestJS to save them** before delivering them.

It **does not** store anything permanent and **never** connects to PostgreSQL. A restart loses all its state, and clients rebuild it by reconnecting.

| Fact | Value |
| --- | --- |
| Framework | Spring Boot 4.1.1 (`spring-boot-starter-webmvc`, `spring-boot-starter-websocket`) |
| Language | Java 25 |
| WebSocket style | **Raw WebSocket** with JSON text frames: no STOMP, no SockJS, no Socket.IO |
| JSON | Jackson 3 (`tools.jackson` packages: `JsonMapper`, `JsonNode`) |
| JWT | `com.auth0:java-jwt` 4.6.2, HMAC-SHA256 |
| HTTP client | Spring `RestClient` with `SimpleClientHttpRequestFactory` (connect 2 s, read 3 s) |
| Port | `8080` (`SERVER_PORT`) |
| Tests | JUnit 5 + Mockito: 7 test classes, run during the Docker build (`./mvnw verify`) |

## 5.2 Package structure

| Package | Classes | Purpose |
| --- | --- | --- |
| `com.collablab.realtime` | `SpringRealtimeApplication` | Entry point (`@SpringBootApplication`) |
| `websocket` | `WebSocketConfig`, `EchoWebSocketHandler`, `WebSocketClientEventRequest`, `WebSocketErrorEvent` | Registers `/ws`, routes every frame, broadcasting |
| `security` | `JwtHandshakeInterceptor`, `JwtTokenValidator`, `AuthenticatedUser` | Checks the cookie JWT before the upgrade |
| `presence` | `PresenceRegistry`, `UserPresence` | Global online state: user → session ids |
| `presence.workspace` | `WorkspaceRoomRegistry`, `WorkspacePresenceEvent`, `WorkspacePresenceSnapshot(Event)` | Rooms: workspace → user → session ids |
| `presence.http` | `PresenceController`, `ConnectedMembersResponse` | `GET /realtime/presence/connected-members` |
| `workspace` | `WorkspaceAccessClient`, `WorkspaceAccessStatus`, `WorkspaceAccessFence`, `WorkspaceMessageClient`, revocation and message records | Membership checks and workspace chat |
| `workspace.integration` | `WorkspaceMessageCreateRequest` | Body sent to NestJS to save a message |
| `directmessage` (+ `.integration`) | `DirectMessageClient`, `DirectMessageSendRequest`, `DirectMessageCreatedEvent`, … | Direct messages |
| `notification` (+ `.integration`) | `NotificationChangedEvent`, `NotificationChangedRequest` | `notification.changed` |
| `internal` | `InternalRealtimeController`, `RealtimeInternalSecretValidator`, `RealtimeEventRequest`, `RealtimeEventType`, response records | API that NestJS calls |
| `health` | `HealthController` | `GET /health` |

Almost every data class is a Java **`record`**: an immutable class whose constructor, getters, `equals` and `hashCode` are generated. Jackson turns records into JSON and back using their field names, so the record **is** the wire format.

## 5.3 Class diagram

```mermaid
---
title: Spring real-time — main classes
---
%% id: spring-classes
classDiagram
    direction LR
    class WebSocketConfig {
      registerWebSocketHandlers()
      /ws + allowed origins
    }
    class JwtHandshakeInterceptor {
      beforeHandshake() bool
      -readAccessToken(cookieHeader)
    }
    class JwtTokenValidator {
      validate(token) AuthenticatedUser
    }
    class EchoWebSocketHandler {
      -Map~String,WebSocketSession~ sessionsById
      -Object workspacePresenceLock
      handleTextMessage(session, message)
      afterConnectionEstablished(session)
      afterConnectionClosed(session, status)
      broadcastWorkspaceEvent(event)
      revokeWorkspaceMember(w, u)
      revokeWorkspace(w)
      sendNotificationChangedToUser(u, type)
      -broadcastToWorkspace(w, event)
      -sendJson(session, event)
    }
    class PresenceRegistry {
      -Map~Long,Set~String~~ sessionsByUser
      connect(u, s) bool
      disconnect(u, s) bool
      sessionIdsForUser(u)
      uniqueOnlineUserCount()
    }
    class WorkspaceRoomRegistry {
      join(w, user, s) bool
      leave(w, u, s) bool
      sessionIdsInWorkspace(w)
      onlineUsersInWorkspace(w)
      revokeUser(w, u)
      revokeWorkspace(w)
    }
    class WorkspaceAccessFence {
      currentVersion(w) long
      invalidate(w)
      isCurrent(w, version) bool
    }
    class WorkspaceAccessClient {
      checkAccess(w, u) WorkspaceAccessStatus
    }
    class WorkspaceMessageClient {
      createWorkspaceMessage(w, request) JsonNode
    }
    class DirectMessageClient {
      createDirectMessage(request) JsonNode
    }
    class InternalRealtimeController {
      POST workspaces/w/users/u/revoke
      POST workspaces/w/revoke
      POST events
      POST users/u/notifications
    }
    class RealtimeInternalSecretValidator {
      isValid(secret) bool
    }
    class PresenceController {
      GET /realtime/presence/connected-members
    }
    WebSocketConfig --> JwtHandshakeInterceptor
    WebSocketConfig --> EchoWebSocketHandler
    JwtHandshakeInterceptor --> JwtTokenValidator
    EchoWebSocketHandler --> PresenceRegistry
    EchoWebSocketHandler --> WorkspaceRoomRegistry
    EchoWebSocketHandler --> WorkspaceAccessFence
    EchoWebSocketHandler --> WorkspaceAccessClient
    EchoWebSocketHandler --> WorkspaceMessageClient
    EchoWebSocketHandler --> DirectMessageClient
    InternalRealtimeController --> EchoWebSocketHandler
    InternalRealtimeController --> RealtimeInternalSecretValidator
    PresenceController --> JwtTokenValidator
    PresenceController --> PresenceRegistry
```

Every class here is a Spring **bean** (`@Component`, `@RestController` or `@Configuration`). Spring builds each one once and passes it to the constructors that need it. The commented-out `@Bean` method in `WebSocketConfig` is an older way of doing the same thing.

> **About the name.** `EchoWebSocketHandler` comes from the first prototype, which echoed messages back. It no longer echoes anything; it is the main real-time handler.

## 5.4 The connection lifecycle

```mermaid
---
title: Lifecycle of one WebSocket session in Spring
---
%% id: spring-session-states
stateDiagram-v2
    [*] --> Handshake: GET /ws with Upgrade header
    Handshake --> Rejected: no cookie / bad JWT → HTTP 401
    Rejected --> [*]
    Handshake --> Connected: JWT valid → attributes.authenticatedUser
    note right of Connected
        afterConnectionEstablished:
        sessionsById.put
        PresenceRegistry.connect
    end note
    Connected --> Joined: workspace.join W<br/>(NestJS says ALLOWED,<br/>fence version unchanged)
    Joined --> Joined: workspace.join X<br/>(leaves W, joins X)
    Joined --> Connected: workspace.leave W
    Joined --> Connected: revoked or workspace deleted<br/>(attribute workspaceId removed)
    Connected --> Closed: socket closes
    Joined --> Closed: socket closes<br/>(leave room → maybe user.offline)
    note right of Closed
        afterConnectionClosed:
        sessionsById.remove
        WorkspaceRoomRegistry.leave
        PresenceRegistry.disconnect
    end note
    Closed --> [*]
```

A session can be in **at most one workspace room** at a time. The current room is stored in the session attribute `workspaceId`. To follow two workspaces at once, a browser needs two sockets.

## 5.5 Routing incoming frames

[`EchoWebSocketHandler.handleTextMessage`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/EchoWebSocketHandler.java) parses each frame as `{event, workspaceId?, data?}` and checks the `event` name:

```mermaid
---
title: How Spring routes a frame from the browser
---
%% id: spring-frame-routing
flowchart TD
    F([text frame]) --> J{valid JSON?}
    J -- no --> E1[error invalid_json]
    J -- yes --> EV{event}
    EV -- missing --> E2[error invalid_event]
    EV -- "workspace.join" --> WJ["validate id → ask NestJS access →<br/>under lock: check fence, leave old room,<br/>join room, send snapshot →<br/>broadcast user.online / user.offline"]
    EV -- "workspace.leave" --> WL["under lock: leave room if it is the current one →<br/>broadcast user.offline"]
    EV -- "workspace.message.send" --> WM["validate text 1..2000 →<br/>under lock: session must be in that room →<br/>NestJS saves → broadcast workspace.message.created"]
    EV -- "direct-message.send" --> DMS["validate recipient and text →<br/>NestJS saves → send direct-message.created<br/>to all sessions of recipient and sender"]
    EV -- other --> E3[error unsupported_event]

    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef err fill:#FDE7E4,stroke:#B42318,color:#4A1410
    class F,J,EV,WJ,WL,WM,DMS springc
    class E1,E2,E3 err
```

Every refused operation gets one `error` frame with a `code` (the list is in the [WebSocket reference](../reference/websocket-reference.md#error-codes)). The socket is **never** closed because of a bad frame.

## 5.6 In-memory state and thread safety

Spring's WebSocket container calls the handler from **many threads at once**, one per active connection, so every shared structure is protected:

| State | Type | Protection | Content |
| --- | --- | --- | --- |
| `sessionsById` | `ConcurrentHashMap<String, WebSocketSession>` | thread-safe map | Every open session, by id |
| `PresenceRegistry.sessionsByUser` | `HashMap<Long, Set<String>>` | every method `synchronized` | user id → their session ids (all rooms) |
| `WorkspaceRoomRegistry` | two `HashMap`s | every method `synchronized` | workspace → user → sessions, and workspace → user → `UserPresence` |
| `WorkspaceAccessFence.versions` | `ConcurrentHashMap<Long, Long>` | atomic `merge` | workspace → access version counter |
| `workspacePresenceLock` | `Object` | `synchronized (workspacePresenceLock)` | Groups several registry changes into one atomic step |
| each `WebSocketSession` | — | `synchronized (recipient)` in `sendJson` | Prevents two threads writing to the same socket at the same time |

**Golden rule (followed throughout the handler):** never hold `workspacePresenceLock` while making an HTTP call to NestJS. HTTP calls can take seconds. Holding the lock during one would freeze every other join, leave and broadcast.

## 5.7 The access fence — protecting against stale joins

The membership check happens **before** the lock is taken, so a revocation can arrive in between. The fence detects this.

```mermaid
---
title: WorkspaceAccessFence rejects a join made stale by a revocation
---
%% id: spring-access-fence
sequenceDiagram
    autonumber
    participant B as Bob's browser
    participant H as Spring handler
    participant F as AccessFence
    participant N as NestJS
    participant A as Admin (via NestJS)
    B->>H: workspace.join 2
    H->>F: currentVersion(2) → 0 (remembered)
    H->>N: GET access (workspace 2, Bob)
    A->>N: DELETE /workspaces/2/members/Bob
    N->>H: POST /internal/.../workspaces/2/users/Bob/revoke
    H->>F: invalidate(2) → version 1
    N-->>H: 200 {authorized: true} (answer computed before the removal)
    H->>F: isCurrent(2, 0)? → false
    H-->>B: error workspace_access_changed "Please try again"
```

Without the fence, Bob could enter the room **after** being removed, because NestJS's "yes" was computed before the removal. With the fence, any revocation in that workspace makes older checks invalid, and the browser simply retries.

## 5.8 Broadcasting to a room

`broadcastToWorkspace(w, event)` is used for presence, chat and task events. For **each** session in the room, it:

1. calls NestJS `checkAccess(w, user)`, outside the lock;
2. if the answer is `UNAVAILABLE`: skips this recipient (the event is lost for them);
3. if the answer is `ALLOWED`: takes the lock, checks that the fence is still current, that the session is still in the room, and that a presence event still matches reality (do not send `user.online` for someone who already left), then sends;
4. if the answer is `DENIED`: takes the lock, removes the user from the room, sends them `workspace.access_revoked`, and broadcasts `user.offline` to the others.

This makes access **self-correcting**: even if a revocation call from NestJS was lost, the next broadcast removes the former member. The cost is **one HTTP call per recipient per event** (see [chapter 11](11-architecture-review.md)).

## 5.9 Internal API for NestJS

Defined in [`InternalRealtimeController`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/internal/InternalRealtimeController.java) under `/internal/realtime`. Every route first checks `X-Realtime-Internal-Secret` (`401 {error:"unauthorized"}` if wrong), then validates its input (`400 {error:"invalid_request"}`).

| Route | Body | Action | Response |
| --- | --- | --- | --- |
| `POST /workspaces/{w}/users/{u}/revoke` | — | Fence `invalidate(w)`, remove the user's sessions from the room, send them `workspace.access_revoked`, broadcast `user.offline` | `{workspaceId, userId, removedSessionCount, userWasOnline}` |
| `POST /workspaces/{w}/revoke` | — | Fence `invalidate(w)`, empty the room, send `workspace.deleted` to everyone who was in it | `{workspaceId, removedSessionCount, affectedUserCount, workspaceWasActive}` |
| `POST /events` | `{event, workspaceId, data}` with `event` ∈ `task.created`, `task.updated`, `task.deleted` (`RealtimeEventType`) and `data` a JSON object | `broadcastToWorkspace` | `{event, workspaceId, accepted: true}` |
| `POST /users/{u}/notifications` | `{type}` with `type` ∈ `friend_request`, `workspace_invitation` | Send `notification.changed` to every session of the user | `200` empty |

These routes are **not** forwarded by Nginx. Inside Docker they are reachable only on the private network (and also on the host at `127.0.0.1:8080`, see [chapter 10](10-deployment-and-operations.md)).

## 5.10 Configuration

| Setting | Source | Used by |
| --- | --- | --- |
| `JWT_SECRET` | Compose `environment` | `JwtTokenValidator` (must equal NestJS's secret) |
| `REALTIME_INTERNAL_SECRET` | Compose `environment` | Secret validator and the three clients |
| `NEST_INTERNAL_URL` | default `http://backend-nestjs:3000` (not set in Compose) | The three clients |
| `SERVER_PORT` | Compose `environment` (`8080`) | Spring Boot |
| Allowed WebSocket origins | **hard-coded** in [`WebSocketConfig`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/WebSocketConfig.java): `http://localhost:5173`, `http://127.0.0.1:5173`, `https://localhost:8443` | Handshake origin check |
| `FRONTEND_URL` | Compose `environment` | **Not read by any code** |

[`application.properties`](../../src/backend/spring-realtime/src/main/resources/application.properties) only sets the application name. Every other value comes from environment variables through `@Value("${...}")`.

## 5.11 Error handling and logging

- Client errors become `error` frames. Internal-API errors become `InternalApiError {error, message}` JSON.
- `sendJson` **ignores** `IOException` (a send to a closed or broken socket), so one failed recipient never stops a broadcast to the others.
- Exceptions from the NestJS clients (`RestClientException`) become `message_save_failed` or `direct_message_save_failed` errors, or the access status `UNAVAILABLE`.
- Logging is minimal: `System.out.println` when a user goes online or offline globally. Nothing else is logged, and there are no metrics (no Spring Boot Actuator).

## 5.12 Tests

| Test class | What it covers |
| --- | --- |
| `PresenceRegistryTest` | Multi-tab online/offline rules |
| `WorkspaceRoomRegistryTest` | Join, leave, revoke, room snapshots (9 tests) |
| `JwtTokenValidatorTest` | Valid, expired, wrongly signed and incomplete tokens |
| `PresenceControllerTest` | Cookie check on `connected-members` |
| `InternalRealtimeControllerTest` | Secret check and input validation |
| `EchoWebSocketHandlerTest` | Handler behaviour with mocked clients |
| `SpringRealtimeApplicationTests` | Spring context starts (uses [`src/test/resources/application.properties`](../../src/backend/spring-realtime/src/test/resources/application.properties)) |

Run them with `./mvnw test` in `src/backend/spring-realtime`. CI runs them indirectly: the Spring Dockerfile runs `./mvnw verify` while CI builds the images.
