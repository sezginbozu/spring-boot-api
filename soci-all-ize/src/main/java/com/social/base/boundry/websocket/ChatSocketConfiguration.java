package com.social.base.boundry.websocket;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableWebSocket
public class ChatSocketConfiguration implements WebSocketConfigurer {
    private final ChatSocket socket;
    private final String allowedOrigin;

    public ChatSocketConfiguration(ChatSocket socket,
            @Value("${app.chat.allowed-origin:http://localhost:4200}") String allowedOrigin) {
        this.socket = socket;
        this.allowedOrigin = allowedOrigin;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var session = new HttpSessionHandshakeInterceptor(List.of());
        registry.addHandler(socket, "/ws/chat").addInterceptors(session).setAllowedOrigins(allowedOrigin);
    }
}
