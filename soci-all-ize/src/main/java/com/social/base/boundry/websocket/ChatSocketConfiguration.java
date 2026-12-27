package com.social.base.boundry.websocket;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

import java.util.List;
import java.util.stream.Stream;

@Configuration(proxyBeanMethods = false)
@EnableWebSocket
public class ChatSocketConfiguration implements WebSocketConfigurer {
    private final ChatSocket socket;
    private final String[] allowedOrigins;

    public ChatSocketConfiguration(ChatSocket socket,
            @Value("${app.chat.allowed-origin:http://localhost:4200,https://localhost:4200}") String[] allowedOrigins,
            @Value("${app.chat.include-localhost:false}") boolean includeLocalhost) {
        this.socket = socket;
        this.allowedOrigins = withLocalhost(allowedOrigins, includeLocalhost);
    }

    static String[] withLocalhost(String[] origins, boolean includeLocalhost) {
        if (!includeLocalhost) return origins;
        return Stream.concat(Stream.of(origins), Stream.of("http://localhost:4200", "https://localhost:4200"))
                .distinct().toArray(String[]::new);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var session = new HttpSessionHandshakeInterceptor(List.of());
        registry.addHandler(socket, "/ws/chat").addInterceptors(session).setAllowedOrigins(allowedOrigins);
    }
}
