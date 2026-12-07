# HTTP API reference

> **Back to:** [documentation home](../README.md) · **Related:** [REST contract](../contracts/rest-api.md) · [WebSocket reference](websocket-reference.md) · [Communication architecture](../architecture/08-communication-architecture.md)

This page lists **every HTTP route in the code** at commit `2cd9e89`.
- The [REST contract](../contracts/rest-api.md) is the team's agreement and has more examples.
- This page is a quick lookup, built from the controllers and DTOs.

## Conventions

| Item | Value |
| --- | --- |
| Public base URL | `https://<host>:8443/api` (Nginx removes `/api` before forwarding to NestJS) |
| Internal base URLs | NestJS `http://backend-nestjs:3000`, Spring `http://backend-spring:8080` (Docker network only) |
| Authentication | `access_token` cookie (JWT, HttpOnly, 24 h). Routes marked **JWT** return `401` without it. |
| Internal authentication | Header `X-Realtime-Internal-Secret`. Routes marked **Internal**. |
| Body format | JSON, except the avatar upload (`multipart/form-data`). Unknown fields → `400` (`forbidNonWhitelisted`). |
| IDs | Path IDs are parsed as integers; out of range (`< 1` or `> 2147483647`) → `400`. |
| Error shape (NestJS) | `{ "statusCode": 400, "message": "…" or ["…"], "error": "Bad Request" }` |
| Common errors | `400` validation · `401` not logged in · `403` no permission · `404` not found / not a member · `409` conflict (changed concurrently or duplicate) |

## NestJS: authentication

Source: [`auth.controller.ts`](../../src/backend/nestJS/src/auth/auth.controller.ts), DTOs in [`auth/dto/`](../../src/backend/nestJS/src/auth/dto).

| Method | URL | Auth | Body | Success response |
| --- | --- | --- | --- | --- |
| POST | `/auth/register` | none | `email` (valid email, lowercased), `firstName`, `lastName` (non-empty, trimmed), `username` (lowercased, no `@`), `password` (8–72) | `201` `{ email, username, firstName, lastName }` |
| POST | `/auth/login` | none | `identifier` (email or username, lowercased), `password` (8–72) | `200` `{ message }` + `Set-Cookie: access_token` |
| GET | `/auth/me` | JWT | — | `200` `{ id, firstName, lastName, username, email }` |
| POST | `/auth/logout` | none | — | `201`, clears the cookie |

## NestJS: profiles

Source: [`profiles.controller.ts`](../../src/backend/nestJS/src/profiles/profiles.controller.ts).

| Method | URL | Auth | Body / query | Success response |
| --- | --- | --- | --- | --- |
| GET | `/profiles/search?username=` | JWT | `username` (exact match, trimmed and lowercased) | `200` `{ user: { id, username, firstName, lastName, displayName, avatarUrl } }` |
| GET | `/profiles/me` | JWT | — | `200` `{ user }` with email |
| GET | `/profiles/:id` | JWT | — | `200` `{ user }` without `id` or email |
| PATCH | `/profiles/me` | JWT | optional `firstName`, `lastName` (3–20), `displayName` (3–30 or `null`) | `200` `{ user: { firstName, lastName, displayName } }` |
| POST | `/profiles/me/avatar` | JWT | multipart field `avatar`: JPEG, PNG or WebP, at most 2 MB, content checked | `201` `{ updateUser: { id, avatarUrl } }` |
| DELETE | `/profiles/me/avatar` | JWT | — | `200` `{ message }` |

Avatar images are fetched at `/uploads/avatars/<file>` (no `/api` prefix). Nginx forwards that path to NestJS, which serves the files from the `avatar_uploads` volume ([`main.ts`](../../src/backend/nestJS/src/main.ts)).

## NestJS: workspaces and members

Source: [`workspaces.controller.ts`](../../src/backend/nestJS/src/workspaces/workspaces.controller.ts).

| Method | URL | Auth | Who | Body | Success response | Real-time side effect |
| --- | --- | --- | --- | --- | --- | --- |
| POST | `/workspaces` | JWT | any user | `name` (1–100, trimmed), optional `description` (≤ 500) | `201` `{ workspace }` | — |
| GET | `/workspaces` | JWT | any user | — | `200` `{ workspaces }` | — |
| GET | `/workspaces/:id` | JWT | member (`404` otherwise) | — | `200` `{ workspace }` | — |
| PATCH | `/workspaces/:id` | JWT | owner | `name?`, `description?` | `200` `{ modifiedWorkspace }` | — |
| DELETE | `/workspaces/:id` | JWT | owner | — | `200` `{ message }` | Spring workspace revoke → `workspace.deleted` |
| GET | `/workspaces/:id/members` | JWT | member | — | `200` `{ members: [{ role, user_id, joinedAt, user: { username, firstName, lastName, avatarUrl } }] }` | — |
| POST | `/workspaces/:id/leave` | JWT | member, not owner | — | `200` `{ message }` | Spring member revoke |
| PATCH | `/workspaces/:id/members/:userId/role` | JWT | owner | `role`: `ADMIN` or `MEMBER` | `200` `{ updaterole }` | — |
| DELETE | `/workspaces/:id/members/:userId` | JWT | admin (only the owner may remove an admin; nobody may remove the owner or themselves) | — | `200` `{ message }` | Spring member revoke → `workspace.access_revoked` |

## NestJS: invitations

Source: [`invitations.controller.ts`](../../src/backend/nestJS/src/invitations/invitations.controller.ts).

| Method | URL | Auth | Who | Body | Success response | Real-time side effect |
| --- | --- | --- | --- | --- | --- | --- |
| POST | `/workspaces/:id/invitations` | JWT | admin | `username` (trimmed, not lowercased) | `201` `{ invitation }` | `notification.changed` (`workspace_invitation`) to the invitee |
| GET | `/invitations/me` | JWT | any user | — | `200` `{ invitations: [{ id, status, expiresAt, workspace: { name, id }, invitedBy: { username } }] }` | — |
| POST | `/invitations/:id/accept` | JWT | invitee | — | `201` `{ invitation }` | — |
| POST | `/invitations/:id/decline` | JWT | invitee | — | `201` `{ invitation }` | — |

## NestJS: tasks

Source: [`tasks.controller.ts`](../../src/backend/nestJS/src/tasks/tasks.controller.ts), [`tasks.service.ts`](../../src/backend/nestJS/src/tasks/tasks.service.ts).

| Method | URL | Auth | Who | Body | Success response | Real-time side effect |
| --- | --- | --- | --- | --- | --- | --- |
| POST | `/workspaces/:workspaceId/tasks` | JWT | member | `title` (non-empty), optional `description`, `priority` (`LOW`/`MEDIUM`/`HIGH`), `assign_id` (a member), `dueAt` (ISO 8601, not in the past) | `201` `{ task }` | `task.created` |
| GET | `/workspaces/:workspaceId/tasks` | JWT | member | — | `200` `{ tasks }` | — |
| PATCH | `/workspaces/:workspaceId/tasks/:taskId` | JWT | admin or creator: any field. Assignee: `status` only | any create field + `status` (`TODO`/`IN_PROGRESS`/`DONE`) | `200` `{ updatedTask }` | `task.updated` |
| DELETE | `/workspaces/:workspaceId/tasks/:taskId` | JWT | admin or creator | — | `200` `{ message }` | `task.deleted` |

## NestJS: friends

Source: [`friends.controller.ts`](../../src/backend/nestJS/src/friends/friends.controller.ts).

| Method | URL | Auth | Body | Success response | Real-time side effect |
| --- | --- | --- | --- | --- | --- |
| POST | `/friends/requests` | JWT | `friendId` (integer ≥ 1) | `201` `{ friendShip }` | `notification.changed` (`friend_request`) to the receiver |
| GET | `/friends/requests` | JWT | — | `200` `{ sent, received }` | — |
| PATCH | `/friends/requests/:id/accept` | JWT (receiver) | — | `200` `{ accepted }` | none |
| PATCH | `/friends/requests/:id/decline` | JWT (receiver) | — | `200` `{ declined }` | none |
| PATCH | `/friends/requests/:id/cancel` | JWT (sender) | — | `200` `{ cancelRequest }` | none |
| GET | `/friends` | JWT | — | `200` `{ friends: [{ user, friendshipId }] }` | — |
| DELETE | `/friends/:id` | JWT | — | `200` `{ message }` | none |

## NestJS: messages (history)

Source: [`messages.controller.ts`](../../src/backend/nestJS/src/messages/messages.controller.ts). New messages are **sent over WebSocket**, not through these routes.

| Method | URL | Auth | Success response |
| --- | --- | --- | --- |
| GET | `/direct-messages/:otherUserId` | JWT | `200` `{ messages }`, every message between the two users, oldest first |
| GET | `/workspaces/:workspaceId/messages` | JWT (member) | `200` `{ messages }`, the full workspace chat history |

## NestJS: health

| Method | URL | Auth | Success response |
| --- | --- | --- | --- |
| GET | `/health` | none | `200`, process is up |
| GET | `/health/database` | none | `200` when PostgreSQL answers |

## NestJS: internal routes (called by Spring)

Guarded by [`realtime-internal.guard.ts`](../../src/backend/nestJS/src/workspaces/guards/realtime-internal.guard.ts). See [critical issue C3](../architecture/11-architecture-review.md#112-critical-issues): they are reachable through Nginx today.

| Method | URL | Body | Success response |
| --- | --- | --- | --- |
| GET | `/internal/realtime/workspaces/:workspaceId/users/:userId/access` | — | `200` `{ authorized: true }`, otherwise `403` |
| POST | `/internal/realtime/workspaces/:workspaceId/messages` | `senderUserId`, `text` (trimmed, 1–2000) | `201` saved message |
| POST | `/internal/realtime/direct-messages` | `senderUserId`, `recipientUserId`, `text` (trimmed, 1–2000) | `201` saved message |

## Spring: public routes

| Method | URL | Auth | Response |
| --- | --- | --- | --- |
| GET | `/health` | none | `200` |
| GET (WebSocket upgrade) | `/ws` | `access_token` cookie, checked at handshake | see the [WebSocket reference](websocket-reference.md) |
| GET | `/realtime/presence/connected-members` | `access_token` cookie | `200` `{ count }`; not used by the frontend |

## Spring: internal routes (called by NestJS)

Source: [`InternalRealtimeController.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/internal/InternalRealtimeController.java). They are **not** reachable through Nginx. A bad secret → `401` `{ error: "unauthorized", message }`.

| Method | URL | Body | Success response | Effect |
| --- | --- | --- | --- | --- |
| POST | `/internal/realtime/workspaces/:workspaceId/users/:userId/revoke` | — | `200` `{ workspaceId, userId, removedSessionCount, userWasOnline }` | Removes the user from the room, sends `workspace.access_revoked`, then `user.offline` to others |
| POST | `/internal/realtime/workspaces/:workspaceId/revoke` | — | `200` `{ workspaceId, removedSessionCount, affectedUserCount, workspaceWasActive }` | Empties the room, sends `workspace.deleted` |
| POST | `/internal/realtime/events` | `{ event: "task.created" \| "task.updated" \| "task.deleted", workspaceId, data }` | `200` `{ event, workspaceId, accepted: true }` | Broadcasts the event to the room |
| POST | `/internal/realtime/users/:userId/notifications` | `{ type: "friend_request" \| "workspace_invitation" }` | `200` empty | Sends `notification.changed` to every session of the user |

## Which page calls which endpoint

Built from the `fetch` calls in [`src/frontend/src`](../../src/frontend/src).

| Frontend file | Endpoints |
| --- | --- |
| [`useCurrentUser.js`](../../src/frontend/src/components/hooks/useCurrentUser.js), [`ProtectedRoute.jsx`](../../src/frontend/src/components/ProtectedRoute.jsx) | `GET /auth/me` |
| [`Login.jsx`](../../src/frontend/src/pages/Login.jsx) | `POST /auth/login` |
| [`Register.jsx`](../../src/frontend/src/pages/Register.jsx) | `POST /auth/register` |
| [`Header.jsx`](../../src/frontend/src/components/layout/Header.jsx) | `GET /profiles/me`, `GET /workspaces`, `GET /invitations/me`, `GET /friends/requests`, `POST /auth/logout` |
| [`Sidebar.jsx`](../../src/frontend/src/components/layout/Sidebar.jsx) | `GET /profiles/me` |
| [`Dashboard.jsx`](../../src/frontend/src/pages/Dashboard.jsx) | `GET /auth/me`, `GET /workspaces`, `GET /workspaces/:id/tasks` (once per workspace), `GET /invitations/me`, `GET /friends/requests` |
| [`Workspaces.jsx`](../../src/frontend/src/pages/Workspaces.jsx) | `GET`/`POST /workspaces`, `PATCH`/`DELETE /workspaces/:id`, `POST /workspaces/:id/leave` |
| [`WorkspaceLayout.jsx`](../../src/frontend/src/components/WorkspaceLayout.jsx) | `GET /workspaces/:id` |
| [`WorkspaceDetail.jsx`](../../src/frontend/src/pages/WorkspaceDetail.jsx) | `GET /workspaces/:id/members` |
| [`Members.jsx`](../../src/frontend/src/pages/Members.jsx) | `GET /workspaces/:id/members`, `POST /workspaces/:id/invitations`, `PATCH …/members/:userId/role`, `DELETE …/members/:userId` |
| [`Tasks.jsx`](../../src/frontend/src/pages/Tasks.jsx) | `GET /workspaces/:id/members`, `GET`/`POST /workspaces/:id/tasks`, `PATCH`/`DELETE …/tasks/:taskId` |
| [`chat.js`](../../src/frontend/src/utils/chat.js) (used by Chats and Messages) | `GET /workspaces/:id/messages`, `GET /workspaces/:id/members`, `GET /direct-messages/:otherUserId`, `GET /profiles/:id` |
| [`Messages.jsx`](../../src/frontend/src/pages/Messages.jsx) | `GET /profiles/me`, `GET /profiles/search` |
| [`Notifications.jsx`](../../src/frontend/src/pages/Notifications.jsx) | `GET /invitations/me`, `POST /invitations/:id/accept\|decline`, `GET /friends/requests`, `PATCH /friends/requests/:id/accept\|decline` |
| [`useFriends.js`](../../src/frontend/src/components/hooks/useFriends.js) (Friends page) | `GET /friends`, `GET /friends/requests`, `GET /profiles/search`, `POST /friends/requests`, `PATCH …/accept\|decline\|cancel`, `DELETE /friends/:id` |
| [`Profile.jsx`](../../src/frontend/src/pages/Profile.jsx) | `GET`/`PATCH /profiles/me`, `POST`/`DELETE /profiles/me/avatar` |

Routes that **no frontend code calls**: `GET /health*`, `GET /realtime/presence/connected-members`, and every internal route.
