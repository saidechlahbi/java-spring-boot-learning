# 4. NestJS backend — the business core

> **Previous:** [3. High-level architecture](03-high-level-architecture.md) · **Next:** [5. Spring real-time backend](05-backend-spring-realtime.md)
> **Code:** [`src/backend/nestJS/`](../../src/backend/nestJS) · **Full request/response examples:** [REST contract](../contracts/rest-api.md)

## 4.1 Responsibility

NestJS is the **only** service that:
- stores and reads application data (PostgreSQL through Prisma) and avatar files;
- applies business rules: who can do what, and with which values;
- issues login sessions (JWTs).

It answers the browser's REST calls. It also answers Spring's internal calls about membership and message saving, and it tells Spring when something changed.

| Fact | Value |
| --- | --- |
| Framework | NestJS 12 (Express platform), TypeScript, ES modules (imports end in `.js`) |
| ORM | Prisma 7, with the `@prisma/adapter-pg` driver adapter; client generated into `generated/prisma` |
| Auth | `@nestjs/jwt`, `@nestjs/passport` + `passport-jwt`, `bcryptjs` |
| Validation | `class-validator` + `class-transformer` (DTOs) |
| Tests | Vitest: unit tests in `test/*.spec.ts`, end-to-end tests in `test/*.e2e-spec.ts` |
| Port | `3000` inside Docker (`PORT`) |

## 4.2 Startup — what `main.ts` sets up

[`src/main.ts`](../../src/backend/nestJS/src/main.ts) creates the app from `AppModule` and adds, in this order:

1. **Static files:** `/uploads/avatars/*` is served from `./uploads/avatars`. Nginx forwards this path to NestJS **without** the `/api` prefix.
2. **`cookie-parser`:** fills `req.cookies` so the JWT strategy can read `access_token`.
3. **CORS:** only for the Vite development server (`http://localhost:5173`, `http://127.0.0.1:5173`), with credentials allowed. In Docker the browser and API share one origin through Nginx, so CORS is not involved.
4. **Global `ValidationPipe`:**
   - `whitelist` removes properties a DTO does not declare;
   - `forbidNonWhitelisted` rejects the request (400) instead of removing them silently;
   - `transform` turns the body into a DTO instance;
   - `stopAtFirstError` returns one error per field.
5. **Listen:** on `PORT` (default 3000).

[`src/app.module.ts`](../../src/backend/nestJS/src/app.module.ts) loads `ConfigModule` as **global**, reading `../../.env` (or `../../.env.test` when `NODE_ENV=test`), and imports the ten feature modules. It also creates an `ObserveModule` from `@nestjs/observe`, but **never imports it**, so it has no effect.

## 4.3 Module structure

```mermaid
---
title: NestJS module dependency graph
---
%% id: nestjs-modules
flowchart TB
    App["AppModule"]
    Config["ConfigModule<br/>(global)"]
    Prisma["PrismaModule<br/>exports PrismaService"]
    Auth["AuthModule<br/>exports JwtStrategy, PassportModule"]
    Realtime["RealtimeModule<br/>exports RealtimeService"]
    Health["HealthModule"]
    Profiles["ProfilesModule"]
    Workspaces["WorkspacesModule<br/>(+ RealtimeInternalGuard)"]
    Invitations["InvitationsModule"]
    Tasks["TasksModule"]
    Friends["FriendsModule"]
    Messages["MessagesModule"]

    App --> Config & Health & Auth & Prisma & Profiles & Workspaces & Invitations & Tasks & Friends & Messages & Realtime
    Health --> Prisma
    Auth --> Prisma
    Profiles --> Prisma & Auth
    Workspaces --> Prisma & Auth & Realtime
    Invitations --> Prisma & Auth & Realtime
    Tasks --> Prisma & Auth & Realtime
    Friends --> Prisma & Auth & Realtime
    Messages --> Prisma & Auth
    Messages -. "reuses the guard class" .-> Workspaces

    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    classDef infra fill:#ECEBF5,stroke:#5B5B7A,color:#24243A
    class Health,Profiles,Workspaces,Invitations,Tasks,Friends,Messages nestc
    class App,Config,Prisma,Auth,Realtime infra
```

**Purple** modules are shared infrastructure; **red** modules are business features. Each feature module follows the same shape: a **controller** for the HTTP routes, a **service** for the rules and database work, and **DTOs** for input validation. There is no separate "repository" class: services call `PrismaService` directly, and the generated Prisma client plays the role of the repository layer.

| Module | Folder | Controller routes | Service | DTOs | Calls Spring? |
| --- | --- | --- | --- | --- | --- |
| Health | [`health/`](../../src/backend/nestJS/src/health) | `GET /health`, `GET /health/database` | — (controller uses Prisma) | — | no |
| Auth | [`auth/`](../../src/backend/nestJS/src/auth) | `POST /auth/register`, `POST /auth/login`, `GET /auth/me`, `POST /auth/logout` | `AuthService` | `CreateRegistrationDto`, `CreateLoginDto` | no |
| Profiles | [`profiles/`](../../src/backend/nestJS/src/profiles) | `GET /profiles/search`, `GET /profiles/me`, `GET /profiles/:id`, `PATCH /profiles/me`, `POST·DELETE /profiles/me/avatar` | `ProfileService` | `SearchUsersDto`, `UpdateProfileDto` | no |
| Workspaces | [`workspaces/`](../../src/backend/nestJS/src/workspaces) | workspace CRUD, members, leave, role, remove, **internal access check** | `WorkspacesService` | `CreateWorkspaceDto`, `UpdateWorkspaceDto`, `UpdateMemberRoleDto` | revoke member, revoke workspace |
| Invitations | [`invitations/`](../../src/backend/nestJS/src/invitations) | `POST /workspaces/:id/invitations`, `GET /invitations/me`, `POST /invitations/:id/accept·decline` | `InvitationsService` | `CreateInvitationDto` | notify invitee |
| Tasks | [`tasks/`](../../src/backend/nestJS/src/tasks) | `POST·GET /workspaces/:workspaceId/tasks`, `PATCH·DELETE …/:taskId` | `TasksService` | `CreateTaskDto`, `UpdateTaskDto` | publish `task.*` |
| Friends | [`friends/`](../../src/backend/nestJS/src/friends) | `/friends`, `/friends/requests…` (7 routes) | `FriendsService` | `CreateFriendDto` | notify on new request |
| Messages | [`messages/`](../../src/backend/nestJS/src/messages) | 2 browser history routes + **2 internal save routes** | `MessagesService` | `CreateDirectMessageDto`, `CreateWorkspaceMessageDto` | no (Spring calls it) |
| Realtime | [`realtime/`](../../src/backend/nestJS/src/realtime) | — | `RealtimeService` | — | it **is** the Spring client |
| Prisma | [`prisma/`](../../src/backend/nestJS/src/prisma) | — | `PrismaService` | — | — |

The complete route list, with authentication, bodies and responses, is in the [API reference](../reference/api-reference.md).

## 4.4 Main classes

```mermaid
---
title: NestJS services and infrastructure classes
---
%% id: nestjs-classes
classDiagram
    direction LR
    class PrismaService {
      <<PrismaClient>>
      +constructor(ConfigService)
    }
    class AuthService {
      +register(dto)
      +login(dto) access_token
      +createAccessToken(userId, username)
      +getUserInfo(userId)
    }
    class JwtStrategy {
      <<PassportStrategy jwt>>
      cookie access_token → validate(payload)
      returns userId, username
    }
    class JwtAuthGuard {
      <<AuthGuard jwt>>
    }
    class RealtimeInternalGuard {
      <<CanActivate>>
      checks X-Realtime-Internal-Secret
    }
    class RealtimeService {
      -sendRequestWithRetry(url, body)
      +publishEvent(payload)
      +revokeWorkspaceAccess(workspaceId, userId)
      +revokeWorkspace(workspaceId)
      +notifyUser(userId, type)
    }
    class WorkspacesService {
      +createWorkspace() +getAllWorkspaces()
      +getWorkspace() +modifyWorkspace() +deleteWorkspace()
      +getWorkspaceMembers() +leaveWorkspace()
      +removeMember() +updateMemberRole()
      +getWorkspaceAccess()
    }
    class InvitationsService {
      +createInvitation() +getMyInvitations()
      +acceptInvitation() +declineInvitation()
    }
    class TasksService {
      +createTask() +getWorkspaceTasks()
      +updateTask() +deleteTask()
      -validateDueDate()
    }
    class FriendsService {
      +sendFriendRequest() +getFriendRequests()
      +acceptFriendRequest() +declineFriendRequest()
      +cancelFriendRequest() +getFriends() +removeFriendship()
    }
    class MessagesService {
      +createDirectMessage() +getDirectMessages()
      +createWorkspaceMessage() +getWorkspaceMessages()
    }
    class ProfileService {
      +getUserByUsername() +getUserProfile() +getProfile()
      +modifyProfile() +uploadAvatar() +deleteAvatar()
    }
    JwtAuthGuard ..> JwtStrategy : uses
    AuthService --> PrismaService
    ProfileService --> PrismaService
    MessagesService --> PrismaService
    WorkspacesService --> PrismaService
    WorkspacesService --> RealtimeService
    InvitationsService --> PrismaService
    InvitationsService --> RealtimeService
    TasksService --> PrismaService
    TasksService --> RealtimeService
    FriendsService --> PrismaService
    FriendsService --> RealtimeService
```

Every arrow is **constructor injection**: NestJS creates one instance of each provider and passes it to the classes that list it in their constructor. See *Dependency injection* in the [glossary](../reference/technical-glossary.md#dependency-injection-di).

## 4.5 Life of a request

```mermaid
---
title: What happens to PATCH /api/workspaces/2/tasks/15 inside NestJS
---
%% id: nestjs-request-lifecycle
sequenceDiagram
    autonumber
    participant N as Nginx
    participant MW as Middleware<br/>(cookie-parser)
    participant G as JwtAuthGuard<br/>+ JwtStrategy
    participant P as Pipes<br/>ParseIntPipe · ValidationPipe
    participant C as TasksController
    participant S as TasksService
    participant DB as PostgreSQL (Prisma)
    participant R as RealtimeService
    N->>MW: PATCH /workspaces/2/tasks/15 (prefix /api removed)
    MW->>G: req.cookies.access_token
    alt token missing, invalid or expired
        G-->>N: 401 Unauthorized
    end
    G->>P: req.user = {userId, username}
    P->>P: "2" → 2, "15" → 15, body → UpdateTaskDto
    alt invalid id or body
        P-->>N: 400 {message: [...]}
    end
    P->>C: updateTask(req, 2, 15, dto)
    C->>S: updateTask(userId, 2, 15, dto)
    S->>DB: BEGIN · lock workspace (FOR KEY SHARE) · lock memberships and task (FOR UPDATE)
    S->>S: role / creator / assignee rules
    S->>DB: UPDATE "Task" · COMMIT
    S->>R: publishEvent({event: "task.updated", workspaceId: 2, data: {task}})
    R-->>S: ok (or error, which is logged and ignored)
    S-->>C: {updatedTask}
    C-->>N: 200 JSON
```

A thrown `HttpException` (`NotFoundException`, `ForbiddenException`, `ConflictException`…) is turned into JSON by NestJS's built-in exception filter: `{ "statusCode": 403, "message": "...", "error": "Forbidden" }`. Any other error becomes `500`. The project has no custom exception filter or interceptor.

## 4.6 Patterns used in the services

| Pattern | What it means | Where |
| --- | --- | --- |
| **Controller → Service → Prisma** | Controllers only read HTTP input (params, `req.user`, DTOs). Services hold all rules. | Every module |
| **Guard per route or controller** | `@UseGuards(JwtAuthGuard)` for users, `@UseGuards(RealtimeInternalGuard)` for Spring | Controllers |
| **DTO validation** | Decorators such as `@IsString()` and `@MaxLength()` describe valid input; `@Transform()` trims or lowercases first | `*/dto/*.ts` |
| **`PartialType`** | An "update" DTO is the "create" DTO with every field optional | `UpdateWorkspaceDto`, `UpdateTaskDto` |
| **Transaction + row locks** | `prisma.$transaction(async tx => …)` with raw `SELECT … FOR KEY SHARE` on the workspace and `FOR UPDATE` on memberships and tasks, so concurrent deletes, leaves and edits cannot interleave badly | `TasksService`, `InvitationsService` |
| **Conditional update ("optimistic check")** | `update({ where: { id, status: 'PENDING' } })`: if the row changed in the meantime, Prisma throws `P2025`, and the service answers `409 Conflict` | Friends, invitations, tasks |
| **Unique constraint as a guard** | Prisma error `P2002` (unique violation) becomes `409 Conflict` | Auth register, invitations, friends |
| **Side effect after commit** | Spring is called **after** the transaction, and failures are only logged | Tasks, workspaces, invitations, friends |
| **Soft delete** | Membership ends with `leftAt = now()`; queries filter `leftAt: null` | Workspaces, tasks, messages |
| **ID range checks** | IDs must be between 1 and 2,147,483,647 (PostgreSQL `INTEGER`) | Tasks, friends, messages, internal routes |

**Why the locks?** Example: an admin removes Bob while Bob creates a task assigned to himself. Without locks, the task could be created after Bob's tasks were unassigned, leaving a task assigned to a former member. With `FOR UPDATE` on both membership rows, one operation waits for the other. The e2e tests [`invitations-concurrency.e2e-spec.ts`](../../src/backend/nestJS/test/invitations-concurrency.e2e-spec.ts) and [`workspace-deletion-concurrency.e2e-spec.ts`](../../src/backend/nestJS/test/workspace-deletion-concurrency.e2e-spec.ts) cover these races.

## 4.7 Authentication inside NestJS

| Piece | File | What it does |
| --- | --- | --- |
| `AuthModule` | [`auth.module.ts`](../../src/backend/nestJS/src/auth/auth.module.ts) | Registers `JwtModule` with `JWT_SECRET` (refuses to start if it is empty) and `expiresIn: '1d'` |
| `AuthService.register` | [`auth.service.ts`](../../src/backend/nestJS/src/auth/auth.service.ts) | Checks email/username uniqueness, rejects passwords over 72 bytes, hashes with bcrypt (cost 10), creates the user |
| `AuthService.login` | same | Finds the user by email **or** username, compares the bcrypt hash, signs `{sub: id, username}` |
| `AuthController.login` | [`auth.controller.ts`](../../src/backend/nestJS/src/auth/auth.controller.ts) | Sets cookie `access_token`: `httpOnly`, `sameSite: 'lax'`, `path: '/'`, `maxAge: 24 h`, **`secure: false`** |
| `JwtStrategy` | [`strategies/jwt.strategy.ts`](../../src/backend/nestJS/src/auth/strategies/jwt.strategy.ts) | Reads the token **only from the cookie** (no `Authorization` header) and returns `{userId, username}`, which becomes `req.user` |
| `JwtAuthGuard` | [`guards/jwt.auth.guard.ts`](../../src/backend/nestJS/src/auth/guards/jwt.auth.guard.ts) | Empty subclass of `AuthGuard('jwt')`: runs the strategy, answers `401` on failure |
| `RealtimeInternalGuard` | [`workspaces/guards/realtime-internal.guard.ts`](../../src/backend/nestJS/src/workspaces/guards/realtime-internal.guard.ts) | Compares `X-Realtime-Internal-Secret` with `REALTIME_INTERNAL_SECRET` using `timingSafeEqual` |

## 4.8 Talking to Spring — `RealtimeService`

[`realtime.service.ts`](../../src/backend/nestJS/src/realtime/realtime.service.ts) reads `SPRING_INTERNAL_URL` and `REALTIME_INTERNAL_SECRET` at startup and fails immediately if either is missing. Every call goes through `sendRequestWithRetry`:

```mermaid
---
title: RealtimeService retry logic
---
%% id: nestjs-realtime-retry
flowchart TD
    A([call]) --> B["attempt i = 1..3<br/>POST with 3 s timeout"]
    B --> C{response?}
    C -- "2xx" --> OK([return JSON body])
    C -- "4xx" --> E4([throw InternalServerErrorException<br/>no retry])
    C -- "5xx, timeout,<br/>connection error" --> D{i < 3?}
    D -- yes --> W["wait 1 s"] --> B
    D -- no --> E5([throw ServiceUnavailableException])
    E4 & E5 --> L["caller catches and logs with console.error<br/>user request still succeeds"]

    classDef nestc fill:#FDE7E4,stroke:#B42318,color:#4A1410
    class A,B,C,D,W,OK,E4,E5,L nestc
```

The caller always `await`s this call **before** it answers the browser. When Spring is down, user actions are therefore slower (up to about 11 s), but they never fail because of it.

## 4.9 Avatar storage

`POST /profiles/me/avatar` takes a multipart upload in field `avatar`:
1. Multer keeps the file in memory, with a 2 MiB limit.
2. `ParseFilePipe` checks the size and the declared MIME type.
3. The service checks the real content with `file-type` (magic bytes).
4. It writes `uploads/avatars/<uuid>.<ext>` and updates `User.avatarUrl` to `/uploads/avatars/<uuid>.<ext>`.
5. It deletes the previous file. If the database update fails, it deletes the new file instead.

The folder is the Docker volume `avatar_uploads`. Nginx also accepts at most `3m` per request (`client_max_body_size`).

## 4.10 Tests

| Kind | Files | Runs against |
| --- | --- | --- |
| Unit | `test/*.spec.ts` (auth, auth-security, friends, health, invitations, messages, profile, realtime, tasks, workspaces) | Mocks from [`test/helpers/prisma.mock.ts`](../../src/backend/nestJS/test/helpers/prisma.mock.ts) and [`realtime.mock.ts`](../../src/backend/nestJS/test/helpers/realtime.mock.ts) |
| End-to-end | `test/*.e2e-spec.ts` (auth, friends, health, invitations, messages, profiles, realtime, tasks, workspaces, plus two concurrency suites) | A real PostgreSQL database `collablab_test` (`make test-e2e`, CI service container) |
| SQL constraints | [`tests/workspace-cascade.sql`](../../tests/workspace-cascade.sql), [`tests/user-interactions.sql`](../../tests/user-interactions.sql) | Run by CI with `psql` after migrations |

Commands: `npm test` (unit), `npm run test:e2e` (e2e), `npm run lint` (oxlint).
