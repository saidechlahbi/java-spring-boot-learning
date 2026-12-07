# REST API contract

This document records the current NestJS implementation used by the React frontend and Spring Boot. Controllers, DTOs, guards, services, and the Prisma schema are the source of truth. Browser integration status is recorded below; documenting a route does not mean that a frontend screen consumes it.

## Authentication integration: current behavior

The Docker frontend uses `https://localhost:8443` and the public API base URL `https://localhost:8443/api`. Direct NestJS calls use `http://localhost:3000` on the host, or `http://backend-nestjs:3000` inside the Compose network. Paths below are direct NestJS paths with no `/api` prefix; prepend `/api` when calling through Nginx. The optional local Vite frontend runs at `http://localhost:5173`.

No role restrictions are currently implemented on these authentication routes.

- Password login sets an HttpOnly `access_token` cookie and returns a success message; the JWT is not exposed to frontend JavaScript.
- Protected routes currently read **only** the `access_token` cookie. `Authorization: Bearer ...` is not supported by the current JWT strategy.
- Frontend requests to the API must use `credentials: 'include'` (Axios: `withCredentials: true`). JavaScript cannot read the HttpOnly cookie; use `GET /auth/me` to retrieve the signed-in user.
- Registration creates an account without signing the user in. There is no refresh-token endpoint.

## Available endpoints

The API has **41 controller-defined endpoints: 38 browser-facing routes and 3 internal routes for Spring Boot**. Avatar static-file serving is registered separately as Express middleware. User-authenticated routes require the `access_token` cookie; internal realtime routes instead require the `x-realtime-internal-secret` header. Workspace, invitation, task, friend, and message operations have additional membership, ownership, or participant restrictions described below.

### Browser-facing NestJS routes

| Method | Endpoint | Purpose | Authentication |
| --- | --- | --- | --- |
| GET | /health | Service health status | Not required |
| GET | /health/database | Database connectivity check | Not required |
| POST | /auth/register | Create an account | Not required |
| POST | /auth/login | Sign in with email or username | Not required |
| GET | /auth/me | Read the signed-in user | Required |
| POST | /auth/logout | Clear the authentication cookie | Not required |
| GET | /profiles/search | Find a public profile by exact username | Required |
| GET | /profiles/me | Read your profile | Required |
| GET | /profiles/:id | Read another user's profile | Required |
| PATCH | /profiles/me | Update your profile | Required |
| POST | /profiles/me/avatar | Upload or replace your avatar | Required |
| DELETE | /profiles/me/avatar | Delete your avatar | Required |
| GET | /uploads/avatars/:filename | Read an uploaded avatar image | Not required |
| POST | /workspaces | Create a workspace and administrator membership | Required |
| GET | /workspaces | List your active workspaces | Required; active membership |
| GET | /workspaces/:id | Read workspace details | Required; active membership |
| PATCH | /workspaces/:id | Update workspace details | Required; workspace owner |
| GET | /workspaces/:id/members | List active workspace members | Required; active membership |
| POST | /workspaces/:id/leave | Leave a workspace | Required; active membership; cannot be the owner |
| PATCH | /workspaces/:id/members/:userId/role | Change an active member's role | Required; workspace owner |
| DELETE | /workspaces/:id/members/:userId | Remove an active member | Required; active ADMIN membership; only the owner can remove an administrator |
| DELETE | /workspaces/:id | Delete a workspace and its related resources | Required; workspace owner |
| POST | /workspaces/:id/invitations | Create or renew a workspace invitation | Required; active ADMIN membership |
| GET | /invitations/me | List your pending, unexpired invitations | Required |
| POST | /invitations/:id/accept | Accept an invitation and join its workspace | Required; invitation recipient |
| POST | /invitations/:id/decline | Decline a pending, unexpired invitation | Required; invitation recipient |
| POST | /workspaces/:workspaceId/tasks | Create a task | Required; active membership |
| GET | /workspaces/:workspaceId/tasks | List workspace tasks | Required; active membership |
| PATCH | /workspaces/:workspaceId/tasks/:taskId | Update a task | Required; active membership; ADMIN or creator, or assignee for status only |
| DELETE | /workspaces/:workspaceId/tasks/:taskId | Delete a task | Required; active membership; ADMIN or creator |
| POST | /friends/requests | Send or renew a friend request | Required |
| GET | /friends/requests | List your sent and received pending friend requests | Required |
| PATCH | /friends/requests/:id/accept | Accept a pending friend request | Required; request recipient |
| PATCH | /friends/requests/:id/decline | Decline a pending friend request | Required; request recipient |
| PATCH | /friends/requests/:id/cancel | Cancel a pending friend request | Required; request sender |
| GET | /friends | List your accepted friendships | Required |
| DELETE | /friends/:id | Remove an accepted friendship | Required; either participant |
| GET | /direct-messages/:otherUserId | Read your conversation with another user | Required; both users must exist |
| GET | /workspaces/:workspaceId/messages | Read workspace message history | Required; active membership |

### Internal NestJS routes for Spring Boot

These calls go directly to NestJS, without the Nginx `/api` prefix. The browser must not receive the service secret. The shared Nginx API proxy does not itself block `/internal/` paths; the internal guard authenticates these routes.

| Method | Endpoint | Purpose | Authentication |
| --- | --- | --- | --- |
| POST | /internal/realtime/direct-messages | Persist a direct message for Spring | Internal service secret; both users must exist |
| POST | /internal/realtime/workspaces/:workspaceId/messages | Persist a workspace message for Spring | Internal service secret; sender must be an active member |
| GET | /internal/realtime/workspaces/:workspaceId/users/:userId/access | Check active membership for Spring | Internal service secret |

The unused root greeting (`GET /`), single-task read (`GET /workspaces/:workspaceId/tasks/:taskId`), and invitation cancellation (`DELETE /invitations/:id`) are intentionally removed and return `404`. Tasks are read through the workspace task collection. There is no workspace invitation-listing route (`GET /workspaces/:id/invitations`), browser notification REST API, or browser message-send REST route. Spring handles live message sends and notification delivery over WebSocket; NestJS owns message persistence, histories, invitations, and friend requests.

### Shared request and response rules

- JSON body fields use the exact names shown below. Body IDs are JSON numbers, not numeric strings. DTO validation rejects unknown fields with `400`; omission and `null` are distinct except where explicitly accepted.
- The global `ValidationPipe` enables `transform`, `whitelist`, `forbidNonWhitelisted`, and `stopAtFirstError`. The last option stops at the first failing constraint per property, so clients must not depend on the ordering of validation messages.
- Numeric path parameters are converted by the global pipe before `ParseIntPipe`. Values such as `10e0` can therefore resolve to `10`; use ordinary decimal IDs. Task, friend, message, and internal access controllers explicitly enforce `1`–`2147483647`. Profile, workspace, membership, and invitation path parameters have integer parsing only, without an explicit positive/32-bit range check; oversized values may reach Prisma and result in `500`.
- `GET /profiles/search` validates query parameters through a DTO; unknown query keys are rejected there. Other REST handlers ignore query parameters: adding pagination, sorting, filters, or an alternate user ID does not change their results. Handlers with no body DTO do not apply a body whitelist; send no body where none is documented.
- Resource IDs, foreign keys, and task `position` are JSON numbers. Dates are serialized as ISO 8601 strings. Nullable profile fields, workspace descriptions, task nullable fields, and pending-response timestamps are described in their endpoint sections. There is no common success envelope: retain each endpoint's actual wrapper and capitalization.
- Guards authenticate before DTO/path validation. Normal GET, PATCH, and DELETE responses use `200`; POST uses `201` except password login and workspace leave (`200`), and authentication uses JSON responses or cookies. Unhandled database/configuration failures use `500`; race errors are `409` only where explicitly translated by a service.

## Authentication endpoints

### `POST /auth/register`

Creates a user account. This endpoint does not require authentication.

#### Request

```http
POST /auth/register
Content-Type: application/json
Authentication: Not required
```

```json
{
  "email": "test@example.com",
  "username": "testuser",
  "firstName": "user",
  "lastName": "usert",
  "password": "password123"
}
```

| Field | Required | Validation |
| --- | --- | --- |
| `email` | Yes | Valid email string; trimmed and lowercased |
| `username` | Yes | Nonempty string after trimming and lowercasing; must not contain `@`; no length limit is declared |
| `firstName` | Yes | Nonempty string after trimming; no length limit is declared for registration |
| `lastName` | Yes | Nonempty string after trimming; no length limit is declared for registration |
| `password` | Yes | String of 8–72 characters; whitespace is preserved; also limited to 72 bytes by the service |

All five fields reject `null`. `confirmPassword` is a frontend-only field and is rejected if sent. Registration returns only the four selected fields below, without an ID, timestamps, token, or cookie.

#### Responses

**201 Created** — Returns the created user. The password is not included.

```json
{
  "email": "test@example.com",
  "username": "testuser",
  "firstName": "user",
  "lastName": "usert"
}
```

**400 Bad Request** — One or more fields failed validation. Validation messages are returned in the `message` array.

```json
{
  "message": [
    "Please enter a valid email address",
    "Password must be at least 8 characters long"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

**409 Conflict** — The email address or username is already in use, including when another registration creates the account after the initial availability check.

```json
{
  "message": "Email or username already exists",
  "error": "Conflict",
  "statusCode": 409
}
```

**500 Internal Server Error** — An unexpected server error occurred.

```json
{
  "message": "Internal server error",
  "statusCode": 500
}
```


### `POST /auth/login`

Logs in to an existing account using its email or username. Every account has a password hash.

#### Request
```http
POST http://localhost:3000/auth/login
Content-Type: application/json
Authentication: Not required
```

```json
{
  "identifier": "test",
  "password": "password123"
}
```

| Field | Required | Validation |
| --- | --- | --- |
| `identifier` | Yes | Nonempty string after trimming and lowercasing; exact email or username lookup |
| `password` | Yes | String of 8–72 characters; whitespace is preserved; also limited to 72 bytes by the service |

Both fields reject `null`; unknown fields are rejected. Unknown users receive `401` before the service's extra bcrypt byte-length check.


#### Responses

**200 OK** — Sets the `access_token` cookie with `HttpOnly`, `SameSite=Lax`, `Path=/`, `secure: false` for local HTTP, and a one-day lifetime. The JWT also expires after one day. Returns:

```json
{
  "message": "Logged in successfully"
}
```

The response does not include an access token. Authentication uses the browser-managed cookie.

**401 Unauthorized** — Returned when the identifier or password is incorrect.

```json
{
  "message": "Invalid credentials",
  "error": "Unauthorized",
  "statusCode": 401
}
```

**400 Bad Request** — One or more fields failed validation. Validation messages are returned in the `message` array.

```json
{
  "message": [
    "Email or username is required",
    "Password must be at least 8 characters long"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

**500 Internal Server Error** — An unexpected server error occurred.

```json
{
  "message": "Internal server error",
  "statusCode": 500
}
```

### `GET /auth/me`

#### Request

Requires a valid, unexpired application JWT in the `access_token` cookie.

```http
GET /auth/me
Cookie: access_token=<application_jwt>
```

`firstName` and `lastName` are always strings. This response is a direct object with an `id`; it does not contain `displayName`, `avatarUrl`, or timestamps. Use `/profiles/me` for the additional profile fields.

#### Responses

**200 OK**

```json
{
  "id": 1,
  "firstName": "user",
  "lastName": "user",
  "username": "usertest",
  "email": "usertest@example.com"
}
```

**401 Unauthorized** — Invalid/expired token
``` json
{
  "message": "Unauthorized",
  "statusCode": 401
}
```

**404 Not Found** — The token is valid, but the associated user no longer exists.

```json
{
  "message": "User was not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**500 Internal Server Error** — An unexpected server error occurred.

```json
{
  "message": "Internal server error",
  "statusCode": 500
}
```


### `POST /auth/logout`

Clears the `access_token` cookie. Authentication is not required.

#### Request

```http
POST /auth/logout
```

No request body. Use `credentials: 'include'` in frontend requests.

#### Responses

**201 Created** — Returns the current default status for this POST handler and expires the cookie.

```json
{
  "message": "Logged out successfully"
}
```

This does not revoke previously issued JWTs. Subsequent protected requests without the cookie return `401`.

## Profile endpoints

Every profile endpoint requires a valid `access_token` cookie. For frontend requests, use `credentials: 'include'`. Users can edit only their own profile through `/me`; any signed-in user can read `/profiles/:id` or look up a public profile through `/profiles/search`.

**401 Unauthorized** — Shared response for missing, invalid, or expired authentication on any profile endpoint:

```json
{
  "message": "Unauthorized",
  "statusCode": 401
}
```

Unexpected server errors can return `500` as described under Response convention.

### `GET /profiles/search`

Finds one user by exact username. Authentication is required. This is an exact lookup, not a partial or paginated search.

#### Request

```http
GET /profiles/search?username=invitee
Cookie: access_token=<application_jwt>
```

| Query field | Required | Validation |
| --- | --- | --- |
| `username` | Yes | Nonempty string; trimmed and lowercased before lookup |

Unknown query fields are rejected by the global validation pipe. No request body.

#### Responses

**200 OK** — Returns public fields inside `user`, including the ID needed to send a friend request. Email and password data are excluded. Names, display name, and avatar URL can be `null`.

```json
{
  "user": {
    "id": 8,
    "username": "invitee",
    "firstName": "Invited",
    "lastName": "User",
    "displayName": null,
    "avatarUrl": null
  }
}
```

**400 Bad Request** — The username is missing, empty after trimming, not a string, or the query contains an unknown field. Validation errors use a `message` array.

**401 Unauthorized** — The authentication cookie is missing, invalid, or expired.

**404 Not Found** — No user has the normalized username.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

### `GET /profiles/me`

Reads the signed-in user's profile, including their email. This endpoint does not return an `id`, `createdAt`, or `updatedAt`.

#### Request

```http
GET /profiles/me
Cookie: access_token=<application_jwt>
```

No request body.

#### Responses

**200 OK** — Returns the profile inside `user`. Names, display name, and avatar URL can be `null`.

```json
{
  "user": {
    "firstName": "user",
    "lastName": "usert",
    "displayName": null,
    "username": "testuser",
    "email": "test@example.com",
    "avatarUrl": "/uploads/avatars/550e8400-e29b-41d4-a716-446655440000.png"
  }
}
```

**404 Not Found** — The signed-in user no longer exists.

```json
{
  "message": "Not Found",
  "statusCode": 404
}
```

### `GET /profiles/:id`

Reads a user's profile by ID. Authentication is required. The response does not include their email or ID.

#### Request

```http
GET /profiles/1
Cookie: access_token=<application_jwt>
```

`id` must be an integer. No request body.

#### Responses

**200 OK** — Returns the requested profile. Names, display name, and avatar URL can be `null`.

```json
{
  "user": {
    "firstName": "user",
    "lastName": "usert",
    "displayName": null,
    "username": "testuser",
    "avatarUrl": null
  }
}
```

**400 Bad Request** — The ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**404 Not Found** — No user exists with this ID.

```json
{
  "message": "Not Found",
  "statusCode": 404
}
```

### `PATCH /profiles/me`

Updates the signed-in user's first name, last name, and display name.

#### Request

```http
PATCH /profiles/me
Content-Type: application/json
Cookie: access_token=<application_jwt>
```

```json
{
  "firstName": "user",
  "lastName": "usert",
  "displayName": "Test User"
}
```

All three fields are optional. When supplied as strings, first and last names must be 3–20 characters after trimming, and display name must be 3–30 characters after trimming. First and last names reject `null`; send `null` only to clear the display name. Omit a field to keep its existing value. An empty JSON object is accepted. Other fields, including email, username, and avatar URL, are rejected.

#### Responses

**200 OK** — Returns only the editable profile fields.

```json
{
  "user": {
    "lastName": "usert",
    "firstName": "user",
    "displayName": "Test User"
  }
}
```

**400 Bad Request** — A field has an invalid value or is not allowed.

```json
{
  "message": [
    "First name must contain at least 3 characters"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

**404 Not Found** — The signed-in user no longer exists.

```json
{
  "message": "Not Found",
  "statusCode": 404
}
```

### `POST /profiles/me/avatar`

Uploads an avatar for the signed-in user and replaces their previous avatar.

#### Request

```http
POST /profiles/me/avatar
Content-Type: multipart/form-data; boundary=<generated_boundary>
Cookie: access_token=<application_jwt>
```

Send one file under the field name `avatar`. Supported formats are JPEG, PNG, and WebP. The upload limit is 2 MiB (2,097,152 bytes); the file validator also requires a size strictly below that limit. File content is checked, so renaming another file to `.png` is not sufficient.

Let the browser set `Content-Type` with its multipart boundary.

#### Responses

**201 Created** — Returns the user ID and new avatar path inside `updateUser`.

```json
{
  "updateUser": {
    "id": 1,
    "avatarUrl": "/uploads/avatars/550e8400-e29b-41d4-a716-446655440000.png"
  }
}
```

The path starts at the API host's root. For direct NestJS access, prepend `http://localhost:3000`. The Docker frontend serves the same path at `https://localhost:8443/uploads/avatars/...` through Nginx; do not insert `/api` into the returned path. Resolve it against the API origin when the frontend and API use different origins.

**400 Bad Request** — No file was sent, the file failed size/type validation, or the multipart field is invalid. Validator-generated messages describe the failed check.

```json
{
  "message": "File is required",
  "error": "Bad Request",
  "statusCode": 400
}
```

The service can also return `400` with `message: "Unknown file format"` or `"Unsupported image format"` when its content check fails.

**413 Payload Too Large** — The upload exceeds the interceptor's 2 MiB limit.

```json
{
  "message": "File too large",
  "error": "Payload Too Large",
  "statusCode": 413
}
```

**404 Not Found** — The signed-in user no longer exists.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

### `DELETE /profiles/me/avatar`

Clears the signed-in user's avatar URL and attempts to delete the stored file.

#### Request

```http
DELETE /profiles/me/avatar
Cookie: access_token=<application_jwt>
```

No request body.

#### Responses

**200 OK** — The avatar URL is cleared. A file deletion failure is logged and does not change this response.

```json
{
  "message": "Avatar deleted successfully"
}
```

**200 OK** — The user already has no avatar.

```json
{
  "message": "No avatar to delete"
}
```

**404 Not Found** — The signed-in user no longer exists.

```json
{
  "message": "Not Found",
  "statusCode": 404
}
```

### `GET /uploads/avatars/:filename`

Serves an uploaded image. Authentication is not required.

#### Request

```http
GET /uploads/avatars/550e8400-e29b-41d4-a716-446655440000.png
```

Use the path returned by the profile or upload endpoint. No request body.

#### Responses

**200 OK** — Returns the image bytes with the corresponding image content type, rather than JSON.

**404 Not Found** — The file does not exist.

```json
{
  "message": "Cannot GET /uploads/avatars/missing.png",
  "error": "Not Found",
  "statusCode": 404
}
```

## Workspace endpoints

Every workspace endpoint requires a valid `access_token` cookie. For frontend requests, use `credentials: 'include'`.

Any signed-in user can create a workspace. The creator becomes its owner and automatically receives an `ADMIN` membership. Creation of the workspace and membership succeeds or fails together.

Workspace listing, details, and member listing require active membership (`leftAt: null`). Both `ADMIN` and `MEMBER` roles can read their workspaces and list members. Users without active membership cannot retrieve workspace details or member lists, including users who have left the workspace.

Active members can leave a workspace unless they are its owner. Active `ADMIN` members can remove other active members, but only the workspace owner can remove another administrator. Self-removal and removal of the workspace owner are forbidden.

Only the workspace owner can update workspace details, delete the workspace, or change member roles. These handlers check ownership without separately checking the caller's active membership. Member removal requires an active `ADMIN` membership, including for the workspace owner.

Leaving or removing a member ends their membership and clears their task assignments in one transaction. After that transaction commits, NestJS asks Spring to revoke that user's realtime workspace access. Deleting a workspace asks Spring to revoke access for the entire workspace after the database deletion succeeds. Spring failures are logged and do not undo the database changes or change a successful REST response.

**401 Unauthorized** — Shared response for missing, invalid, or expired authentication on any workspace endpoint:

```json
{
  "message": "Unauthorized",
  "statusCode": 401
}
```

**500 Internal Server Error** — Unexpected server errors on any workspace endpoint:

```json
{
  "message": "Internal server error",
  "statusCode": 500
}
```

### `POST /workspaces`

Creates a workspace owned by the signed-in user and adds that user as an administrator.

#### Request

```http
POST /workspaces
Content-Type: application/json
Cookie: access_token=<application_jwt>
```

```json
{
  "name": "Development Team",
  "description": "Our development workspace"
}
```

| Field | Required | Validation |
| --- | --- | --- |
| `name` | Yes | String; trimmed before validation; must be nonempty and no more than 100 characters after trimming |
| `description` | No | String of no more than 500 characters, or `null`; whitespace is preserved |

Whitespace-only names are rejected. An omitted description is stored as `null`; an empty string is also accepted. Workspace names do not have to be unique.

The owner and membership role come from the authenticated user and server logic. Unknown fields, including `owner_id`, `role`, and `workspaceMember`, are rejected with `400`.

#### Responses

**201 Created** — Returns the created workspace inside `workspace`.

```json
{
  "workspace": {
    "id": 1,
    "name": "Development Team",
    "owner_id": 7,
    "description": "Our development workspace",
    "createdAt": "2026-11-07T10:00:00.000Z",
    "updatedAt": "2026-11-07T10:00:00.000Z"
  }
}
```

The automatically created `ADMIN` membership is stored but is not included in the response. Workspace responses contain the fields shown above; they do not include member lists, user profiles, or related workspace resources. Timestamps are ISO 8601 strings.

**400 Bad Request** — The name is missing or invalid, the description is invalid, or an unknown field is supplied. Validation messages are returned in the `message` array. For example, an empty or whitespace-only name returns:

```json
{
  "message": [
    "A workspace name is required"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

Other validation messages include `Workspace name must not exceed 100 characters` and `Workspace description must not exceed 500 characters`. Unknown fields produce messages such as `property owner_id should not exist`.

### `GET /workspaces`

Lists workspaces where the signed-in user has active membership. This includes workspaces they created and workspaces they joined as a member.

#### Request

```http
GET /workspaces
Cookie: access_token=<application_jwt>
```

No request body. Pagination and sorting options are not implemented; response order is not guaranteed.

#### Responses

**200 OK** — Returns an array inside `workspaces`. The array contains only workspaces with an active membership for the signed-in user.

```json
{
  "workspaces": [
    {
      "id": 1,
      "name": "Development Team",
      "owner_id": 7,
      "description": "Our development workspace",
      "createdAt": "2026-11-07T10:00:00.000Z",
      "updatedAt": "2026-11-07T10:00:00.000Z"
    }
  ]
}
```

**200 OK** — The user has no active workspace memberships:

```json
{
  "workspaces": []
}
```

### `GET /workspaces/:id`

Reads a workspace by ID when the signed-in user has active membership.

#### Request

```http
GET /workspaces/1
Cookie: access_token=<application_jwt>
```

`id` must be an integer. No request body.

#### Responses

**200 OK** — Returns the workspace inside `workspace`. `description` can be `null`.

```json
{
  "workspace": {
    "id": 1,
    "name": "Development Team",
    "owner_id": 7,
    "description": null,
    "createdAt": "2026-11-07T10:00:00.000Z",
    "updatedAt": "2026-11-07T10:00:00.000Z"
  }
}
```

**400 Bad Request** — The ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**404 Not Found** — The workspace does not exist or the signed-in user has no active membership. Both cases return the same response.

```json
{
  "message": "Workspace not found",
  "error": "Not Found",
  "statusCode": 404
}
```

### `PATCH /workspaces/:id`

Updates a workspace's name or description. Only the workspace owner can use this endpoint; an `ADMIN` membership alone does not grant permission.

#### Request

```http
PATCH /workspaces/1
Content-Type: application/json
Cookie: access_token=<application_jwt>
```

```json
{
  "name": "Development Team",
  "description": "Updated workspace description"
}
```

`id` must be an integer.

| Field | Required | Validation |
| --- | --- | --- |
| `name` | No | String; trimmed before validation; must be nonempty and no more than 100 characters after trimming; `null` is rejected |
| `description` | No | String of no more than 500 characters, or `null`; whitespace is preserved |

Omitted fields keep their existing values. Send `null` to clear the description; an empty description string is also accepted. An empty JSON object is accepted. Unknown fields, including `owner_id`, `role`, and `workspaceMember`, are rejected with `400`.

#### Responses

**200 OK** — Returns the updated workspace inside `modifiedWorkspace`. `description` can be `null`. Timestamps are ISO 8601 strings.

```json
{
  "modifiedWorkspace": {
    "id": 1,
    "name": "Development Team",
    "owner_id": 7,
    "description": "Updated workspace description",
    "createdAt": "2026-11-07T10:00:00.000Z",
    "updatedAt": "2026-11-09T10:00:00.000Z"
  }
}
```

**400 Bad Request** — The workspace ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — A supplied name or description is invalid, or an unknown field is supplied. Validation messages are returned in the `message` array. For example, an empty or whitespace-only name returns:

```json
{
  "message": [
    "A workspace name is required"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

Other validation messages include `Workspace name must not exceed 100 characters` and `Workspace description must not exceed 500 characters`. Unknown fields produce messages such as `property owner_id should not exist`.

**403 Forbidden** — The signed-in user is not the workspace owner.

```json
{
  "message": "Only the workspace owner can modify this workspace",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist.

```json
{
  "message": "Workspace not found",
  "error": "Not Found",
  "statusCode": 404
}
```

### `GET /workspaces/:id/members`

Lists active members of a workspace where the signed-in user has active membership. Both `ADMIN` and `MEMBER` roles can use this endpoint.

#### Request

```http
GET /workspaces/1/members
Cookie: access_token=<application_jwt>
```

`id` must be an integer. No request body. Pagination and sorting options are not implemented; response order is not guaranteed.

#### Responses

**200 OK** — Returns active memberships inside `members`, including each member's role, user ID, join time, and selected profile fields. Avatar URL can be `null`.

```json
{
  "members": [
    {
      "role": "ADMIN",
      "user_id": 7,
      "joinedAt": "2026-11-07T10:00:00.000Z",
      "user": {
        "username": "testuser",
        "firstName": "user",
        "lastName": "usert",
        "avatarUrl": null
      }
    },
    {
      "role": "MEMBER",
      "user_id": 8,
      "joinedAt": "2026-11-08T10:00:00.000Z",
      "user": {
        "username": "teammate",
        "firstName": "Teammate",
        "lastName": "User",
        "avatarUrl": null
      }
    }
  ]
}
```

Members who have left are excluded. The response does not include email addresses, membership IDs, or other profile fields. `joinedAt` is an ISO 8601 string.

**400 Bad Request** — The workspace ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**404 Not Found** — The workspace does not exist or the signed-in user has no active membership. Both cases return the same response.

```json
{
  "message": "Workspace not found",
  "error": "Not Found",
  "statusCode": 404
}
```

### `POST /workspaces/:id/leave`

Ends the signed-in user's active membership by setting `leftAt`. Both `ADMIN` and `MEMBER` roles can leave, but the workspace owner cannot leave.

#### Request

```http
POST /workspaces/1/leave
Cookie: access_token=<application_jwt>
```

`id` must be an integer. No request body.

#### Responses

**200 OK** — Returns a success message. The membership is retained with a departure timestamp; the workspace is not deleted. It no longer appears in the user's workspace list, and workspace details and member listing are no longer accessible to that user.

```json
{
  "message": "Workspace left successfully"
}
```

**400 Bad Request** — The workspace ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user owns the workspace. Ownership transfer is not currently available through an API endpoint.

```json
{
  "message": "The workspace owner cannot leave. Delete the workspace instead.",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist or the signed-in user has no active membership. Repeating a successful leave request also returns this response.

```json
{
  "message": "Workspace not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — The signed-in user's membership ended after the initial membership check, before the leave operation could be applied.

```json
{
  "message": "Member is no longer active",
  "error": "Conflict",
  "statusCode": 409
}
```

### `PATCH /workspaces/:id/members/:userId/role`

Changes an active member's role. Only the workspace owner can use this endpoint; an `ADMIN` membership alone does not grant permission. The owner's own role cannot be changed.

#### Request

```http
PATCH /workspaces/1/members/8/role
Content-Type: application/json
Cookie: access_token=<application_jwt>
```

```json
{
  "role": "ADMIN"
}
```

Both `id` and `userId` must be integers. `userId` identifies the user's account, not the membership ID.

| Field | Required | Validation |
| --- | --- | --- |
| `role` | Yes | Must be exactly `ADMIN` or `MEMBER`; values are not trimmed or normalized |

Send `MEMBER` to demote an administrator. Unknown fields, including `user_id`, `workspace_id`, and `leftAt`, are rejected with `400`.

#### Responses

**200 OK** — Returns the updated membership inside `updaterole`. Setting the role to its existing value is also accepted.

```json
{
  "updaterole": {
    "id": 2,
    "role": "ADMIN",
    "workspace_id": 1,
    "user_id": 8,
    "joinedAt": "2026-11-08T10:00:00.000Z",
    "leftAt": null,
    "createdAt": "2026-11-08T10:00:00.000Z",
    "updatedAt": "2026-11-09T10:00:00.000Z"
  }
}
```

The response contains the membership's scalar fields, without a user profile or workspace object. Timestamps are ISO 8601 strings.

**400 Bad Request** — Either path ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The role is missing or invalid, or an unknown field is supplied. DTO validation messages are returned in the `message` array. For example, `role: "admin"` returns:

```json
{
  "message": [
    "Workspace role must be ADMIN or MEMBER"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user is not the workspace owner.

```json
{
  "message": "Only the workspace owner can change member roles",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — The target user is the workspace owner. This check occurs before checking whether the caller is the owner.

```json
{
  "message": "The workspace owner cannot change their own role.",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist.

```json
{
  "message": "Workspace not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — The target user has no active membership in this workspace, including a user who has left.

```json
{
  "message": "Active workspace member not found",
  "error": "Not Found",
  "statusCode": 404
}
```

### `DELETE /workspaces/:id/members/:userId`

Removes another active member by setting their membership's `leftAt`. The signed-in user must have an active `ADMIN` membership. Only the workspace owner can remove another administrator. Self-removal and removal of the workspace owner are forbidden.

The membership and its history are retained. The removed user no longer sees the workspace in their workspace list and cannot retrieve its details or member list.

#### Request

```http
DELETE /workspaces/1/members/8
Cookie: access_token=<application_jwt>
```

Both `id` and `userId` must be integers. `userId` identifies the user's account, not the membership ID. No request body.

#### Responses

**200 OK** — Returns a success message after ending the target user's active membership.

```json
{
  "message": "Member removed from the workspace successfully."
}
```

**400 Bad Request** — Either path ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user tries to remove themselves. This check occurs before the workspace lookup. Use `POST /workspaces/:id/leave` instead.

```json
{
  "message": "You cannot remove yourself. Use the leave workspace endpoint instead.",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — The signed-in user has no active `ADMIN` membership in the workspace.

```json
{
  "message": "Only workspace admins can remove members.",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — The target user is the workspace owner.

```json
{
  "message": "The workspace owner cannot be removed.",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — An administrator who is not the owner tries to remove another administrator.

```json
{
  "message": "Only the workspace owner can remove an admin.",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — The target's role or active membership changed before the removal could be applied.

```json
{
  "message": "Member role or membership status has changed.",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist.

```json
{
  "message": "Workspace not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — The target user has no active membership in this workspace. Repeating a successful removal request also returns this response.

```json
{
  "message": "The specified user is not an active member of this workspace.",
  "error": "Not Found",
  "statusCode": 404
}
```

### `DELETE /workspaces/:id`

Deletes a workspace. Only the workspace owner can use this endpoint; an `ADMIN` membership alone does not grant permission.

The workspace and its memberships, invitations, workspace messages, and tasks are deleted. User accounts and direct messages are retained.

#### Request

```http
DELETE /workspaces/1
Cookie: access_token=<application_jwt>
```

`id` must be an integer. No request body.

#### Responses

**200 OK** — Returns a success message after deleting the workspace and its related resources.

```json
{
  "message": "Workspace deleted successfully"
}
```

**400 Bad Request** — The workspace ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user is not the workspace owner.

```json
{
  "message": "Only the workspace owner can delete the workspace",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist. Repeating a successful deletion request also returns this response.

```json
{
  "message": "Workspace not found",
  "error": "Not Found",
  "statusCode": 404
}
```

## Invitation endpoints

Every invitation endpoint requires a valid `access_token` cookie. For frontend requests, use `credentials: 'include'`.

Creating, declining, and accepting an invitation all return the result inside `invitation`: `{ "invitation": ... }`. Listing received invitations returns an array inside `invitations`.

Only active `ADMIN` members can invite users to a workspace. Any signed-in user can list their own received invitations; workspace membership is not required for this listing.

Only the invitation recipient can accept or decline an invitation. An `ADMIN` role is not required. Acceptance creates or reactivates a `MEMBER` membership; an already active member cannot accept an invitation to the same workspace. Declining does not require workspace membership.

The API does not provide administrator cancellation of invitations. A pending invitation remains usable by its recipient until it is accepted, declined, or expires. Existing `CANCELLED` records remain eligible for normal renewal; the cleanup does not require a schema or data conversion.

**401 Unauthorized** — Shared response for missing, invalid, or expired authentication on any invitation endpoint:

```json
{
  "message": "Unauthorized",
  "statusCode": 401
}
```

**500 Internal Server Error** — Unexpected server errors on any invitation endpoint:

```json
{
  "message": "Internal server error",
  "statusCode": 500
}
```

### `POST /workspaces/:id/invitations`

Invites an existing user to a workspace by username. The signed-in user must have an active `ADMIN` membership (`leftAt: null`), including when they own the workspace. Users cannot invite themselves or an existing active member. A user who previously left the workspace can be invited again.

#### Request

```http
POST /workspaces/1/invitations
Content-Type: application/json
Cookie: access_token=<application_jwt>
```

```json
{
  "username": "invitee"
}
```

`id` must be an integer and identifies the workspace.

| Field | Required | Validation |
| --- | --- | --- |
| `username` | Yes | Nonempty string identifying the user to invite; leading and trailing whitespace is trimmed; `null` is rejected |

The invitee ID is resolved by an exact, case-sensitive `username` lookup. Unlike registration, login, and profile search, this DTO does not lowercase the username; use the stored lowercase username for accounts created by those sign-in flows. The inviter, workspace, status, and expiration are set by the server. Unknown fields, including the former `inviteeId` field, `invitedById`, `workspace_id`, and `status`, are rejected with `400`.

#### Responses

**201 Created** — Returns the invitation inside `invitation`. The invitation has status `PENDING` and expires seven days after this request.

```json
{
  "invitation": {
    "id": 1,
    "workspace_id": 1,
    "inviteeId": 8,
    "invitedById": 7,
    "status": "PENDING",
    "expiresAt": "2026-12-09T10:00:00.000Z",
    "respondedAt": null
  }
}
```

If an invitation already exists for this workspace and invitee, it is reused unless it is still pending and unexpired. Reusing an invitation resets its status to `PENDING`, sets a new seven-day expiration, clears `respondedAt`, and updates `invitedById` to the current inviter. Its ID and creation time are retained, and the response still uses `201`.

The response contains only the selected fields shown above, without nested user or workspace objects, `token_hash`, `createdAt`, or `updatedAt`. Timestamps are ISO 8601 strings. Creating an invitation does not add the invitee as a workspace member.

Creation and renewal run in a database transaction. Renewal locks the existing invitation before checking membership, using the same invitation-before-membership order as acceptance. Concurrent creation cannot store duplicate invitations for the same workspace and invitee; a competing request returns `409`. If acceptance commits first, a waiting renewal sees the active membership and returns `409` without reverting the invitation to `PENDING`.

After a successful commit, both creation and renewal send a `workspace_invitation` notification to the invitee through Spring. Failed transactions do not send notifications. Spring errors are logged and do not undo the invitation or change the `201` response. The [realtime contract](realtime-events.md#user-notifications-from-nestjs-to-spring-boot) describes the outgoing request and Spring's `notification.changed` delivery.

**400 Bad Request** — The workspace ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The username is missing, is not a string, is empty after trimming, or an unknown field is supplied. DTO validation messages are returned in the `message` array. For example, `username: "   "` returns:

```json
{
  "message": [
    "user name must not be empty"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The signed-in user tries to invite themselves. This check occurs after the workspace lookup, the active `ADMIN` membership check, and the invitee lookup by username.

```json
{
  "message": "You cannot invite yourself",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user has no active `ADMIN` membership in the workspace.

```json
{
  "message": "You do not have permission to invite users",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist.

```json
{
  "message": "Workspace not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — No user exists with the supplied username.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — The invitee already has an active membership in this workspace.

```json
{
  "message": "User is already a member of this workspace",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — The invitee already has a pending invitation whose expiration is later than the current time.

```json
{
  "message": "User already has a pending invitation",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — Another request created an invitation for this workspace and invitee after the initial lookup.

```json
{
  "message": "An invitation already exists for this user in this workspace",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — The invitation changed before its renewal could be applied.

```json
{
  "message": "Invitation has been modified by another request",
  "error": "Conflict",
  "statusCode": 409
}
```

### `GET /invitations/me`

Lists invitations received by the signed-in user that have status `PENDING` and an expiration later than the current time. Expired invitations and invitations with other statuses are excluded.

#### Request

```http
GET /invitations/me
Cookie: access_token=<application_jwt>
```

No request body. The recipient comes from the authenticated user. Pagination and sorting options are not implemented; response order is not guaranteed.

#### Responses

**200 OK** — Returns an array inside `invitations`, including each invitation's ID, status, expiration, workspace ID and name, and inviter username. `expiresAt` is an ISO 8601 string.

```json
{
  "invitations": [
    {
      "id": 1,
      "status": "PENDING",
      "expiresAt": "2026-12-09T10:00:00.000Z",
      "workspace": {
        "name": "Development Team",
        "id": 1
      },
      "invitedBy": {
        "username": "testuser"
      }
    }
  ]
}
```

**200 OK** — The user has no pending, unexpired invitations:

```json
{
  "invitations": []
}
```

### `POST /invitations/:id/accept`

Accepts an invitation received by the signed-in user and joins its workspace. The invitation must have status `PENDING` and an expiration later than the current time. The recipient must not already be an active member of that workspace.

#### Request

```http
POST /invitations/1/accept
Cookie: access_token=<application_jwt>
```

`id` must be an integer and identifies the invitation. No request body. The recipient comes from the authenticated user, and the workspace comes from the invitation.

#### Responses

**201 Created** — Uses the default status for this POST handler. Sets the invitation's status to `ACCEPTED`, records the response time in `respondedAt`, and creates or reactivates the recipient's workspace membership. Returns the selected fields inside `invitation`; `respondedAt` is an ISO 8601 string.

```json
{
  "invitation": {
    "id": 1,
    "workspace_id": 1,
    "inviteeId": 8,
    "status": "ACCEPTED",
    "respondedAt": "2026-12-02T11:00:00.000Z"
  }
}
```

If no membership exists, a new membership is created with the default role `MEMBER` and `leftAt: null`. If the recipient previously left the workspace, the existing membership is reactivated by setting `leftAt` to `null` and its role to `MEMBER`, even if its previous role was `ADMIN`. Reactivation retains the original `joinedAt` value.

The membership change and invitation update run in one database transaction: if either fails, neither change is saved. The conditional invitation update acquires the invitation's row lock before membership is read or changed. Concurrent acceptance requests allow only one successful acceptance. The invitation is retained, and accepted invitations no longer appear in `GET /invitations/me`. The response does not include the membership object or `expiresAt`.

**400 Bad Request** — The invitation ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The invitation is pending but has expired (`expiresAt` is at or before the current time).

```json
{
  "message": "Invitation has expired",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user is not the invitation recipient. An `ADMIN` role does not bypass this check.

```json
{
  "message": "You are not authorized to accept this invitation",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The invitation does not exist. This check occurs before the recipient check.

```json
{
  "message": "Invitation is not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — The invitation no longer has status `PENDING`. Repeating a successful acceptance request also returns this response. The status check occurs after the recipient check and before the expiration check.

```json
{
  "message": "Invitation is not pending",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — The recipient already has an active membership (`leftAt: null`) in this workspace. This check occurs after the invitation checks, inside the transaction; the invitation remains unchanged.

```json
{
  "message": "You are already a member of this workspace",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — A competing response changed the invitation, or it expired between the initial read and the conditional acceptance update. No membership change is saved.

```json
{
  "message": "Invitation is no longer pending or has expired",
  "error": "Conflict",
  "statusCode": 409
}
```

### `POST /invitations/:id/decline`

Declines an invitation received by the signed-in user. The invitation must have status `PENDING` and an expiration later than the current time.

#### Request

```http
POST /invitations/1/decline
Cookie: access_token=<application_jwt>
```

`id` must be an integer and identifies the invitation. No request body. The recipient comes from the authenticated user.

#### Responses

**201 Created** — Uses the default status for this POST handler. Sets the invitation's status to `DECLINED` and records the response time in `respondedAt`. Returns the selected fields inside `invitation`; timestamps are ISO 8601 strings.

```json
{
  "invitation": {
    "id": 1,
    "workspace_id": 1,
    "inviteeId": 8,
    "status": "DECLINED",
    "expiresAt": "2026-12-09T10:00:00.000Z",
    "respondedAt": "2026-12-02T11:00:00.000Z"
  }
}
```

The invitation is retained, and workspace membership is unchanged. Declined invitations no longer appear in `GET /invitations/me`.

Expiration is checked before the write. The conditional decline update guards `status: PENDING` only; unlike acceptance, it does not recheck expiration in the update predicate.

**400 Bad Request** — The invitation ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The invitation is pending but has expired (`expiresAt` is at or before the current time).

```json
{
  "message": "This invitation has expired",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user is not the invitation recipient.

```json
{
  "message": "You are not authorized to decline this invitation",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The invitation does not exist.

```json
{
  "message": "Invitation not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — The invitation no longer has status `PENDING`. Repeating a successful decline request also returns this response. The status check occurs before the expiration check.

```json
{
  "message": "Only pending invitations can be declined",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — Another request changed the invitation after the initial checks, before the conditional decline could be applied.

```json
{
  "message": "Invitation is no longer pending",
  "error": "Conflict",
  "statusCode": 409
}
```

## Task endpoints

Every task endpoint requires a valid `access_token` cookie and active workspace membership (`leftAt: null`), including for the workspace owner. For frontend requests, use `credentials: 'include'`.

Both `ADMIN` and `MEMBER` roles can create and list tasks. The workspace task list supplies the complete scalar task records used to display and edit the board. Active administrators and the task's creator can update all editable fields or delete the task. An active assignee who is neither an administrator nor the creator can update only its status. Other members cannot update or delete it. Workspace ownership does not grant separate task permissions.

Task responses contain scalar fields only, without nested creator, assignee, or workspace objects. `assign_id` identifies the assignee's user account, not their membership ID. `description`, `assign_id`, and `dueAt` can be `null`; timestamps are ISO 8601 strings.

All task path IDs must be integers from `1` to `2147483647`. Out-of-range integer IDs return `400` with `message: "ID must be between 1 and 2147483647"`; non-integers return the `ParseIntPipe` error shown below. `assign_id` has the same range when non-null.

`dueAt` must pass strict ISO 8601 calendar-date validation and be parseable by JavaScript's `Date`. A newly supplied deadline before today's calendar date in `Africa/Casablanca` returns `400` with `message: "Due date cannot be in the past"`; a value passing the DTO but not parseable by the service returns `400` with `message: "Invalid due date"`. These service errors have a string `message`, `error: "Bad Request"`, and `statusCode: 400`. Earlier times on today's date are accepted; the backend has no `2100-12-31` maximum. On update, the same stored instant is accepted even if overdue, omission preserves it, and `null` clears it.

Task examples below use December 2026 deadlines; replace them with a current or future Casablanca date when replaying requests later. No title or description length limit is declared by the task DTOs.

Task creation, updates, and deletion run in transactions. Writes lock the relevant active memberships in user-ID order before the task, so membership departure and assignment changes are serialized. Successful commits publish `task.created`, `task.updated`, or `task.deleted` to Spring with the workspace ID and the saved task or deleted task ID. Failed transactions publish no event. Spring failures are logged and do not undo the write or change a successful REST response.

**401 Unauthorized** — Shared response for missing, invalid, or expired authentication on any task endpoint:

```json
{
  "message": "Unauthorized",
  "statusCode": 401
}
```

**500 Internal Server Error** — Unexpected server errors on any task endpoint:

```json
{
  "message": "Internal server error",
  "statusCode": 500
}
```

### `POST /workspaces/:workspaceId/tasks`

Creates a task in a workspace where the signed-in user has active membership. The creator is taken from the authenticated user. A supplied assignee must also be an active member of this workspace.

#### Request

```http
POST /workspaces/1/tasks
Content-Type: application/json
Cookie: access_token=<application_jwt>
```

```json
{
  "title": "Prepare the release",
  "description": "Review the release checklist",
  "priority": "HIGH",
  "assign_id": 8,
  "dueAt": "2026-12-20T18:00:00.000Z"
}
```

`workspaceId` must be an integer.

| Field | Required | Validation |
| --- | --- | --- |
| `title` | Yes | Nonempty string; whitespace is preserved, so a whitespace-only title is accepted; `null` is rejected |
| `description` | No | String or `null`; an empty string is accepted |
| `priority` | No | Must be exactly `LOW`, `MEDIUM`, or `HIGH`; defaults to `MEDIUM` when omitted; `null` is rejected |
| `assign_id` | No | Integer from `1` to `2147483647`, or `null`; must identify an active workspace member when supplied as an integer; numeric strings are rejected |
| `dueAt` | No | ISO 8601 date string or `null`; the date cannot be before today in `Africa/Casablanca` |

The server sets `createdById` and `workspace_id`, initializes `status` to `TODO` and `position` to `0`, and generates the ID and timestamps. Omitted `description`, `assign_id`, and `dueAt` become `null`. Unknown fields, including `createdById`, `workspace_id`, `status`, and `position`, are rejected with `400`.

#### Responses

**201 Created** — Returns the created task inside `task`.

```json
{
  "task": {
    "id": 1,
    "workspace_id": 1,
    "createdById": 7,
    "assign_id": 8,
    "title": "Prepare the release",
    "description": "Review the release checklist",
    "status": "TODO",
    "priority": "HIGH",
    "dueAt": "2026-12-20T18:00:00.000Z",
    "position": 0,
    "createdAt": "2026-12-02T10:00:00.000Z",
    "updatedAt": "2026-12-02T10:00:00.000Z"
  }
}
```

**400 Bad Request** — The workspace ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — A field is missing or invalid, or an unknown field is supplied. DTO validation messages are returned in the `message` array. For example, an empty title returns:

```json
{
  "message": [
    "title should not be empty"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

Other validation messages include `priority must be one of the following values: LOW, MEDIUM, HIGH`, `assign_id must not be less than 1`, and `dueAt must be a valid ISO 8601 date string`. Unknown fields produce messages such as `property status should not exist`.

**400 Bad Request** — The supplied assignee has no active membership in this workspace.

```json
{
  "message": "Assignee is not an active member of this workspace",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user has no active membership in this workspace.

```json
{
  "message": "User is not an active member of this workspace",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist. This check occurs before the membership and assignee checks.

```json
{
  "message": "Workspace does not exist",
  "error": "Not Found",
  "statusCode": 404
}
```

### `GET /workspaces/:workspaceId/tasks`

Lists all tasks in a workspace where the signed-in user has active membership. Both `ADMIN` and `MEMBER` roles can read tasks created by or assigned to any member.

#### Request

```http
GET /workspaces/1/tasks
Cookie: access_token=<application_jwt>
```

`workspaceId` must be an integer. No request body. Tasks are ordered by `position` ascending, then `id` ascending. Filtering and pagination options are not implemented.

#### Responses

**200 OK** — Returns an array inside `tasks`.

```json
{
  "tasks": [
    {
      "id": 1,
      "workspace_id": 1,
      "createdById": 7,
      "assign_id": 8,
      "title": "Prepare the release",
      "description": "Review the release checklist",
      "status": "TODO",
      "priority": "HIGH",
      "dueAt": "2026-12-20T18:00:00.000Z",
      "position": 0,
      "createdAt": "2026-12-02T10:00:00.000Z",
      "updatedAt": "2026-12-02T10:00:00.000Z"
    }
  ]
}
```

A workspace with no tasks returns:

```json
{
  "tasks": []
}
```

**400 Bad Request** — The workspace ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user has no active membership in this workspace.

```json
{
  "message": "User is not an active member of this workspace",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist.

```json
{
  "message": "Workspace does not exist",
  "error": "Not Found",
  "statusCode": 404
}
```

### `PATCH /workspaces/:workspaceId/tasks/:taskId`

Updates a task in a workspace where the signed-in user has active membership. An active `ADMIN` member or the task's creator can update any editable field. An assignee who is neither an administrator nor the creator can send only `status`; all other members are forbidden from updating the task.

#### Request

```http
PATCH /workspaces/1/tasks/1
Content-Type: application/json
Cookie: access_token=<application_jwt>
```

```json
{
  "title": "Prepare the release",
  "description": null,
  "status": "IN_PROGRESS",
  "priority": "HIGH",
  "assign_id": 8,
  "dueAt": "2026-12-21T18:00:00.000Z"
}
```

Both `workspaceId` and `taskId` must be integers. The task must belong to the workspace identified in the path.

| Field | Required | Validation |
| --- | --- | --- |
| `title` | No | Nonempty string; whitespace is preserved, so a whitespace-only title is accepted; `null` is rejected |
| `description` | No | String or `null`; an empty string is accepted |
| `status` | No; required for an assignee without full edit permission | Must be exactly `TODO`, `IN_PROGRESS`, or `DONE`; `null` is rejected |
| `priority` | No | Must be exactly `LOW`, `MEDIUM`, or `HIGH`; `null` is rejected |
| `assign_id` | No | Integer from `1` to `2147483647`, or `null`; must identify an active workspace member when supplied as an integer; numeric strings are rejected |
| `dueAt` | No | ISO 8601 date string or `null`; the date cannot be before today in `Africa/Casablanca` |

An unchanged stored due date is accepted on update even if it is now overdue. Omitting `dueAt` preserves it; `null` clears it.

Omitted fields keep their existing values. Send `null` to clear the description, remove the assignee, or clear the due date. An empty JSON object is accepted for administrators and creators. Unknown fields, including `createdById`, `workspace_id`, and `position`, are rejected with `400`.

An assignee without full edit permission must send a status-only body, for example:

```json
{
  "status": "DONE"
}
```

#### Responses

**200 OK** — Returns the updated task inside `updatedTask`.

```json
{
  "updatedTask": {
    "id": 1,
    "workspace_id": 1,
    "createdById": 7,
    "assign_id": 8,
    "title": "Prepare the release",
    "description": null,
    "status": "IN_PROGRESS",
    "priority": "HIGH",
    "dueAt": "2026-12-21T18:00:00.000Z",
    "position": 0,
    "createdAt": "2026-12-02T10:00:00.000Z",
    "updatedAt": "2026-12-02T11:00:00.000Z"
  }
}
```

**400 Bad Request** — Either path ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — A supplied field is invalid, or an unknown field is supplied. DTO validation messages are returned in the `message` array. For example, `status: "done"` or `status: null` returns:

```json
{
  "message": [
    "status must be one of the following values: TODO, IN_PROGRESS, DONE"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

The other editable fields use the same validation rules as task creation. Unknown fields produce messages such as `property position should not exist`.

**400 Bad Request** — An administrator or creator supplies an assignee who has no active membership in this workspace.

```json
{
  "message": "Assignee is not an active member of this workspace",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — An assignee without full edit permission sends an empty JSON object.

```json
{
  "message": "Status is required",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user has no active membership in this workspace. This check occurs before the task lookup and task-specific permission checks.

```json
{
  "message": "User is not an active member of this workspace",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — An assignee without full edit permission includes any editable field other than `status`, even when its value is unchanged.

```json
{
  "message": "You can only update task status",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — The signed-in member is neither an administrator, the creator, nor the assignee.

```json
{
  "message": "Task can not be updated",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist.

```json
{
  "message": "Workspace does not exist",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — The task does not exist or belongs to another workspace. This check occurs before task-specific permission and assignee checks.

```json
{
  "message": "Task does not exist",
  "error": "Not Found",
  "statusCode": 404
}
```

### `DELETE /workspaces/:workspaceId/tasks/:taskId`

Deletes a task from a workspace where the signed-in user has active membership. Only active `ADMIN` members and the task's creator can delete it. Being the assignee alone does not grant deletion permission.

#### Request

```http
DELETE /workspaces/1/tasks/1
Cookie: access_token=<application_jwt>
```

Both `workspaceId` and `taskId` must be integers. No request body. The task must belong to the workspace identified in the path.

#### Responses

**200 OK** — Permanently deletes the task and returns a success message.

```json
{
  "message": "Task deleted successfully"
}
```

**400 Bad Request** — Either path ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user has no active membership in this workspace. This check occurs before the task lookup and deletion permission check.

```json
{
  "message": "User is not an active member of this workspace",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — The signed-in member is neither an administrator nor the task's creator.

```json
{
  "message": "You are not authorized to delete this task",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The workspace does not exist.

```json
{
  "message": "Workspace does not exist",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — The task does not exist or belongs to another workspace. Repeating a successful deletion request also returns this response. The task lookup occurs before the deletion permission check.

```json
{
  "message": "Task is not available",
  "error": "Not Found",
  "statusCode": 404
}
```

## Friend endpoints

Every friend endpoint requires a valid `access_token` cookie. For frontend requests, use `credentials: 'include'`. Workspace membership and roles are not required. Only the recipient can accept or decline a request, only the sender can cancel it, and either participant can remove an accepted friendship.

A friendship stores one record per pair of users: `userLowId` is the smaller user ID, `userHighId` is the larger, and `requestedById` identifies the sender. The other participant is the recipient. Requests start as `PENDING`; accepting, declining, and cancelling set `ACCEPTED`, `DECLINED`, and `CANCELLED`, respectively. Declined or cancelled records can be reused by either participant to send another request. Removing an accepted friendship deletes its record.

In paths, `id` identifies the friendship record, not the other user's account. It must be an integer from `1` to `2147483647`. Use the `id` returned in a request response or `friendshipId` from `GET /friends`.

Create, accept, decline, and cancel responses contain the friendship's scalar fields inside `friendShip`, `accepted`, `declined`, and `cancelRequest`, respectively. Pending-request listings also include `userLow` and `userHigh` profiles; accepted-friend listings return only the other user's profile and `friendshipId`. Timestamps are ISO 8601 strings, and `respondedAt` is `null` while a request is pending. Profile names, display names, and avatar URLs can be `null`.

**401 Unauthorized** — Shared response for missing, invalid, or expired authentication on any friend endpoint:

```json
{
  "message": "Unauthorized",
  "statusCode": 401
}
```

**500 Internal Server Error** — Unexpected server errors on any friend endpoint:

```json
{
  "message": "Internal server error",
  "statusCode": 500
}
```

### `POST /friends/requests`

Sends a friend request to an existing user. Users cannot send requests to themselves. If the pair already has a declined or cancelled request, this endpoint renews that record with the signed-in user as the sender.

#### Request

```http
POST /friends/requests
Content-Type: application/json
Cookie: access_token=<application_jwt>
```

```json
{
  "friendId": 8
}
```

| Field | Required | Validation |
| --- | --- | --- |
| `friendId` | Yes | Integer from `1` to `2147483647` identifying the recipient's user account; numeric strings and `null` are rejected |

The sender comes from the authenticated user. Unknown fields, including `requestedById`, `status`, and `respondedAt`, are rejected with `400`.

#### Responses

**201 Created** — Returns the created or renewed request inside `friendShip`.

```json
{
  "friendShip": {
    "id": 1,
    "userLowId": 7,
    "userHighId": 8,
    "requestedById": 7,
    "status": "PENDING",
    "respondedAt": null,
    "createdAt": "2026-11-18T10:00:00.000Z",
    "updatedAt": "2026-11-18T10:00:00.000Z"
  }
}
```

Renewing a declined or cancelled request retains its ID and creation time, sets `status` to `PENDING`, updates `requestedById` to the current sender, clears `respondedAt`, and updates `updatedAt`. The response still uses `201`. A pending request does not add either user to the other's accepted-friend list.

After the database write commits, creation and renewal send a `friend_request` notification to the other participant, using the saved `requestedById` to identify the recipient regardless of user-ID ordering. Failed writes send no notification. Spring failures are logged and do not undo the request or change the `201` response. See the [realtime contract](realtime-events.md#user-notifications-from-nestjs-to-spring-boot) for the outgoing request and Spring integration status.

**400 Bad Request** — The recipient ID is missing or invalid, or an unknown field is supplied. DTO validation messages are returned in the `message` array. For example, `friendId: 0` returns:

```json
{
  "message": [
    "friendId must not be less than 1"
  ],
  "error": "Bad Request",
  "statusCode": 400
}
```

Other validation messages include `friendId must be an integer number` and `friendId must not be greater than 2147483647`. Unknown fields produce messages such as `property status should not exist`.

**400 Bad Request** — The signed-in user tries to send a request to themselves. This check occurs before the recipient lookup.

```json
{
  "message": "You cannot send a friend request to yourself",
  "error": "Bad Request",
  "statusCode": 400
}
```

**404 Not Found** — No user exists with the supplied recipient ID.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — A request between these users is already pending in either direction, or they are already friends. An incoming pending request must be accepted or declined through its own endpoint.

```json
{
  "message": "A friend request is already pending or the users are already friends",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — Another request created the friendship after the initial lookup; the database keeps one record for the ordered pair.

```json
{
  "message": "A friend request already exists between these users",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — Another request changed the declined or cancelled record before its renewal could be applied.

```json
{
  "message": "Friend request has been modified by another request",
  "error": "Conflict",
  "statusCode": 409
}
```

### `GET /friends/requests`

Lists the signed-in user's pending friend requests, split into `sent` and `received`. Requests with other statuses are excluded.

#### Request

```http
GET /friends/requests
Cookie: access_token=<application_jwt>
```

No request body. Filtering, pagination, and sorting options are not implemented; response order is not guaranteed.

#### Responses

**200 OK** — Returns both arrays. Each request includes its scalar fields and both participants' profiles. `sent` contains requests whose `requestedById` matches the signed-in user's ID; `received` contains requests sent by the other participant. This example is for user `7`:

```json
{
  "sent": [
    {
      "id": 1,
      "userLowId": 7,
      "userHighId": 8,
      "requestedById": 7,
      "status": "PENDING",
      "respondedAt": null,
      "createdAt": "2026-11-18T10:00:00.000Z",
      "updatedAt": "2026-11-18T10:00:00.000Z",
      "userLow": {
        "id": 7,
        "username": "testuser",
        "firstName": "Test",
        "lastName": "User",
        "displayName": "Test User",
        "avatarUrl": null
      },
      "userHigh": {
        "id": 8,
        "username": "frienduser",
        "firstName": "Friend",
        "lastName": "User",
        "displayName": "Friend User",
        "avatarUrl": null
      }
    }
  ],
  "received": [
    {
      "id": 2,
      "userLowId": 3,
      "userHighId": 7,
      "requestedById": 3,
      "status": "PENDING",
      "respondedAt": null,
      "createdAt": "2026-11-18T10:30:00.000Z",
      "updatedAt": "2026-11-18T10:30:00.000Z",
      "userLow": {
        "id": 3,
        "username": "anotheruser",
        "firstName": "Another",
        "lastName": "User",
        "displayName": null,
        "avatarUrl": null
      },
      "userHigh": {
        "id": 7,
        "username": "testuser",
        "firstName": "Test",
        "lastName": "User",
        "displayName": "Test User",
        "avatarUrl": null
      }
    }
  ]
}
```

The nested profiles contain only the fields shown above, without email addresses or passwords. If there are no pending requests in one direction, that array is empty. With no pending requests in either direction:

```json
{
  "sent": [],
  "received": []
}
```

**404 Not Found** — The signed-in user no longer exists.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

### `PATCH /friends/requests/:id/accept`

Accepts a pending request received by the signed-in user. The sender cannot accept their own request.

#### Request

```http
PATCH /friends/requests/1/accept
Cookie: access_token=<application_jwt>
```

`id` must be an integer from `1` to `2147483647` and identifies the friendship record. No request body.

#### Responses

**200 OK** — Sets `status` to `ACCEPTED`, records the response time in `respondedAt`, and updates `updatedAt`. Returns the friendship inside `accepted`.

```json
{
  "accepted": {
    "id": 1,
    "userLowId": 7,
    "userHighId": 8,
    "requestedById": 7,
    "status": "ACCEPTED",
    "respondedAt": "2026-11-18T11:00:00.000Z",
    "createdAt": "2026-11-18T10:00:00.000Z",
    "updatedAt": "2026-11-18T11:00:00.000Z"
  }
}
```

The friendship appears in both users' `GET /friends` results and no longer appears in `GET /friends/requests`.

**400 Bad Request** — The friendship ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The friendship ID is below `1` or above `2147483647`.

```json
{
  "message": "Invalid friendship ID",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user is neither participant in the friendship.

```json
{
  "message": "You are not part of this friendship",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — The signed-in user is the request sender. This check occurs before the status check.

```json
{
  "message": "You can not accept your own friend request",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The signed-in user no longer exists. This check occurs before the friendship lookup.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — No friendship request exists with this ID.

```json
{
  "message": "friend request not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — The request no longer has status `PENDING`, including a concurrent change before the conditional update. Repeating a successful acceptance as the recipient also returns this response.

```json
{
  "message": "Friend request is no longer pending",
  "error": "Conflict",
  "statusCode": 409
}
```

### `PATCH /friends/requests/:id/decline`

Declines a pending request received by the signed-in user. The sender cannot decline their own request.

#### Request

```http
PATCH /friends/requests/1/decline
Cookie: access_token=<application_jwt>
```

`id` must be an integer from `1` to `2147483647` and identifies the friendship record. No request body.

#### Responses

**200 OK** — Sets `status` to `DECLINED`, records the response time in `respondedAt`, and updates `updatedAt`. Returns the friendship inside `declined`.

```json
{
  "declined": {
    "id": 1,
    "userLowId": 7,
    "userHighId": 8,
    "requestedById": 7,
    "status": "DECLINED",
    "respondedAt": "2026-11-18T11:00:00.000Z",
    "createdAt": "2026-11-18T10:00:00.000Z",
    "updatedAt": "2026-11-18T11:00:00.000Z"
  }
}
```

The record is retained and no longer appears in `GET /friends/requests`. Either participant can later renew it through `POST /friends/requests`.

**400 Bad Request** — The friendship ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The friendship ID is below `1` or above `2147483647`.

```json
{
  "message": "Invalid friendship ID",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user is neither participant in the friendship.

```json
{
  "message": "You are not part of this friendship",
  "error": "Forbidden",
  "statusCode": 403
}
```

**403 Forbidden** — The signed-in user is the request sender. This check occurs before the status check.

```json
{
  "message": "You can not decline your own friend request",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The signed-in user no longer exists. This check occurs before the friendship lookup.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — No friendship request exists with this ID.

```json
{
  "message": "friend request not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — The request no longer has status `PENDING`, including a concurrent change before the conditional update. Repeating a successful decline as the recipient also returns this response.

```json
{
  "message": "Friend request is no longer pending",
  "error": "Conflict",
  "statusCode": 409
}
```

### `PATCH /friends/requests/:id/cancel`

Cancels a pending request sent by the signed-in user. Only the sender can cancel it.

#### Request

```http
PATCH /friends/requests/1/cancel
Cookie: access_token=<application_jwt>
```

`id` must be an integer from `1` to `2147483647` and identifies the friendship record. No request body.

#### Responses

**200 OK** — Sets `status` to `CANCELLED`, records the response time in `respondedAt`, and updates `updatedAt`. Returns the friendship inside `cancelRequest`.

```json
{
  "cancelRequest": {
    "id": 1,
    "userLowId": 7,
    "userHighId": 8,
    "requestedById": 7,
    "status": "CANCELLED",
    "respondedAt": "2026-11-18T11:00:00.000Z",
    "createdAt": "2026-11-18T10:00:00.000Z",
    "updatedAt": "2026-11-18T11:00:00.000Z"
  }
}
```

The record is retained and no longer appears in `GET /friends/requests`. Either participant can later renew it through `POST /friends/requests`.

**400 Bad Request** — The friendship ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The friendship ID is below `1` or above `2147483647`.

```json
{
  "message": "Invalid friendship ID",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user is not the request sender. This applies to the recipient and unrelated users, and is checked before the request status.

```json
{
  "message": "Only the sender can cancel request",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The signed-in user no longer exists. This check occurs before the friendship lookup.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — No friendship exists with this ID.

```json
{
  "message": "Friendship not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — The request no longer has status `PENDING`, including a concurrent change before the conditional update. Repeating a successful cancellation as the sender also returns this response.

```json
{
  "message": "Friend request is no longer pending",
  "error": "Conflict",
  "statusCode": 409
}
```

### `GET /friends`

Lists the signed-in user's accepted friendships. Pending, declined, and cancelled requests are excluded.

#### Request

```http
GET /friends
Cookie: access_token=<application_jwt>
```

No request body. Filtering, pagination, and sorting options are not implemented; response order is not guaranteed.

#### Responses

**200 OK** — Returns an array inside `friends`. Each entry contains the other participant's profile inside `user` and the friendship record ID inside `friendshipId`.

```json
{
  "friends": [
    {
      "user": {
        "id": 8,
        "username": "frienduser",
        "firstName": "Friend",
        "lastName": "User",
        "displayName": "Friend User",
        "avatarUrl": null
      },
      "friendshipId": 1
    }
  ]
}
```

Profiles contain only the fields shown above, without email addresses or passwords. Use `friendshipId`, rather than `user.id`, when removing a friendship. A user with no accepted friendships receives:

```json
{
  "friends": []
}
```

**404 Not Found** — The signed-in user no longer exists.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

### `DELETE /friends/:id`

Removes an accepted friendship. Either participant can use this endpoint, regardless of who originally sent the request.

#### Request

```http
DELETE /friends/1
Cookie: access_token=<application_jwt>
```

`id` must be an integer from `1` to `2147483647` and identifies the friendship record. No request body.

#### Responses

**200 OK** — Permanently deletes the friendship record and returns a success message.

```json
{
  "message": "Friendship removed successfully"
}
```

The friendship disappears from both users' `GET /friends` results. A later friend request between the same users creates a new record.

**400 Bad Request** — The friendship ID is not an integer.

```json
{
  "message": "Validation failed (numeric string is expected)",
  "error": "Bad Request",
  "statusCode": 400
}
```

**400 Bad Request** — The friendship ID is below `1` or above `2147483647`.

```json
{
  "message": "Invalid friendship ID",
  "error": "Bad Request",
  "statusCode": 400
}
```

**403 Forbidden** — The signed-in user is neither participant in the friendship. This check occurs before the status check.

```json
{
  "message": "You are not part of this friendship",
  "error": "Forbidden",
  "statusCode": 403
}
```

**404 Not Found** — The signed-in user no longer exists. This check occurs before the friendship lookup.

```json
{
  "message": "User not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**404 Not Found** — No friendship exists with this ID. Repeating a successful removal also returns this response.

```json
{
  "message": "Friendship not found",
  "error": "Not Found",
  "statusCode": 404
}
```

**409 Conflict** — The friendship does not have status `ACCEPTED`. Pending requests must be cancelled or declined through their respective endpoints.

```json
{
  "message": "Friendship is not accepted",
  "error": "Conflict",
  "statusCode": 409
}
```

**409 Conflict** — The friendship was removed or its status changed after the initial checks, before the conditional deletion could be applied.

```json
{
  "message": "Friendship had already been removed or is no longer accepted",
  "error": "Conflict",
  "statusCode": 409
}
```

## Message endpoints

Spring's direct and workspace message clients call the internal POST routes at `http://backend-nestjs:3000` with `x-realtime-internal-secret: <shared_service_secret>` matching `REALTIME_INTERNAL_SECRET`. Spring takes `senderUserId` from the verified WebSocket identity; NestJS trusts that field only after authenticating the service secret. NestJS returns the saved record, then Spring delivers `direct-message.created` or `workspace.message.created`. Keep the secret on the server.

Browser-facing history GET routes use the `access_token` cookie and `credentials: 'include'`. Through Nginx, prepend `/api` to these GET paths. A user cookie and the internal service secret cannot replace each other. NestJS persists messages without publishing a second event; Spring owns the live delivery described in the [realtime contract](realtime-events.md#message-persistence-and-history). Frontend chat integration is being handled separately.

All IDs must be integers from `1` to `2147483647`; body IDs must be JSON numbers. Every field shown in either message POST body is required and rejects `null`. `text` must be a string, trimmed, nonempty, and limited to 2000 characters after trimming. Unknown body fields are rejected. Histories return all matching records ordered by `createdAt ASC`, then `id ASC`, without pagination or filtering. Records contain scalar fields only, without sender/recipient profile objects. Timestamps are ISO 8601 strings.

Workspace message membership checks occur before insertion/history reads as separate queries. These handlers do not use the membership-locking transactions used for task mutations, so the contract does not guarantee serialization with a concurrent departure.

### `POST /internal/realtime/direct-messages`

Persists a direct message. Both accounts must exist; no friendship is required. Sending to your own account is allowed.

#### Request

```http
POST /internal/realtime/direct-messages
Content-Type: application/json
x-realtime-internal-secret: <shared_service_secret>
```

```json
{
  "senderUserId": 7,
  "recipientUserId": 8,
  "text": "Hello!"
}
```

#### Responses

**201 Created** — Returns the persisted record directly:

```json
{
  "id": 1,
  "senderUserId": 7,
  "recipientUserId": 8,
  "text": "Hello!",
  "createdAt": "2026-11-19T10:00:00.000Z"
}
```

Errors: `400` invalid body; `401` invalid service secret; `404` sender or recipient absent. See the error table below.

### `GET /direct-messages/:otherUserId`

Reads the signed-in user's conversation with `otherUserId`, including both directions. Both accounts must exist. Other conversations are excluded.

#### Request

```http
GET /direct-messages/8
Cookie: access_token=<application_jwt>
```

No request body. The reader comes from the cookie.

#### Responses

**200 OK** — `{"messages": [...]}`, containing direct-message records with the fields shown above. An empty conversation returns `{"messages": []}`.

Errors: `400` invalid path ID; `401` invalid cookie; `404` either account absent.

### `POST /internal/realtime/workspaces/:workspaceId/messages`

Persists a message from an active workspace member. Both `ADMIN` and `MEMBER` roles are allowed.

#### Request

```http
POST /internal/realtime/workspaces/10/messages
Content-Type: application/json
x-realtime-internal-secret: <shared_service_secret>
```

```json
{
  "senderUserId": 7,
  "text": "Release checklist is ready."
}
```

The workspace comes from the path; only `senderUserId` and `text` are accepted in the body.

#### Responses

**201 Created** — Returns the persisted record directly. Input `text` becomes `body`, and `senderUserId` becomes `user_id`:

```json
{
  "id": 1,
  "body": "Release checklist is ready.",
  "workspace_id": 10,
  "user_id": 7,
  "createdAt": "2026-11-19T10:00:00.000Z",
  "updatedAt": "2026-11-19T10:00:00.000Z"
}
```

Errors: `400` invalid body/path ID; `401` invalid service secret; `403` sender is not an active member; `404` workspace or sender absent. The workspace is checked first.

### `GET /workspaces/:workspaceId/messages`

Reads messages for an active member of the workspace. `ADMIN` and `MEMBER` roles are allowed. Former members cannot read; their earlier messages remain visible to active members.

#### Request

```http
GET /workspaces/10/messages
Cookie: access_token=<application_jwt>
```

No request body. The reader comes from the cookie.

#### Responses

**200 OK** — `{"messages": [...]}`, containing workspace-message records with the fields shown above. An empty workspace returns `{"messages": []}`.

Errors: `400` invalid path ID; `401` invalid cookie; `403` no active membership; `404` workspace absent. The workspace is checked first.

### Message errors

| Status | Condition | Current `message` |
| --- | --- | --- |
| `400` | Invalid body or unknown fields | Array of validation messages, e.g. `["text should not be empty"]` |
| `400` | Non-integer path value | `Validation failed (numeric string is expected)` |
| `400` | Direct-history ID outside the range | `ID must be between 1 and 2147483647` |
| `400` | Workspace path ID outside the range | `workspaceId must be between 1 and 2147483647` |
| `401` | Missing, invalid, or expired credentials | `Unauthorized` |
| `403` | Workspace sender is not an active member | `You are not an active member of this workspace` |
| `403` | Workspace reader is not an active member | `You are not an active member of this workspace` |
| `404` | Account absent | `The user does not exist` |
| `404` | Workspace absent | `workspace is not found` |
| `500` | Server/database failure or missing internal-secret configuration | `Internal server error` |

Errors include `message` and `statusCode`; validation and business errors also include `error`. Authentication runs before body/path validation. Use ordinary decimal path IDs; Nest converts numeric path parameters before checking that the resulting value is an integer.

### `GET /internal/realtime/workspaces/:workspaceId/users/:userId/access`

Spring's membership precheck uses the same internal secret. It returns `200 {"authorized":true}` for an active member and `403` otherwise, including unknown users/workspaces. Both IDs must be in the range above. See the [realtime contract](realtime-events.md#nestjs-internal-api-for-spring-boot) for request and error details.

## Service endpoints

These endpoints do not require authentication, request bodies, or roles.

### `GET /health`

Checks that the API can respond. It does not check the database connection.

#### Request

```http
GET /health
```

#### Responses

**200 OK**

```json
{
  "status": "ok"
}
```

### `GET /health/database`

Checks database connectivity by running `SELECT 1`.

#### Request

```http
GET /health/database
```

#### Responses

**200 OK** — The database query succeeded.

```json
{
  "status": "ok"
}
```

**500 Internal Server Error** — The database query failed.

```json
{
  "message": "Internal server error",
  "statusCode": 500
}
```

## Local configuration and browser checks

For the Docker/Nginx setup, configure these values in `src/.env` alongside `DATABASE_URL`:

~~~dotenv
JWT_SECRET=<long_random_application_secret>
FRONTEND_URL=https://localhost:8443
VITE_API_URL=https://localhost:8443/api
REALTIME_INTERNAL_SECRET=<separate_shared_service_secret>
SPRING_INTERNAL_URL=http://backend-spring:8080
~~~

`VITE_API_URL` is embedded when the frontend is built. The backend port defaults to `3000` unless `PORT` is set. NestJS also requires `REALTIME_INTERNAL_SECRET` and `SPRING_INTERNAL_URL` at startup, even when no browser realtime client is connected. Both backends must share `JWT_SECRET` and `REALTIME_INTERNAL_SECRET`; these two secrets serve different purposes.

CORS allows exactly `http://localhost:5173` and `http://127.0.0.1:5173`, with credentials enabled. Setting `FRONTEND_URL` does not change that allowlist. The Docker frontend calls `/api` on its own origin and does not require cross-origin CORS permission. For direct Vite development, set `FRONTEND_URL=http://localhost:5173` and `VITE_API_URL=http://localhost:3000`. Use `localhost` consistently: mixing `localhost` and `127.0.0.1` can prevent `SameSite=Lax` cookies from being sent even when CORS allows the frontend origin.

Manual integration checklist (not a claim that these checks have passed):

1. Start the frontend at `FRONTEND_URL` and the backend with the configuration above.
2. Register a password account through `POST /auth/register`.
3. Log in through `POST /auth/login` with credentials included and confirm the response sets an HttpOnly `access_token` cookie.
4. Request `GET /auth/me` with credentials and confirm the user is returned after a page reload.
5. Call `POST /auth/logout` with credentials, then verify `GET /auth/me` returns `401`.
6. Verify protected profile and workspace endpoints still accept the cookie.
## Frontend integration status

The checked-in frontend uses direct `fetch` calls in JavaScript/JSX pages and components, plus `components/hooks/useCurrentUser.js`. It has no separate API client/service layer or TypeScript request/response interfaces. Existing requests include credentials on protected routes and use the current response wrappers. The unused root greeting, single-task GET, and invitation cancellation endpoints have been removed. The board reads tasks through the workspace collection.

| Area | Current frontend behavior |
| --- | --- |
| Authentication | Login/Register use the current email/password request bodies. `useCurrentUser`, ProtectedRoute, and Dashboard read the direct `/auth/me` object. Logout accepts the current `201` response. |
| Profiles | Profile/Header/Sidebar read `data.user`; avatar upload reads `data.updateUser.avatarUrl`. Profile save requires both names and resends both when any profile field changes, although the backend accepts omitted/null names. This can block display-name-only edits for existing accounts with missing names and resend short names accepted during registration but rejected on profile update. |
| Avatars | Profile/Header/Sidebar/TaskCard resolve root-relative URLs against the API URL. Members passes the raw URL to `img`, which targets the Vite origin in direct development. AvatarEditor accepts `image/*` with no local size check although the server accepts only JPEG/PNG/WebP below 2 MiB; unsupported selections fail on upload. |
| Workspaces and memberships | Create/read/update/list, leave/delete, member listing, role changes, removal, and invitations use the implemented methods and fields. Owners use DELETE rather than calling leave. Dashboard workspace cards optionally read `memberCount`, and Sidebar optionally reads profile `createdAt`; neither field is returned by those REST endpoints, so those displays remain hidden. |
| Invitations and notifications | Notifications, Header, and Dashboard read pending invitations from `/invitations/me`; accept/decline use POST and accept `201`. Notifications is an invitation list, not a persisted notification feed. Header refreshes on mount and local `invitations-updated` events only; incoming invitations do not update an open screen automatically. The invitation form trims but does not lowercase usernames, matching the backend's case-sensitive lookup. |
| Tasks | The board reads the collection, creates from `data.task`, sends partial PATCH/status-only bodies, and deletes through the current routes. UI permissions match ADMIN/creator/assignee rules. It trims titles and caps selected dates at `2100-12-31`, which are additional UI constraints. PATCH handlers update local state from submitted fields without reading `updatedTask`, so the server timestamp is not refreshed locally. |
| Friendships and messaging | NestJS implements profile lookup, friend requests, message persistence, and history routes. Spring implements direct/workspace message sends and delivery; frontend chat integration is in progress separately. |
| Realtime | `useWorkspacePresence` connects to Spring, sends `workspace.join`, and consumes workspace presence events. Spring also implements task broadcasts, revocation notices, chat delivery, and `notification.changed`; frontend integration of those events is separate work. See the [realtime contract](realtime-events.md). |

## Authentication request validation

The registration and login tables above define required fields and normalization. In addition to DTO character limits, the service rejects passwords exceeding bcrypt's 72-byte limit with `400` and `message: "Password must not exceed 72 bytes"` (relevant to multibyte characters).

Unknown fields in either authentication body are rejected with `400` by the global validation pipe. DTO validation errors use a `message` array; service errors generally use a string. Profile-update name length rules are stricter than registration rules; clients must avoid resending unchanged registration names during unrelated profile changes.

## Response convention

Successful responses return the resource or operation result. Errors include `message` and `statusCode`. DTO validation messages are arrays; other messages are usually strings. HTTP exceptions may also include an `error` label:

~~~json
{
  "message": "Human-readable explanation",
  "statusCode": 400
}
~~~

## Documentation rule

For every endpoint, record authentication requirements, request body, response body, validation errors, role restrictions, and an example. Do not put passwords, JWTs, or real API keys in examples.
