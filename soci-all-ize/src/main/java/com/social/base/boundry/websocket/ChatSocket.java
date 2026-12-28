package com.social.base.boundry.websocket;

import com.social.base.config.ChatAuthenticationConfiguration;
import com.social.base.control.event.GroupMemberAdded;
import java.util.Map;
import com.social.base.entity.dto.ChatPayloads;
import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.session.SessionRepository;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import tools.jackson.databind.ObjectMapper;

@Component
public class ChatSocket extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(ChatSocket.class);
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, WebSocketSession>> sockets =
            new ConcurrentHashMap<>();
    private final ObjectMapper json;
    private final SessionRepository<?> httpSessions;

    public ChatSocket(ObjectMapper json, SessionRepository<?> httpSessions) {
        this.json = json;
        this.httpSessions = httpSessions;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        if (session.getPrincipal() == null || !authorized(session)) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        sockets.compute(session.getPrincipal().getName(), (name, connections) -> {
            if (connections == null) {
                connections = new ConcurrentHashMap<>();
            }
            connections.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 3000, 128 * 1024));
            return connections;
        });
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        session.close(CloseStatus.POLICY_VIOLATION);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable error) {
        remove(session);
        close(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        remove(session);
    }

    public boolean isOnline(String username) {
        var connections = sockets.get(username);
        return connections != null && connections.values().stream()
                .anyMatch(session -> session.isOpen() && authorized(session));
    }

    void deliver(ChatPayloads.Delivery delivery) {
        if (delivery == null) {
            return;
        }
        TextMessage payload = new TextMessage(json.writeValueAsString(delivery.message()));
        delivery.recipients().stream()
                .map(sockets::get)
                .filter(Objects::nonNull)
                .flatMap(sessions -> sessions.values().stream())
                .forEachOrdered(session -> send(session, payload));
    }

    void deliverGroupAdded(String recipient, GroupMemberAdded event) {
        if (recipient == null) return;
        var sessions = sockets.get(recipient);
        if (sessions == null) return;
        var payload = new TextMessage(json.writeValueAsString(Map.of(
                "type", "group-added", "conversationId", event.conversationId())));
        sessions.values().forEach(session -> send(session, payload));
    }

    public void relayToUser(String recipient, Map<String, ?> event) {
        var connections = sockets.get(recipient);
        if (connections == null || connections.isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "The other device needs to be online.");
        }
        var frame = new TextMessage(json.writeValueAsString(event));
        connections.values().forEach(connection -> send(connection, frame));
    }

    void deliverCallInvite(String recipient, UUID conversationId, String initiator, String mode) {
        var connections = sockets.get(recipient);
        if (connections == null) return;
        var frame = new TextMessage(json.writeValueAsString(Map.of("type", "call-invite", "conversationId", conversationId,
                "initiator", initiator, "mode", mode)));
        connections.values().forEach(connection -> send(connection, frame));
    }

    private void send(WebSocketSession session, TextMessage payload) {
        try {
            if (authorized(session)) {
                session.sendMessage(payload);
            } else {
                remove(session);
                session.close(CloseStatus.POLICY_VIOLATION);
            }
        } catch (IOException | RuntimeException failure) {
            remove(session);
            close(session);
        }
    }

    private boolean authorized(WebSocketSession socket) {
        Object value = socket.getAttributes().get(HttpSessionHandshakeInterceptor.HTTP_SESSION_ID_ATTR_NAME);
        if (!(value instanceof String id)) {
            return false;
        }
        var session = httpSessions.findById(id);
        if (session == null) {
            return false;
        }
        Object context = session.getAttribute(ChatAuthenticationConfiguration.CHAT_CONTEXT);
        return context instanceof SecurityContext security && security.getAuthentication() != null
                && security.getAuthentication().isAuthenticated()
                && security.getAuthentication().getName().equals(socket.getPrincipal().getName());
    }

    private void remove(WebSocketSession session) {
        if (session.getPrincipal() != null) {
            sockets.computeIfPresent(session.getPrincipal().getName(), (name, connections) -> {
                connections.remove(session.getId());
                return connections.isEmpty() ? null : connections;
            });
        }
    }

    private static void close(WebSocketSession session) {
        try {
            session.close(CloseStatus.SERVER_ERROR);
        } catch (IOException error) {
            log.debug("Chat socket close failed", error);
        }
    }
}
