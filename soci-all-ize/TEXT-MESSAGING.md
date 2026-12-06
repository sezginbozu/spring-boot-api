# Socialize text messaging

The backend supports creating direct and group conversations, looking up users,
reading paginated conversations and message history, sending text and replies,
and broadcasting new messages to members' connected clients.

## Authentication and profiles

Use your existing Spring Security authentication. The chat profile's
`chat_user.username` must match the exact authenticated principal name.
Provision one ChatUser for each authenticated account through your user
provisioning flow or create test rows manually in your local database. For
testing across clients, use two distinct authenticated accounts and profiles.
The local WebRTC exception for /ws/rtc does not apply to /ws/chat.

Angular should access the HTTP API and WebSocket over the same origin using
a reverse proxy or the Angular dev-server proxy. A browser WebSocket does
not accept Angular's HTTP Authorization interceptor headers. For a session
based deployment, establish the authenticated browser session before opening
the socket. If you use an authorization system with bearer tokens only, wire
a server-side session exchange or a short-lived socket ticket before using
the browser adapter. Use HTTPS/WSS for shared environments.

Keep CSRF enabled. The example fetches a token from GET /api/chat/csrf
before POST requests. If you use a custom filter chain, keep /api/chat/**
and /ws/chat authenticated and configure `app.chat.allowed-origin` to the
exact frontend origin if you use a separate origin.

## HTTP and live delivery

| Verb | Path | Purpose |
| --- | --- | --- |
| GET | /api/chat/me | Current profile |
| GET | /api/chat/users?search=de | Search by username or display name |
| POST | /api/chat/conversations | Create a direct or group conversation |
| GET | /api/chat/conversations?offset=0&limit=25 | List the caller's conversations |
| GET | /api/chat/conversations/{id}/messages | Read newest messages, newest first |
| POST | /api/chat/conversations/{id}/messages | Save a text message or reply |
| GET upgrade | /ws/chat | Receive committed message DTOs on a raw WebSocket |

Create payload: `{"type":"DIRECT","participantIds":["recipient UUID"]}`.
For GROUP supply a title and one or more other participants.

Send payload: `{"clientMessageId":"client UUID","text":"Hello","replyToId":null}`.
Generate the ID once and reuse it if the request is retried. The HTTP response
acks persistence and includes the ID also delivered over WebSocket. Merge
by server message ID to handle duplicates and keep each message in the
conversation identified by conversationId. Render messages as text.
On reconnect, reopen the socket and fetch missed history from PostgreSQL.
Pass nextBefore as the before query parameter for older pages. Fetch further
pages until you reach a known ID if there can be more than one page of gaps.

The [Angular chat adapter](https://github.com/sezginbozu/angular-client/blob/main/chat-api.service.ts)
works with HttpClient. Enable provideHttpClient and connect ChatComponent's messageSent
event to ChatApi.send using a new crypto.randomUUID() per new message
(available in a secure context). Use ChatApi.live to merge live arrivals
and close the socket when it is no longer used.

Example Angular development proxy entries:

```json
{
  "/api/chat/**": { "target": "http://localhost:8080" },
  "/ws/chat": { "target": "http://localhost:8080", "ws": true }
}
```

Set the proxy target to the actual Spring listen address and port. This
repository's existing server.address may need a machine-specific override.

## Multiple backend instances

Set `app.chat.rabbit.enabled=true` on each backend instance and configure
`spring.rabbitmq.host`, credentials and the same virtual host. Each instance
gets an anonymous queue bound to a shared fanout exchange. On commit, only a
message ID is published. The instance loads the message and current recipients
from PostgreSQL and forwards it to the user's sockets on that instance.
By default live delivery uses the local instance only.

PostgreSQL is the durable message history. Live notifications in this
implementation are best effort, including during broker failure or a crash
after commit. Clients can recover through history. Before depending on
durable event publication, add a transactional outbox with publisher confirms.
Before scaling to a large fleet, replace all-instance broadcast with delivery
routed to gateway shards hosting the recipients, add load and failure tests,
and monitor queue lag, fanout, and conversation write contention. Existing
per-conversation locks serialize sends, which simplifies retry handling but
also bounds hot group throughput. Keep audio and video on a separate WebRTC path.

Use the new JPA indexes and uniqueness constraints with the existing local
ddl-auto=update setting. For deployed databases, apply equivalent migrations
and resolve preexisting duplicates before enabling unique constraints.
