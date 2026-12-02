package com.social.base.chat;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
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

    public ChatSocket(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        if (session.getPrincipal() == null) {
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

    void deliver(ChatPayloads.Delivery delivery) {
        if (delivery == null) {
            return;
        }
        TextMessage payload = new TextMessage(json.writeValueAsString(delivery.message()));
        for (String recipient : delivery.recipients()) {
            var sessions = sockets.get(recipient);
            if (sessions == null) {
                continue;
            }
            for (WebSocketSession session : sessions.values()) {
                try {
                    session.sendMessage(payload);
                } catch (IOException | RuntimeException failure) {
                    remove(session);
                    close(session);
                }
            }
        }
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
