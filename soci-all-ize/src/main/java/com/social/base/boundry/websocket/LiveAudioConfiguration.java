package com.social.base.boundry.websocket;

import com.social.base.config.ChatAuthenticationConfiguration;
import com.social.base.control.ChatService;
import com.social.base.control.event.ConversationMemberLeft;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.session.SessionRepository;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.chat.calls.enabled", havingValue = "true", matchIfMissing = true)
public class LiveAudioConfiguration {
    @Bean
    RoomSocket liveAudioRoomSocket(
            ChatService chat, ChatSocket notifications, SessionRepository<?> sessions, ObjectMapper json,
            @Value("${app.chat.audio.ice-servers:[]}") String iceServers) {
        JsonNode servers = json.readTree(iceServers);
        if (!servers.isArray()) {
            throw new IllegalArgumentException("app.chat.audio.ice-servers must be a JSON array");
        }
        return new RoomSocket(chat, notifications, sessions, json, servers);
    }

    @Bean
    WebSocketConfigurer liveAudioWebSocketConfigurer(
            RoomSocket handler, @Value("${app.chat.allowed-origin:http://localhost:4200,https://localhost:4200}") String[] origins,
            @Value("${app.chat.include-localhost:false}") boolean includeLocalhost) {
        return registry -> registry.addHandler(handler, "/api/chat/audio/socket")
                .addInterceptors(new HttpSessionHandshakeInterceptor(List.of()))
                .setAllowedOrigins(ChatSocketConfiguration.withLocalhost(origins, includeLocalhost));
    }

    static final class RoomSocket extends TextWebSocketHandler {
        private static final int MAX_MEMBERS = 32;
        private final ChatService chat;
        private final ChatSocket notifications;
        private final SessionRepository<?> sessions;
        private final ObjectMapper json;
        private final JsonNode iceServers;
        private final Map<UUID, Map<String, Member>> rooms = new HashMap<>();
        private final Map<String, Member> members = new HashMap<>();

        private record Member(WebSocketSession socket, UUID room, String username) {
            String id() {
                return socket.getId();
            }

            Map<String, String> identity() {
                return Map.of("id", id(), "username", username);
            }
        }

        RoomSocket(ChatService chat, ChatSocket notifications, SessionRepository<?> sessions, ObjectMapper json, JsonNode iceServers) {
            this.chat = chat;
            this.notifications = notifications;
            this.sessions = sessions;
            this.json = json;
            this.iceServers = iceServers;
        }

        @Override
        public synchronized void afterConnectionEstablished(WebSocketSession socket) throws IOException {
            if (socket.getPrincipal() == null || socket.getUri() == null) {
                socket.close(CloseStatus.POLICY_VIOLATION);
                return;
            }

            UUID room;
            try {
                room = UUID.fromString(UriComponentsBuilder.fromUri(socket.getUri()).build()
                        .getQueryParams().getFirst("conversationId"));
            } catch (IllegalArgumentException | NullPointerException invalid) {
                socket.close(CloseStatus.BAD_DATA);
                return;
            }
            var member = new Member(socket, room, socket.getPrincipal().getName());
            if (!authorized(member)) {
                socket.close(CloseStatus.POLICY_VIOLATION);
                return;
            }

            var occupants = rooms.getOrDefault(room, new LinkedHashMap<>());
            if (occupants.values().stream().anyMatch(peer -> peer.username().equals(member.username()))) {
                socket.close(CloseStatus.POLICY_VIOLATION.withReason("You already joined this call in another tab"));
                return;
            }
            if (occupants.size() >= MAX_MEMBERS) {
                socket.close(CloseStatus.POLICY_VIOLATION.withReason("This call is full (" + MAX_MEMBERS + " participants)"));
                return;
            }

            socket.setTextMessageSizeLimit(32 * 1024);
            socket.sendMessage(frame(Map.of("type", "ready", "iceServers", iceServers, "members",
                    occupants.values().stream().map(Member::identity).toList())));
            var existing = List.copyOf(occupants.values());
            occupants.put(member.id(), member);
            rooms.put(room, occupants);
            members.put(member.id(), member);
            var joined = frame(Map.of("type", "joined", "member", member.identity()));
            existing.forEach(peer -> send(peer, joined));
            if (existing.isEmpty()) {
                String requested = UriComponentsBuilder.fromUri(socket.getUri()).build().getQueryParams().getFirst("mode");
                String mode = "video".equals(requested) ? "video" : "audio";
                try {
                    chat.callInvitees(member.username(), room)
                            .forEach(recipient -> notifications.deliverCallInvite(recipient, room, member.username(), mode));
                } catch (org.springframework.web.server.ResponseStatusException denied) {
                    disconnect(member, CloseStatus.POLICY_VIOLATION);
                }
            }
        }

        @Override
        protected synchronized void handleTextMessage(WebSocketSession socket, TextMessage message) throws IOException {
            var member = members.get(socket.getId());
            if (member == null) {
                socket.close(CloseStatus.POLICY_VIOLATION);
                return;
            }
            if (!authorized(member)) {
                disconnect(member, CloseStatus.POLICY_VIOLATION);
                return;
            }
            JsonNode data;
            try {
                data = json.readTree(message.getPayload());
            } catch (RuntimeException invalid) {
                disconnect(member, CloseStatus.BAD_DATA);
                return;
            }
            if (data == null || !data.isObject()) {
                disconnect(member, CloseStatus.BAD_DATA);
                return;
            }
            String type = data.path("type").asString("");
            if ("ping".equals(type)) {
                return;
            }
            JsonNode payload = data.path("payload");
            if (!"signal".equals(type) || !data.path("to").isTextual() || !validSignal(payload)) {
                disconnect(member, CloseStatus.BAD_DATA);
                return;
            }

            var recipient = rooms.get(member.room()).get(data.path("to").asString(""));
            if (recipient != null && recipient != member) {
                if (authorized(recipient)) {
                    send(recipient, frame(Map.of("type", "signal", "from", member.id(), "payload", payload)));
                } else {
                    disconnect(recipient, CloseStatus.POLICY_VIOLATION);
                }
            }
        }

        private boolean validSignal(JsonNode payload) {
            if (!payload.isObject() || payload.size() != 1) {
                return false;
            }
            JsonNode description = payload.path("description");
            String type = description.path("type").asString("");
            return (("offer".equals(type) || "answer".equals(type)) && description.path("sdp").isString())
                    || payload.path("candidate").path("candidate").isString();
        }

        @Override
        public synchronized void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
            remove(members.get(socket.getId()));
        }

        @Override
        public synchronized void handleTransportError(WebSocketSession socket, Throwable cause) {
            var member = members.get(socket.getId());
            if (member != null) {
                disconnect(member, CloseStatus.SERVER_ERROR);
            }
        }

        @TransactionalEventListener
        public synchronized void afterMemberLeft(ConversationMemberLeft event) {
            var occupants = rooms.get(event.conversationId());
            if (occupants != null) {
                occupants.values().stream()
                        .filter(member -> member.username().equals(event.username()))
                        .findFirst()
                        .ifPresent(member -> disconnect(member, CloseStatus.POLICY_VIOLATION));
            }
        }

        private boolean authorized(Member member) {
            Object id = member.socket().getAttributes().get(HttpSessionHandshakeInterceptor.HTTP_SESSION_ID_ATTR_NAME);
            if (!(id instanceof String sessionId)) {
                return false;
            }
            var session = sessions.findById(sessionId);
            if (session == null) {
                return false;
            }
            Object context = session.getAttribute(ChatAuthenticationConfiguration.CHAT_CONTEXT);
            if (!(context instanceof SecurityContext security) || security.getAuthentication() == null
                    || !security.getAuthentication().isAuthenticated()
                    || !member.username().equals(security.getAuthentication().getName())) {
                return false;
            }
            try {
                return chat.isActiveMember(member.username(), member.room());
            } catch (org.springframework.web.server.ResponseStatusException denied) {
                return false;
            }
        }

        private TextMessage frame(Map<String, ?> event) {
            return new TextMessage(json.writeValueAsString(event));
        }

        private void send(Member member, TextMessage frame) {
            if (!members.containsKey(member.id())) {
                return;
            }
            try {
                member.socket().sendMessage(frame);
            } catch (IOException | RuntimeException failure) {
                disconnect(member, CloseStatus.SERVER_ERROR);
            }
        }

        private void disconnect(Member member, CloseStatus status) {
            remove(member);
            try {
                member.socket().close(status);
            } catch (IOException ignored) {
                // The transport is already unusable.
            }
        }

        private void remove(Member member) {
            if (member == null || members.remove(member.id()) == null) {
                return;
            }
            var occupants = rooms.get(member.room());
            occupants.remove(member.id());
            if (occupants.isEmpty()) {
                rooms.remove(member.room());
                return;
            }
            var left = frame(Map.of("type", "left", "id", member.id()));
            List.copyOf(occupants.values()).forEach(peer -> send(peer, left));
        }
    }
}
