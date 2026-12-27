package com.social.base.config;

import com.social.base.control.ChatAccounts;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration(proxyBeanMethods = false)
public class ChatAuthenticationConfiguration {
    public static final String CHAT_CONTEXT = "SOCIALIZE_CHAT_SECURITY_CONTEXT";

    @Bean
    PasswordEncoder chatPasswordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    @Order(1)
    SecurityFilterChain chatSecurity(HttpSecurity http, ChatAccounts accounts, PasswordEncoder chatPasswordEncoder,
            @Value("${app.chat.android-origin:}") String androidOrigin)
            throws Exception {
        var contextRepository = new HttpSessionSecurityContextRepository();
        contextRepository.setSpringSecurityContextKey(CHAT_CONTEXT);
        var authentication = new DaoAuthenticationProvider(accounts::loadCredentials);
        authentication.setPasswordEncoder(chatPasswordEncoder);

        var cors = new UrlBasedCorsConfigurationSource();
        if (!androidOrigin.isBlank()) {
            var android = new CorsConfiguration();
            android.setAllowedOrigins(List.of(androidOrigin));
            android.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
            android.setAllowedHeaders(List.of("Content-Type", "X-CSRF-TOKEN"));
            android.setAllowCredentials(true);
            cors.registerCorsConfiguration("/api/chat/**", android);
        }

        return http.securityMatcher("/api/chat/**", "/ws/chat")
                .cors(config -> config.configurationSource(cors))
                .securityContext(context -> context.securityContextRepository(contextRepository))
                .authenticationProvider(authentication)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/chat/csrf", "/api/chat/auth/google").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/chat/auth/register", "/api/chat/auth/session", "/api/chat/auth/google").permitAll()
                        .requestMatchers("/api/chat/privacy", "/api/chat/auth/logout").authenticated()
                        .anyRequest().access((authenticationSupplier, context) -> {
                            var user = authenticationSupplier.get();
                            return new AuthorizationDecision(user != null && user.isAuthenticated()
                                    && !(user instanceof AnonymousAuthenticationToken)
                                    && accounts.hasAcceptedPrivacy(user.getName()));
                        }))
                .requestCache(cache -> cache.disable())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, exception) -> response.setStatus(403)))
                .formLogin(form -> form
                        .loginProcessingUrl("/api/chat/auth/session")
                        .successHandler((request, response, user) -> response.setStatus(204))
                        .failureHandler((request, response, error) -> response.setStatus(401)))
                .logout(logout -> logout.logoutUrl("/api/chat/auth/logout")
                        .logoutSuccessHandler((request, response, user) -> response.setStatus(204)))
                .build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain otherEndpoints(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                        .requestMatchers(request -> request.getDispatcherType() == DispatcherType.ERROR
                                && request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String path
                                && path.startsWith(request.getContextPath() + "/api/chat/")).permitAll()
                        .anyRequest().authenticated())
                .httpBasic(org.springframework.security.config.Customizer.withDefaults()).build();
    }
}
