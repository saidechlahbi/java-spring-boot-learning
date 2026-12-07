# Real-time events: frontend guide

> **For:** the frontend (React). **Owner of the real-time server:** Said (Spring Boot).
> **Related:** [WebSocket reference](../reference/websocket-reference.md) · [HTTP API reference](../reference/api-reference.md) · [older real-time contract](realtime-events.md)

This page lists **every WebSocket event the frontend sends or receives**, with the exact JSON. It matches the code on `main` at commit `2cd9e89`.

---

## 1. The connection

| Item | Value |
| --- | --- |
| URL | `wss://localhost:8443/ws`. It is built in `WebSocketProvider.jsx` from `VITE_API_URL`: `https://…/api` → `wss://…/ws` |
| Who opens it | **`WebSocketProvider`**, once, for every logged-in page. Do **not** open another socket. Use `subscribe` and `sendMessage` from `WebSocketContext`. |
| Login | Automatic: the browser sends the `access_token` cookie during the handshake. Without a valid cookie the connection is refused (HTTP `401`). |
| Frame format | One JSON **text** message per event |
| Reconnect | `WebSocketProvider` reconnects every 3 seconds after a close |

### Using it in a component

```js
import { useContext, useEffect } from "react";
import { WebSocketContext } from "../components/context/WebSocketContext";

const { subscribe, sendMessage, isConnected } = useContext(WebSocketContext);

useEffect(() => {
  // The callback receives an already parsed object (JSON.parse is done for you).
  const unsubscribe = subscribe((message) => {
    if (message.event === "task.created") { /* ... */ }
  });
  return unsubscribe;               // always unsubscribe on unmount
}, [subscribe]);

sendMessage({ event: "workspace.join", workspaceId: 7 });   // you pass an object; returns false if the socket is not open
```

### The envelope (every event)

```json
{
  "event": "name.of.event",
  "workspaceId": 7,
  "data": { }
}
```

- `workspaceId` is present only on workspace events.
- `error` events have **no `data`**: they carry `code` and `message` at the top level (see section 5).
- Ids are numbers in JSON. Ids from the URL (`useParams`) are strings, so compare with `Number(a) === Number(b)`.
- Dates are ISO-8601 strings, e.g. `"2026-12-07T22:10:00.000Z"`.

---

## 2. Events the frontend SENDS

### `workspace.join`: enter a workspace room

```json
{ "event": "workspace.join", "workspaceId": 7 }
```

- **When:** on opening any page of a workspace. **`WorkspaceLayout` already does this** through `useWorkspacePresence`, so you don't need to.
- **Rules:**
  - A socket is in **one room at a time**. Joining workspace 8 leaves workspace 7.
  - Spring asks NestJS whether you are a member.
- **Answer:**
  - `workspace.presence.snapshot` to you;
  - `user.online` to the others, if this is your first tab in that room;
  - or an `error`: `workspace_access_denied`, `workspace_access_check_unavailable`, `workspace_access_changed` or `invalid_workspace_join`.

### `workspace.leave`: leave the room

```json
{ "event": "workspace.leave", "workspaceId": 7 }
```

- **When:** on leaving the workspace pages. `useWorkspacePresence` does it on unmount.
- **Answer:**
  - nothing to you;
  - `user.offline` to the others, if this was your last tab in that room;
  - or `error` `workspace_not_joined` if this socket wasn't in that room.

### `workspace.message.send`: send a workspace chat message

```json
{ "event": "workspace.message.send", "workspaceId": 7, "data": { "text": "Hello team" } }
```

- **Rules:**
  - You must have **joined** that room first.
  - The text is trimmed and must be **1 to 2000 characters**.
- **Answer:** `workspace.message.created` to **everyone in the room, you included**, or an `error`.

### `direct-message.send`: send a private message

```json
{ "event": "direct-message.send", "data": { "recipientUserId": 4, "text": "Hi!" } }
```

- **Rules:**
  - No room needed.
  - `recipientUserId` must be a positive integer.
  - The text must be 1 to 2000 characters.
- **Answer:** `direct-message.created` to **all tabs of the sender and of the recipient**, or an `error`.

Any other `event` value gives `error` `unsupported_event`.

---

## 3. Events the frontend RECEIVES

### Workspace presence (who is online in this workspace)

**`workspace.presence.snapshot`**: the full list, sent **only to you** right after `workspace.join`. You are included in the list.
```json
{
  "event": "workspace.presence.snapshot",
  "workspaceId": 7,
  "data": {
    "users": [
      { "userId": 3, "username": "said" },
      { "userId": 4, "username": "noura" }
    ]
  }
}
```

**`user.online`**: someone opened their **first** tab in this workspace.
```json
{ "event": "user.online", "workspaceId": 7, "data": { "userId": 5, "username": "kenza" } }
```

**`user.offline`**: someone closed their **last** tab in this workspace, left it, or was removed.
```json
{ "event": "user.offline", "workspaceId": 7, "data": { "userId": 5, "username": "kenza" } }
```

**What to do:**
1. Replace your list with the snapshot.
2. Add a user on `user.online`, remove them on `user.offline`.
3. Use `userId` as the key.

### Workspace chat

**`workspace.message.created`**: a message was saved in the database. The sender also receives it.
```json
{
  "event": "workspace.message.created",
  "workspaceId": 7,
  "data": {
    "message": {
      "id": 120,
      "workspaceId": 7,
      "senderUserId": 3,
      "text": "Hello team",
      "createdAt": "2026-12-07T22:10:00.000Z"
    }
  }
}
```

**What to do:** add the message if no message with the same `id` exists yet.

Watch the field names: this event uses `workspaceId` and `senderUserId`. The REST history (`GET /workspaces/:id/messages`) uses `workspace_id`, `user_id` and `body`. `useWorkspaceConnection.js` already converts one into the other.

### Direct messages

**`direct-message.created`**: sent to all tabs of the sender **and** of the recipient.
```json
{
  "event": "direct-message.created",
  "data": {
    "message": {
      "id": 88,
      "senderUserId": 3,
      "recipientUserId": 4,
      "text": "Hi!",
      "createdAt": "2026-12-07T22:11:00.000Z"
    }
  }
}
```

**What to do:**
1. The conversation partner is whichever of `senderUserId` / `recipientUserId` is **not** the current user.
2. Add the message to that conversation if the `id` is new.

`DirectMessageProvider` and `useDirectChat` already handle this.

### Task board

These events are sent to everyone in the workspace room, **including the person who made the change**.

**`task.created`**
```json
{
  "event": "task.created",
  "workspaceId": 7,
  "data": {
    "task": {
      "id": 15,
      "workspace_id": 7,
      "createdById": 3,
      "assign_id": 4,
      "title": "Write the README",
      "description": "Sections 1 to 3",
      "status": "TODO",
      "priority": "MEDIUM",
      "dueAt": "2026-12-20T00:00:00.000Z",
      "position": 0,
      "createdAt": "2026-12-07T22:10:00.000Z",
      "updatedAt": "2026-12-07T22:10:00.000Z"
    }
  }
}
```

**`task.updated`**: the **whole** task after the change, not only the changed fields.
```json
{ "event": "task.updated", "workspaceId": 7, "data": { "task": { "id": 15, "status": "IN_PROGRESS", "...": "all other fields" } } }
```

**`task.deleted`**: only the id.
```json
{ "event": "task.deleted", "workspaceId": 7, "data": { "taskId": 15 } }
```

**About the task object:**
- `data.task` has exactly the same fields as one item of `GET /workspaces/:id/tasks`.
- `status` is `TODO`, `IN_PROGRESS` or `DONE`.
- `priority` is `LOW`, `MEDIUM` or `HIGH`.
- `assign_id`, `description` and `dueAt` can be `null`.
- `position` is always `0` and not used.

**What to do:** only if `Number(message.workspaceId) === Number(workspaceId)`, either:
- **simplest:** reload the list with `GET /workspaces/:id/tasks`. Wait about 150 ms so that several quick events cause only one reload.
- **or:** created → add, updated → replace by `id`, deleted → remove `taskId`.

⚠️ `Tasks.jsx` does **not** listen yet. This is the work to do.

### Losing access to a workspace

**`workspace.access_revoked`**: you left the workspace, or an admin removed you. Only **your** tabs in that room receive it.
```json
{ "event": "workspace.access_revoked", "workspaceId": 7, "data": { "message": "Your access to this workspace was revoked" } }
```

**`workspace.deleted`**: the owner deleted the workspace. Everyone who was in the room receives it.
```json
{ "event": "workspace.deleted", "workspaceId": 7, "data": { "message": "This workspace was deleted" } }
```

**What to do:**
1. Leave the workspace pages: `navigate("/workspaces", { replace: true })`.
2. Show `data.message`.

⚠️ `WorkspaceLayout.jsx` handles `workspace.access_revoked` but **not** `workspace.deleted`. Add it next to the existing check.

After either event, the socket is no longer in any room. Spring has already removed it, so don't send `workspace.leave`.

### Notifications (bell counter)

**`notification.changed`**: something in **your** notifications changed. It goes to all your tabs, on any page; no room is needed.
```json
{ "event": "notification.changed", "data": { "type": "friend_request" } }
```

| `type` | Sent when |
| --- | --- |
| `friend_request` | Someone sent you a friend request |
| `workspace_invitation` | An admin invited you to a workspace |

**What to do:** reload the data. The event has no details. Call `GET /invitations/me` and/or `GET /friends/requests`. `Header`, `Dashboard` and `Notifications` already reload on **any** `notification.changed`, whatever the `type`.

Accepting, declining or canceling a friend request, and removing a friend, do **not** send any event today. The Friends page refreshes itself every 30 seconds.

---

## 4. Window events (inside the frontend only)

These are **browser** events (`window.dispatchEvent`), not WebSocket messages. They connect pages to each other.

| Event | Dispatched by | Meaning / what to do |
| --- | --- | --- |
| `realtime-connected` | `WebSocketProvider` (every successful connection) | The socket is open. Reload anything that depends on live data. |
| `realtime-reconnected` | `WebSocketProvider` (every connection **after the first**) | Events may have been missed while offline. **Reload** your page data (tasks, messages, notifications). |
| `invitations-updated` | `Notifications.jsx` (after accept or decline) | Reload invitation counts |
| `friends-updated` | `useFriends.js`, `Notifications.jsx` | Reload friend requests and counts |
| `profile-updated` | `Profile.jsx` (name or avatar changed) | Reload the current user's profile (Header, Sidebar) |

```js
useEffect(() => {
  const reload = () => loadTasks();
  window.addEventListener("realtime-reconnected", reload);
  return () => window.removeEventListener("realtime-reconnected", reload);
}, [loadTasks]);
```

---

## 5. Errors

An error goes **only to the socket that caused it**:
```json
{ "event": "error", "code": "workspace_access_denied", "message": "Workspace access denied" }
```

| `code` | When | Suggested UI |
| --- | --- | --- |
| `invalid_json` | The frame was not valid JSON | Developer bug |
| `invalid_event` | `event` missing | Developer bug |
| `unsupported_event` | Unknown `event` name | Developer bug |
| `authentication_missing` | No user on the socket (should not happen) | Reload the page |
| `invalid_workspace_join` | `workspaceId` missing or not a positive integer | Developer bug |
| `workspace_access_denied` | Not a member of that workspace | Redirect to `/workspaces` |
| `workspace_access_check_unavailable` | NestJS did not answer in time | "Real-time is unavailable, retrying…" |
| `workspace_access_changed` | Membership changed during the join | Send `workspace.join` again |
| `invalid_workspace_leave` | `workspaceId` missing or invalid in `workspace.leave` | Developer bug |
| `workspace_not_joined` | Sent a chat message to, or left, a room this socket hasn't joined | Join, then retry |
| `invalid_workspace_message` | Malformed `workspace.message.send` | Developer bug |
| `invalid_message_text` | Text missing, blank or over 2000 characters | Show under the input |
| `message_save_failed` | NestJS could not save the chat message | "Message not sent", with a retry |
| `invalid_direct_message` | Malformed `direct-message.send` | Developer bug |
| `invalid_recipient` | `recipientUserId` missing or not a positive integer | Developer bug |
| `direct_message_save_failed` | NestJS could not save the DM (for example, an unknown user) | "Message not sent", with a retry |

Errors don't say **which** message failed, so keep a "sending…" state per message and clear it when the matching `*.created` arrives.

---

## 6. Rules to remember

1. **REST is the source of truth.** WebSocket events only tell you that something changed. Load data with REST and use events to update or reload it.
2. **No replay.** Events sent while you are disconnected are lost, so reload on `realtime-reconnected`.
3. **You receive your own events.** De-duplicate by `id`.
4. **Always check `workspaceId`.** The global socket is shared by every page.
5. **One room per socket.** Only the workspace you are currently viewing sends you workspace events.
6. **Always `unsubscribe`** in the `useEffect` cleanup, or your handlers will run twice.

---

## 7. Quick test with DevTools

1. Open a workspace in two browsers, logged in as two members.
2. DevTools → **Network** → filter **WS** → click `ws` → **Messages**.
3. Act in the other browser: create a task, send a chat message, open or close a tab.
4. The JSON frames from this page appear live.
