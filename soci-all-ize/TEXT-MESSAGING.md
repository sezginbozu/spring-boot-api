# Socialize text messaging

The [Angular app](https://github.com/sezginbozu/angular-client) and this backend share the same messaging contract.

## Run locally

Use Java 17, Maven, and PostgreSQL. Configure the datasource through the
existing application settings or `SPRING_DATASOURCE_URL`,
`SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`. Use a separate
development database. Start Spring on the address used by Angular's proxy:

```cmd
cd soci-all-ize
mvn "-Dspring-boot.run.arguments=--server.address=127.0.0.1 --server.port=8080" spring-boot:run
```

The local `ddl-auto=update` setting creates or updates the chat tables. For an
existing schema managed by migrations, apply `db/chat-module-upgrade.sql` as part
of your PostgreSQL migration sequence, then use `ddl-auto=validate`. Check for
duplicate emails, interest slugs, or user-interest pairs before adding the
unique indexes. Use the existing Spring Session JDBC database setup.

The schema keeps `chat_user`, `chat_interest`, `chat_user_interest`,
`chat_conversation`, `chat_conversation_member`, and `chat_message`.
The module adds `chat_credential` for hashed credentials and
`chat_conversation_member.last_read_message_id` for the per-user read cursor.
The interest catalog is initialized idempotently by slug at startup.
Legacy chat profiles require credential provisioning or integration with
your existing identity provider before they can sign in.

## Authentication

The chat API uses a dedicated Spring Security session context. Sign-in uses
`POST /api/chat/auth/session` with form-encoded username and password. Sign-up
creates a profile and password hash together. The frontend uses the same-origin
session cookie for HTTP and WebSocket. Use HTTPS/WSS when deploying.

Get `GET /api/chat/csrf` before each write, including sign-up, sign-in, and
sign-out. Send the returned token in the returned header. Sign-in rotates the
session ID. Chat WebSockets verify the associated session before each delivery.
Chat and audio WebSockets accept both `http://localhost:4200` and
`https://localhost:4200` by default. Setting `app.chat.allowed-origin` or
`APP_CHAT_ALLOWED_ORIGIN` replaces these defaults with a comma-separated list
of trusted origins. The development proxy forwards `/api/chat/**` and
`/ws/chat` to Spring Boot.

If messages save but the header stays on **Reconnecting**, check the
`/ws/chat` request in the browser's Network tab. A successful upgrade returns
101. For a 403, check the signed-in session, privacy acceptance and exact
browser origin. An IntelliJ VM option overrides the environment variable.
For local desktop and phone testing, replace any LAN-only option with the
following line, substituting your computer's LAN address.

```text
-Dapp.chat.allowed-origin=https://192.168.1.6:4200,https://localhost:4200,http://localhost:4200
```

Restart Spring Boot and refresh both browsers. For localhost alone, remove
the override and use the defaults.

## Endpoints

Paths in the table are relative to `/api/chat` except the WebSocket.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | /csrf | Obtain a CSRF token |
| POST | /auth/register | Create account and profile |
| POST | /auth/session | Sign in |
| POST | /auth/logout | Invalidate the session |
| GET, PUT | /profile | Get or update display name and interests |
| GET | /interests | Get available interests |
| GET | /discover?search=&offset=0 | Find people with at least one shared interest |
| GET, POST | /conversations | List the inbox or create a direct or group conversation |
| GET, PATCH | /conversations/{id} | Get a conversation or rename a group |
| POST | /conversations/{id}/members | Add a matched person to a group |
| DELETE | /conversations/{id}/members/{userId} | Remove a group member |
| POST | /conversations/{id}/leave | Leave a group |
| PUT | /conversations/{id}/read | Mark read through a message ID |
| GET, POST | /conversations/{id}/messages | Read history or send text |
| PATCH, DELETE | /conversations/{id}/messages/{messageId} | Edit or delete your own message |
| WebSocket | /ws/chat | Receive committed messages, edits, and deletions |

New direct and group chats require the initiating user to share an interest
with each invitee. Existing members can continue a conversation after
changing their interests. An existing direct conversation is reused.
Groups support owners and admins managing membership. If the owner leaves,
the longest-serving active member becomes the owner. Active members can see
the group's history, including messages sent before they joined.

Generate one `clientMessageId` UUID per new message and reuse it on retry.
History is newest-first and uses `nextBefore` as the next `before` cursor.
Clients merge messages by server ID. Deleted records retain a tombstone and
reply relationships. Live push is best effort and clients fetch history after
reconnecting.

## Multiple backend instances

Enable `app.chat.rabbit.enabled=true` and configure the same RabbitMQ virtual
host and PostgreSQL database on each instance. Each instance has its own
temporary queue bound to the live exchange. RabbitMQ carries committed message
IDs, and PostgreSQL remains the source of truth for history. Keep the local
broker option disabled when running a single instance without RabbitMQ.

This module uses broadcast to backend instances and a conversation lock for
writes. Before running a large deployment, measure hot-group contention and
gateway fan-out. Use recipient-aware routing and a transactional outbox if the
deployment requires larger fleet scale and durable broker publication.

## Google authentication

Apply db/chat-google.sql to existing PostgreSQL installations before deploying.
Set GOOGLE_CLIENT_ID to the Google OAuth web client ID shared by the web and
Android sign-in flows. Leave it unset to hide Google sign-in and reject Google
credentials. Allow outbound HTTPS to www.googleapis.com for signing keys.
The client README covers authorized origins and Android certificate registration.

GET /api/chat/auth/google provides the public client ID and session nonce.
POST to the same path with JSON `{"credential":"<Google ID token>"}`, the same
session cookie and the CSRF header from /api/chat/csrf. On 204 use the new
session cookie and fetch a fresh CSRF token before writes. The normal privacy
gate and logout endpoint apply. Never log credentials.

The first sign-in creates a profile with a generated username and no password
credential. Returning users are matched by Google subject, even if the email
changes. Existing profiles retain their original email and display name.
A matching email on a different account returns 409 without linking accounts.

## Shared-interest requests and message review

Apply `db/chat-connections.sql` if schema updates are managed manually.
Set `GEMINI_API_KEY` in the backend environment and allow outbound HTTPS to
`generativelanguage.googleapis.com`. The default review model is
`gemini-3.5-flash-lite`. Override it with `GEMINI_CHAT_MODEL` if needed.
Keep the key on the backend. Obvious contact details are rejected locally.
Message sends and edits return 503 without saving if review is unavailable.

Users must accept the updated privacy notice and obtain a new mutual chat
connection before messaging. Existing conversations created before requests
were introduced are hidden. Accepted requests start a new text conversation
with the interests shared at acceptance as its scope.

Gemini reviews the candidate with the recent conversation and any explicit
reply target. A terse but relevant message is allowed. A rejected off-topic
attempt adds one warning to that sender in that conversation. There is no timer
or automatic reset. The sixth warning closes a direct connection or removes
the member from the group and prevents rejoining that group. The rest of the
group can continue. Manual schema setups must apply `db/chat-scope-warnings.sql`.


## Translation, attachments and calls

Outgoing translation uses the existing `GEMINI_API_KEY` and `GEMINI_CHAT_MODEL`.
The translated text goes through ordinary message review. Only canonical standalone
YouTube video links and Instagram post or reel links are allowed as public media.

Attachments use the ordinary live chat stream for metadata and WebRTC signaling.
PostgreSQL stores the attachment kind and the existing message and client IDs.
The sending device must be online to serve a new download. Set
`APP_CHAT_AUDIO_ICE_SERVERS` to a JSON array of ICE servers for transfers and calls
across networks. A TURN relay, if configured, carries encrypted transient traffic.
Calls are enabled by default. `APP_CHAT_CALLS_ENABLED=false` disables authenticated
call rooms. The legacy demo socket is controlled by `APP_RTC_DEMO_ENABLED`.

The Spring Batch retention job runs at 00:00 Europe/Istanbul. It removes messages
at least seven days old in pages, clearing references from replies and read markers.
Use `APP_CHAT_RETENTION_ZONE` and `APP_CHAT_RETENTION_CRON` to override the schedule.
For externally managed schemas, apply `db/chat-attachments-retention.sql` first.
