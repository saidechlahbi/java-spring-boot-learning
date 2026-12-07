# Real-time event contract

This document records the implemented NestJS–Spring Boot HTTP integration and Spring's browser WebSocket protocol. NestJS owns persistence, authorization, and outgoing task/revocation/notification calls; Spring owns WebSocket delivery. Frontend chat and notification integration is in progress separately. Workspace presence already has a React consumer in `useWorkspacePresence`.

## NestJS internal API for Spring Boot

### `GET /internal/realtime/workspaces/:workspaceId/users/:userId/access`

Checks whether a user currently belongs to a workspace. Spring Boot should call
this endpoint before admitting an authenticated user to that workspace's room.
NestJS owns membership data; Spring Boot obtains the decision through this API.

**Integration status:** the NestJS endpoint and Spring's workspace access client
are implemented. Spring calls this endpoint before completing a `workspace.join`
request and denies access if the membership check fails or is unavailable.

#### Address and configuration

| Spring execution environment | NestJS base URL |
| --- | --- |
| Inside the project's Docker Compose network | `http://backend-nestjs:3000` |
| Running directly on the host, with the default NestJS port | `http://localhost:3000` |

These are direct NestJS URLs with no `/api` prefix. Inside the Spring container,
`localhost` refers to Spring itself, so use the Docker service name above.
Spring reads `NEST_INTERNAL_URL`, defaulting to `http://backend-nestjs:3000`.
Set `NEST_INTERNAL_URL=http://localhost:3000` when running Spring on the host;
the current Compose service uses the default and does not pass this override.

NestJS reads `REALTIME_INTERNAL_SECRET`. Configure the Spring HTTP client with the
same value and send it in the `x-realtime-internal-secret` header on every call.
Use a separate value from `JWT_SECRET`; the internal secret authenticates the
service, while the JWT identifies the connected user.

The current `backend-spring.environment` in `src/docker-compose.yml` passes
`REALTIME_INTERNAL_SECRET` along with `SERVER_PORT`, `JWT_SECRET`, and
`FRONTEND_URL`. Spring's workspace access and message clients use this secret for
membership checks and message persistence.

#### Request

Both path parameters must be integers between `1` and `2147483647`, inclusive.
There is no request body. No user cookie or Bearer token is required for this
internal call, and neither can replace the service secret.

```http
GET /internal/realtime/workspaces/10/users/42/access
Host: backend-nestjs:3000
x-realtime-internal-secret: <shared_service_secret>
```

Example from a shell with `REALTIME_INTERNAL_SECRET` already set (replace the
example IDs with existing records):

```bash
curl --fail-with-body \
  -H "x-realtime-internal-secret: ${REALTIME_INTERNAL_SECRET}" \
  http://localhost:3000/internal/realtime/workspaces/10/users/42/access
```

#### Responses

**200 OK** — An active membership exists for this workspace and user
(`leftAt: null`). Both `ADMIN` and `MEMBER` roles are allowed.

```json
{
  "authorized": true
}
```

**401 Unauthorized** — The internal secret header is missing, empty, or incorrect.
The guard checks the secret before validating the path parameters.

```json
{
  "message": "Unauthorized",
  "statusCode": 401
}
```

**403 Forbidden** — No active membership exists. This includes non-members,
members who left or were removed, pending invitation recipients, and unknown or
deleted workspaces/users. This endpoint does not distinguish these cases with
`404` and does not return `{ "authorized": false }`.

```json
{
  "message": "User can not access",
  "error": "Forbidden",
  "statusCode": 403
}
```

**400 Bad Request** — An ID is not an integer, or is outside the allowed range.
For zero, negative, or oversized integer IDs:

```json
{
  "message": "IDs must be between 1 and 2147483647",
  "error": "Bad Request",
  "statusCode": 400
}
```

Non-integer IDs rejected by `ParseIntPipe` use the message
`Validation failed (numeric string is expected)` instead.

**500 Internal Server Error** — An unexpected server/database failure. The
internal guard also throws if its required secret configuration is absent; the
complete NestJS app normally requires this configuration during startup. A
failure is not an authorization grant.

#### Spring integration flow

1. Validate the WebSocket user's JWT and obtain `userId` from its verified numeric
   `sub` claim. Take the workspace ID from the requested room. Use the authenticated
   user's identity for the access check, rather than a user ID supplied in a message.
2. Call the endpoint with the service secret before joining or subscribing to the
   workspace room. Admit the user only on `200` with `authorized: true`.
3. Spring treats `403` as denied. Other HTTP errors (including `400` and `401`),
   network failures, and timeouts become unavailable; a null/false authorization
   body is denied. Either outcome refuses the join. The access client uses a
   two-second connect timeout and a three-second read timeout, with no retry.
4. A successful response is a point-in-time check. NestJS calls Spring's revocation
   routes after membership departure or workspace deletion commits. Spring
   increments a workspace access version for each revocation and refuses an
   in-flight join if that version changed during its membership check. Existing
   room sessions are removed by the revocation. There is no periodic membership
   recheck or guaranteed revocation delivery if the internal request fails.

The frontend uses the authenticated `/workspaces` REST routes and opens the
Spring WebSocket connection for workspace presence. Keep the internal secret in
backend configuration; the browser should not call this endpoint or receive the secret.

## Browser WebSocket connection and workspace presence

Spring registers a raw WebSocket handler at `/ws`; it does not use Socket.IO,
STOMP, or SockJS. Through Docker/Nginx the browser URL is
`wss://localhost:8443/ws`; direct local Spring access uses
`ws://localhost:8080/ws`. This route has no `/api` prefix. Spring allows origins
`http://localhost:5173`, `http://127.0.0.1:5173`, and `https://localhost:8443` in
`WebSocketConfig`; changing `FRONTEND_URL` does not change that list.

The handshake requires the browser's `access_token` cookie. Spring verifies its
HS256 signature using `JWT_SECRET`, rejects expired tokens, and requires a
positive numeric `sub`, a nonblank string `username`, and an `exp` claim. A
missing/invalid cookie returns HTTP `401` before the upgrade. Bearer headers,
query tokens, and the internal service secret do not replace the cookie. A
successful handshake upgrades to WebSocket (`101`); it does not grant access to
any workspace until the join below succeeds. JWT validation occurs at the
handshake; logout clears the browser cookie but does not close an existing
socket or trigger continuous token validation.

### Client request: `workspace.join`

Send a JSON text frame using a workspace ID from `1` to `2147483647`:

```json
{
  "event": "workspace.join",
  "workspaceId": 10
}
```

Spring takes the user identity from the authenticated socket, checks active
membership through NestJS, and admits the session only on an allowed result
whose access version remains current. Each socket belongs to at most one
workspace room. A successful join to another workspace leaves the previous
room; there is no `workspace.leave` message handler. A repeated successful join
returns another snapshot without duplicating the user's presence.

### Server presence and access events

Successful joins send a snapshot to the joining session. `data.users` is sorted
by user ID, includes the joining user, and contains each user once regardless of
how many tabs they have in that room:

```json
{
  "event": "workspace.presence.snapshot",
  "workspaceId": 10,
  "data": {
    "users": [
      { "userId": 42, "username": "testuser" }
    ]
  }
}
```

`user.online` is broadcast to all sessions in the workspace, including the new
session, after the user's first session joins. `user.offline` is broadcast to
remaining sessions when the user's final session disconnects, switches rooms,
or is revoked. Opening an authenticated socket alone does not broadcast either
workspace event.

```json
{
  "event": "user.online",
  "workspaceId": 10,
  "data": { "userId": 42, "username": "testuser" }
}
```

Member revocation removes all of that user's sessions from the specified room
and sends each affected socket:

```json
{
  "event": "workspace.access_revoked",
  "workspaceId": 10,
  "data": { "message": "Your access to this workspace was revoked" }
}
```

Workspace revocation removes the entire room and sends every affected socket
`workspace.deleted`, with the same envelope and
`data: { "message": "This workspace was deleted" }`. These notices remove room
access without closing the WebSocket connection.

### Server errors

Join failures send a flat JSON frame without `workspaceId` or `data`:

```json
{
  "event": "error",
  "code": "workspace_access_denied",
  "message": "Workspace access denied"
}
```

| `code` | `message` | Condition |
| --- | --- | --- |
| `invalid_workspace_join` | `Invalid workspace.join request` | Workspace ID is missing or outside the allowed range |
| `authentication_missing` | `Authentication is missing` | The handler has no authenticated socket identity |
| `workspace_access_check_unavailable` | `Workspace authorization is temporarily unavailable` | NestJS membership check is unavailable |
| `workspace_access_denied` | `Workspace access denied` | NestJS denies membership, or Spring rejects the IDs locally |
| `workspace_access_changed` | `Workspace access changed. Please try again` | A revocation changed the workspace access version while the membership check was in progress |

Malformed JSON produces an `error` frame with `code: "invalid_json"` and
`message: "Message must be valid JSON"`. Missing event names use `invalid_event`;
unsupported names use `unsupported_event`. The handler supports the chat-send
frames below. Notifications are pushed to authenticated user sessions without
a separate subscription frame.

## Message persistence and history

NestJS implements internal direct/workspace POST routes using the service secret and a `senderUserId` that Spring must take from the verified JWT. Browser-facing history GET routes require the `access_token` cookie. Workspace operations require active membership; direct messages require both accounts to exist but do not require friendship and may be sent to oneself.

Spring's `DirectMessageClient` and `WorkspaceMessageClient` call these POST routes. After NestJS returns the saved record, Spring emits the corresponding message-created event. NestJS does not publish a second message event. See the [REST contract](rest-api.md#message-endpoints) for persistence requests, responses, and errors; frontend chat integration is separate work.

### Workspace messages

The socket must first join the workspace with `workspace.join`. Send:

```json
{
  "event": "workspace.message.send",
  "workspaceId": 10,
  "data": { "text": "Hello team" }
}
```

Spring takes the sender from the authenticated socket and calls
`POST /internal/realtime/workspaces/10/messages` with
`{ "senderUserId": 42, "text": "Hello team" }`. NestJS checks active membership
again and persists the message. Spring broadcasts the saved message to sessions
in that workspace room:

```json
{
  "event": "workspace.message.created",
  "workspaceId": 10,
  "data": {
    "message": {
      "id": 30,
      "workspaceId": 10,
      "senderUserId": 42,
      "text": "Hello team",
      "createdAt": "2026-12-03T10:00:00.000Z"
    }
  }
}
```

### Direct messages

Direct messages do not require a workspace join. Send:

```json
{
  "event": "direct-message.send",
  "data": { "recipientUserId": 7, "text": "Hello" }
}
```

Spring calls `POST /internal/realtime/direct-messages` with the authenticated
`senderUserId`, the requested `recipientUserId`, and `text`. It delivers the saved
message to connected sessions of both participants, including the sending socket:

```json
{
  "event": "direct-message.created",
  "data": {
    "message": {
      "id": 31,
      "senderUserId": 42,
      "recipientUserId": 7,
      "text": "Hello",
      "createdAt": "2026-12-03T10:00:00.000Z"
    }
  }
}
```

Both send handlers trim message text and require 1–2000 characters. Spring sends
an `error` frame when validation or persistence fails, with no message-created
event. History remains available through NestJS if a participant is disconnected;
there is no message replay or delivery acknowledgment protocol.

## Workspace events and revocation from NestJS to Spring Boot

NestJS uses `SPRING_INTERNAL_URL` as the base URL and sends
`X-Realtime-Internal-Secret: <shared_service_secret>` matching
`REALTIME_INTERNAL_SECRET`. These server-to-server requests have no `/api` prefix.

| Method | Spring route | Body | Sent after |
| --- | --- | --- | --- |
| POST | `/internal/realtime/events` | `{ "event": "task.created", "workspaceId": 10, "data": { "task": { "id": 30 } } }` | Task creation, update, or deletion commits |
| POST | `/internal/realtime/workspaces/:workspaceId/users/:userId/revoke` | No body | A member leaves or is removed and the transaction commits |
| POST | `/internal/realtime/workspaces/:workspaceId/revoke` | No body | Workspace deletion succeeds |

The task event uses `task.created`, `task.updated`, or `task.deleted`. Creation and
update include the saved task's scalar fields under `data.task`; deletion includes
`data.taskId`. The task object above is abbreviated. Workspace IDs are numbers.
Spring implements these three routes and broadcasts to the relevant workspace
sessions or revokes their access.

### Spring request validation and responses

All three routes require the shared secret and numeric path/workspace IDs in
`1`–`2147483647`. `/events` accepts only `task.created`, `task.updated`, and
`task.deleted`, with an object-valued `data`. It does not validate nested task
fields. Presence and access notices are emitted by Spring's room handler and
are not accepted as publications through `/events`.

All successful requests return **200 OK**, including when no matching socket
or room exists:

| Spring route | Complete response example |
| --- | --- |
| `/internal/realtime/events` | `{ "event": "task.created", "workspaceId": 10, "accepted": true }` |
| `/internal/realtime/workspaces/:workspaceId/users/:userId/revoke` | `{ "workspaceId": 10, "userId": 42, "removedSessionCount": 2, "userWasOnline": true }` |
| `/internal/realtime/workspaces/:workspaceId/revoke` | `{ "workspaceId": 10, "removedSessionCount": 2, "affectedUserCount": 1, "workspaceWasActive": true }` |

Counts and IDs are JSON numbers; the remaining flags are booleans. Counts are
zero and the corresponding presence/activity flag is false when there is
nothing to remove. `accepted: true` acknowledges the publication request, not
delivery to every browser. Spring forwards the task envelope unchanged to
sessions currently joined to the specified workspace; there is no per-browser
acknowledgment, replay, or event deduplication.

Handler-generated errors use Spring's own envelope, without Nest's `statusCode`:

| Status | Condition | Body |
| --- | --- | --- |
| `401` | Missing/incorrect service secret | `{ "error": "unauthorized", "message": "Invalid internal service secret" }` |
| `400` | Unsupported event name, invalid workspace ID, or missing/non-object `data` in `/events` | `{ "error": "invalid_request", "message": "Invalid real-time event request" }` |
| `400` | Out-of-range member-revocation path ID | `{ "error": "invalid_request", "message": "workspaceId and userId must be positive IDs" }` |
| `400` | Out-of-range workspace-revocation path ID | `{ "error": "invalid_request", "message": "workspaceId must be a positive ID" }` |

Malformed JSON, an absent required event body, or an unbindable path value may
be rejected by Spring before the controller method runs; those framework
errors are not guaranteed to use the handler envelope above. Unexpected server
failures can return `500`.

## User notifications from NestJS to Spring Boot

**Integration status:** NestJS sends the request below after invitation or friend
request creation/renewal commits. Spring's internal controller implements this
route and pushes `notification.changed` to that user's authenticated sessions.

```http
POST /internal/realtime/users/42/notifications
X-Realtime-Internal-Secret: <shared_service_secret>
Content-Type: application/json
```

```json
{
  "type": "workspace_invitation"
}
```

| Type | Sent after | Recipient in the URL |
| --- | --- | --- |
| `workspace_invitation` | Workspace invitation creation or renewal commits | The saved invitation's `inviteeId` |
| `friend_request` | Friend request creation or renewal commits | The participant other than the saved friendship's `requestedById` |

The body contains only `type`. These calls do not include a workspace event
envelope, invitation record, or friendship record, and do not create a persisted
notification record. Invitation acceptance/decline and friend-request
acceptance/decline/cancellation do not send these notifications. Spring returns
**200 OK** with an empty body, including when the user has no connected sessions.
It requires the shared secret, a user ID in `1`–`2147483647`, and one of the two
types above. An invalid secret returns `401`; an invalid ID or type returns `400`.
NestJS accepts any successful HTTP response and tolerates an empty or non-JSON body.

The browser event contains the change type so the recipient can refresh
`GET /invitations/me` or `GET /friends/requests`:

```json
{
  "event": "notification.changed",
  "data": { "type": "workspace_invitation" }
}
```

For all outgoing calls above, NestJS makes at most three attempts with a
three-second timeout per attempt and a one-second delay between retries. Network
failures and HTTP `5xx` responses are retried. HTTP `4xx` responses stop retries
immediately. The calling service logs a Spring failure and preserves the committed
REST response; it does not roll back database changes. Failed database writes or
commits send no event, revocation, or notification. Delivery is best effort, and
retries can repeat a POST; there is no delivery or deduplication guarantee.
These calls are awaited before returning the REST response; three consecutive
timeouts and the two retry delays can add about eleven seconds after commit.

## Event envelope

~~~json
{
  "event": "task.updated",
  "data": {},
  "workspaceId": 10
}
~~~

This envelope is used by task publications, workspace presence events, and
workspace access notices, with the event-specific `data` described above.
`workspace.join` is a client request without `data`; `error` frames instead use
the flat `event`/`code`/`message` format. Workspace messages also carry
`workspaceId`; direct messages and user notifications use `event` and `data`
without a workspace ID.

## Event status

| Event | Sent after | Audience | Status |
| --- | --- | --- | --- |
| workspace.presence.snapshot | A workspace join succeeds | Joining session only | Spring and React presence consumer implemented |
| user.online | A user's first session joins the workspace | All sessions joined to that workspace | Spring and React presence consumer implemented |
| user.offline | A user's final workspace session disconnects, switches rooms, or is revoked | Remaining sessions joined to that workspace | Spring and React presence consumer implemented |
| workspace.access_revoked | Spring processes a member revocation | That user's removed workspace sessions | NestJS call and Spring notice implemented |
| workspace.deleted | Spring processes workspace revocation after deletion | All removed workspace sessions | NestJS call and Spring notice implemented |
| task.created | NestJS commits a task | Sessions currently joined to the task's workspace | NestJS publication and Spring broadcast implemented |
| task.updated | NestJS commits a task update | Sessions currently joined to the task's workspace | NestJS publication and Spring broadcast implemented |
| task.deleted | NestJS commits a task deletion | Sessions currently joined to the task's workspace | NestJS publication and Spring broadcast implemented |
| workspace.message.created | NestJS persists a workspace message requested by Spring | Sessions joined to that workspace | NestJS persistence and Spring delivery implemented |
| direct-message.created | NestJS persists a direct message requested by Spring | Connected sessions of both participants | NestJS persistence and Spring delivery implemented |
| notification.changed | NestJS commits an invitation or friend request creation/renewal | Connected sessions of the intended recipient | NestJS call and Spring delivery implemented |
| error | Spring refuses a client operation | Requesting session only | Spring implemented |

Use the exact event names above: there is no generic `message.created` or
`notification.created` event. Notifications are change signals; NestJS persists
the invitations and friend requests read through REST, rather than a separate
notification record or feed.

## Security rule

Spring Boot validates the user's JWT before allowing a WebSocket connection and checks workspace membership before room admission. Internal HTTP calls authenticate with the service secret, not user cookies. Events must never include passwords, JWTs, API keys, or data from another workspace. Failed revocation delivery can leave an existing room session present because there is no periodic recheck; a successful REST leave/removal/deletion alone is not proof that Spring processed the revocation.
