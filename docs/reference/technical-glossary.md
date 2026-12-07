# Technical glossary

> **Back to:** [documentation home](../README.md) · **Related:** [technology stack](technology-stack.md)

Every concept below **is used in this repository**. Concepts that are not implemented appear only in the last section, labelled *future improvement*.

Each entry has seven parts:
1. **What** it means.
2. **Why** it is needed.
3. **How** it works.
4. **Here:** where it is used in CollabLab.
5. **Files:** the files that implement it.
6. **See also:** related concepts.
7. **Example:** a real code excerpt, shortened.

## Contents

| Web basics | Security | Backend design | Data | Frontend | Infrastructure |
| --- | --- | --- | --- | --- | --- |
| [HTTP](#http) | [Authentication vs. authorization](#authentication-vs-authorization) | [Controller and service](#controller-and-service) | [ORM and Prisma](#orm-and-prisma) | [Single-page application (SPA)](#single-page-application-spa) | [Docker and Docker Compose](#docker-and-docker-compose) |
| [REST](#rest) | [JWT](#jwt-json-web-token) | [Dependency injection (DI)](#dependency-injection-di) | [Transaction and row lock](#transaction-and-row-lock) | [React context](#react-context-state-management) | [Reverse proxy](#reverse-proxy) |
| [WebSocket](#websocket) | [Cookies: HttpOnly, SameSite, Secure](#cookies-httponly-samesite-secure) | [Middleware](#middleware) | [Conditional update (optimistic concurrency)](#conditional-update-optimistic-concurrency) | [Protected route](#protected-route) | [Health check](#health-check) |
| [JSON](#json) | [Password hashing](#password-hashing) | [Guard](#guard) | [Soft delete](#soft-delete) | | [Environment variables](#environment-variables) |
| | [TLS / HTTPS](#tls--https) | [Pipe and DTO validation](#pipe-and-dto-validation) | [Foreign keys: cascade, restrict, deferred](#foreign-keys-cascade-restrict-deferred) | | [Monitoring](#monitoring) |
| | [CORS and origin checks](#cors-and-origin-checks) | [Interceptor (Spring handshake)](#interceptor-spring-handshake) | [Migration](#migration) | | [Backup](#backup) |
| | [Shared secret (service-to-service auth)](#shared-secret-service-to-service-auth) | [Microservices / multi-backend](#microservices--multi-backend) | | | [CI](#continuous-integration-ci) |
| | | [Presence and rooms](#presence-and-rooms) | | | |
| | | [Retry and timeout](#retry-and-timeout) | | | |

---

## Web basics

### HTTP
- **What:** The request/response protocol of the web. A client sends a *method* (`GET`, `POST`, `PATCH`, `DELETE`) and a URL, and the server answers with a *status code* (`200`, `404`…) and a body.
- **Why:** Every page load and every API call uses it.
- **How:** Each request stands alone. The server does not remember the previous one, so the client sends its identity (here, a cookie) every time.
- **Here:** Browser ↔ Nginx (HTTPS). Nginx ↔ NestJS and Spring, and NestJS ↔ Spring (plain HTTP inside the Docker network).
- **Files:** [`nginx.conf`](../../src/frontend/nginx.conf), every `*.controller.ts`.
- **See also:** [REST](#rest), [TLS](#tls--https), [WebSocket](#websocket).
- **Example:** `POST /api/workspaces/7/tasks` → `201 Created`.

### REST
- **What:** A style of HTTP API where URLs name *resources* (`/workspaces/7/tasks`) and methods name *actions* on them.
- **Why:** It is predictable. A new developer can guess routes, and caches and tools understand it.
- **How:** `GET` reads, `POST` creates, `PATCH` changes part of a resource, `DELETE` removes it. Results use standard status codes.
- **Here:** All of NestJS. Some routes are *actions* rather than resources (`POST /workspaces/:id/leave`, `POST /invitations/:id/accept`), a common and accepted compromise.
- **Files:** [`api-reference.md`](api-reference.md), `src/backend/nestJS/src/*/*.controller.ts`.
- **See also:** [Controller and service](#controller-and-service), [JSON](#json).
- **Example** ([`tasks.controller.ts`](../../src/backend/nestJS/src/tasks/tasks.controller.ts)):
  ```ts
  @UseGuards(JwtAuthGuard)
  @Controller('workspaces/:workspaceId/tasks')
  export class TasksController {
    @Post()            createTask(...)        { ... }
    @Get()             getWorkspaceTasks(...) { ... }
    @Patch(':taskId')  updateTask(...)        { ... }
    @Delete(':taskId') deleteTask(...)        { ... }
  }
  ```

### WebSocket
- **What:** A long-lived, two-way connection between browser and server. It starts as an HTTP request with `Upgrade: websocket`.
- **Why:** With HTTP alone, the server cannot *push* news (a new chat message, someone came online) to the browser. WebSocket lets it.
- **How:** After the upgrade, both sides send *frames* at any time. Here every frame is a JSON text like `{"event": "...", "data": {...}}`.
- **Here:** Spring at `/ws`. The browser keeps one global socket (plus a second one on the chat page). Nginx forwards the upgrade headers.
- **Why not STOMP or SockJS?** STOMP adds a messaging protocol (topics, subscriptions) on top of WebSocket. SockJS adds fallbacks for very old browsers. The team chose a **raw WebSocket with its own small event vocabulary**, which is simpler to debug and enough for one room per session. The cost is that routing, rooms and errors are hand-written in `EchoWebSocketHandler`.
- **Files:** [`WebSocketConfig.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/WebSocketConfig.java), [`EchoWebSocketHandler.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/EchoWebSocketHandler.java), [`WebSocketProvider.jsx`](../../src/frontend/src/components/context/WebSocketProvider.jsx).
- **See also:** [Presence and rooms](#presence-and-rooms), [Interceptor](#interceptor-spring-handshake), [WebSocket reference](websocket-reference.md).
- **Example** (`WebSocketConfig.java`):
  ```java
  registry
    .addHandler(echoWebSocketHandler, "/ws")
    .addInterceptors(jwtHandshakeInterceptor)
    .setAllowedOrigins("http://localhost:5173", "http://127.0.0.1:5173", "https://localhost:8443");
  ```

### JSON
- **What:** A text format for data: objects `{}`, arrays `[]`, strings, numbers, booleans, `null`.
- **Why:** Browsers, Node and Java all read it easily.
- **How:** NestJS converts objects automatically. Spring uses Jackson 3 (`tools.jackson.databind`) and Java *records* to read and write it.
- **Here:** Every REST body and every WebSocket frame.
- **Files:** Spring records such as [`RealtimeEventRequest.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/internal/RealtimeEventRequest.java).
- **See also:** [Pipe and DTO validation](#pipe-and-dto-validation).
- **Example:** `public record RealtimeEventRequest(String event, long workspaceId, JsonNode data) {}`

---

## Security

### Authentication vs. authorization
- **What:** *Authentication* answers "who are you?". *Authorization* answers "are you allowed to do this?".
- **Why:** Knowing a user is logged in does not mean they may delete a workspace.
- **How:**
  - Authentication is done once per request by checking the JWT.
  - Authorization is done **inside the services** by looking at the database: membership, role, owner, creator, assignee.
- **Here:**
  - `JwtAuthGuard` (NestJS) and `JwtHandshakeInterceptor` (Spring) authenticate.
  - The services authorize (for example, "only the owner can delete").
  - Spring authorizes WebSocket room access **by asking NestJS**.
- **Files:** [`workspaces.service.ts`](../../src/backend/nestJS/src/workspaces/workspaces.service.ts), [`tasks.service.ts`](../../src/backend/nestJS/src/tasks/tasks.service.ts), [`WorkspaceAccessClient.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/workspace/WorkspaceAccessClient.java).
- **See also:** [JWT](#jwt-json-web-token), [Guard](#guard), [roles matrix](../architecture/01-project-overview.md).
- **Example** (`workspaces.service.ts`):
  ```ts
  if (workspace.owner_id !== userId)
    throw new ForbiddenException('Only the workspace owner can delete the workspace');
  ```

### JWT (JSON Web Token)
- **What:** A signed string `header.payload.signature` that carries claims such as the user id (`sub`) and an expiry (`exp`).
- **Why:** A server can trust the claims **without a database lookup and without shared session storage**. That is why two different backends can both check it.
- **How:**
  - NestJS signs the token with `JWT_SECRET` (HMAC) at login.
  - NestJS (passport-jwt) and Spring (java-jwt) verify the signature and the expiry with the same secret.
  - Lifetime: one day.
- **Here:** Stored in the `access_token` cookie. It is not revoked at logout (see [review I8](../architecture/11-architecture-review.md#113-important-improvements)).
- **Files:** [`auth.module.ts`](../../src/backend/nestJS/src/auth/auth.module.ts), [`jwt.strategy.ts`](../../src/backend/nestJS/src/auth/strategies/jwt.strategy.ts), [`JwtTokenValidator.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/security/JwtTokenValidator.java).
- **See also:** [Cookies](#cookies-httponly-samesite-secure), [auth flow diagram](../architecture/08-communication-architecture.md).
- **Example** (`jwt.strategy.ts`, reading the token from the cookie):
  ```ts
  jwtFromRequest: ExtractJwt.fromExtractors([
    (req: Request): string | null => {
      const token: unknown = req?.cookies?.access_token;
      return typeof token === 'string' ? token : null;
    },
  ]),
  secretOrKey: configservice.getOrThrow<string>('JWT_SECRET'),
  ```

### Cookies: HttpOnly, SameSite, Secure
- **What:** Small values the browser stores and sends back automatically to the same site. The flags control *who* can read them and *when* they are sent.
- **Why:** They are a safe place for the JWT. The frontend never handles the token itself.
- **How:**
  - `HttpOnly`: JavaScript cannot read the cookie, so an XSS bug cannot steal it.
  - `SameSite=Lax`: the cookie is not sent on cross-site sub-requests (basic CSRF protection).
  - `Secure`: only sent over HTTPS. It is **off here** (see [review C2](../architecture/11-architecture-review.md#112-critical-issues)).
- **Here:** The login response sets `access_token`. Every `fetch` uses `credentials: "include"`. The browser also sends the cookie on the WebSocket handshake.
- **Files:** [`auth.controller.ts`](../../src/backend/nestJS/src/auth/auth.controller.ts).
- **See also:** [JWT](#jwt-json-web-token), [CORS](#cors-and-origin-checks).
- **Example:**
  ```ts
  res.cookie('access_token', access_token, {
    httpOnly: true, secure: false, sameSite: 'lax', path: '/', maxAge: 24 * 60 * 60 * 1000,
  });
  ```

### Password hashing
- **What:** Storing a one-way, slow, salted transformation of the password instead of the password itself.
- **Why:** If the database leaks, the passwords are still hard to recover.
- **How:** `bcryptjs` adds a random salt and runs many rounds. At login, `compare()` hashes the attempt and compares the results.
- **Here:** Registration and login. Passwords are limited to 72 characters because bcrypt ignores anything longer.
- **Files:** [`auth.service.ts`](../../src/backend/nestJS/src/auth/auth.service.ts), [`register.dto.ts`](../../src/backend/nestJS/src/auth/dto/register.dto.ts).
- **See also:** [Authentication](#authentication-vs-authorization).
- **Example:** The DTO rule `@MaxLength(72, { message: 'Password must be no more than 72 characters long' })`.

### TLS / HTTPS
- **What:** Encryption and server identity for HTTP. HTTPS is HTTP inside TLS, and WSS is WebSocket inside TLS.
- **Why:** Without it, passwords and cookies travel in clear text.
- **How:** Nginx holds a certificate and key (self-signed, made by `make certs`), decrypts the traffic, and forwards plain HTTP inside the Docker network.
- **Here:** Only Nginx speaks TLS (`TLSv1.2`, `TLSv1.3`) on host port 8443. Backend ports are also published without TLS ([review C1](../architecture/11-architecture-review.md#112-critical-issues)).
- **Files:** [`nginx.conf`](../../src/frontend/nginx.conf), [`Makefile`](../../Makefile).
- **See also:** [Reverse proxy](#reverse-proxy).
- **Example:**
  ```nginx
  listen 443 ssl;
  ssl_certificate /etc/nginx/certs/server.crt;
  ssl_protocols TLSv1.2 TLSv1.3;
  ```

### CORS and origin checks
- **What:** *CORS* lets a server allow pages from **other origins** (scheme + host + port) to call it with `fetch`. A WebSocket *origin check* rejects handshakes from unknown sites.
- **Why:** These checks stop a malicious website from using the logged-in user's cookie to call the API.
- **How:** NestJS answers CORS preflight requests for the listed origins. Spring compares the `Origin` header of the handshake with its list.
- **Here:** In production everything is **one origin** (`https://localhost:8443`), so CORS is not involved. The NestJS CORS list contains only the Vite dev server. Both lists are hard-coded.
- **Files:** [`main.ts`](../../src/backend/nestJS/src/main.ts), `WebSocketConfig.java`.
- **See also:** [Reverse proxy](#reverse-proxy), [Cookies](#cookies-httponly-samesite-secure).
- **Example:** `app.enableCors({ origin: ['http://localhost:5173', 'http://127.0.0.1:5173'], credentials: true });`

### Shared secret (service-to-service auth)
- **What:** A secret value that two services both know. One sends it in a header, and the other compares it.
- **Why:** Internal routes (save a message, revoke access) must not be callable by users.
- **How:** The header is `X-Realtime-Internal-Secret`. NestJS compares it with `timingSafeEqual`, so an attacker cannot guess it from response times.
- **Here:** Both directions between NestJS and Spring.
- **Files:** [`realtime-internal.guard.ts`](../../src/backend/nestJS/src/workspaces/guards/realtime-internal.guard.ts), [`RealtimeInternalSecretValidator.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/internal/RealtimeInternalSecretValidator.java).
- **See also:** [Guard](#guard), [Microservices](#microservices--multi-backend).
- **Example:**
  ```ts
  const first = Buffer.from(receivedSecret);
  const second = Buffer.from(expectedSecret);
  if (first.length !== second.length) throw new UnauthorizedException();
  if (timingSafeEqual(first, second)) return true;
  ```

---

## Backend design

### Controller and service
- **What:** A *controller* maps HTTP routes to methods. A *service* holds the business logic.
- **Why:** HTTP details stay out of the rules, so the rules can be tested without HTTP.
- **How:** The controller reads the parameters and the user, calls one service method, and returns its result. The service talks to Prisma and to `RealtimeService`.
- **Here:** One pair per NestJS feature folder. Spring has controllers too (`InternalRealtimeController`, `PresenceController`, `HealthController`). Its "service" logic is in the handler and the registries.
- **Files:** `src/backend/nestJS/src/<feature>/<feature>.controller.ts` and `.service.ts`.
- **See also:** [Dependency injection](#dependency-injection-di), [NestJS architecture](../architecture/04-backend-nestjs.md).
- **Example:**
  ```ts
  @HttpCode(200)
  @UseGuards(JwtAuthGuard)
  @Post('workspaces/:id/leave')
  leaveWorkspace(@Req() req: Request, @Param('id', ParseIntPipe) workspaceId: number) {
    return this.workspacesService.leaveWorkspace((req.user as { userId: number }).userId, workspaceId);
  }
  ```

### Dependency injection (DI)
- **What:** A class does not create its own dependencies. It **asks for them in its constructor**, and a container (the *IoC container*, for "inversion of control") creates and passes them in.
- **Why:**
  - One shared instance of, for example, `PrismaService`.
  - Easy test doubles (the tests replace `RealtimeService` with a mock).
  - No hidden global state.
- **How:**
  - **NestJS:** classes marked `@Injectable()` are *providers*, listed in a module's `providers` and shared through `exports`/`imports`.
  - **Spring:** classes marked `@Component`, `@RestController` or `@Configuration` are *beans*. Spring finds them by scanning the package and injects them by constructor type.
- **Here:** Everywhere. Each Spring bean is a single instance, which is why the registries can hold shared in-memory state.
- **Files:** `*.module.ts`; Spring classes such as [`WebSocketConfig.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/websocket/WebSocketConfig.java); [`realtime.mock.ts`](../../src/backend/nestJS/test/helpers/realtime.mock.ts) for a test double.
- **See also:** [Controller and service](#controller-and-service), [dependency map](repository-map.md#dependency-map).
- **Example** (NestJS, then Spring):
  ```ts
  @Injectable()
  export class PrismaService extends PrismaClient {
    constructor(configservice: ConfigService) { ... }   // ConfigService injected
  }
  ```
  ```java
  public WebSocketConfig(JwtHandshakeInterceptor jwtHandshakeInterceptor, EchoWebSocketHandler echoWebSocketHandler) {
    this.jwtHandshakeInterceptor = jwtHandshakeInterceptor;   // beans injected by Spring
    this.echoWebSocketHandler = echoWebSocketHandler;
  }
  ```

### Middleware
- **What:** A function that runs on every request **before** routing.
- **Why:** It handles cross-cutting work in one place: parsing cookies, serving static files.
- **How:** In Express, `app.use(fn)` adds it to a chain, and each step calls `next()`.
- **Here:** `cookieParser()` fills `req.cookies` so the JWT strategy can read the token. `express.static` serves avatars.
- **Files:** [`main.ts`](../../src/backend/nestJS/src/main.ts).
- **See also:** [Guard](#guard), [Pipe](#pipe-and-dto-validation), [request life cycle](../architecture/04-backend-nestjs.md).
- **Example:**
  ```ts
  app.use('/uploads/avatars', express.static(join(process.cwd(), 'uploads', 'avatars')));
  app.use(cookieParser());
  ```

### Guard
- **What:** A NestJS class that decides whether a request may reach the route (`canActivate` returns true or false, or throws).
- **Why:** Access rules are declared on the route instead of being copied into every handler.
- **How:** `@UseGuards(X)` runs `X` after middleware and before pipes.
- **Here:** `JwtAuthGuard` (logged-in users), `RealtimeInternalGuard` (Spring only).
- **Files:** [`jwt.auth.guard.ts`](../../src/backend/nestJS/src/auth/guards/jwt.auth.guard.ts), [`realtime-internal.guard.ts`](../../src/backend/nestJS/src/workspaces/guards/realtime-internal.guard.ts).
- **See also:** [Authentication vs. authorization](#authentication-vs-authorization), [Shared secret](#shared-secret-service-to-service-auth).
- **Example:**
  ```ts
  @Injectable()
  export class JwtAuthGuard extends AuthGuard('jwt') {}
  ```

### Pipe and DTO validation
- **What:**
  - A *DTO* (Data Transfer Object) is a class that describes the expected request body.
  - A *pipe* transforms and validates input before it reaches the controller.
- **Why:** Bad input is rejected at the door with a clear `400`, and the services can trust their arguments.
- **How:** The global `ValidationPipe` turns the JSON into the DTO class and runs its `class-validator` decorators.
  - `whitelist` drops undeclared fields.
  - `forbidNonWhitelisted` rejects them instead.
  - `transform` applies `@Transform` (trim, lowercase).
  - `ParseIntPipe` checks path ids.
- **Here:** Every body in NestJS. Spring validates frames by hand.
- **Files:** [`main.ts`](../../src/backend/nestJS/src/main.ts), `*/dto/*.ts`.
- **See also:** [REST](#rest).
- **Example** ([`create-workspace.dto.ts`](../../src/backend/nestJS/src/workspaces/dto/create-workspace.dto.ts)):
  ```ts
  @Transform(({ value }) => (typeof value === 'string' ? value.trim() : value))
  @IsString() @MaxLength(100) @IsNotEmpty()
  name: string;
  ```

### Interceptor (Spring handshake)
- **What:** Code that runs **during the WebSocket handshake**, before the socket is accepted.
- **Why:** This is the only moment when HTTP headers (and so the cookie) are available.
- **How:** `beforeHandshake` reads the cookie and validates the JWT. On success it stores the user in the session attributes; on failure it answers `401`.
- **Here:** Every `/ws` connection.
- **Files:** [`JwtHandshakeInterceptor.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/security/JwtHandshakeInterceptor.java).
- **See also:** [JWT](#jwt-json-web-token), [WebSocket](#websocket).
- **Example:**
  ```java
  AuthenticatedUser user = jwtTokenValidator.validate(token);
  attributes.put("authenticatedUser", user);
  return true;
  ```

### Microservices / multi-backend
- **What:** Splitting a system into separately deployed services, each owning one responsibility.
- **Why here:**
  - Real-time connections (long-lived, held in memory) behave very differently from request/response CRUD.
  - The subject also rewards using two backend frameworks.
- **How:**
  - **NestJS owns the data and all rules.**
  - **Spring owns connections, rooms and presence.**
  - They talk over internal HTTP with a shared secret, and both check the same JWT.
- **Here:** Two backends, one database owner.
- **Files:** [`realtime.service.ts`](../../src/backend/nestJS/src/realtime/realtime.service.ts), [`InternalRealtimeController.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/internal/InternalRealtimeController.java).
- **See also:** [3.4 Who owns what](../architecture/03-high-level-architecture.md#34-who-owns-what--the-multi-backend-split), [Retry and timeout](#retry-and-timeout).
- **Example:** Spring asks NestJS `GET /internal/realtime/workspaces/7/users/3/access` → `{ "authorized": true }`.

### Presence and rooms
- **What:**
  - *Presence* means knowing who is connected right now.
  - A *room* is the set of sessions that receive a workspace's events.
- **Why:** For "who is online in this workspace", and to send each event only to the right people.
- **How:**
  - `PresenceRegistry` maps each user to their open sessions. The first session means "online"; the last one closing means "offline".
  - `WorkspaceRoomRegistry` maps each workspace to its users and their sessions.
  - Both are held **in memory**.
- **Here:** `workspace.join`, `user.online` / `user.offline`, `workspace.presence.snapshot`.
- **Files:** [`PresenceRegistry.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/presence/PresenceRegistry.java), [`WorkspaceRoomRegistry.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/presence/workspace/WorkspaceRoomRegistry.java).
- **See also:** [WebSocket](#websocket), [9.8 Workspace presence](../architecture/09-feature-workflows.md#98-workspace-presence).
- **Example:**
  ```java
  public synchronized boolean connect(long userId, String sessionId) {
    Set<String> sessions = sessionsByUser.computeIfAbsent(userId, (ignored) -> new HashSet<>());
    boolean wasOffline = sessions.isEmpty();
    sessions.add(sessionId);
    return wasOffline;            // true → announce "user.online"
  }
  ```

### Retry and timeout
- **What:**
  - A *timeout* stops waiting for a slow call.
  - A *retry* tries a failed call again.
- **Why:** In a network, calls can hang or fail briefly, and nobody should wait forever.
- **How:**
  - **NestJS → Spring:** up to 3 attempts, 3 s each, a 1 s pause, no retry on `4xx`.
  - **Spring → NestJS:** 2 s to connect and 3 s to read, with no retry; failure gives `UNAVAILABLE` or a save error.
  - **Frontend:** the global socket reconnects every 3 s. The chat socket uses a 1–15 s backoff.
- **Here:** All internal calls.
- **Files:** [`realtime.service.ts`](../../src/backend/nestJS/src/realtime/realtime.service.ts), the Spring `*Client.java` classes.
- **See also:** [review I2](../architecture/11-architecture-review.md#113-important-improvements), [3.10 Failure modes](../architecture/03-high-level-architecture.md#310-what-happens-when-one-part-is-unavailable).
- **Example:**
  ```ts
  for (let i = 1; i <= 3; i++) {
    const response = await fetch(url, { method: 'POST', ..., signal: AbortSignal.timeout(3000) });
    if (response.ok) return data;
    if (response.status >= 400 && response.status < 500) throw new InternalServerErrorException(...);
  }
  ```

---

## Data

### ORM and Prisma
- **What:** An *ORM* (Object-Relational Mapper) lets code work with database rows as objects. Prisma generates a typed client from [`schema.prisma`](../../src/backend/nestJS/prisma/schema.prisma).
- **Why:** Typed queries, auto-completion, migrations, and no hand-written SQL for simple cases.
- **How:**
  - `prisma.task.findMany({ where })` becomes SQL.
  - `$transaction` groups several queries.
  - `$queryRaw` is used when Prisma cannot express something, such as `FOR UPDATE`.
  - Prisma 7 talks to PostgreSQL through the `pg` driver adapter.
- **Here:** Only NestJS. Spring has no database access.
- **Files:** [`prisma.service.ts`](../../src/backend/nestJS/src/prisma/prisma.service.ts), [`schema.prisma`](../../src/backend/nestJS/prisma/schema.prisma).
- **See also:** [Migration](#migration), [Transaction and row lock](#transaction-and-row-lock).
- **Example:**
  ```ts
  const adapter = new PrismaPg({ connectionString: configservice.getOrThrow<string>('DATABASE_URL') });
  super({ adapter });
  ```

### Transaction and row lock
- **What:**
  - A *transaction* makes several queries succeed or fail together.
  - A *row lock* (`SELECT … FOR UPDATE`) makes other transactions wait before they change the same rows.
- **Why:** Without them, two requests can interleave. For example, a task could be assigned to a member who is leaving at that same moment.
- **How:** Inside `prisma.$transaction`, the service first locks the membership rows and the task row, then checks the rules, then writes. A competing request waits, and then sees the new state.
- **Here:** Tasks, invitations, membership changes and workspace deletion. They are proven by the `*-concurrency.e2e-spec.ts` tests.
- **Files:** [`tasks.service.ts`](../../src/backend/nestJS/src/tasks/tasks.service.ts), [`invitations.service.ts`](../../src/backend/nestJS/src/invitations/invitations.service.ts).
- **See also:** [Conditional update](#conditional-update-optimistic-concurrency).
- **Example:**
  ```sql
  select user_id, role FROM "WorkspaceMember"
  Where workspace_id = ${workspaceId} and user_id in (${userId}, ${dto.assign_id ?? userId})
  and "leftAt" is NULL
  ORDER BY user_id
  FOR UPDATE
  ```
  `ORDER BY` makes every transaction lock rows in the same order, which avoids deadlocks.

### Conditional update (optimistic concurrency)
- **What:** An update that includes the **expected current state** in its `WHERE`. If nothing matches, someone else changed the row first.
- **Why:** It detects races without holding locks.
- **How:** `updateMany({ where: { ..., leftAt: null } })` returns a `count`. `0` means "already changed", which becomes `409 Conflict`. Prisma error `P2025` (row not found) is mapped the same way.
- **Here:** Leave workspace, remove member, accept or decline invitation. In Spring, the **access fence** applies the same idea to WebSocket joins.
- **Files:** [`workspaces.service.ts`](../../src/backend/nestJS/src/workspaces/workspaces.service.ts), [`WorkspaceAccessFence.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/workspace/WorkspaceAccessFence.java).
- **See also:** [Transaction and row lock](#transaction-and-row-lock), [5. Spring access fence](../architecture/05-backend-spring-realtime.md).
- **Example:**
  ```ts
  const res = await tx.workspaceMember.updateMany({
    where: { workspace_id: workspaceId, user_id: userId, leftAt: null },
    data: { leftAt: new Date() },
  });
  if (res.count === 0) throw new ConflictException('Member is no longer active');
  ```
  ```java
  public void invalidate(long workspaceId) { versions.merge(workspaceId, 1L, Long::sum); }
  public boolean isCurrent(long workspaceId, long expectedVersion) { return currentVersion(workspaceId) == expectedVersion; }
  ```

### Soft delete
- **What:** Marking a row as removed (a timestamp column) instead of deleting it.
- **Why:** Other rows still point to it. Old chat messages must keep a valid author membership.
- **How:** `WorkspaceMember.leftAt` is set on leave or removal. Every query for active members filters `leftAt: null`. A new accepted invitation sets it back to `null`.
- **Here:** Workspace memberships only. Users, tasks and messages are deleted for real (or never deleted).
- **Files:** `workspaces.service.ts`, `invitations.service.ts`.
- **See also:** [Foreign keys](#foreign-keys-cascade-restrict-deferred), [database reference](database-reference.md#workspacemember).
- **Example:** see the `updateMany` above.

### Foreign keys: cascade, restrict, deferred
- **What:** A *foreign key* (FK) says "this column must match a row over there". `ON DELETE` decides what happens when that row is deleted:
  - `CASCADE`: delete the children too.
  - `RESTRICT` / `NO ACTION`: refuse.
  - `DEFERRABLE INITIALLY DEFERRED`: the check waits until `COMMIT`.
- **Why:** The database itself guarantees consistency, even if the code has a bug.
- **How:**
  - Deleting a workspace cascades to everything inside it.
  - Two composite FKs (`Task`/`Message` → `WorkspaceMember`) are deferred so that the cascade can delete rows in any order.
- **Here:** See the delete rules in [7.4](../architecture/07-database-design.md#74-delete-behaviour).
- **Files:** [migration `20261109081716_workspace_delete_cascade`](../../src/backend/nestJS/prisma/migrations/20261109081716_workspace_delete_cascade/migration.sql), test [`tests/workspace-cascade.sql`](../../tests/workspace-cascade.sql).
- **See also:** [Soft delete](#soft-delete), [Migration](#migration).
- **Example:**
  ```sql
  ALTER TABLE "Task" ADD CONSTRAINT "Task_workspace_id_assign_id_fkey"
    FOREIGN KEY ("workspace_id", "assign_id") REFERENCES "WorkspaceMember"("workspace_id", "user_id")
    ON DELETE NO ACTION ON UPDATE CASCADE DEFERRABLE INITIALLY DEFERRED;
  ```

### Migration
- **What:** A versioned SQL file that changes the schema in a controlled way.
- **Why:** Every database (developer, CI, production) reaches the same schema, in order, and can be rebuilt.
- **How:** `prisma migrate dev` creates a folder with `migration.sql`, and `prisma migrate deploy` applies the pending ones. Hand edits are allowed for what Prisma cannot express (`CHECK`, `DEFERRABLE`).
- **Here:** 15 migrations. The one-shot `prisma-migrate` container runs `deploy` before NestJS starts.
- **Files:** [`prisma/migrations/`](../../src/backend/nestJS/prisma/migrations).
- **See also:** [ORM and Prisma](#orm-and-prisma), [7.7 Migration history](../architecture/07-database-design.md#77-migration-history).
- **Example:** `20261115211644_add_friendships/migration.sql` adds `CHECK ("userLowId" < "userHighId")`.

---

## Frontend

### Single-page application (SPA)
- **What:** One HTML page. JavaScript draws every screen and changes the URL without reloading the page.
- **Why:** Fast navigation, and the WebSocket stays open between screens.
- **How:** React Router matches the URL to a component. Nginx answers unknown paths with `index.html` (`try_files … /index.html`), so a deep link still loads the app.
- **Here:** The whole frontend.
- **Files:** [`App.jsx`](../../src/frontend/src/App.jsx), [`nginx.conf`](../../src/frontend/nginx.conf).
- **See also:** [Protected route](#protected-route), [6. Frontend](../architecture/06-frontend-architecture.md).
- **Example:** `location / { try_files $uri $uri/ /index.html; }`

### React context (state management)
- **What:** A React way to share a value with every component below a *provider*, without passing props through each level.
- **Why:** Many pages need the same socket and the same list of direct-message conversations.
- **How:** The provider holds state and puts it in the context. Components read it with `useContext`. This project has **no** global store library. Other cross-page updates use **window events** (`realtime-connected`, `invitations-updated`, …).
- **Here:** `WebSocketContext` and `DirectMessageContext`, around all protected routes.
- **Files:** [`WebSocketProvider.jsx`](../../src/frontend/src/components/context/WebSocketProvider.jsx), [`DirectMessageProvider.jsx`](../../src/frontend/src/components/context/DirectMessageProvider.jsx).
- **See also:** [6.4 State management](../architecture/06-frontend-architecture.md#64-state-management).
- **Example:**
  ```jsx
  const subscribe = useCallback((callback) => {
    listenersRef.current.add(callback);
    return () => { listenersRef.current.delete(callback); };
  }, []);
  <WebSocketContext.Provider value={{ isConnected, sendMessage, subscribe, currentUser, isUserLoading, userError }}>
  ```

### Protected route
- **What:** A route wrapper that only shows its children to logged-in users.
- **Why:** A visitor who is not logged in should land on the login page, not on a broken dashboard.
- **How:** `ProtectedRoute` calls `useCurrentUser()` (`GET /auth/me`). While loading it shows `LoadingState`. If there is no user (the API answered `401`) it redirects to `/login`. On any other error it shows `ErrorMessage`. Otherwise it renders `<Outlet/>`.
- **Here:** Every page except login, register and the legal pages.
- **Files:** [`ProtectedRoute.jsx`](../../src/frontend/src/components/ProtectedRoute.jsx), [`useCurrentUser.js`](../../src/frontend/src/components/hooks/useCurrentUser.js).
- **See also:** [Authentication](#authentication-vs-authorization).
- **Example:** `const {user, isLoading, error} = useCurrentUser();`

---

## Infrastructure

### Docker and Docker Compose
- **What:**
  - *Docker* packages an app and its runtime into an **image** and runs it as an isolated **container**.
  - *Compose* describes many containers, their networks and volumes in one YAML file.
- **Why:** One command (`make up`) starts the same 14 services on any machine.
- **How:**
  - *Multi-stage* Dockerfiles build in a large image and copy only the result into a small runtime image.
  - `depends_on` with `condition: service_healthy` orders startup.
- **Here:** [`docker-compose.yml`](../../src/docker-compose.yml) and four Dockerfiles.
- **Files:** `src/*/Dockerfile`, `src/backend/*/Dockerfile`.
- **See also:** [Health check](#health-check), [10. Deployment](../architecture/10-deployment-and-operations.md).
- **Example:** `FROM eclipse-temurin:25-jdk-alpine AS builder` … `FROM eclipse-temurin:25-jre-alpine AS runner`

### Reverse proxy
- **What:** A server that receives every client request and forwards it to the right internal service.
- **Why:**
  - One public address and one TLS certificate.
  - No CORS.
  - Internal services stay hidden.
- **How:** Nginx matches the path. It strips `/api` and forwards to NestJS, forwards `/ws` with the upgrade headers to Spring, and serves the SPA files itself.
- **Here:** The `frontend` container.
- **Files:** [`nginx.conf`](../../src/frontend/nginx.conf).
- **See also:** [TLS](#tls--https), [CORS](#cors-and-origin-checks).
- **Example:**
  ```nginx
  location /api/ { rewrite ^/api/(.*)$ /$1 break; proxy_pass $api; }
  location = /ws { proxy_pass $realtime; proxy_read_timeout 3600s; }
  ```

### Health check
- **What:** A cheap request or command that says whether a service works.
- **Why:** Docker can wait for dependencies and restart broken containers, and monitoring can alert.
- **How:** Compose runs the `healthcheck.test` command periodically. Services expose `/health` (and NestJS also `/health/database`).
- **Here:** Every long-running service. Blackbox probes the same endpoints for Prometheus.
- **Files:** [`docker-compose.yml`](../../src/docker-compose.yml), [`health.controller.ts`](../../src/backend/nestJS/src/health/health.controller.ts), [`HealthController.java`](../../src/backend/spring-realtime/src/main/java/com/collablab/realtime/health/HealthController.java).
- **See also:** [Monitoring](#monitoring).
- **Example:** `test: ["CMD-SHELL", "pg_isready -h 127.0.0.1 -U $${POSTGRES_USER} -d $${POSTGRES_DB}"]`

### Environment variables
- **What:** Key/value settings given to a process from outside the code.
- **Why:** Secrets stay out of git, and one image runs in many places.
- **How:** `src/.env` (git-ignored) → Compose → containers. NestJS reads them through `ConfigService`, Spring through `@Value("${NAME}")`, and Vite only at build time (`import.meta.env.VITE_*`).
- **Here:** See the [configuration reference](configuration-reference.md).
- **Files:** [`src/.env.example`](../../src/.env.example).
- **See also:** [Shared secret](#shared-secret-service-to-service-auth).
- **Example:** `this.springUrl = configServ.getOrThrow<string>('SPRING_INTERNAL_URL');`

### Monitoring
- **What:** Collecting numbers over time (metrics), showing them (dashboards), and warning when they look wrong (alerts).
- **Why:** You learn that something is broken before users tell you.
- **How:**
  - Prometheus *scrapes* exporters every few seconds and evaluates rules.
  - Grafana draws dashboards.
  - Blackbox checks HTTP endpoints from outside.
- **Here:** Up/down and latency of every service; host and PostgreSQL metrics; backup age. There are no application-level metrics yet.
- **Files:** [`src/monitoring/`](../../src/monitoring).
- **See also:** [Health check](#health-check), [10.5](../architecture/10-deployment-and-operations.md#105-monitoring).
- **Example:** The alert rules in [`alerts.yml`](../../src/monitoring/prometheus/rules/alerts.yml), tested by [`tests/monitoring-rules.yml`](../../tests/monitoring-rules.yml).

### Backup
- **What:** A copy of the data that can be restored after loss.
- **Why:** Disks fail, and people delete things by mistake.
- **How:** The `backups` container runs `pg_dump` on a timer. It checks the dump, writes it under a temporary name and renames it (atomic), keeps the newest *N*, and exposes metrics.
- **Here:** Daily, keep 7 by default. Restoring is tested in CI.
- **Files:** [`backup.sh`](../../src/backup/backup.sh), [`scripts/db.sh`](../../scripts/db.sh), [`tests/database-tools.sh`](../../tests/database-tools.sh).
- **See also:** [10.6](../architecture/10-deployment-and-operations.md#106-backups-and-recovery).
- **Example:** `make db-backup` and `make db-restore`.

### Continuous integration (CI)
- **What:** Automatic checks on every push and pull request.
- **Why:** A broken build or test is caught before the merge.
- **How:** GitHub Actions runs five jobs in parallel: repository, database, monitoring, frontend, nestjs.
- **Here:** [`main.yml`](../../.github/workflows/main.yml). The Spring tests run inside the Docker build (`./mvnw verify`).
- **See also:** [10.7](../architecture/10-deployment-and-operations.md#107-continuous-integration).
- **Example:** The `nestjs` job runs `prisma migrate deploy`, the SQL constraint tests, then the e2e tests against a PostgreSQL service container.

---

## Concepts **not** implemented (future improvement)

| Concept | Status | Where it would help |
| --- | --- | --- |
| Refresh tokens / server-side sessions | future improvement | Logout that really ends the session ([review I8](../architecture/11-architecture-review.md#113-important-improvements)) |
| Rate limiting | future improvement | Login brute-force protection (I9) |
| Pagination (cursor-based) | future improvement | Long chat and task lists (I13) |
| Caching (Redis) / Pub-Sub | future improvement | Several Spring instances, membership cache ([F2, F4](../architecture/11-architecture-review.md#115-future-architectural-possibilities)) |
| Transactional outbox | future improvement | Reliable, non-blocking events (F3) |
| OpenAPI / JSON Schema contracts | future improvement | Prevent contract drift (F5) |
| Application metrics (Micrometer, `prom-client`) and Alertmanager | future improvement | Error rates and alert delivery (I16) |
| STOMP / message broker | not planned | The raw WebSocket is a deliberate choice |
