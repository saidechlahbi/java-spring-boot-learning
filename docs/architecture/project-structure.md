# Project structure and ownership

## Directory responsibilities

| Directory | Purpose | Primary owner |
| --- | --- | --- |
| frontend | React/Tailwind user interface | Frontend lead |
| backend/nestJS | Core REST API, persisted messages, and application data | NestJS developer |
| backend/spring-realtime | WebSockets, chat, presence, and notifications | Spring Boot developer |
| docs | Architecture and REST/WebSocket agreements | Whole team, maintained by PM |
| .github/workflows | Continuous integration | PM / DevOps |
| docker-compose.yml and Makefile | Local shared services and commands | PM / DevOps |

## Data boundary

NestJS owns users, organizations, roles, tasks, files, persisted direct/workspace messages, and other normal application records. Spring Boot owns live WebSocket connections, chat delivery, presence, notifications, and workspace activity events. Spring's direct/workspace message clients persist messages through NestJS's protected internal HTTP endpoints and deliver the saved messages over WebSocket. Spring does not write directly to PostgreSQL.

When NestJS saves a change connected users should see, it sends Spring Boot a protected internal event. Spring Boot broadcasts that event only to authorized users in the correct workspace room.

After invitation or friend request creation/renewal commits, NestJS calls Spring's protected user-notification endpoint. Spring emits `notification.changed` only to the intended user's connected sessions. Frontend chat and notification integration is separate work; the [realtime contract](../contracts/realtime-events.md) records the implemented backend interfaces.

## Contract rule

Before a frontend screen connects to NestJS, record the request/response shape in docs/contracts/rest-api.md. Before a live feature is built, record its event name and payload in docs/contracts/realtime-events.md.

## Git workflow

- Create one feature branch per ticket.
- Use names such as feat/login-api, feat/chat-ui, chore/docker-compose, or docs/api-contract.
- Open a pull request before merging into main.
- Do not merge a feature that breaks the build, has unresolved conflicts, or lacks its agreed contract.
