# Taskflow Backend — Learning Documentation

## 1. Project Overview

Taskflow is a task management application built with Spring Boot and PostgreSQL.

The main goal of this project is to learn how to build a backend application step by step, understand how its components communicate, manage persistent data, expose REST APIs, and implement real-time communication using WebSockets.

The backend currently contains two main parts:

1. **REST API:** Handles task management operations such as creating, retrieving, updating, and deleting tasks.
2. **WebSocket Communication:** Handles real-time workspace messaging, allowing multiple connected users to exchange messages without repeatedly sending HTTP requests.

The project also introduces important backend concepts such as dependency injection, layered architecture, JPA, Hibernate, DTOs, exception handling, STOMP messaging, WebSocket sessions, and event listeners.

---

# 2. Development Environment and Technologies

The project uses the following technologies:

| Technology | Purpose |
|---|---|
| Java 17 | Main programming language |
| Spring Boot 4.1.1 | Backend application framework |
| Maven | Dependency and build management |
| PostgreSQL 17 | Relational database |
| Docker Compose | PostgreSQL container management |
| Spring Web MVC | REST API development |
| Spring Data JPA | Database access and repository abstraction |
| Hibernate | JPA implementation and ORM |
| Jakarta Validation | Request validation |
| Spring WebSocket | Real-time communication |
| STOMP | Messaging protocol over WebSocket |
| STOMP.js | JavaScript client for STOMP communication |

### Java

Java is the programming language used to implement the backend.

Spring Boot uses Java classes, interfaces, annotations, and objects to organize the application.

### Spring Boot

Spring Boot simplifies the development of Java backend applications.

It provides:
- Automatic configuration.
- Dependency injection.
- Embedded web server.
- Integration with databases.
- REST API support.
- WebSocket support.
- Application lifecycle management.

Instead of configuring every component manually, Spring Boot automatically configures many components based on the dependencies and configuration files.

### Maven

Maven is the project's build and dependency management tool.

It is responsible for:
- Managing external libraries.
- Compiling Java source files.
- Running tests.
- Packaging the application.
- Running Spring Boot through Maven plugins.

The `pom.xml` file describes the project configuration and dependencies.

---

# 3. Project Structure

The current backend structure is organized into packages based on responsibilities.

```text
taskflow-backend/
│
├── pom.xml
│
└── src/
    └── main/
        ├── java/
        │   └── com/
        │       └── taskflow/
        │           │
        │           ├── TaskflowBackendApplication.java
        │           │
        │           ├── exception/
        │           │   ├── GlobalExceptionHandler.java
        │           │   └── TaskNotFoundException.java
        │           │
        │           ├── task/
        │           │   ├── Task.java
        │           │   ├── CreateTaskRequest.java
        │           │   ├── TaskRepository.java
        │           │   ├── TaskService.java
        │           │   └── TaskController.java
        │           │
        │           └── websocket/
        │               ├── WebSocketConfig.java
        │               ├── ChatController.java
        │               ├── ChatMessage.java
        │               └── WebSocketEventListener.java
        │
        └── resources/
            ├── application.properties
            └── static/
                └── chat.html
```

Each package has a specific responsibility.

- `task`: Contains the task management functionality.
- `exception`: Contains custom exceptions and centralized exception handling.
- `websocket`: Contains WebSocket configuration, messaging logic, message models, and connection event listeners.
- `resources`: Contains application configuration and static resources.

This organization makes the backend easier to maintain and extend.

---

# 4. Spring Boot Application Entry Point

The main application class is:

```java
@SpringBootApplication
public class TaskflowBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(
            TaskflowBackendApplication.class,
            args
        );
    }
}
```

### `@SpringBootApplication`

This annotation combines three important annotations:

- `@Configuration`: Allows the class to define Spring configuration.
- `@EnableAutoConfiguration`: Enables Spring Boot automatic configuration.
- `@ComponentScan`: Allows Spring to discover components in the application package and its subpackages.

### `SpringApplication.run()`

This method starts the Spring Boot application.

During startup, Spring Boot:
1. Creates the Spring Application Context.
2. Scans the project for Spring-managed components.
3. Configures the application.
4. Initializes the database connection.
5. Initializes JPA and Hibernate.
6. Starts the embedded Tomcat server.
7. Starts the configured WebSocket message broker.

The application is then ready to receive HTTP requests and WebSocket connections.

---

# 5. Database Management with PostgreSQL and Docker

Taskflow uses PostgreSQL as its relational database.

PostgreSQL stores application data permanently, even after the backend application stops.

The database is managed using Docker Compose.

### Docker Compose

Docker Compose allows us to define and run services using a YAML configuration file.

The PostgreSQL service runs inside a Docker container.

The current database configuration includes:

| Setting | Value |
|---|---|
| Database | `taskflow_db` |
| Username | `taskflow_user` |
| PostgreSQL version | `17` |
| Container name | `taskflow-postgres` |
| Port | `5432` |
| Persistent volume | `postgres_data` |

### Why use Docker?

Docker provides an isolated environment for running PostgreSQL.

Instead of installing PostgreSQL directly on the operating system, we run it inside a container.

Advantages include:
- Easier setup.
- Consistent development environment.
- Easier database management.
- Separation between the application and database.
- Persistent storage using Docker volumes.

### Docker Volume

A Docker volume is used to preserve database files.

Without persistent storage, deleting a container could result in losing the database data stored inside it.

The `postgres_data` volume allows PostgreSQL data to survive container recreation.

### Connecting to PostgreSQL

We can connect to the database using:

```bash
docker exec -it taskflow-postgres psql -U taskflow_user -d taskflow_db
```

Useful PostgreSQL commands:

```sql
-- Display all tables
\dt

-- Describe a table
\d tasks

-- Display all tasks
SELECT * FROM tasks;

-- Exit PostgreSQL
\q
```

### SQL Table

We initially created a `tasks` table with the following structure:

```sql
CREATE TABLE tasks (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    description TEXT,
    status VARCHAR(20) DEFAULT 'TODO',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
```

Important concepts:

- `BIGINT`: Stores large integer values.
- `PRIMARY KEY`: Uniquely identifies each record.
- `GENERATED ALWAYS AS IDENTITY`: Automatically generates IDs.
- `VARCHAR(150)`: Stores text with a maximum length of 150 characters.
- `TEXT`: Stores longer text.
- `NOT NULL`: Prevents a column from containing NULL values.
- `DEFAULT`: Defines a default value.
- `TIMESTAMP`: Stores date and time.

The `status` column initially uses `TODO`.

A valid status example is:

```text
TODO
IN_PROGRESS
DONE
```

---

# 6. SQL, JPA, Hibernate, and ORM

One of the most important concepts in this project is understanding the relationship between Java objects and database tables.

### SQL

SQL is the language used to communicate with relational databases.

Examples:

```sql
SELECT * FROM tasks;
```

```sql
INSERT INTO tasks (title, status)
VALUES ('Learn Spring Boot', 'TODO');
```

```sql
UPDATE tasks
SET status = 'DONE'
WHERE id = 1;
```

```sql
DELETE FROM tasks
WHERE id = 1;
```

### ORM — Object Relational Mapping

ORM is a technique that maps Java objects to relational database tables.

Instead of manually writing SQL for every database operation, we can work with Java objects.

For example:

- Java class → Database table.
- Java object → Database row.
- Java field → Database column.

This makes it easier to work with database records using Java.

### JPA — Java Persistence API

JPA is a Java specification that defines how Java applications interact with relational databases through ORM.

It provides annotations and interfaces for managing persistent objects.

JPA defines the rules and contracts, but it does not perform all database operations by itself.

### Hibernate

Hibernate is an implementation of JPA.

It performs the actual ORM operations.

For example, Hibernate can:
- Convert Java objects into SQL statements.
- Execute database operations.
- Convert database records into Java objects.
- Manage entity persistence.
- Synchronize entity changes with the database.

### Spring Data JPA

Spring Data JPA simplifies database access by providing repository abstractions.

Instead of manually implementing every database operation, we can create a repository interface and inherit common methods.

The relationship is:

```text
Java Application
       |
       v
Spring Data JPA
       |
       v
JPA
       |
       v
Hibernate
       |
       v
JDBC
       |
       v
PostgreSQL
```

Each layer has a different responsibility.

---

# 7. Task Entity

The `Task` class represents a task in the application.

It is a JPA Entity.

An entity is a Java class mapped to a database table.

Example:

```java
@Entity
@Table(name = "tasks")
public class Task {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String title;

    private String description;

    private String status;

    @CreationTimestamp
    private LocalDateTime createdAt;

    // Constructors, getters and setters
}
```

### `@Entity`

Marks the class as a JPA entity.

Hibernate manages this class as a persistent database object.

### `@Table`

Specifies the database table associated with the entity.

In this case:

```java
@Table(name = "tasks")
```

The `Task` class is mapped to the `tasks` table.

### `@Id`

Identifies the primary key field.

Each task must have a unique identifier.

### `@GeneratedValue`

Defines how the primary key is generated.

```java
@GeneratedValue(strategy = GenerationType.IDENTITY)
```

This tells Hibernate to rely on the database identity generation mechanism.

### `@CreationTimestamp`

Hibernate automatically assigns the creation timestamp when the entity is first persisted.

This avoids manually setting the creation date every time a task is created.

### Entity Responsibilities

The `Task` entity represents the persistent structure of a task.

It is not the same thing as an HTTP request or response.

For that reason, we introduced DTOs.

---

# 8. DTO — Data Transfer Object

DTO stands for Data Transfer Object.

A DTO is an object used to transfer data between different parts of an application.

In our project, `CreateTaskRequest` represents the data received when a client wants to create a task.

Example:

```java
public class CreateTaskRequest {

    @NotBlank
    @Size(max = 150)
    private String title;

    private String description;

    // Getters and setters
}
```

### Why use a DTO?

We could receive the `Task` entity directly from the client, but this would mix the database structure with the API request structure.

Using a DTO provides several advantages:

1. Separates API input from database entities.
2. Controls which fields the client can submit.
3. Allows validation of incoming data.
4. Prevents clients from directly controlling internal entity fields.
5. Makes the API easier to evolve.

For example, the client should not be responsible for generating:
- The database ID.
- The creation timestamp.

These values are managed by the backend.

### DTO vs Entity

| Entity | DTO |
|---|---|
| Represents persistent data | Transfers data |
| Maps to a database table | Does not need database mapping |
| Managed by JPA/Hibernate | Used by application/API layers |
| Contains database-related structure | Contains fields needed for communication |

---

# 9. Validation

Validation checks whether incoming data satisfies the application's rules.

We use Jakarta Validation annotations.

Examples:

```java
@NotBlank
@Size(max = 150)
private String title;
```

### `@NotBlank`

Ensures that the value:
- Is not NULL.
- Is not empty.
- Does not contain only whitespace.

### `@Size`

Checks the length of a value.

In this example, the title cannot exceed 150 characters.

### `@Valid`

When used in a controller parameter, it tells Spring to validate the incoming object.

Example:

```java
public ResponseEntity<Task> createTask(
        @Valid @RequestBody CreateTaskRequest request) {
    // ...
}
```

If the request violates validation rules, Spring raises a validation exception.

The backend can then return an appropriate HTTP error response.

---

# 10. Layered Architecture

The Task management feature follows a layered architecture.

```text
Client
  |
  | HTTP Request
  v
TaskController
  |
  v
TaskService
  |
  v
TaskRepository
  |
  v
Hibernate / JPA
  |
  v
PostgreSQL
```

Each layer has a specific responsibility.

## 10.1 Controller Layer

The Controller receives HTTP requests and returns HTTP responses.

Our controller is:

```text
TaskController.java
```

Its responsibilities include:
- Defining API endpoints.
- Receiving request data.
- Calling the Service layer.
- Returning appropriate HTTP responses.

A controller should not contain complex business logic.

## 10.2 Service Layer

The Service contains the application's business logic.

Our service is:

```text
TaskService.java
```

Its responsibilities include:
- Creating tasks.
- Retrieving tasks.
- Updating tasks.
- Deleting tasks.
- Checking whether a task exists.
- Coordinating operations with repositories.

The Service layer separates business logic from HTTP communication and database access.

## 10.3 Repository Layer

The Repository communicates with the database through Spring Data JPA.

Our repository is:

```text
TaskRepository.java
```

It extends:

```java
JpaRepository<Task, Long>
```

The two generic types represent:

- `Task`: The entity managed by the repository.
- `Long`: The type of the entity's primary key.

By extending `JpaRepository`, we get common database operations without implementing them manually.

Examples:

```java
save(task);
findAll();
findById(id);
delete(task);
existsById(id);
```

Spring Data JPA generates the repository implementation automatically.

---

# 11. REST API

REST stands for Representational State Transfer.

It is an architectural style commonly used to build APIs over HTTP.

Our Taskflow REST API allows clients to communicate with the backend using HTTP methods.

### HTTP Methods

| Method | Purpose |
|---|---|
| GET | Retrieve resources |
| POST | Create resources |
| PUT | Replace a resource |
| PATCH | Partially update a resource |
| DELETE | Delete a resource |

### Current Task Endpoints

| HTTP Method | Endpoint | Description |
|---|---|---|
| POST | `/api/tasks` | Create a task |
| GET | `/api/tasks` | Retrieve all tasks |
| GET | `/api/tasks/{id}` | Retrieve one task |
| PATCH | `/api/tasks/{id}` | Partially update a task |
| DELETE | `/api/tasks/{id}` | Delete a task |

### Creating a Task

Example request:

```http
POST /api/tasks
Content-Type: application/json
```

Request body:

```json
{
    "title": "Build Spring Boot API",
    "description": "Create the Taskflow REST API"
}
```

The backend:
1. Receives the HTTP request.
2. Converts the JSON into a DTO.
3. Validates the DTO.
4. Passes the request to the Service.
5. Creates a Task entity.
6. Saves the entity through the Repository.
7. Returns the created task.

The creation endpoint returns HTTP `201 Created`.

### HTTP Status Codes

Some important HTTP status codes used in REST APIs:

| Status | Meaning |
|---|---|
| 200 OK | Request succeeded |
| 201 Created | Resource successfully created |
| 204 No Content | Request succeeded without a response body |
| 400 Bad Request | Invalid request |
| 404 Not Found | Requested resource does not exist |
| 500 Internal Server Error | Unexpected server-side error |

HTTP status codes communicate the result of an operation to the client.

---

# 12. Exception Handling

An exception represents an error that occurs during program execution.

Instead of allowing every error to produce an uncontrolled response, we use centralized exception handling.

The project contains:

```text
exception/
├── GlobalExceptionHandler.java
└── TaskNotFoundException.java
```

### Custom Exception

`TaskNotFoundException` represents the situation where a requested task does not exist.

For example, if a client requests:

```http
GET /api/tasks/999
```

and task 999 does not exist, the Service can throw this custom exception.

### Global Exception Handler

`GlobalExceptionHandler` centralizes exception handling.

Spring provides:

```java
@RestControllerAdvice
```

This annotation allows a class to handle exceptions raised by multiple controllers.

An exception handler can use:

```java
@ExceptionHandler(TaskNotFoundException.class)
```

to handle a specific exception.

Advantages:
- Centralized error handling.
- Consistent HTTP responses.
- Cleaner controllers.
- Better separation of responsibilities.

---

# 13. WebSocket Fundamentals

REST APIs and WebSockets solve different communication problems.

### HTTP Request-Response Communication

With a traditional REST API:

```text
Client                 Server
  |                       |
  |------ HTTP Request -->|
  |                       |
  |<----- HTTP Response --|
  |                       |
```

The client sends a request, and the server returns a response.

If the client wants new information, it generally needs to send another request.

### WebSocket Communication

WebSocket provides a persistent, bidirectional communication channel.

After the initial connection is established, both the client and server can exchange messages over the same connection.

```text
Client                 Server
  |                       |
  |---- Connection ------>|
  |<--- Connection -------|
  |                       |
  |<------ Message -------|
  |                       |
  |------- Message ------>|
  |                       |
  |<------ Message -------|
```

Unlike a traditional request-response exchange, the server can send messages to the client without waiting for another HTTP request.

### Why WebSocket?

WebSockets are useful for:
- Real-time chat.
- Online/offline presence.
- Typing indicators.
- Real-time notifications.
- Collaborative editing.
- Live application updates.

For Taskflow, WebSockets are used for workspace messaging and will support other real-time collaboration features later.

---

# 14. STOMP Protocol

STOMP stands for Simple Text Oriented Messaging Protocol.

It is a messaging protocol that can operate over WebSocket.

A WebSocket connection provides the communication channel, while STOMP provides a structured messaging protocol.

STOMP defines commands such as:

- `CONNECT`
- `CONNECTED`
- `SUBSCRIBE`
- `SEND`
- `MESSAGE`
- `UNSUBSCRIBE`
- `DISCONNECT`

### WebSocket vs STOMP

| WebSocket | STOMP |
|---|---|
| Communication protocol | Messaging protocol |
| Provides a persistent connection | Defines messaging commands |
| Enables bidirectional communication | Organizes messages using destinations |
| Does not define application-level message routing by itself | Provides structured routing and subscriptions |

In our project:

```text
WebSocket = Connection
STOMP     = Messaging Protocol
```

---

# 15. WebSocket Configuration

The WebSocket configuration class is:

```text
WebSocketConfig.java
```

Current configuration:

```java
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig
        implements WebSocketMessageBrokerConfigurer {

    @Override
    public void configureMessageBroker(
            MessageBrokerRegistry config) {

        config.enableSimpleBroker("/topic");

        config.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(
            StompEndpointRegistry registry) {

        registry.addEndpoint("/ws");
    }
}
```

### `@Configuration`

Marks the class as a Spring configuration class.

### `@EnableWebSocketMessageBroker`

Enables WebSocket messaging with a message broker.

It allows Spring to process STOMP messages and route them between clients and application handlers.

### `WebSocketMessageBrokerConfigurer`

An interface that provides configuration extension points for WebSocket message handling.

We implement this interface to customize the messaging configuration.

### `configureMessageBroker()`

Configures the message broker.

#### `enableSimpleBroker("/topic")`

Enables Spring's built-in in-memory Simple Broker.

The broker handles destinations beginning with `/topic`.

These destinations are generally used to distribute messages to subscribed clients.

#### `setApplicationDestinationPrefixes("/app")`

Defines the prefix for messages sent from clients to application-level message handlers.

For example:

```text
/app/chat
```

is routed to the method annotated with:

```java
@MessageMapping("/chat")
```

### `registerStompEndpoints()`

Registers the WebSocket handshake endpoint.

```java
registry.addEndpoint("/ws");
```

Clients use:

```text
ws://localhost:8080/ws
```

to establish the WebSocket connection.

---

# 16. Endpoint vs Destination

This is an important distinction in the Taskflow WebSocket architecture.

We do not create a separate WebSocket endpoint for every workspace.

Instead, all clients connect through one WebSocket endpoint:

```text
/ws
```

Messages are then routed through STOMP destinations.

### The Three Main Addresses

| Address | Purpose |
|---|---|
| `/ws` | Establishes the WebSocket connection |
| `/app/chat` | Sends messages from clients to the application |
| `/topic/workspaces/{workspaceId}/messages` | Distributes messages to subscribers of a workspace |

### Example

For workspace ID 1:

```text
Connection:
ws://localhost:8080/ws

Client sends to:
/app/chat

Clients subscribe to:
/topic/workspaces/1/messages
```

For workspace ID 2:

```text
Connection:
ws://localhost:8080/ws

Client sends to:
/app/chat

Clients subscribe to:
/topic/workspaces/2/messages
```

Both workspaces use the same WebSocket endpoint.

The difference is the STOMP destination used for message routing.

### Important

A STOMP destination is not a separate HTTP endpoint.

It is a logical address used by the messaging system.

Spring's Simple Broker routes messages to the clients subscribed to the matching destination.

---

# 17. ChatMessage Model

The `ChatMessage` class represents a message exchanged between workspace members.

Current structure:

```java
public class ChatMessage {

    private String sender;

    private String content;

    private LocalDateTime timestamp;

    private Long workspaceId;

    // Constructor, getters and setters
}
```

### Field Responsibilities

| Field | Purpose |
|---|---|
| `sender` | Name or identifier of the message sender |
| `content` | Message content |
| `timestamp` | Date and time when the backend processes the message |
| `workspaceId` | Identifies the workspace associated with the message |

### Why use a separate ChatMessage class?

It provides a structured representation of the data exchanged through WebSocket.

When a client sends JSON, Spring can deserialize it into a Java `ChatMessage` object.

When Spring broadcasts the object, it can serialize it back into JSON.

Example JSON:

```json
{
    "sender": "User A",
    "content": "Hello workspace!",
    "workspaceId": 1
}
```

The backend assigns the timestamp before broadcasting the message.

---

# 18. ChatController and Message Routing

The `ChatController` receives messages from WebSocket clients and broadcasts them to workspace subscribers.

Current implementation:

```java
@Controller
public class ChatController {

    private final SimpMessagingTemplate messagingTemplate;

    public ChatController(
            SimpMessagingTemplate messagingTemplate) {

        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/chat")
    public void sendMessage(ChatMessage message) {

        message.setTimestamp(LocalDateTime.now());

        String destination =
                "/topic/workspaces/"
                + message.getWorkspaceId()
                + "/messages";

        messagingTemplate.convertAndSend(
            destination,
            message
        );
    }
}
```

### `@Controller`

Marks the class as a Spring-managed controller.

In this context, it handles messaging rather than ordinary HTTP request endpoints.

### `@MessageMapping("/chat")`

Defines the destination handled by this method.

Because our application prefix is `/app`, clients send messages to:

```text
/app/chat
```

Spring removes the application prefix and maps the remaining destination to:

```java
@MessageMapping("/chat")
```

### `SimpMessagingTemplate`

A Spring-provided abstraction for sending messages through the messaging system.

We inject it using constructor injection.

```java
private final SimpMessagingTemplate messagingTemplate;
```

Constructor injection allows Spring to provide the required dependency when creating the controller.

### `convertAndSend()`

Sends a message to a specified destination.

```java
messagingTemplate.convertAndSend(
    destination,
    message
);
```

Spring converts the Java object into a message payload and sends it through the broker.

### Dynamic Destination

The destination is constructed using the workspace ID:

```java
String destination =
    "/topic/workspaces/"
    + message.getWorkspaceId()
    + "/messages";
```

For workspace 1:

```text
/topic/workspaces/1/messages
```

For workspace 2:

```text
/topic/workspaces/2/messages
```

This allows us to isolate message delivery by workspace.

### Why use `SimpMessagingTemplate` instead of `@SendTo`?

`@SendTo` is useful when a method sends messages to a known, fixed destination.

In our implementation, the destination depends on the `workspaceId` received in the message.

`SimpMessagingTemplate` allows us to select the destination dynamically.

---

# 19. Dependency Injection

Dependency Injection (DI) is a fundamental Spring concept.

It means that an object does not need to create all its dependencies manually.

Instead, Spring creates and provides the required objects.

Example:

```java
private final SimpMessagingTemplate messagingTemplate;

public ChatController(
        SimpMessagingTemplate messagingTemplate) {

    this.messagingTemplate = messagingTemplate;
}
```

The controller needs a `SimpMessagingTemplate`.

Spring manages this dependency and injects it through the constructor.

### Advantages

- Reduces tight coupling.
- Improves testability.
- Makes classes easier to maintain.
- Separates object creation from business logic.

Constructor injection is the approach used in our controllers and services.

---

# 20. WebSocket Client with STOMP.js

To test WebSocket communication, we created:

```text
src/main/resources/static/chat.html
```

The page uses JavaScript and the STOMP.js library.

The library is imported from a CDN:

```javascript
import { Client } from
"https://cdn.jsdelivr.net/npm/@stomp/stompjs@7/esm6/index.js";
```

STOMP.js provides a client-side API for communicating with the Spring STOMP message broker.

### Creating a Client

```javascript
let client = new Client({
    brokerURL: "ws://localhost:8080/ws"
});
```

The `Client` object represents the STOMP client.

It uses the `/ws` endpoint to establish a WebSocket connection.

### Connecting

```javascript
client.activate();
```

Activates the STOMP client and starts the connection process.

### Subscribing

```javascript
client.subscribe(
    "/topic/workspaces/1/messages",
    (response) => {
        const message = JSON.parse(response.body);
    }
);
```

The client subscribes to a destination.

When a message arrives, the callback is executed.

The response body contains the message payload.

`JSON.parse()` converts the JSON string into a JavaScript object.

### Sending a Message

```javascript
client.publish({
    destination: "/app/chat",
    body: JSON.stringify(chatMessage)
});
```

`publish()` sends a STOMP message to the application.

`JSON.stringify()` converts the JavaScript object into a JSON string.

Spring receives the message and converts it into a `ChatMessage` object.

### Disconnecting

```javascript
await client.deactivate();
```

Deactivates the STOMP client and closes its connection.

This is useful when a user leaves a workspace or when the browser page is closed.

---

# 21. WebSocket Lifecycle

A WebSocket connection has a lifecycle.

In our application, the lifecycle includes the following operations:

## 21.1 Connect

The browser establishes a WebSocket connection through:

```text
/ws
```

After the WebSocket connection is established, the client sends a STOMP `CONNECT` frame.

Spring responds with a STOMP `CONNECTED` frame.

## 21.2 Subscribe

The client subscribes to a workspace destination.

Example:

```text
/topic/workspaces/1/messages
```

The broker registers the subscription.

The client can now receive messages sent to this destination.

## 21.3 Send

The client publishes a message to:

```text
/app/chat
```

Spring routes the message to:

```java
@MessageMapping("/chat")
```

The controller processes the message.

## 21.4 Broadcast

The controller builds a destination using the workspace ID and calls:

```java
messagingTemplate.convertAndSend(
    destination,
    message
);
```

The broker distributes the message to all clients subscribed to that destination.

## 21.5 Unsubscribe

A client can unsubscribe from a destination without necessarily closing its entire WebSocket connection.

This is useful when switching between workspaces.

## 21.6 Disconnect

The client closes the STOMP session.

Spring detects the disconnect and publishes a disconnect event.

### Complete Flow

```text
Browser
   |
   | 1. Connect to /ws
   v
Spring WebSocket
   |
   | 2. STOMP CONNECT
   v
Message Broker
   |
   | 3. Subscribe to workspace destination
   v
Workspace Chat
   |
   | 4. Publish to /app/chat
   v
ChatController
   |
   | 5. Process message
   |
   | 6. convertAndSend()
   v
Simple Broker
   |
   | 7. Broadcast to subscribers
   v
Connected Workspace Members
```

---

# 22. WebSocket Events and Event Listeners

Spring provides application events related to WebSocket messaging sessions.

We use them to detect connection and disconnection events.

The class is:

```text
WebSocketEventListener.java
```

It contains:

```java
@Component
public class WebSocketEventListener {

    @EventListener
    public void handleWebSocketConnectListener(
            SessionConnectEvent event) {

        // Handle connection event
    }

    @EventListener
    public void handleWebSocketDisconnectListener(
            SessionDisconnectEvent event) {

        // Handle disconnection event
    }
}
```

### `@Component`

Registers the class as a Spring-managed component.

### `@EventListener`

Tells Spring that the annotated method should be executed when the specified application event occurs.

### `SessionConnectEvent`

Published when Spring receives a STOMP CONNECT frame.

It can be used to detect an incoming messaging session.

### `SessionDisconnectEvent`

Published when a STOMP session disconnects.

It can be used to clean up session-related information.

### Why are these events useful?

They provide the foundation for features such as:
- Online/offline presence.
- Active session tracking.
- Session cleanup.
- Connection monitoring.
- Real-time member status.

---

# 23. WebSocket Session ID

A WebSocket session represents an individual client's messaging connection.

Spring assigns a unique session ID to each session.

For example:

```text
User A:
sessionId = abc123

User B:
sessionId = xyz789
```

The session ID identifies a connection, not necessarily a real application user.

### Retrieving the Session ID on Connect

```java
String sessionId = event.getMessage()
        .getHeaders()
        .get("simpSessionId", String.class);
```

Explanation:

- `event.getMessage()` retrieves the message associated with the event.
- `getHeaders()` retrieves its metadata.
- `"simpSessionId"` identifies the session ID header.
- `get(..., String.class)` retrieves the value as a String.

### Retrieving the Session ID on Disconnect

```java
String sessionId = event.getSessionId();
```

The disconnect event provides direct access to the session ID.

### Session ID vs User ID

These two identifiers have different meanings.

| Session ID | User ID |
|---|---|
| Identifies a connection | Identifies an application user |
| Generated for a messaging session | Managed by the application |
| Can change when reconnecting | Usually remains the same |
| One user can have multiple sessions | One user can connect from multiple devices |

For example, if one user opens Taskflow in two browser tabs, the user can have two different WebSocket sessions.

This distinction is important when implementing online/offline presence.

---

# 24. WebSocket Connection Testing

We tested the chat using two browser tabs.

### Test 1: Different Workspaces

Browser Tab A:

```text
Workspace ID: 1
```

Browser Tab B:

```text
Workspace ID: 2
```

Expected behavior:

- Tab A receives messages sent to workspace 1.
- Tab B receives messages sent to workspace 2.
- Messages from workspace 1 are not delivered to workspace 2 through the configured destinations.

This confirms that the destination-based routing works.

### Test 2: Same Workspace

Browser Tab A:

```text
Workspace ID: 1
```

Browser Tab B:

```text
Workspace ID: 1
```

Expected behavior:

- Both tabs subscribe to the same destination.
- A message sent from Tab A is received by Tab B.
- A message sent from Tab B is received by Tab A.

This confirms that the Simple Broker distributes messages to multiple subscribers.

### Test 3: Disconnect

Disconnect a client and observe the backend logs.

The `SessionDisconnectEvent` listener should execute and display the corresponding session ID.

### Test 4: Browser Developer Tools

The browser Developer Tools Console helps inspect:
- Successful STOMP connections.
- WebSocket errors.
- STOMP protocol errors.
- Connection closures.
- Subscription destinations.

---

# 25. Simple Broker and Its Limitations

We configured:

```java
config.enableSimpleBroker("/topic");
```

This enables Spring's built-in Simple Broker.

The Simple Broker is useful for learning and developing basic real-time messaging functionality.

However, it has limitations.

### In-Memory Messaging

The Simple Broker manages subscriptions and message delivery in memory.

It does not persist chat messages in PostgreSQL.

If the backend restarts, previously exchanged messages are not automatically available from the broker.

### No Message History

Currently, the chat only distributes messages to connected subscribers.

It does not provide:
- Persistent message history.
- Message retrieval after reconnecting.
- Long-term message storage.

For persistent chat history, we will need a database entity, repository, and service for messages.

### Scalability

The built-in Simple Broker is suitable for a basic application and learning environment.

For larger distributed applications, an external message broker such as RabbitMQ can be considered.

This becomes important when multiple backend instances need to share messaging information.

---

# 26. Important Security Considerations

The current WebSocket implementation is a learning prototype.

It demonstrates message routing, but it does not yet implement authentication or workspace authorization.

### Client-Supplied Workspace ID

Currently, the client sends:

```json
{
    "sender": "User A",
    "content": "Hello!",
    "workspaceId": 1
}
```

The backend uses the supplied `workspaceId` to construct the destination.

However, a client could modify this value and attempt to send messages to another workspace.

### Why Is This a Problem?

A workspace should only be accessible to its authorized members.

Simply subscribing to a destination does not prove that the user is allowed to access that workspace.

### Required Future Improvements

Before using this implementation in production, we must implement:

1. User authentication.
2. Reliable user identity from the authenticated session.
3. Workspace membership verification.
4. Authorization when subscribing to workspace destinations.
5. Authorization when sending workspace messages.
6. Server-side sender identification.
7. Input validation for incoming chat messages.

The backend must not trust a client-supplied username or workspace ID as proof of identity or authorization.

---

# 27. Important Concepts to Remember

| Concept | Main Responsibility |
|---|---|
| Java | Programming language |
| Spring Boot | Backend framework |
| Maven | Build and dependency management |
| PostgreSQL | Relational database |
| Docker | Containerization |
| Docker Compose | Multi-container environment management |
| SQL | Database query language |
| ORM | Maps objects to relational data |
| JPA | Persistence specification |
| Hibernate | JPA implementation |
| Spring Data JPA | Repository abstraction |
| Entity | Java object mapped to a database table |
| DTO | Transfers data between application layers |
| Repository | Database access abstraction |
| Service | Business logic |
| Controller | Handles incoming requests or messages |
| Dependency Injection | Provides required dependencies |
| REST | HTTP-based API architecture |
| HTTP | Request-response communication protocol |
| Validation | Checks incoming data |
| Exception | Represents an application error |
| `@RestControllerAdvice` | Centralized REST exception handling |
| WebSocket | Persistent bidirectional communication |
| STOMP | Messaging protocol over WebSocket |
| Simple Broker | Routes messages to subscribers |
| Destination | Logical address used for message routing |
| `@MessageMapping` | Maps incoming STOMP messages to methods |
| `SimpMessagingTemplate` | Sends messages to broker destinations |
| Subscription | Registers interest in a destination |
| Broadcast | Distributes messages to subscribers |
| Session | Represents a messaging connection |
| Session ID | Identifies a particular session |
| Event Listener | Reacts to application events |

---

# 28. Commands Used During Development

### Compile the project

```bash
./mvnw compile
```

Compiles the project's Java source code.

### Run the Spring Boot application

```bash
./mvnw spring-boot:run
```

Starts the backend using the Spring Boot Maven plugin.

### Run tests

```bash
./mvnw test
```

Runs the project's automated tests.

### Start PostgreSQL

From the directory containing `compose.yaml`:

```bash
docker compose up -d
```

Starts the services in the background.

### Check running containers

```bash
docker ps
```

### Stop the Docker Compose services

```bash
docker compose down
```

This stops and removes the Compose containers but normally preserves named volumes.

Do not use `docker compose down -v` unless you intentionally want to remove the volumes and their stored database data.

---

# 29. Current Implementation Status

The following features have been implemented and tested during development.

| Feature | Status |
|---|---|
| Spring Boot application setup | Implemented |
| Maven configuration | Implemented |
| PostgreSQL connection | Implemented |
| Docker Compose database setup | Implemented |
| Task JPA Entity | Implemented |
| Task DTO | Implemented |
| Task Repository | Implemented |
| Task Service | Implemented |
| Task REST Controller | Implemented |
| Create task endpoint | Tested |
| Retrieve all tasks endpoint | Implemented |
| Retrieve task by ID endpoint | Implemented |
| Update task endpoint | Implemented |
| Delete task endpoint | Implemented |
| Custom task exception | Implemented |
| Global exception handling | Implemented |
| WebSocket configuration | Implemented |
| STOMP messaging | Implemented |
| Dynamic workspace destinations | Implemented |
| Real-time chat broadcasting | Tested |
| Workspace message isolation | Tested |
| Connect/disconnect event listeners | Implemented |
| Session ID retrieval | Implemented |
| Browser-based chat testing | Tested |

---

# 30. Planned Next Steps

The current implementation provides the foundation for the next development stages.

## 30.1 Online / Offline Presence

Track which users are currently connected.

We will need to associate authenticated users with their WebSocket sessions.

## 30.2 Multiple Sessions per User

Support users connected through multiple browser tabs or devices.

Disconnecting one session should not automatically mark the user offline if another session is still active.

## 30.3 Authentication and Authorization

Integrate the messaging system with user authentication and workspace membership.

Only authorized workspace members should be able to subscribe to and send messages to their workspace.

## 30.4 Persistent Chat History

Create a message entity and store chat messages in PostgreSQL.

This will allow users to retrieve previous messages after reconnecting.

## 30.5 Typing Indicators

Notify other workspace members when someone is typing.

## 30.6 Real-Time Notifications

Send notifications to connected users when relevant workspace events occur.

## 30.7 Collaborative Notes and Excalidraw

Use WebSocket messaging to synchronize collaborative content between workspace members.

## 30.8 Production Messaging Infrastructure

Evaluate an external message broker such as RabbitMQ if the application needs distributed messaging across multiple backend instances.

---

# Conclusion

Through the Taskflow project, we have built the foundation of a Java Spring Boot backend and learned how its main components work together.

The REST API introduced HTTP communication, layered architecture, DTOs, validation, exception handling, repositories, JPA, Hibernate, and PostgreSQL persistence.

The WebSocket implementation introduced persistent bidirectional communication, STOMP messaging, message destinations, subscriptions, broadcasting, session management, and connection event listeners.

The most important architectural distinction is that REST and WebSocket have different responsibilities:

- REST handles traditional request-response operations, such as task management.
- WebSocket handles real-time communication, such as workspace chat and online presence.

Together, these technologies provide the foundation for building a collaborative application such as Taskflow.

**This documentation describes the current learning implementation. Authentication, workspace authorization, persistent chat history, and advanced real-time collaboration features remain future development tasks.**
