# WebSocket reference

> **Back to:** [documentation home](../README.md) · **Related:** [real-time contract](../contracts/realtime-events.md) · [Spring architecture](../architecture/05-backend-spring-realtime.md) · [Communication architecture](../architecture/08-communication-architecture.md) · [HTTP API](api-reference.md)

This page describes the events in the code at commit `2cd9e89`. It reflects the current handler, [`EchoWebSocketHandler.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/EchoWebSocketHandler.java). Where the older [contract](../contracts/realtime-events.md) differs, this page follows the code.

## Connection

| Item | Value |
| --- | --- |
| URL | `wss://<host>:8443/ws` (Nginx → `backend-spring:8080/ws`) |
| Protocol | Plain WebSocket with JSON text frames. **No** STOMP and **no** SockJS. |
| Authentication | `access_token` cookie, checked **once** during the handshake by [`JwtHandshakeInterceptor`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/security/JwtHandshakeInterceptor.java). A missing or invalid token → HTTP `401`, no socket. |
| Allowed origins | Hard-coded in [`WebSocketConfig.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/WebSocketConfig.java) (`https://localhost:8443`, `http://localhost:5173`, `http://127.0.0.1:5173`) |
| Rooms | One room per workspace. A session is in **at most one** room at a time. |
| Frame envelope | `{ "event": "<name>", "workspaceId": <number, when relevant>, "data": { … } }` |
| Frontend clients | Global socket in [`WebSocketProvider.jsx`](../../src/frontend/src/components/context/WebSocketProvider.jsx). Chat socket in [`useWorkspaceConnection.js`](../../src/frontend/src/components/hooks/useWorkspaceConnection.js). |

## Client → server events

| Event | Payload | Rules | Server reply | Sent by |
| --- | --- | --- | --- | --- |
| `workspace.join` | `{ "event": "workspace.join", "workspaceId": 7 }` | `workspaceId` must be a positive integer. Spring asks NestJS whether the user is a member. Joining a new room leaves the old one. | `workspace.presence.snapshot` to the joiner, `user.online` to the others, or `error` | [`useWorkspacePresence.js`](../../src/frontend/src/components/hooks/useWorkspacePresence.js), `useWorkspaceConnection.js` |
| `workspace.leave` | `{ "event": "workspace.leave", "workspaceId": 7 }` | Must match the room the session is in (otherwise `error` `workspace_not_joined`) | `user.offline` to the others (if it was the user's last session in the room) | `useWorkspacePresence.js` |
| `workspace.message.send` | `{ "event": "workspace.message.send", "workspaceId": 7, "data": { "text": "Hi" } }` | The session must have joined that room. Text is trimmed, 1–2000 characters. NestJS saves it. | `workspace.message.created` to the room (sender included), or `error` | [`chatTransport.js`](../../src/frontend/src/utils/chatTransport.js) |
| `direct-message.send` | `{ "event": "direct-message.send", "data": { "recipientUserId": 4, "text": "Hi" } }` | The recipient must be a positive integer and not the sender. Text is 1–2000 characters. NestJS saves it. | `direct-message.created` to every session of the sender and the recipient, or `error` | `chatTransport.js` |

Any other `event` value → `error` `unsupported_event`.

## Server → client events

| Event | Payload (`data`) | Audience | Triggered by | Consumed in the frontend by |
| --- | --- | --- | --- | --- |
| `workspace.presence.snapshot` | `{ users: [{ userId, username }] }` | The session that joined | `workspace.join` | `useWorkspacePresence.js`, `useWorkspaceConnection.js` |
| `user.online` | `{ userId, username }` | Other sessions in the room | A user's **first** session joins the room | same as above |
| `user.offline` | `{ userId, username }` | Other sessions in the room | A user's **last** session leaves, disconnects or is revoked | same as above |
| `workspace.message.created` | `{ message: { id, workspaceId, senderUserId, text, createdAt } }` | Room members (access re-checked per recipient) | `workspace.message.send` | `useWorkspaceConnection.js` → [`useWorkspaceChat.js`](../../src/frontend/src/components/hooks/useWorkspaceChat.js) |
| `direct-message.created` | `{ message: { id, senderUserId, recipientUserId, text, createdAt } }` | All sessions of the sender and the recipient | `direct-message.send` | [`DirectMessageProvider.jsx`](../../src/frontend/src/components/context/DirectMessageProvider.jsx), [`useDirectChat.js`](../../src/frontend/src/components/hooks/useDirectChat.js) |
| `task.created` | `{ task }` | Room members (access re-checked) | NestJS `POST /internal/realtime/events` after a task is created | **nobody**: see [review I3](../architecture/11-architecture-review.md#113-important-improvements) |
| `task.updated` | `{ task }` | Room members | after a task update | **nobody** |
| `task.deleted` | `{ taskId }` | Room members | after a task delete | **nobody** |
| `workspace.access_revoked` | `{ message }` | The removed user's sessions in that room | NestJS member revoke (leave, removal) | [`WorkspaceLayout.jsx`](../../src/frontend/src/components/WorkspaceLayout.jsx) (redirects to `/workspaces`), `useWorkspaceConnection.js` |
| `workspace.deleted` | `{ message }` | Every session in the room | NestJS workspace revoke (delete) | `useWorkspaceConnection.js` only (chat page) |
| `notification.changed` | `{ type: "friend_request" \| "workspace_invitation" }` | Every session of one user (room membership not needed) | NestJS `POST /internal/realtime/users/:id/notifications` | [`Header.jsx`](../../src/frontend/src/components/layout/Header.jsx), [`Dashboard.jsx`](../../src/frontend/src/pages/Dashboard.jsx), [`Notifications.jsx`](../../src/frontend/src/pages/Notifications.jsx) |
| `error` | no `data`: the frame is `{ event: "error", code, message }` | The session that caused it | see below | Chat hooks, `Header.jsx`, `Chats.jsx`, `Messages.jsx` |

Example frames:

```json
{ "event": "workspace.message.created", "workspaceId": 7,
  "data": { "message": { "id": 120, "workspaceId": 7, "senderUserId": 3, "text": "Hi", "createdAt": "2026-12-07T10:15:00Z" } } }

{ "event": "notification.changed", "data": { "type": "workspace_invitation" } }

{ "event": "error", "code": "workspace_access_denied", "message": "…" }
```

## Error codes

| Code | When |
| --- | --- |
| `invalid_json` | The frame is not valid JSON |
| `invalid_event` | `event` is missing or not a string |
| `unsupported_event` | `event` is not one of the four client events |
| `authentication_missing` | The session has no authenticated user (should not happen after a successful handshake) |
| `invalid_workspace_join` | `workspaceId` is missing or not a positive integer |
| `workspace_access_check_unavailable` | NestJS did not answer the access check (down or timed out) |
| `workspace_access_denied` | NestJS answered "not a member" |
| `workspace_access_changed` | Access was revoked **while** the join was being checked (the access fence version changed) |
| `invalid_workspace_leave` | `workspaceId` in `workspace.leave` is missing or not a positive integer |
| `invalid_workspace_message` | Malformed `workspace.message.send` |
| `invalid_message_text` | Text missing, blank or longer than 2000 characters |
| `workspace_not_joined` | Sending to, or leaving, a room the session has not joined |
| `message_save_failed` | NestJS refused or failed to save the workspace message |
| `invalid_direct_message` | Malformed `direct-message.send` |
| `invalid_recipient` | Recipient missing, not a positive integer, or the sender themselves |
| `direct_message_save_failed` | NestJS refused or failed to save the direct message |

## Delivery guarantees

- **At most once.** There is no queue and no replay. A client that is disconnected misses events.
- **Recovery.** After a reconnect, the frontend reloads data over REST: the `realtime-reconnected` window event, and the chat hooks reload history and merge it by `id`.
- **Order.** Events for one session are sent in the order Spring produces them. There is no global order between users.
- **Security.** Every broadcast to a room re-checks each recipient's membership with NestJS (`ALLOWED` / `DENIED` / `UNAVAILABLE`). Only `ALLOWED` recipients receive the event.
