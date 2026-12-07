# 6. Frontend architecture

> **Previous:** [5. Spring real-time backend](05-backend-spring-realtime.md) · **Next:** [7. Database design](07-database-design.md)
> **Code:** [`src/frontend/`](../../src/frontend)

## 6.1 Overview

The frontend is a **single-page application (SPA)**. The browser downloads one HTML page and a JavaScript bundle once. After that, React draws every screen, and only data moves over the network.

| Fact | Value |
| --- | --- |
| UI library | React 19 (function components and hooks only) |
| Language | JavaScript + JSX (**no TypeScript**) |
| Routing | React Router 7 (`BrowserRouter`) |
| Build tool | Vite 8 (`npm run dev` on port 5173, `npm run build` → `dist/`) |
| Styling | Tailwind CSS 4 through `@tailwindcss/vite`; colour tokens `--color-sage-*` in [`index.css`](../../src/frontend/src/index.css) |
| Icons and widgets | `lucide-react`, `react-calendar` |
| Lint | ESLint 10 with `react-hooks` and `react-refresh` plugins ([`eslint.config.js`](../../src/frontend/eslint.config.js)) |
| Production server | Nginx ([`nginx.conf`](../../src/frontend/nginx.conf)) serves `dist/` and proxies the API |

The API address is fixed **at build time**. The Docker build receives `VITE_API_URL` (default `https://localhost:8443/api`), and Vite writes it into the bundle as `import.meta.env.VITE_API_URL`. The WebSocket address is derived from it by changing `https` to `wss` and `/api` to `/ws`.

## 6.2 Folder structure

| Folder | Content |
| --- | --- |
| [`src/main.jsx`](../../src/frontend/src/main.jsx) | Mounts `<App/>` inside `StrictMode` and `BrowserRouter` |
| [`src/App.jsx`](../../src/frontend/src/App.jsx) | All routes |
| [`src/pages/`](../../src/frontend/src/pages) | One component per screen (16 files; `Settings.jsx` is not routed) |
| [`src/components/`](../../src/frontend/src/components) | Layouts (`Layout`, `WorkspaceLayout`, `AuthLayout`), `ProtectedRoute`, `SidebarWorkspace`, `LegalLinks` |
| `components/context/` | `WebSocketContext` + `WebSocketProvider`, `DirectMessageContext` + `DirectMessageProvider` |
| `components/hooks/` | `useCurrentUser`, `useFriends`, `useWorkspacePresence`, `useWorkspaceConnection`, `useWorkspaceChat`, `useDirectChat` |
| `components/layout/` | `Header` (search, bell, profile, logout), `Sidebar` (main navigation) |
| `components/ui/` | Small reusable pieces: `Avatar`, `Badge`, `Button`, `Card`, `EmptyState`, `ErrorMessage`, `Input`, `LoadingState`, `Modal`, `SidebarItem` |
| `components/tasks/`, `chat/`, `friends/`, `profile/`, `workspaces/`, `statistiques/`, `activity/` | Pieces of specific pages (`activity/ActivityCard.jsx` is not used) |
| [`src/utils/`](../../src/frontend/src/utils) | `chat.js` (REST helpers for chat), `chatTransport.js` (WebSocket message builders and validators), `date.js` |

## 6.3 Routes and layouts

```mermaid
---
title: Route tree and the wrappers around each page
---
%% id: frontend-routes
flowchart TB
    Root["BrowserRouter → App.jsx"]
    Root --> AL["AuthLayout"]
    AL --> R1["/login → Login"]
    AL --> R2["/register → Register"]
    Root --> L1["/privacy-policy → PrivacyPolicy"]
    Root --> L2["/terms-of-service → TermsOfService"]
    Root --> PR["ProtectedRoute<br/>(useCurrentUser → GET /auth/me)"]
    PR --> WSP["WebSocketProvider<br/>(global socket)"]
    WSP --> DMP["DirectMessageProvider"]
    DMP --> LAY["Layout: Sidebar + Header"]
    LAY --> P1["/ → Dashboard"]
    LAY --> P2["/workspaces → Workspaces"]
    LAY --> P3["/messages → Messages"]
    LAY --> P4["/notifications → Notifications"]
    LAY --> P5["/profile → Profile"]
    LAY --> P6["/friends → Friends"]
    DMP --> WL["WorkspaceLayout: SidebarWorkspace + Header<br/>loads GET /workspaces/:id<br/>joins the room (useWorkspacePresence)"]
    WL --> W1["/workspaces/:id → WorkspaceDetail"]
    WL --> W2["…/tasks → Tasks"]
    WL --> W3["…/chats → Chats"]
    WL --> W4["…/calendarpage → CalendarPage"]
    WL --> W5["…/members → Members"]

    classDef pub fill:#F2F4F3,stroke:#64776B,color:#22342A
    classDef guard fill:#ECEBF5,stroke:#5B5B7A,color:#24243A
    classDef page fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    class AL,R1,R2,L1,L2 pub
    class PR,WSP,DMP,LAY,WL guard
    class P1,P2,P3,P4,P5,P6,W1,W2,W3,W4,W5 page
```

- **Gray:** public pages.
- **Purple:** wrappers. They run **before** any private page and give it the session, the socket and the conversations.
- **Blue:** pages.

There is **no catch-all route**, so an unknown URL shows an empty page.

## 6.4 State management

The app uses **no state library** (no Redux or Zustand). State lives in five places:

| Where | What | Example |
| --- | --- | --- |
| Component state (`useState`) | Data a page loaded and form values | `Tasks.jsx` holds `tasks`, `members`, modal state |
| React Context | Values many components need | `WebSocketContext`: `{isConnected, sendMessage, subscribe, currentUser, …}`. `DirectMessageContext`: `{conversations, unreadCount, rememberConversation, setActiveConversation}` |
| Custom hooks | Reusable stateful logic | `useWorkspaceChat` merges chat history with live messages |
| Browser events on `window` | "Please refresh" signals between components that do not share state | see table below |
| `localStorage` | The direct-message conversation list and unread ids, per user | key `collablab:conversations:<userId>` |

**Window events** are custom events, dispatched and listened to on `window`:

| Event | Dispatched by | Listened by | Meaning |
| --- | --- | --- | --- |
| `realtime-connected` | `WebSocketProvider` (every socket open) | Header, Dashboard, Notifications, WorkspaceLayout | Reload data that may have changed while offline |
| `realtime-reconnected` | `WebSocketProvider` (open after the first one) | Header, Dashboard, Notifications, `useWorkspacePresence` | Same; presence also clears its list |
| `profile-updated` | Profile page | Header, Messages | Reload the avatar |
| `invitations-updated` | Notifications page | Header, Dashboard, Notifications | Reload counters |
| `friends-updated` | `useFriends`, Notifications | Header, Dashboard, Notifications | Reload counters |

## 6.5 API communication

There is **no API client layer**. Each page calls `fetch()` itself, always with `credentials: "include"` so the browser sends the `access_token` cookie:

```js
const response = await fetch(`${API_URL}/workspaces/${workspaceId}/tasks`, {
  credentials: "include",
  signal: controller.signal,      // AbortController: cancel if the page unmounts
});
if (!response.ok) throw new Error("Failed to load tasks");
const data = await response.json(); // { tasks: [...] }
```

The only shared helpers are in [`utils/chat.js`](../../src/frontend/src/utils/chat.js): `getDirectMessages`, `getWorkspaceMessages`, `getWorkspaceMembers`, `getPublicProfile`, `getChatAvatarUrl`. Server error messages are read from `body.message`, which is a string or an array of strings for validation errors.

Avatar paths are relative (`/uploads/avatars/<uuid>.png`), so they are resolved against the API address: `new URL(avatarUrl, API_URL)`.

The full list of calls per page is in the [API reference](../reference/api-reference.md#which-page-calls-which-endpoint).

## 6.6 Authentication in the frontend

```mermaid
---
title: Frontend session handling
---
%% id: frontend-auth
sequenceDiagram
    autonumber
    actor U as User
    participant L as Login page
    participant PR as ProtectedRoute
    participant WSP as WebSocketProvider
    participant API as NestJS (/api)
    participant RT as Spring (/ws)
    U->>L: identifier + password
    L->>API: POST /auth/login
    API-->>L: 200 + Set-Cookie access_token (HttpOnly)
    L->>PR: navigate("/")
    PR->>API: GET /auth/me (cookie)
    alt 200
        API-->>PR: {id, username, …}
        PR->>WSP: render private routes
        WSP->>API: GET /auth/me (second call, its own useCurrentUser)
        WSP->>RT: new WebSocket(wss://…/ws) (cookie sent automatically)
    else 401
        PR-->>U: Navigate to /login
    end
    U->>API: Header "Log out" → POST /auth/logout
    API-->>U: cookie cleared → navigate("/login")
```

- JavaScript **never sees the token**, because the cookie is `HttpOnly`. The frontend only learns "am I logged in?" by calling `/auth/me`.
- `useCurrentUser` runs in `ProtectedRoute`, in `WebSocketProvider` and in some pages (Header, Tasks, Members, Chats, Workspaces), and Dashboard has its own copy of the same code. On the dashboard, that means `/auth/me` is called **several times per page load**.
- After logout, the frontend navigates to `/login`, which unmounts the providers and closes the socket.

## 6.7 WebSocket integration

The frontend opens **two kinds** of WebSocket connection:

```mermaid
---
title: Which frontend parts use which socket
---
%% id: frontend-sockets
flowchart LR
    subgraph G["Global socket — one per logged-in tab (WebSocketProvider)"]
        WSP["WebSocketProvider<br/>reconnect every 3 s<br/>subscribe(callback)"]
    end
    subgraph C["Chat socket — one per open Chats page (useWorkspaceConnection)"]
        WC["useWorkspaceConnection<br/>backoff 1→15 s, join timeout 10 s,<br/>delivery confirmation 15 s"]
    end
    WSP --> PRES["useWorkspacePresence<br/>(WorkspaceLayout)<br/>sends join / leave<br/>reads snapshot, user.online/offline"]
    WSP --> HDR["Header · Dashboard · Notifications<br/>read notification.changed"]
    WSP --> DMP["DirectMessageProvider<br/>reads direct-message.created"]
    WSP --> DC["useDirectChat (Messages)<br/>sends direct-message.send<br/>reads direct-message.created, error"]
    WSP --> WLY["WorkspaceLayout<br/>reads workspace.access_revoked"]
    WC --> CH["useWorkspaceChat (Chats)<br/>sends workspace.join, workspace.message.send<br/>reads snapshot, user.online/offline,<br/>workspace.message.created,<br/>workspace.access_revoked, workspace.deleted, error"]
    T["Tasks.jsx"] -. "task.* events are broadcast<br/>but nobody listens" .-> WSP

    classDef client fill:#DCEBF7,stroke:#1D5F8C,color:#12324A
    classDef missing fill:#FFFFFF,stroke:#8A8A8A,stroke-dasharray:5 4,color:#555555
    class WSP,WC,PRES,HDR,DMP,DC,WLY,CH client
    class T missing
```

- **The global socket** is created by [`WebSocketProvider`](../../src/frontend/src/components/context/WebSocketProvider.jsx) once the user is known.
  - It passes every parsed frame to all callbacks registered with `subscribe()`; each callback filters by `event`.
  - It reconnects 3 s after any close, forever.
  - Inside a workspace, [`useWorkspacePresence`](../../src/frontend/src/components/hooks/useWorkspacePresence.js) sends `workspace.join` when the socket is connected, and `workspace.leave` when the user leaves the workspace pages.
- **The chat socket** is opened by [`useWorkspaceConnection`](../../src/frontend/src/components/hooks/useWorkspaceConnection.js) only while the *Chats* page is open.
  - It has its own join, reconnection with exponential backoff (1 s up to 15 s), and **delivery confirmation**: a message counts as sent only when Spring broadcasts it back.
  - While Chats is open, the user therefore has **two sessions** in the same room. This is harmless, because presence counts users, not sessions.

Every live list is **merged with REST data by id**, and REST data is **re-read after each (re)connection**, so a missed event is recovered (see [3.8](03-high-level-architecture.md#38-how-http-and-websocket-work-together)).

## 6.8 Main user interactions

| Screen | User action | Network |
| --- | --- | --- |
| Login / Register | Submit form | `POST /auth/login` · `POST /auth/register` |
| Header | Type in search | `GET /workspaces` (filtered in the browser) |
| Header | Bell counter | `GET /invitations/me` + `GET /friends/requests`, again on `notification.changed` |
| Dashboard | Open | `GET /auth/me`, `GET /workspaces`, `GET /workspaces/:id/tasks` **for every workspace**, invitations, friend requests |
| Workspaces | Create / edit / leave / delete | `POST /workspaces` · `PATCH /workspaces/:id` · `POST …/leave` · `DELETE /workspaces/:id` |
| Workspace layout | Open a workspace | `GET /workspaces/:id`; WS `workspace.join` |
| Tasks | Create, edit, change status, delete | `POST`, `PATCH`, `DELETE /workspaces/:id/tasks…`; members from `GET …/members` |
| Chats | Read, send | `GET /workspaces/:id/messages`, `GET …/members`, `GET /profiles/:id` for unknown authors; WS `workspace.message.send` |
| Members | Invite, change role, remove | `POST …/invitations` · `PATCH …/members/:userId/role` · `DELETE …/members/:userId` |
| Notifications | Accept / decline | `POST /invitations/:id/accept·decline` · `PATCH /friends/requests/:id/accept·decline` |
| Friends | Search, request, accept, cancel, remove | `GET /profiles/search` · `POST /friends/requests` · `PATCH …` · `DELETE /friends/:id`; poll `GET /friends` every 30 s |
| Messages | Find a user, chat | `GET /profiles/search`, `GET /direct-messages/:id`; WS `direct-message.send` |
| Profile | Edit, upload or remove avatar | `GET·PATCH /profiles/me` · `POST·DELETE /profiles/me/avatar` |

## 6.9 Look and feel

- **Colours:** a "sage" green palette defined once as Tailwind theme tokens (`sage-background #F6F8F5`, `sage-primary #34785C`, `sage-dark #22342A`, `sage-soft`, `sage-border`, `sage-muted`, …). Some components still use raw Tailwind colours (for example `Badge`, `ErrorMessage`).
- **Components:** the `ui/` folder holds the shared pieces. Pages compose them with page-specific components.
- **Layout:** a fixed 256 px dark sidebar plus a header. It is **not adapted for small screens** yet (see [chapter 11](11-architecture-review.md)).
