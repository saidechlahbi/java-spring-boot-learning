# 7. Database design

> **Previous:** [6. Frontend](06-frontend-architecture.md) · **Next:** [8. Communication architecture](08-communication-architecture.md)
> **Source of truth:** [`schema.prisma`](../../src/backend/nestJS/prisma/schema.prisma) plus the SQL in [`prisma/migrations/`](../../src/backend/nestJS/prisma/migrations) · **Column dictionary:** [database reference](../reference/database-reference.md)

## 7.1 Overview

| Fact | Value |
| --- | --- |
| Engine | PostgreSQL 18 (container `db`, volume `postgres_data`) |
| Owner | **NestJS only**, through Prisma 7 and the `pg` driver adapter |
| Tables | 8: `User`, `Workspace`, `WorkspaceMember`, `Invitation`, `Task`, `Message`, `DirectMessage`, `Friendship` |
| Enums | `WorkspaceRole`, `InvitationStatus`, `FriendshipStatus`, `TaskStatus`, `TaskPriority` |
| Schema changes | Prisma Migrate: 15 SQL migrations, applied at startup by the one-shot `prisma-migrate` service (`prisma migrate deploy`) |
| Naming | Table names are the Prisma model names (PascalCase, quoted in SQL: `"Task"`). Column names **mix** `snake_case` (`workspace_id`, `user_id`, `owner_id`, `assign_id`, `password_hash`) and `camelCase` (`createdById`, `inviteeId`, `userLowId`). |

Some rules **cannot be written in `schema.prisma`** and exist only in the migration SQL: two `CHECK` constraints and two `DEFERRABLE` foreign keys. This chapter shows both sources together.

## 7.2 Entity–relationship diagram

```mermaid
---
title: CollabLab database (PostgreSQL)
---
%% id: database-er
erDiagram
    User {
        int id PK
        string firstName
        string lastName
        string displayName "nullable"
        string avatarUrl "nullable"
        string username UK
        string email UK
        string password_hash "bcrypt"
        datetime createdAt
        datetime updatedAt
    }
    Workspace {
        int id PK
        string name
        int owner_id FK "→ User"
        string description "nullable"
        datetime createdAt
        datetime updatedAt
    }
    WorkspaceMember {
        int id PK
        WorkspaceRole role "ADMIN | MEMBER"
        int workspace_id FK "UK with user_id"
        int user_id FK
        datetime joinedAt
        datetime leftAt "null = active"
        datetime createdAt
        datetime updatedAt
    }
    Invitation {
        int id PK
        int workspace_id FK "UK with inviteeId"
        string token_hash UK "nullable, never set"
        InvitationStatus status
        datetime expiresAt
        datetime respondedAt "nullable"
        int invitedById FK
        int inviteeId FK
        datetime createdAt
        datetime updatedAt
    }
    Task {
        int id PK
        int workspace_id FK
        int createdById FK "→ User"
        int assign_id FK "nullable → member"
        string title
        string description "nullable"
        TaskStatus status "default TODO"
        TaskPriority priority "default MEDIUM"
        datetime dueAt "nullable"
        int position "default 0, never changed"
        datetime createdAt
        datetime updatedAt
    }
    Message {
        int id PK
        string body
        int workspace_id FK
        int user_id FK "→ member"
        datetime createdAt
        datetime updatedAt
    }
    DirectMessage {
        int id PK
        int senderUserId FK
        int recipientUserId FK
        string text
        datetime createdAt
    }
    Friendship {
        int id PK
        int userLowId FK "CHECK low < high"
        int userHighId FK
        int requestedById FK "CHECK in pair"
        FriendshipStatus status
        datetime respondedAt "nullable"
        datetime createdAt
        datetime updatedAt
    }

    User ||--o{ Workspace : "owns"
    User ||--o{ WorkspaceMember : "has memberships"
    Workspace ||--o{ WorkspaceMember : "has members"
    Workspace ||--o{ Invitation : "has invitations"
    User ||--o{ Invitation : "sends (invitedById)"
    User ||--o{ Invitation : "receives (inviteeId)"
    Workspace ||--o{ Task : "contains"
    User ||--o{ Task : "creates (createdById)"
    WorkspaceMember |o--o{ Task : "is assigned (workspace_id, assign_id)"
    Workspace ||--o{ Message : "contains"
    WorkspaceMember ||--o{ Message : "writes (workspace_id, user_id)"
    User ||--o{ DirectMessage : "sends"
    User ||--o{ DirectMessage : "receives"
    User ||--o{ Friendship : "lower id of pair"
    User ||--o{ Friendship : "higher id of pair"
    User ||--o{ Friendship : "requested"
```

**How to read the cardinality symbols:**
- `||--o{` means "one … to zero or many".
- `|o--o{` means "zero or one … to zero or many". A task may have no assignee.
- `PK` is the primary key, `FK` a foreign key, and `UK` a unique column.

## 7.3 The relationships and why they exist

| Relationship | Why it exists |
| --- | --- |
| **User → Workspace (`owner_id`)** | Marks the single owner, who alone can rename, delete and manage roles. The owner **also** has a `WorkspaceMember` row with role `ADMIN`, so "owner" is stored in two places. |
| **User ↔ Workspace through `WorkspaceMember`** | Many-to-many: a user joins many workspaces, and a workspace has many users. The join table carries the **role** and the membership period (`joinedAt`, `leftAt`). The pair `(workspace_id, user_id)` is unique: one row per user per workspace, ever. |
| **Invitation → Workspace, inviter, invitee** | Records who invited whom where, and in what state. `(workspace_id, inviteeId)` is unique, so re-inviting someone **renews** the same row. |
| **Task → Workspace** | Every task belongs to exactly one workspace and disappears with it. |
| **Task → User (`createdById`)** | The creator has edit and delete rights. It points to `User` rather than to a membership, so the creator stays known even after they leave. |
| **Task → WorkspaceMember (`workspace_id`, `assign_id`)** | A **composite** foreign key to `(workspace_id, user_id)`. The database itself guarantees that **the assignee is a member of the same workspace** as the task. |
| **Message → WorkspaceMember (`workspace_id`, `user_id`)** | Same idea: the database guarantees that a chat message's author is a member of **that** workspace. |
| **DirectMessage → User ×2** | A private message between two users. It is not linked to any workspace or friendship. |
| **Friendship → User ×3** | `userLowId`/`userHighId` store the pair in a fixed order, so **one row represents both directions**. `requestedById` says who asked. |

### Why the friendship pair is ordered

If the table stored `(requester, receiver)`, the pairs A→B and B→A could both exist. Storing `(min(id), max(id))` together with a **unique constraint** and the check `"userLowId" < "userHighId"` makes duplicates impossible, and the check also blocks self-friendship. Example: users 7 and 3 are stored as `userLowId = 3`, `userHighId = 7`.

### Why two foreign keys are `DEFERRABLE INITIALLY DEFERRED`

Deleting a workspace cascades to its members, tasks and messages. A message, however, also references a **membership**. During the cascade, PostgreSQL might delete the membership **before** the message and then report "a message still references this membership". Making the `Message → WorkspaceMember` and `Task → WorkspaceMember` foreign keys **deferred** moves the check to `COMMIT`, when all cascaded rows are already gone. Prisma cannot express this, so migration [`20261109081716_workspace_delete_cascade`](../../src/backend/nestJS/prisma/migrations/20261109081716_workspace_delete_cascade/migration.sql) writes it in SQL. [`tests/workspace-cascade.sql`](../../tests/workspace-cascade.sql) tests it.

## 7.4 Delete behaviour

| Foreign key | On delete | Effect |
| --- | --- | --- |
| `WorkspaceMember.workspace_id`, `Invitation.workspace_id`, `Task.workspace_id`, `Message.workspace_id` | **CASCADE** | Deleting a workspace deletes everything inside it |
| `Message(workspace_id,user_id)`, `Task(workspace_id,assign_id)` → `WorkspaceMember` | NO ACTION, **deferred** | A membership with messages or assigned tasks cannot be deleted on its own; memberships are soft-deleted instead |
| `Friendship.userLowId/userHighId/requestedById` | **CASCADE** | Deleting a user would delete their friendships |
| `Workspace.owner_id`, `WorkspaceMember.user_id`, `Invitation.invitedById/inviteeId`, `Task.createdById`, `DirectMessage.sender/recipient` | **RESTRICT** | A user who owns a workspace, has a membership, created a task or exchanged a DM **cannot be deleted** |

In practice, **users can never be deleted**. No endpoint does it, and the `RESTRICT` keys would block most deletions anyway. "Delete my account" would need a design decision: anonymize the user, or cascade.

## 7.5 Indexes

Every index matches a real query:

| Table | Index | Serves |
| --- | --- | --- |
| `User` | unique `email`, unique `username` | Login by email or username, registration duplicate check, user search |
| `WorkspaceMember` | unique `(workspace_id, user_id)` · `(user_id)` | Membership checks (the most frequent query) · "my workspaces" |
| `Workspace` | `(owner_id)` | Owner lookups |
| `Invitation` | unique `(workspace_id, inviteeId)` · `(inviteeId, status)` · unique `token_hash` | One invitation per pair · "my pending invitations" |
| `Task` | `(workspace_id, status, position, id)` · `(workspace_id, dueAt, id)` · `(workspace_id, assign_id)` · `(createdById)` | Board columns · due-date views · unassign on leave · creator lookups |
| `Message` | `(workspace_id, createdAt, id)` · `(workspace_id, user_id)` | Chat history in order · membership foreign key |
| `DirectMessage` | `(senderUserId, recipientUserId, createdAt, id)` · `(recipientUserId, createdAt, id)` | Conversation history in order |
| `Friendship` | unique `(userLowId, userHighId)` · `(userLowId, status)` · `(userHighId, status)` · `(requestedById, status)` | One row per pair · "my friends / my requests" |

The history indexes end with `(createdAt, id)`, which is the shape needed for **cursor pagination**. The API does not paginate yet, but the indexes are ready for it.

## 7.6 Status life cycles

```mermaid
---
title: Invitation status life cycle
---
%% id: invitation-states
stateDiagram-v2
    [*] --> PENDING: admin invites (row created)
    PENDING --> ACCEPTED: invitee accepts before expiresAt<br/>→ membership created or reactivated
    PENDING --> DECLINED: invitee declines
    PENDING --> PENDING: expired (expiresAt passed)<br/>status stays PENDING, hidden from lists
    ACCEPTED --> PENDING: re-invited after the user left
    DECLINED --> PENDING: re-invited (same row renewed)
    note right of PENDING
        Valid for 7 days.
        CANCELLED exists in the enum
        but no code sets it.
    end note
```

```mermaid
---
title: Friendship status life cycle
---
%% id: friendship-states
stateDiagram-v2
    [*] --> PENDING: A sends a request
    PENDING --> ACCEPTED: receiver accepts
    PENDING --> DECLINED: receiver declines
    PENDING --> CANCELLED: sender cancels
    DECLINED --> PENDING: either user sends again
    CANCELLED --> PENDING: either user sends again
    ACCEPTED --> [*]: either user removes → row deleted
```

```mermaid
---
title: Task status and membership life cycles
---
%% id: task-membership-states
stateDiagram-v2
    state "Task status" as TS {
        [*] --> TODO
        TODO --> IN_PROGRESS
        IN_PROGRESS --> DONE
        DONE --> TODO
        TODO --> DONE
        IN_PROGRESS --> TODO
        DONE --> IN_PROGRESS
    }
    state "Membership" as MS {
        [*] --> Active: workspace created (ADMIN) or invitation accepted (MEMBER)
        Active --> Left: leave or removed → leftAt = now, tasks unassigned
        Left --> Active: new invitation accepted → leftAt = null, role MEMBER
    }
```

Task status can move **freely** between the three values. No transition is forbidden. Who may change it is decided by the permission rules in [chapter 1](01-project-overview.md#18-roles-and-permissions).

## 7.7 Migration history

| Migration | Change |
| --- | --- |
| `20260926212631_init` | First tables: `User`, `Workspace`, `WorkspaceMember`, `Invitation`, `Task`, `Message`, `Channel`, `Note`, `Whiteboard` |
| `20261005151443_add_new_fields` | `User.firstName`, `lastName`, `username` (unique) |
| `20261018181446_add_oauth` | `OAuthIdentity` table (later removed) |
| `20261018190200_facultatif` | Names made optional (for OAuth users) |
| `20261026004918_add_user_timestamps` | `User.createdAt/updatedAt` |
| `20261026014242_add_workspace_details` | `Workspace.description`, timestamps |
| `20261026042910_complete_workspace_schema` | Enums, invitation fields, composite membership keys, all main indexes |
| `20261028205705_remove_whiteboard` | Drops `Whiteboard` |
| `20261031190706_add_displayname` | `User.displayName` |
| `20261101111755_add_avatarurl` | `User.avatarUrl` |
| `20261109081716_workspace_delete_cascade` | Workspace cascades and the **deferred** membership foreign keys |
| `20261115211644_add_friendships` | `Friendship` with the two `CHECK` constraints |
| `20261116203200_remove_notes` | Drops `Note` |
| `20261118000000_simplify_messaging` | Drops `Channel` (one chat per workspace), adds `DirectMessage` |
| `20261206120000_remove_oauth_identity` | Drops `OAuthIdentity`; password and names become required again (it refuses to run if any user has nulls) |

Developers create a new migration with `make migration NAME=…`, which **only generates** the SQL for review. It is applied on the next `make up`.

## 7.8 Design remarks

| Remark | Detail |
| --- | --- |
| Unused columns | `Invitation.token_hash` (never written), `Task.position` (always 0), `Message.updatedAt` (messages cannot be edited), enum value `InvitationStatus.CANCELLED` |
| Duplicated ownership | The owner is both `Workspace.owner_id` and an `ADMIN` membership. The code keeps them consistent (the owner cannot leave or be demoted). |
| No "completed at" for tasks | Statistics over time (tasks completed per day) cannot be computed exactly. Only `updatedAt` exists. |
| Text without length limits in SQL | `TEXT` columns. Length limits are enforced only by DTOs (for example 2000 characters for messages). |
| Time zone | `TIMESTAMP(3)` without time zone; Prisma writes UTC. |
