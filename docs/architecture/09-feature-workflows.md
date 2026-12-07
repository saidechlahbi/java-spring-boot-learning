# 9. Feature workflows

> **Previous:** [8. Communication architecture](08-communication-architecture.md) · **Next:** [10. Deployment and operations](10-deployment-and-operations.md)

Each feature is followed **from the user's click to the database and back**. Every section uses the same structure:
- a summary table: what the feature does, why it exists, how users use it, the code involved, endpoints, data and rules;
- a **flow diagram**, followed by a short explanation.

| # | Feature | Live parts |
| --- | --- | --- |
| [9.1](#91-account-registration-login-logout) | Account: registration, login, logout | — |
| [9.2](#92-profile-and-avatar) | Profile and avatar | — |
| [9.3](#93-finding-users-and-public-profiles) | Finding users and public profiles | — |
| [9.4](#94-workspaces) | Workspaces | `workspace.deleted` |
| [9.5](#95-members-and-roles) | Members and roles | `workspace.access_revoked`, `user.offline` |
| [9.6](#96-invitations) | Invitations | `notification.changed` |
| [9.7](#97-task-board) | Task board | `task.*` (sent, not used) |
| [9.8](#98-workspace-presence) | Workspace presence | snapshot, `user.online/offline` |
| [9.9](#99-workspace-chat) | Workspace chat | `workspace.message.*` |
| [9.10](#910-direct-messages) | Direct messages | `direct-message.*` |
| [9.11](#911-friends) | Friends | `notification.changed` |
| [9.12](#912-notifications-and-the-bell-counter) | Notifications and the bell counter | `notification.changed` |
| [9.13](#913-dashboard) | Dashboard | `notification.changed` |
| [9.14](#914-calendar-and-legal-pages) | Calendar and legal pages | — |

---

## 9.1 Account: registration, login, logout

| | |
| --- | --- |
| **What it does** | Creates an account, opens a 24-hour session, closes it |
| **Why it exists** | Every other feature needs to know *who* the user is |
| **How users use it** | `/register` form (first name, last name, username, email, password ×2) → `/login` (email **or** username + password) → *Log out* in the header |
| **Frontend** | [`Register.jsx`](../../src/frontend/src/pages/Register.jsx), [`Login.jsx`](../../src/frontend/src/pages/Login.jsx), [`AuthLayout.jsx`](../../src/frontend/src/components/AuthLayout.jsx), [`ProtectedRoute.jsx`](../../src/frontend/src/components/ProtectedRoute.jsx), [`useCurrentUser.js`](../../src/frontend/src/components/hooks/useCurrentUser.js), [`Header.jsx`](../../src/frontend/src/components/layout/Header.jsx) (logout) |
| **Backend** | NestJS [`auth/`](../../src/backend/nestJS/src/auth): `AuthController`, `AuthService`, `JwtStrategy`, `JwtAuthGuard`, DTOs. Spring [`JwtTokenValidator`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/security/JwtTokenValidator.java) reuses the token. |
| **API** | `POST /auth/register` · `POST /auth/login` · `GET /auth/me` · `POST /auth/logout` |
| **Database** | `User` (insert, select by email or username) |
| **Rules** | Email and username unique and lowercased; username without `@`; password 8–72 characters and ≤ 72 bytes; bcrypt cost 10; JWT `{sub, username}` valid 1 day in an `HttpOnly` cookie |

```mermaid
---
title: Registration
---
%% id: flow-registration
sequenceDiagram
    autonumber
    actor U as User
    participant R as Register.jsx
    participant A as NestJS AuthController/Service
    participant DB as PostgreSQL
    U->>R: fills the form, clicks Create Account
    R->>R: browser checks: passwords match, all fields filled,<br/>email contains @, password ≥ 8
    R->>A: POST /api/auth/register {firstName, lastName, username, email, password}
    A->>A: ValidationPipe: trim, lowercase email/username, DTO rules
    A->>DB: SELECT user WHERE email = ? OR username = ?
    alt already exists
        A-->>R: 409 "Email or username already exists"
    else new
        A->>A: bcrypt.hash(password, 10)
        A->>DB: INSERT "User"
        A-->>R: 201 {email, username, firstName, lastName}
        R-->>U: navigate to /login with "Account created successfully"
    end
```

Registration does **not** log the user in; they must log in afterwards. Login, the authenticated requests and logout are drawn in the [authentication flow](08-communication-architecture.md#84-authentication-and-authorization-flow).

---

## 9.2 Profile and avatar

| | |
| --- | --- |
| **What it does** | Shows and edits first name, last name and display name; uploads or removes an avatar |
| **Why it exists** | People recognise teammates by name and picture in members lists, chat and friends |
| **How users use it** | Sidebar → *Profile* → *Edit* → change fields and/or choose an image → *Save* |
| **Frontend** | [`Profile.jsx`](../../src/frontend/src/pages/Profile.jsx), [`AvatarEditor.jsx`](../../src/frontend/src/components/profile/AvatarEditor.jsx); [`Header.jsx`](../../src/frontend/src/components/layout/Header.jsx) and [`Messages.jsx`](../../src/frontend/src/pages/Messages.jsx) listen for `profile-updated` |
| **Backend** | NestJS [`ProfileController` / `ProfileService`](../../src/backend/nestJS/src/profiles); `main.ts` serves `/uploads/avatars` |
| **API** | `GET /profiles/me` · `PATCH /profiles/me` · `POST /profiles/me/avatar` (multipart, field `avatar`) · `DELETE /profiles/me/avatar` · `GET /uploads/avatars/:file` |
| **Database / files** | `User.firstName`, `lastName`, `displayName`, `avatarUrl`; files in volume `avatar_uploads` |
| **Rules** | Names 3–20 characters, display name 3–30; avatar JPEG/PNG/WebP ≤ 2 MiB, checked by declared type **and** content; random UUID file name; old file deleted |

```mermaid
---
title: Saving a profile with a new avatar
---
%% id: flow-profile-avatar
sequenceDiagram
    autonumber
    actor U as User
    participant P as Profile.jsx
    participant N as NestJS ProfileService
    participant DB as PostgreSQL
    participant FS as uploads/avatars volume
    U->>P: edits names, picks image.png, Save
    P->>N: PATCH /api/profiles/me {firstName, lastName, displayName}
    N->>DB: UPDATE "User"
    N-->>P: 200 {user}
    P->>N: POST /api/profiles/me/avatar (multipart)
    N->>N: Multer ≤ 2 MiB → ParseFilePipe (MIME) → file-type (magic bytes)
    N->>FS: write <uuid>.png
    N->>DB: UPDATE "User" SET avatarUrl = '/uploads/avatars/<uuid>.png'
    N->>FS: delete previous avatar file
    N-->>P: 201 {updateUser: {id, avatarUrl}}
    P->>P: window.dispatchEvent("profile-updated")
    Note over P: Header and Messages reload GET /profiles/me<br/>and show the new picture
```

---

## 9.3 Finding users and public profiles

| | |
| --- | --- |
| **What it does** | Finds a user by **exact** username; loads another user's public card (name, display name, avatar) |
| **Why it exists** | Needed to send friend requests, start a direct conversation, and show chat authors |
| **How users use it** | Type a username on *Friends* or *Messages* |
| **Frontend** | [`FriendSearch.jsx`](../../src/frontend/src/components/friends/FriendSearch.jsx) via [`useFriends.js`](../../src/frontend/src/components/hooks/useFriends.js); [`Messages.jsx`](../../src/frontend/src/pages/Messages.jsx); `getPublicProfile` in [`utils/chat.js`](../../src/frontend/src/utils/chat.js), used by `DirectMessageProvider` and `useWorkspaceChat` |
| **Backend** | NestJS `ProfileService.getUserByUsername`, `getUserProfile` |
| **API** | `GET /profiles/search?username=` → `{user: {id, username, firstName, lastName, displayName, avatarUrl}}` · `GET /profiles/:id` → `{user: {firstName, lastName, displayName, username, avatarUrl}}` (no `id`, no email) |
| **Database** | `User` (unique index on `username`) |
| **Rules** | Any logged-in user can look up any user; the search is trimmed and lowercased; no partial matching; `404` if not found |
| **Gap** | No page shows another user's profile (`/users/:id` does not exist) |

```mermaid
---
title: Starting a direct conversation from a username
---
%% id: flow-user-search
sequenceDiagram
    autonumber
    actor U as User
    participant M as Messages.jsx
    participant DMP as DirectMessageProvider
    participant N as NestJS ProfileService
    U->>M: types "bob", Open
    M->>N: GET /api/profiles/search?username=bob
    N-->>M: 200 {user: {id: 7, username: "bob", …}} or 404
    M->>DMP: rememberConversation(user)
    DMP->>DMP: put Bob first in the list, save to localStorage
    M->>M: setRecipientId(7) → useDirectChat loads the history (9.10)
```

---

## 9.4 Workspaces

| | |
| --- | --- |
| **What it does** | Create, list, open, rename/describe, and delete team spaces |
| **Why it exists** | The workspace is the unit of collaboration: tasks, chat, presence and membership all belong to one |
| **How users use it** | Sidebar → *Workspaces* → create form; card buttons *Edit* (owner), *Leave* (member) or *Delete* (owner); click a card to open it; header search filters your workspaces |
| **Frontend** | [`pages/Workspaces.jsx`](../../src/frontend/src/pages/Workspaces.jsx), [`WorkspaceLayout.jsx`](../../src/frontend/src/components/WorkspaceLayout.jsx), [`WorkspaceDetail.jsx`](../../src/frontend/src/pages/WorkspaceDetail.jsx), [`SidebarWorkspace.jsx`](../../src/frontend/src/components/SidebarWorkspace.jsx), [`components/workspaces/`](../../src/frontend/src/components/workspaces) (dashboard cards), `Header.jsx` (search) |
| **Backend** | NestJS `WorkspacesController` / `WorkspacesService`, `RealtimeService.revokeWorkspace`; Spring `InternalRealtimeController.revokeWorkspace` → `EchoWebSocketHandler.revokeWorkspace` |
| **API** | `POST /workspaces` · `GET /workspaces` · `GET /workspaces/:id` · `PATCH /workspaces/:id` · `DELETE /workspaces/:id`; internal `POST /internal/realtime/workspaces/{w}/revoke` |
| **Events** | `workspace.deleted` (to sessions that were in the room) |
| **Database** | `Workspace`, `WorkspaceMember` (creator inserted as `ADMIN` in the same nested write); delete cascades to members, invitations, tasks, messages |
| **Rules** | Name 1–100 characters (trimmed), description ≤ 500; you only see workspaces where you are an **active** member (otherwise `404`); only the owner edits and deletes |

```mermaid
---
title: Owner deletes a workspace while a member is in its chat
---
%% id: flow-workspace-delete
sequenceDiagram
    autonumber
    actor O as Owner
    participant W as Workspaces.jsx
    participant N as NestJS WorkspacesService
    participant DB as PostgreSQL
    participant S as Spring
    participant M as Member's Chats page (chat socket)
    O->>W: Delete → confirm
    W->>N: DELETE /api/workspaces/2
    N->>DB: SELECT workspace (404 if missing)
    N->>N: owner_id == user? else 403
    N->>DB: DELETE "Workspace" WHERE id = 2 AND owner_id = user
    Note over DB: CASCADE → members, invitations, tasks, messages<br/>deferred membership keys checked at COMMIT
    N->>S: POST /internal/realtime/workspaces/2/revoke (+ secret)
    S->>S: fence.invalidate(2), room 2 emptied
    S-->>M: workspace.deleted {message: "This workspace was deleted"}
    M-->>M: chat stops: "no longer available to you"
    S-->>N: 200 {removedSessionCount, affectedUserCount, …}
    N-->>W: 200 {message: "Workspace deleted successfully"}
```

`WorkspaceLayout` does not react to `workspace.deleted`. A member viewing another workspace page (e.g. Tasks) only notices when their next REST call returns `404`, or when `realtime-connected` reloads the workspace and redirects them.

---

## 9.5 Members and roles

| | |
| --- | --- |
| **What it does** | Lists active members with their role and online state; the owner changes roles; admins remove members; members leave |
| **Why it exists** | Teams change; access must follow, including **live** access |
| **How users use it** | Workspace → *Members*: role selector (owner), *Remove* button (admins); *Workspaces* page → *Leave* |
| **Frontend** | [`Members.jsx`](../../src/frontend/src/pages/Members.jsx) (presence comes from `WorkspaceLayout` through `useOutletContext`), [`pages/Workspaces.jsx`](../../src/frontend/src/pages/Workspaces.jsx) (leave), [`WorkspaceLayout.jsx`](../../src/frontend/src/components/WorkspaceLayout.jsx) (reacts to `workspace.access_revoked`) |
| **Backend** | NestJS `WorkspacesService.getWorkspaceMembers`, `updateMemberRole`, `removeMember`, `leaveWorkspace`, `RealtimeService.revokeWorkspaceAccess`; Spring `revokeWorkspaceMember` |
| **API** | `GET /workspaces/:id/members` · `PATCH /workspaces/:id/members/:userId/role` · `DELETE /workspaces/:id/members/:userId` · `POST /workspaces/:id/leave`; internal `POST …/workspaces/{w}/users/{u}/revoke` |
| **Events** | `workspace.access_revoked` (removed user), `user.offline` (others) |
| **Database** | `WorkspaceMember.role`, `leftAt`; `Task.assign_id` set to `null` for the leaving user |
| **Rules** | See the permission matrix in [1.8](01-project-overview.md#18-roles-and-permissions); removal and unassignment happen in **one transaction**; the conditional update (`role: 'MEMBER'` when the actor is not the owner) prevents a race where the target was just promoted |

```mermaid
---
title: An admin removes a member who is online
---
%% id: flow-member-remove
sequenceDiagram
    autonumber
    actor A as Admin
    participant MP as Members.jsx
    participant N as NestJS WorkspacesService
    participant DB as PostgreSQL
    participant S as Spring
    participant X as Removed user's browser
    participant O as Other members
    A->>MP: Remove Bob
    MP->>N: DELETE /api/workspaces/2/members/7
    N->>DB: actor is active ADMIN? target active? target not owner?<br/>non-owner admin may only remove MEMBERs
    N->>DB: BEGIN · UPDATE WorkspaceMember SET leftAt = now()<br/>· UPDATE Task SET assign_id = NULL WHERE assign_id = 7 · COMMIT
    N->>S: POST /internal/realtime/workspaces/2/users/7/revoke
    S->>S: fence.invalidate(2), remove Bob's sessions from room 2
    S-->>X: workspace.access_revoked
    X-->>X: WorkspaceLayout → navigate("/workspaces")
    S-->>O: user.offline {userId: 7}
    N-->>MP: 200 {message: "Member removed…"}
    MP->>MP: remove Bob from the list
```

Leaving works the same way. The user calls `POST /workspaces/:id/leave` themselves, and the owner is refused (`403`).

---

## 9.6 Invitations

| | |
| --- | --- |
| **What it does** | Admins invite a user by username; the invitee sees it **live** and accepts or declines |
| **Why it exists** | It is the only way to join a workspace: nobody can add themselves |
| **How users use it** | Members → *Invite member* (admins) → username; invitee: bell counter rises → *Notifications* → *Accept* / *Decline* |
| **Frontend** | [`Members.jsx`](../../src/frontend/src/pages/Members.jsx) (invite modal), [`Notifications.jsx`](../../src/frontend/src/pages/Notifications.jsx), [`Header.jsx`](../../src/frontend/src/components/layout/Header.jsx) (counter), [`Dashboard.jsx`](../../src/frontend/src/pages/Dashboard.jsx) |
| **Backend** | NestJS `InvitationsService` (transactions with `FOR KEY SHARE` / `FOR UPDATE`), `RealtimeService.notifyUser`; Spring `sendNotificationChangedToUser` |
| **API** | `POST /workspaces/:id/invitations {username}` · `GET /invitations/me` · `POST /invitations/:id/accept` · `POST /invitations/:id/decline`; internal `POST /internal/realtime/users/{u}/notifications {type: "workspace_invitation"}` |
| **Events** | `notification.changed {type: "workspace_invitation"}` |
| **Database** | `Invitation` (one row per workspace + invitee, renewed), `WorkspaceMember` (created or reactivated on accept) |
| **Rules** | Admin only; not yourself; not an active member; one pending at a time; valid 7 days; only the invitee answers; accept → role `MEMBER` |

```mermaid
---
title: Invite → live notification → accept
---
%% id: flow-invitation
sequenceDiagram
    autonumber
    actor A as Admin
    participant N as NestJS InvitationsService
    participant DB as PostgreSQL
    participant S as Spring
    participant H as Invitee's Header / Notifications
    actor I as Invitee
    A->>N: POST /api/workspaces/2/invitations {username: "bob"}
    N->>DB: workspace exists, actor is ADMIN, Bob exists, not self
    N->>DB: BEGIN · lock workspace (FOR KEY SHARE) · lock invitation row (FOR UPDATE)<br/>not an active member? no valid pending invitation?<br/>INSERT or renew (status PENDING, expiresAt +7 days) · COMMIT
    N->>S: POST /internal/realtime/users/7/notifications {type: workspace_invitation}
    S-->>H: notification.changed (to every open tab of Bob)
    H->>N: GET /api/invitations/me + GET /api/friends/requests
    N-->>H: pending lists → bell counter = invitations + received requests
    N-->>A: 201 {invitation}
    I->>H: Accept
    H->>N: POST /api/invitations/15/accept
    N->>DB: BEGIN · invitee? PENDING? not expired? lock workspace<br/>UPDATE Invitation → ACCEPTED (conditional)<br/>INSERT WorkspaceMember or SET leftAt = NULL, role = MEMBER · COMMIT
    N-->>H: 201 {invitation}
    H->>H: dispatch "invitations-updated" → counters reload
```

---

## 9.7 Task board

| | |
| --- | --- |
| **What it does** | A three-column board (To do / In progress / Done) per workspace, with create, edit, status change and delete |
| **Why it exists** | It is the core "who does what, by when" tool |
| **How users use it** | Workspace → *Tasks*: form at the top (title, description, priority, due date, assignee), cards in columns, a status drop-down on each card, edit and delete modals |
| **Frontend** | [`Tasks.jsx`](../../src/frontend/src/pages/Tasks.jsx), [`components/tasks/`](../../src/frontend/src/components/tasks): `CreateTaskForm`, `TaskColumn`, `TaskCard`, `EditTaskModal`, `DeleteTaskModal` |
| **Backend** | NestJS `TasksController` / `TasksService`, `RealtimeService.publishEvent`; Spring `InternalRealtimeController.publishRealtimeEvent` → `broadcastToWorkspace` |
| **API** | `GET·POST /workspaces/:workspaceId/tasks` · `PATCH·DELETE /workspaces/:workspaceId/tasks/:taskId`; internal `POST /internal/realtime/events` |
| **Events** | `task.created {task}`, `task.updated {task}`, `task.deleted {taskId}`: **broadcast but not consumed** by the frontend |
| **Database** | `Task` (+ locks on `Workspace` and `WorkspaceMember` rows) |
| **Rules** | Active member to read or create; the assignee must be an active member; due date not before today (Casablanca); admin or creator: every field + delete; assignee: status only |

```mermaid
---
title: Who may update a task (TasksService.updateTask)
---
%% id: flow-task-permissions
flowchart TD
    S([PATCH task]) --> W{workspace exists?}
    W -- no --> E404a[404 Workspace does not exist]
    W -- yes --> M{caller is an active member?}
    M -- no --> E403a[403 not an active member]
    M -- yes --> T{task exists in this workspace?}
    T -- no --> E404b[404 Task does not exist]
    T -- yes --> R{caller is ADMIN<br/>or task creator?}
    R -- yes --> A{assign_id given and<br/>not an active member?}
    A -- yes --> E400a[400 Assignee is not an active member]
    A -- no --> D{dueAt changed and before today?}
    D -- yes --> E400b[400 Due date cannot be in the past]
    D -- no --> OK1([update any fields])
    R -- no --> AS{caller is the assignee?}
    AS -- no --> E403b[403 Task can not be updated]
    AS -- yes --> ST{only status in the body?}
    ST -- no --> E403c[403 You can only update task status]
    ST -- yes --> OK2([update status only])

    classDef ok fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    classDef err fill:#FDE7E4,stroke:#B42318,color:#4A1410
    class OK1,OK2 ok
    class E404a,E404b,E403a,E403b,E403c,E400a,E400b err
```

```mermaid
---
title: The assignee moves a task to "In progress"
---
%% id: flow-task-update
sequenceDiagram
    autonumber
    actor B as Bob (assignee)
    participant T as Tasks.jsx (Bob)
    participant N as NestJS TasksService
    participant DB as PostgreSQL
    participant S as Spring
    participant O as Alice's Tasks page
    B->>T: picks "In Progress" in the status drop-down
    T->>N: PATCH /api/workspaces/2/tasks/15 {status: "IN_PROGRESS"}
    N->>DB: BEGIN · workspace FOR KEY SHARE · memberships FOR UPDATE · task FOR UPDATE
    N->>N: Bob is assignee, body has only status → allowed
    N->>DB: UPDATE "Task" · COMMIT
    N->>S: POST /internal/realtime/events {task.updated, workspaceId: 2, data: {task}}
    S-->>O: task.updated (received by Alice's global socket)
    Note over O: Tasks.jsx has no subscriber,<br/>so Alice's board stays stale until she reloads
    N-->>T: 200 {updatedTask}
    T->>T: update the card locally
```

---

## 9.8 Workspace presence

| | |
| --- | --- |
| **What it does** | Shows which members are viewing the workspace **right now** |
| **Why it exists** | Lets the team know who is available for a quick discussion |
| **How users use it** | Automatic: opening any workspace page joins the room; the *Members* page shows online indicators; *Chats* shows online members |
| **Frontend** | [`useWorkspacePresence.js`](../../src/frontend/src/components/hooks/useWorkspacePresence.js) (called by `WorkspaceLayout`, global socket), [`Members.jsx`](../../src/frontend/src/pages/Members.jsx); chat socket presence in `useWorkspaceConnection` |
| **Backend** | Spring `EchoWebSocketHandler` (join/leave/close), `WorkspaceRoomRegistry`, `WorkspaceAccessFence`, `WorkspaceAccessClient`; NestJS `GET /internal/…/access` |
| **Events** | client: `workspace.join`, `workspace.leave` · server: `workspace.presence.snapshot`, `user.online`, `user.offline`, `error` |
| **Database** | None (membership is read through NestJS; presence is in memory) |
| **Rules** | Only active members can join; one room per socket; online = at least one joined session; no duplicate online/offline events for extra tabs |

```mermaid
---
title: Opening a workspace and closing the tab
---
%% id: flow-presence
sequenceDiagram
    autonumber
    actor A as Alice
    participant WL as WorkspaceLayout + useWorkspacePresence
    participant S as Spring handler
    participant N as NestJS
    participant R as Other members in room 2
    A->>WL: opens /workspaces/2/members
    WL->>S: {"event":"workspace.join","workspaceId":2} (global socket)
    S->>N: GET /internal/realtime/workspaces/2/users/alice/access
    N-->>S: 200 {authorized: true}
    S->>S: lock · fence still current · room.join → first session of Alice in room 2
    S-->>WL: workspace.presence.snapshot {users: [...]}
    S-->>R: user.online {userId, username} (after per-recipient access check)
    WL-->>A: Members page shows green dots
    A->>WL: closes the tab
    WL--xS: socket closed
    S->>S: afterConnectionClosed: room.leave → last session of Alice in room 2
    S-->>R: user.offline {userId}
```

---

## 9.9 Workspace chat

| | |
| --- | --- |
| **What it does** | A single chat room per workspace, saved in the database and delivered live |
| **Why it exists** | Discussion stays next to the tasks it is about |
| **How users use it** | Workspace → *Chats*: history, live messages, composer (max 2000 characters), "jump to latest" |
| **Frontend** | [`Chats.jsx`](../../src/frontend/src/pages/Chats.jsx), [`useWorkspaceChat.js`](../../src/frontend/src/components/hooks/useWorkspaceChat.js), [`useWorkspaceConnection.js`](../../src/frontend/src/components/hooks/useWorkspaceConnection.js) (its **own** socket), [`ChatMessage.jsx`](../../src/frontend/src/components/chat/ChatMessage.jsx), [`ChatComposer.jsx`](../../src/frontend/src/components/chat/ChatComposer.jsx), [`chatTransport.js`](../../src/frontend/src/utils/chatTransport.js) |
| **Backend** | Spring handler (`workspace.message.send` branch), `WorkspaceMessageClient`; NestJS `MessagesController` / `MessagesService` |
| **API** | `GET /workspaces/:workspaceId/messages` (history) · internal `POST /internal/realtime/workspaces/:workspaceId/messages` (save) |
| **Events** | client `workspace.message.send` · server `workspace.message.created`, `error` |
| **Database** | `Message` (`body`, `workspace_id`, `user_id`, `createdAt`) |
| **Rules** | 1–2000 characters after trim; the socket must have joined that room; NestJS re-checks active membership before saving; no edit or delete |

```mermaid
---
title: Sending a workspace chat message
---
%% id: flow-workspace-chat
sequenceDiagram
    autonumber
    actor A as Alice
    participant C as Chats.jsx + useWorkspaceChat
    participant WC as useWorkspaceConnection (chat socket)
    participant S as Spring handler
    participant N as NestJS MessagesService
    participant DB as PostgreSQL
    participant B as Bob (same room)
    C->>WC: open socket, send workspace.join
    S-->>WC: workspace.presence.snapshot → status "connected"
    C->>N: GET /api/workspaces/2/messages + GET /api/workspaces/2/members
    N-->>C: history + authors
    A->>C: types "Hello team", Enter
    C->>WC: sendToWorkspace(text) → pending (15 s timer)
    WC->>S: {"event":"workspace.message.send","workspaceId":2,"data":{"text":"Hello team"}}
    S->>S: text 1..2000? session joined room 2?
    S->>N: POST /internal/realtime/workspaces/2/messages {senderUserId, text}
    N->>DB: active member? INSERT "Message"
    N-->>S: 201 {id, createdAt, …}
    S-->>WC: workspace.message.created {message}
    S-->>B: workspace.message.created {message}
    WC->>C: same sender and same text as the pending send → resolved → clear composer
    C->>C: merge with history by id, sort by (createdAt, id)
```

If no confirmation arrives within 15 s, the socket reconnects. The user is told "Delivery was not confirmed. Check the saved messages after reconnecting before sending again". This avoids sending duplicates blindly.

---

## 9.10 Direct messages

| | |
| --- | --- |
| **What it does** | One-to-one conversations with live delivery and saved history |
| **Why it exists** | Private communication outside workspaces |
| **How users use it** | Sidebar → *Messages*: conversation list on the left (with unread counts), search a username to start one, chat on the right; the header shows the total unread count |
| **Frontend** | [`Messages.jsx`](../../src/frontend/src/pages/Messages.jsx), [`useDirectChat.js`](../../src/frontend/src/components/hooks/useDirectChat.js), [`DirectMessageProvider.jsx`](../../src/frontend/src/components/context/DirectMessageProvider.jsx), [`DirectMessageHistory.jsx`](../../src/frontend/src/components/chat/DirectMessageHistory.jsx), [`Header.jsx`](../../src/frontend/src/components/layout/Header.jsx) |
| **Backend** | Spring handler (`direct-message.send`), `DirectMessageClient`, `PresenceRegistry`; NestJS `MessagesService.createDirectMessage`, `getDirectMessages` |
| **API** | `GET /direct-messages/:otherUserId` · internal `POST /internal/realtime/direct-messages` |
| **Events** | client `direct-message.send` · server `direct-message.created`, `error` |
| **Database** | `DirectMessage`; the conversation **list** is stored in `localStorage` (`collablab:conversations:<userId>`) |
| **Rules** | 1–2000 characters; recipient must exist; **no friendship or block check**; delivered to every open session of both users |

```mermaid
---
title: Alice sends Bob a direct message
---
%% id: flow-direct-message
sequenceDiagram
    autonumber
    participant A as Alice (useDirectChat, global socket)
    participant S as Spring handler
    participant N as NestJS MessagesService
    participant DB as PostgreSQL
    participant BP as Bob's DirectMessageProvider
    participant BH as Bob's Header
    A->>S: {"event":"direct-message.send","data":{"recipientUserId":7,"text":"Hi"}}
    S->>S: recipient 1..2^31-1? text 1..2000?
    S->>N: POST /internal/realtime/direct-messages {senderUserId, recipientUserId, text}
    N->>DB: both users exist? INSERT "DirectMessage"
    N-->>S: 201 {id, createdAt, …}
    S->>S: targets = all sessions of Bob + all sessions of Alice
    S-->>A: direct-message.created → pending send confirmed
    S-->>BP: direct-message.created
    BP->>BP: Bob is not reading this conversation → add to unreadIds,<br/>move Alice to the top, save to localStorage
    BP->>N: GET /api/profiles/<aliceId> (first time only)
    BP-->>BH: unreadCount + 1 → badge
```

---

## 9.11 Friends

| | |
| --- | --- |
| **What it does** | Send, accept, decline and cancel friend requests; list and remove friends |
| **Why it exists** | Keeps a personal network beyond workspaces |
| **How users use it** | Sidebar → *Friends*: search a username → *Add*; sections for received and sent requests and the friend list; received requests also appear in *Notifications* |
| **Frontend** | [`Friends.jsx`](../../src/frontend/src/pages/Friends.jsx), [`useFriends.js`](../../src/frontend/src/components/hooks/useFriends.js) (polls every 30 s), [`FriendSearch.jsx`](../../src/frontend/src/components/friends/FriendSearch.jsx), [`FriendRequests.jsx`](../../src/frontend/src/components/friends/FriendRequests.jsx), [`FriendsList.jsx`](../../src/frontend/src/components/friends/FriendsList.jsx), [`Notifications.jsx`](../../src/frontend/src/pages/Notifications.jsx) |
| **Backend** | NestJS `FriendsController` / `FriendsService`, `RealtimeService.notifyUser` |
| **API** | `POST /friends/requests {friendId}` · `GET /friends/requests` · `PATCH /friends/requests/:id/accept·decline·cancel` · `GET /friends` · `DELETE /friends/:id` |
| **Events** | `notification.changed {type: "friend_request"}`, **only** when a request is created or renewed |
| **Database** | `Friendship` (ordered pair, CHECK constraints) |
| **Rules** | See [1.7](01-project-overview.md#friends--friendsservicets); state machine in [7.6](07-database-design.md#76-status-life-cycles) |
| **Gaps** | No live update for accept, decline, cancel or remove (the 30 s poll covers it); no online status for friends |

```mermaid
---
title: Friend request and acceptance
---
%% id: flow-friends
sequenceDiagram
    autonumber
    participant A as Alice (Friends page)
    participant N as NestJS FriendsService
    participant DB as PostgreSQL
    participant S as Spring
    participant B as Bob (Header / Friends page)
    A->>N: GET /api/profiles/search?username=bob → {id: 7}
    A->>N: POST /api/friends/requests {friendId: 7}
    N->>DB: Bob exists? row (min,max) exists?<br/>none → INSERT PENDING · DECLINED/CANCELLED → renew · else 409
    N->>S: POST /internal/realtime/users/7/notifications {type: friend_request}
    S-->>B: notification.changed → bell counter reloads
    N-->>A: 201 {friendShip}
    B->>N: PATCH /api/friends/requests/31/accept
    N->>DB: Bob is in the pair, not the requester, still PENDING → ACCEPTED (conditional)
    N-->>B: 200 {accepted}
    Note over A: no event is sent to Alice.<br/>Her list shows Bob after the next 30 s poll
```

---

## 9.12 Notifications and the bell counter

| | |
| --- | --- |
| **What it does** | Counts and lists **pending invitations** and **received friend requests**; updates live |
| **Why it exists** | Users must notice requests that need their answer |
| **How users use it** | Bell icon in the header (counter); sidebar → *Notifications* (accept or decline both kinds) |
| **Frontend** | [`Header.jsx`](../../src/frontend/src/components/layout/Header.jsx), [`Notifications.jsx`](../../src/frontend/src/pages/Notifications.jsx), [`Dashboard.jsx`](../../src/frontend/src/pages/Dashboard.jsx) |
| **Backend** | No notification module: the data comes from `InvitationsService` and `FriendsService`, and the live signal from `RealtimeService.notifyUser` → Spring |
| **API** | `GET /invitations/me` · `GET /friends/requests` (+ the accept and decline routes) |
| **Events** | `notification.changed {type}` (the type is not used by the frontend; it reloads both lists) |
| **Database** | `Invitation`, `Friendship`; there is **no** notification table and **no** read/unread state |

```mermaid
---
title: What refreshes the notification counter
---
%% id: flow-notifications
flowchart LR
    E1["page mount"] --> L
    E2["WS notification.changed<br/>(new invitation or friend request)"] --> L
    E3["window invitations-updated<br/>(after accept/decline)"] --> L
    E4["window friends-updated<br/>(after a friend action)"] --> L
    E5["window realtime-connected /<br/>realtime-reconnected"] --> L
    L["loadNotificationCount()<br/>one request at a time,<br/>queues one more if busy"] --> R1["GET /invitations/me"]
    L --> R2["GET /friends/requests"]
    R1 & R2 --> C["counter = invitations.length + received.length"]

    classDef client fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef springc fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    class E1,E3,E4,E5,L,C client
    class R1,R2 nestc
    class E2 springc
```

The same pattern runs in the Header, the Dashboard and the Notifications page. The WebSocket event is only a **signal**; the counter is always recomputed from REST data. A missed event is therefore fixed by the next reconnect or mount.

---

## 9.13 Dashboard

| | |
| --- | --- |
| **What it does** | Home page: "Welcome back" greeting, stat cards (active workspaces, tasks in progress, notifications), workspace cards, the 5 most recent tasks |
| **Why it exists** | Gives a quick overview after login |
| **Frontend** | [`Dashboard.jsx`](../../src/frontend/src/pages/Dashboard.jsx), [`Statistics.jsx`](../../src/frontend/src/components/statistiques/Statistics.jsx), [`StatCard.jsx`](../../src/frontend/src/components/statistiques/StatCard.jsx), [`Activities.jsx`](../../src/frontend/src/components/activity/Activities.jsx), [`components/workspaces/Workspaces.jsx`](../../src/frontend/src/components/workspaces/Workspaces.jsx) |
| **Backend** | Only existing endpoints; no dedicated statistics endpoint |
| **API** | `GET /auth/me` · `GET /workspaces` · `GET /workspaces/:id/tasks` **once per workspace** · `GET /invitations/me` · `GET /friends/requests` |
| **Rules** | All statistics are computed **in the browser** |

```mermaid
---
title: Dashboard loading
---
%% id: flow-dashboard
sequenceDiagram
    autonumber
    participant D as Dashboard.jsx
    participant N as NestJS
    par user
        D->>N: GET /api/auth/me
    and notifications
        D->>N: GET /api/invitations/me
        D->>N: GET /api/friends/requests
    and workspaces and tasks
        D->>N: GET /api/workspaces
        N-->>D: [w1, w2, … wN]
        loop for each workspace
            D->>N: GET /api/workspaces/wi/tasks
        end
    end
    D->>D: tasksInProgress = count(IN_PROGRESS)<br/>recentTasks = 5 newest by createdAt
```

With N workspaces the dashboard makes N + 4 requests. A server-side statistics endpoint would replace the loop (see [chapter 11](11-architecture-review.md)).

---

## 9.14 Calendar and legal pages

| Feature | What exists | Backend |
| --- | --- | --- |
| Calendar ([`CalendarPage.jsx`](../../src/frontend/src/pages/CalendarPage.jsx)) | A `react-calendar` date picker and a quote. **Task due dates are not shown.** | none |
| Privacy Policy / Terms of Service ([`PrivacyPolicy.jsx`](../../src/frontend/src/pages/PrivacyPolicy.jsx), [`TermsOfService.jsx`](../../src/frontend/src/pages/TermsOfService.jsx)) | Public static pages, linked by [`LegalLinks.jsx`](../../src/frontend/src/components/LegalLinks.jsx) on Login and Register | none |

These features have no data flow, so they have no sequence diagram.
