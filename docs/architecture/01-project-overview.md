# 1. Project overview

> **Reading time:** 10 minutes · **Audience:** anyone new to CollabLab · **Next:** [2. System context](02-system-context.md)

This chapter explains CollabLab as a **product**: what it is for, who uses it, and the rules it follows. It does not explain code. Later chapters show how the code implements each part.

## 1.1 What CollabLab is

CollabLab is a web application where a small team works together in a shared space, called a **workspace**. Inside a workspace, members:

- organize work on a **task board** (To do → In progress → Done);
- talk in a **workspace chat**;
- see **who is online in the workspace right now**.

Outside workspaces, users can also:

- add each other as **friends**;
- send **direct messages**;
- receive **invitations** and **friend requests**, with a counter that updates live.

CollabLab is the team's answer to the 42/1337 **ft_transcendence** project (subject v21.2), which allows teams to build their own kind of web application. The README lists the modules the team claims for the evaluation.

## 1.2 The problem it solves

Small project teams, for example student teams, usually spread their work across several tools: a chat app, a to-do list and a calendar. Context gets lost between them, and nobody knows who is working right now.

CollabLab puts the three most common needs in one place, organized around the team:

| Need | How CollabLab answers it |
| --- | --- |
| "What do we have to do, and who does it?" | A task board for each workspace, with assignee, priority and due date |
| "Let's discuss it" | A chat for each workspace, saved in the database and delivered live |
| "Is anyone working right now?" | Live presence: the people currently viewing the workspace |
| "Who is on the team, and what can they do?" | Members with roles: owner, admin, member |
| "Bring someone into the project" | Invitations by username, with a live notification |
| "Talk to one person privately" | Direct messages and friends |

## 1.3 Target users

| User | Typical goal |
| --- | --- |
| **Team lead / workspace owner** | Creates the workspace, invites people, controls roles, can delete the workspace |
| **Workspace admin** | Helps manage the team: invites people, removes regular members, manages every task |
| **Workspace member** | Creates tasks, updates tasks assigned to them, chats with the team |
| **Any registered user** | Manages their profile, friends and direct messages |
| **Visitor (not logged in)** | Can only register, log in, or read the legal pages |

## 1.4 Main use cases

```mermaid
---
title: Main use cases by actor
---
%% id: use-cases
flowchart LR
    visitor([Visitor])
    user([Registered user])
    member([Workspace member])
    admin([Workspace admin])
    owner([Workspace owner])

    subgraph Account["Account and social"]
        UC1[Register and log in]
        UC2[Edit profile and avatar]
        UC3[Find a user by username]
        UC4[Send, accept or remove friends]
        UC5[Send direct messages]
    end

    subgraph Team["Workspace collaboration"]
        UC6[Create a workspace]
        UC7[View tasks, members, chat]
        UC8[Create tasks and chat]
        UC9[Invite users]
        UC10[Remove members]
        UC11[Change roles, rename or delete workspace]
        UC12[Accept or decline an invitation]
    end

    visitor --> UC1
    user --> UC2 & UC3 & UC4 & UC5 & UC6 & UC12
    member --> UC7 & UC8
    admin --> UC9 & UC10
    owner --> UC11

    classDef actor fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    class visitor,user,member,admin,owner actor
```

The roles build on each other. Every admin is also a member, and the owner is also an admin, so each role can do everything the role before it can.

## 1.5 Features and their real status

Some features are complete. Others are only partly connected. This table shows the state of the code at commit `2cd9e89`.

| Feature | Status | What exists today |
| --- | --- | --- |
| Registration and login | ✅ Implemented | Email/username + password. OAuth was removed (migration `20261206120000_remove_oauth_identity`). No two-factor authentication. |
| Session and logout | ✅ Implemented | JWT in an HttpOnly cookie, valid 24 h. Logout deletes the cookie. |
| Profile and avatar | ✅ Implemented | Edit names and display name; upload or remove an avatar (JPEG/PNG/WebP, max 2 MiB). |
| User search | ✅ Implemented | Exact username match only, no partial search. |
| Another user's profile page | ⚠️ Partial | The API `GET /profiles/:id` exists, but the frontend has no page for it. |
| Workspaces | ✅ Implemented | Create, list, view, rename, delete. |
| Members and roles | ✅ Implemented | List, change role (owner only), remove, leave. |
| Invitations | ✅ Implemented | By username, valid 7 days, accept or decline. There is no "cancel invitation". |
| Task board | ✅ Implemented (REST) | Three columns, create/edit/delete, assignee, priority, due date. |
| Live task updates | ⚠️ Partial | The backend broadcasts `task.*` events, but the board does not listen for them. Other members see changes only after reloading the page. |
| Task ordering inside a column | ❌ Not implemented | A `position` column exists but nothing changes it. |
| Calendar | ⚠️ Partial | A date picker page; it does not show task due dates. |
| Workspace chat | ✅ Implemented | Live delivery plus saved history. |
| Direct messages | ✅ Implemented | Live delivery plus saved history. The list of conversations is stored in the browser (`localStorage`), not on the server. |
| Workspace presence | ✅ Implemented | Live list of members viewing the workspace. |
| Friends | ✅ Implemented | Request, accept, decline, cancel, remove. |
| Friends' online status | ❌ Not implemented | Spring knows who is online and NestJS knows who is friends with whom, but the two are not connected. |
| Notifications | ✅ Implemented | A live counter and a list of pending invitations and friend requests. There is no saved notification history. |
| Dashboard | ✅ Implemented | Stat cards (workspaces, tasks in progress, notifications) and the 5 most recent tasks. |
| Settings page | ❌ Not used | [`Settings.jsx`](../../src/frontend/src/pages/Settings.jsx) exists but no route uses it. |
| Privacy Policy / Terms of Service | ✅ Implemented | Short pages, linked from Login and Register. |
| Delete account / export my data | ❌ Not implemented | No endpoint. |
| Monitoring, alerts, backups | ✅ Implemented (operations) | Prometheus, Grafana, Blackbox, daily backups. See [chapter 10](10-deployment-and-operations.md). |

## 1.6 User journeys

```mermaid
---
title: A new team starts working in CollabLab
---
%% id: journey-new-team
journey
    section Owner
      Register and log in: 4: Owner
      Create a workspace: 5: Owner
      Invite a teammate by username: 4: Owner
    section Teammate
      Sees the bell counter change live: 5: Teammate
      Accepts the invitation: 5: Teammate
    section Together
      Create and assign tasks: 4: Owner, Teammate
      Chat in the workspace: 5: Owner, Teammate
      See who is online: 5: Owner, Teammate
```

The numbers (1–5) show how satisfying each step is for the user. Higher is better.

**Journey A: start a team.** A user registers, logs in, and lands on the Dashboard. They open *Workspaces*, create one, and automatically become its **owner** (and admin). On the *Members* page they invite a teammate by username.

**Journey B: join a team.** The invited user's bell counter goes up **without a page reload**. They open *Notifications*, accept, and the workspace appears in their list as a **member**.

**Journey C: daily work.** Members open the workspace. The sidebar shows who is online. They create tasks, assign them, and move them between columns. Members discuss the work in *Chats*, and messages appear instantly for everyone in the room.

**Journey D: social.** A user searches another user by exact username on *Friends* and sends a friend request. When it is accepted, they appear in each other's friend list. On *Messages*, any user can open a private conversation with another user by username.

## 1.7 Business rules

These rules are **enforced by the server**, so a client cannot get around them. Each rule names the file where it lives.

### Accounts and sessions — [`auth.service.ts`](../../src/backend/nestJS/src/auth/auth.service.ts), [`register.dto.ts`](../../src/backend/nestJS/src/auth/dto/register.dto.ts)
- Email and username are **unique**. Both are trimmed and stored in lowercase. A username cannot contain `@`.
- Passwords must be 8–72 characters and at most 72 bytes (a bcrypt limit). They are stored as a bcrypt hash (cost 10), never in plain text.
- A user logs in with **either** their email **or** their username.
- A session is a JWT valid for **24 hours**, kept in an `HttpOnly` cookie named `access_token`.

### Profiles — [`profiles.service.ts`](../../src/backend/nestJS/src/profiles/profiles.service.ts)
- When editing a profile, first and last names must be 3–20 characters and a display name 3–30 characters. Registration is less strict: names only need to be non-empty.
- Avatars must be JPEG, PNG or WebP and at most 2 MiB. The server checks both the declared type and the real file content (its "magic bytes"). It saves the file under a random UUID name and deletes the old avatar.

### Workspaces and membership — [`workspaces.service.ts`](../../src/backend/nestJS/src/workspaces/workspaces.service.ts)
- The creator becomes the **owner** and an **ADMIN** member in one database write.
- Membership ends with a **soft delete**: the `leftAt` date is set and the row is kept. If the user is invited again and accepts, the same row is reactivated as `MEMBER`.
- When a member leaves or is removed, **their assigned tasks in that workspace become unassigned**.
- The owner cannot leave, cannot be removed, and cannot have their role changed. To leave, the owner must delete the workspace.
- Deleting a workspace deletes its members, invitations, tasks and messages (database cascade).

### Invitations — [`invitations.service.ts`](../../src/backend/nestJS/src/invitations/invitations.service.ts)
- Only an **active admin** can invite, and only by **exact username**. The username is trimmed but not lowercased, while stored usernames are lowercase, so `Bob` does not find `bob`.
- You cannot invite yourself or someone who is already an active member. Only one pending invitation per user per workspace is allowed.
- Invitations **expire after 7 days**. Re-inviting the same person reuses and renews the same row.
- Only the invited user can accept or decline. Accepting creates (or reactivates) a `MEMBER` membership.

### Tasks — [`tasks.service.ts`](../../src/backend/nestJS/src/tasks/tasks.service.ts)
- A title is required. Priority is `LOW`, `MEDIUM` (default) or `HIGH`. Status is `TODO` (default), `IN_PROGRESS` or `DONE`.
- The assignee must be an active member of the workspace.
- A due date cannot be before **today**, where "today" is the calendar day in the `Africa/Casablanca` time zone.
- **Admins** and the **task creator** can change every field and delete the task. The **assignee** can only change the status. Other members can only read the task.

### Friends — [`friends.service.ts`](../../src/backend/nestJS/src/friends/friends.service.ts)
- There is one record per pair of users, whoever sent the request. You cannot friend yourself.
- After a request is declined or cancelled, either user can send a new request; it reuses the same record.
- Only the receiver can accept or decline. Only the sender can cancel. Either friend can remove the friendship, which deletes the record.

### Messages — [`messages.service.ts`](../../src/backend/nestJS/src/messages/messages.service.ts), [`EchoWebSocketHandler.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/EchoWebSocketHandler.java)
- A message must be 1–2000 characters after removing spaces at both ends.
- To post in a workspace chat, you must be an active member **and** your browser connection must have joined that workspace's room.
- A direct message can be sent to **any existing user**. Friendship is not required.
- Messages cannot be edited or deleted. History endpoints return **all** messages, with no paging.

### Presence — [`WorkspaceRoomRegistry.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/presence/workspace/WorkspaceRoomRegistry.java)
- A user is "online in a workspace" while **at least one** of their browser connections has joined that room. Opening a second tab does not send a second "online" event, and closing one of two tabs does not send "offline".

## 1.8 Roles and permissions

There are **two kinds of role**:
- **Workspace roles** are stored in the database: `ADMIN` or `MEMBER`, plus the owner, identified by `Workspace.owner_id`.
- **Task relationships** come from the task itself: the creator (`createdById`) and the assignee (`assign_id`).

| Action | Member | Admin (not owner) | Owner |
| --- | :---: | :---: | :---: |
| View workspace, members, tasks, chat history | ✅ | ✅ | ✅ |
| Join the live room, chat, see presence | ✅ | ✅ | ✅ |
| Create a task | ✅ | ✅ | ✅ |
| Edit every field of a task | Only tasks they created | ✅ all tasks | ✅ all tasks |
| Change status of a task assigned to them | ✅ | ✅ | ✅ |
| Delete a task | Only tasks they created | ✅ all tasks | ✅ all tasks |
| Invite a user | ❌ | ✅ | ✅ |
| Remove a `MEMBER` | ❌ | ✅ | ✅ |
| Remove an `ADMIN` | ❌ | ❌ | ✅ |
| Change a member's role | ❌ | ❌ | ✅ |
| Rename or describe the workspace | ❌ | ❌ | ✅ |
| Delete the workspace | ❌ | ❌ | ✅ |
| Leave the workspace | ✅ | ✅ | ❌ (must delete instead) |

The frontend hides buttons the user cannot use (for example in [`Members.jsx`](../../src/frontend/src/pages/Members.jsx) and [`Tasks.jsx`](../../src/frontend/src/pages/Tasks.jsx)), but the server checks every action again.

## 1.9 How the features work together

```mermaid
---
title: How the product features depend on each other
---
%% id: feature-map
flowchart TB
    A[Account and session] --> P[Profile and avatar]
    A --> W[Workspaces]
    A --> F[Friends]
    W --> M[Members and roles]
    M --> I[Invitations]
    I -- "accepted invitation creates a membership" --> M
    M --> T[Task board]
    M --> C[Workspace chat]
    M --> PR[Workspace presence]
    F --> DM[Direct messages]
    A --> DM
    I -- "live counter" --> N[Notifications]
    F -- "live counter" --> N
    T --> D[Dashboard]
    W --> D
    N --> D

    classDef core fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef live fill:#DCF2E4,stroke:#1F7A4D,color:#123D27
    class A,P,W,M,I,T,F,D core
    class C,PR,DM,N live
```

**Blue** features are plain REST features: the browser asks NestJS and waits for the answer. **Green** features also depend on the live WebSocket connection through Spring Boot. Membership is the central idea: almost every workspace feature first asks "is this user an active member of this workspace?"
