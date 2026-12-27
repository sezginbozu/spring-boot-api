package com.social.base.boundry.websocket;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.chat.calls.enabled", havingValue = "true")
@EnableWebSocket
public class RtcWebSocketConfiguration {
    @Bean
    RtcSignalingHandler rtcSignalingHandler() {
        return new RtcSignalingHandler();
    }

    @Bean
    WebSocketConfigurer rtcWebSocketConfigurer(
            RtcSignalingHandler handler,
            @Value("${app.rtc.allowed-origin:http://192.168.1.6:4200}") String origin) {
        return registry -> registry.addHandler(handler, "/ws/rtc").setAllowedOrigins(origin);
    }
}
