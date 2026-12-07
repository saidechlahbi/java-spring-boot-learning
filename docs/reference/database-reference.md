# Database reference

> **Back to:** [documentation home](../README.md) · **Explained in:** [7. Database design](../architecture/07-database-design.md) (ER diagram, delete behaviour, life cycles)

This page is a column-by-column dictionary of the PostgreSQL 18 database. Sources:
- [`schema.prisma`](../../src/backend/nestJS/prisma/schema.prisma)
- the SQL migrations in [`prisma/migrations/`](../../src/backend/nestJS/prisma/migrations)

Only NestJS (through Prisma) reads and writes these tables.

Legend:
- **PK** primary key
- **FK** foreign key
- **UQ** unique
- `?` nullable
- ⚠️ the column exists but no code uses it

## Enums

| Enum | Values | Used by |
| --- | --- | --- |
| `WorkspaceRole` | `ADMIN`, `MEMBER` | `WorkspaceMember.role` |
| `InvitationStatus` | `PENDING`, `ACCEPTED`, `DECLINED`, `CANCELLED` ⚠️ (never set) | `Invitation.status` |
| `FriendshipStatus` | `PENDING`, `ACCEPTED`, `DECLINED`, `CANCELLED` | `Friendship.status` |
| `TaskStatus` | `TODO`, `IN_PROGRESS`, `DONE` | `Task.status` |
| `TaskPriority` | `LOW`, `MEDIUM`, `HIGH` | `Task.priority` |

## `User`

| Column | Type | Rules | Meaning |
| --- | --- | --- | --- |
| `id` | int | PK, auto | User id; also the JWT `sub` |
| `firstName`, `lastName` | text | required | Names |
| `displayName` | text? | | Optional public name (3–30 when edited) |
| `avatarUrl` | text? | | Path under `/uploads/avatars/` |
| `username` | text | UQ | Lowercase login name, no `@` |
| `email` | text | UQ | Lowercase email |
| `password_hash` | text | required | bcrypt hash (`bcryptjs`) |
| `createdAt`, `updatedAt` | timestamp | defaults | Audit times |

## `Workspace`

| Column | Type | Rules | Meaning |
| --- | --- | --- | --- |
| `id` | int | PK | |
| `name` | text | required (1–100 in the DTO) | |
| `description` | text? | ≤ 500 in the DTO | |
| `owner_id` | int | FK → `User.id`, **RESTRICT**, indexed | The creator. The only user who can rename, delete or change roles. |
| `createdAt`, `updatedAt` | timestamp | | |

## `WorkspaceMember`

| Column | Type | Rules | Meaning |
| --- | --- | --- | --- |
| `id` | int | PK | |
| `workspace_id` | int | FK → `Workspace.id`, **CASCADE** | |
| `user_id` | int | FK → `User.id`, RESTRICT, indexed | |
| `role` | `WorkspaceRole` | default `MEMBER` | The owner is created as `ADMIN` |
| `joinedAt` | timestamp | default now | |
| `leftAt` | timestamp? | | **Soft delete.** `null` = active member. Leave and removal set it to the current time, and accepting a new invitation sets it back to `null`. Every access check filters on `leftAt: null`. |
| `createdAt`, `updatedAt` | timestamp | | |

Unique `(workspace_id, user_id)`. This pair is the **target of the composite foreign keys** from `Task` and `Message`.

## `Invitation`

| Column | Type | Rules | Meaning |
| --- | --- | --- | --- |
| `id` | int | PK | |
| `workspace_id` | int | FK → `Workspace.id`, **CASCADE** | |
| `invitedById` | int | FK → `User.id`, RESTRICT | The admin who invited |
| `inviteeId` | int | FK → `User.id`, RESTRICT | |
| `status` | `InvitationStatus` | default `PENDING` | |
| `expiresAt` | timestamp | required | Expired invitations cannot be accepted |
| `respondedAt` | timestamp? | | Set on accept or decline |
| `token_hash` | text? | UQ | ⚠️ unused (left from a link-based design) |
| `createdAt`, `updatedAt` | timestamp | | |

Unique `(workspace_id, inviteeId)`: one invitation row per user per workspace. It is reused when the user is invited again. Index `(inviteeId, status)`.

## `Task`

| Column | Type | Rules | Meaning |
| --- | --- | --- | --- |
| `id` | int | PK | |
| `workspace_id` | int | FK → `Workspace.id`, **CASCADE** | |
| `createdById` | int | FK → `User.id`, RESTRICT | Creator. May edit or delete the task. |
| `assign_id` | int? | composite FK `(workspace_id, assign_id)` → `WorkspaceMember(workspace_id, user_id)`, `NO ACTION`, **DEFERRABLE INITIALLY DEFERRED** | Assignee. Must be a member of the same workspace. |
| `title` | text | required | |
| `description` | text? | | |
| `status` | `TaskStatus` | default `TODO` | |
| `priority` | `TaskPriority` | default `MEDIUM` | |
| `dueAt` | timestamp? | not in the past (checked in the service) | |
| `position` | int | default 0 | ⚠️ never written (no ordering feature) |
| `createdAt`, `updatedAt` | timestamp | | |

Indexes:
- `(workspace_id, status, position, id)`
- `(workspace_id, dueAt, id)`
- `(workspace_id, assign_id)`
- `(createdById)`

## `Message` (workspace chat)

| Column | Type | Rules | Meaning |
| --- | --- | --- | --- |
| `id` | int | PK | |
| `workspace_id` | int | FK → `Workspace.id`, **CASCADE** | |
| `user_id` | int | composite FK `(workspace_id, user_id)` → `WorkspaceMember`, `NO ACTION`, **DEFERRABLE INITIALLY DEFERRED** | Author; must be a member when the message is written |
| `body` | text | required (1–2000 after trim, in the DTO) | Message text |
| `createdAt` | timestamp | | |
| `updatedAt` | timestamp | | ⚠️ messages are never edited |

Indexes:
- `(workspace_id, createdAt, id)`, for history in order
- `(workspace_id, user_id)`

## `DirectMessage`

| Column | Type | Rules | Meaning |
| --- | --- | --- | --- |
| `id` | int | PK | |
| `senderUserId` | int | FK → `User.id`, RESTRICT | |
| `recipientUserId` | int | FK → `User.id`, RESTRICT | |
| `text` | text | 1–2000 after trim, in the DTO | |
| `createdAt` | timestamp | | |

Indexes:
- `(senderUserId, recipientUserId, createdAt, id)`
- `(recipientUserId, createdAt, id)`

## `Friendship`

| Column | Type | Rules | Meaning |
| --- | --- | --- | --- |
| `id` | int | PK | |
| `userLowId` | int | FK → `User.id`, CASCADE | The smaller of the two user ids |
| `userHighId` | int | FK → `User.id`, CASCADE | The larger one |
| `requestedById` | int | FK → `User.id`, CASCADE | Who sent the request |
| `status` | `FriendshipStatus` | default `PENDING` | |
| `respondedAt` | timestamp? | | |
| `createdAt`, `updatedAt` | timestamp | | |

Constraints:
- `CHECK (userLowId < userHighId)`
- `CHECK (requestedById IN (userLowId, userHighId))`
- Unique `(userLowId, userHighId)`: one row per pair of users, whoever asked first.

Indexes:
- `(userLowId, status)`
- `(userHighId, status)`
- `(requestedById, status)`

## Delete rules at a glance

| When this is deleted | What happens |
| --- | --- |
| `Workspace` | Its members, invitations, tasks and messages are deleted (**CASCADE**). The deferred keys let the cascade finish in any order. |
| `WorkspaceMember` (leave or removal) | The row is **not** deleted: `leftAt` is set (soft delete) and the user's task assignments in that workspace are cleared. This keeps their old chat messages valid. See [7.4](../architecture/07-database-design.md#74-delete-behaviour). |
| `User` | Blocked (**RESTRICT**) as soon as the user owns a workspace, is a member, sent a DM, created a task or has invitations. There is no delete-account feature. |

## Migrations

There are 15 migrations, from `20260926212631_init` to `20261206120000_remove_oauth_identity`. The history (OAuth added and removed, notes and whiteboard removed, messaging simplified) is told in [7.7](../architecture/07-database-design.md#77-migration-history).

Commands:
- `prisma migrate deploy` runs in the one-shot `prisma-migrate` container at startup ([10.2](../architecture/10-deployment-and-operations.md#102-startup-order)).
- Local scripts are in [`scripts/db.sh`](../../scripts/db.sh).
