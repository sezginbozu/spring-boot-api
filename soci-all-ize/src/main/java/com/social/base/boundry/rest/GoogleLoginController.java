package com.social.base.boundry.rest;

import com.social.base.config.ChatAuthenticationConfiguration;
import com.social.base.control.ChatAccounts;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/chat/auth/google")
public class GoogleLoginController {
    private final ChatAccounts accounts;
    private final String clientId;
    private final GoogleTokens decoder;

    @org.springframework.stereotype.Component
    public static class GoogleTokens {
        private final JwtDecoder decoder = NimbusJwtDecoder
                .withJwkSetUri("https://www.googleapis.com/oauth2/v3/certs").build();

        public Jwt decode(String credential) {
            return decoder.decode(credential);
        }
    }

    private static final String NONCE = "google.login.nonce";

    public GoogleLoginController(ChatAccounts accounts, GoogleTokens decoder, @Value("${GOOGLE_CLIENT_ID:}") String clientId) {
        this.accounts = accounts;
        this.decoder = decoder;
        this.clientId = clientId.strip();
    }

    record Options(String clientId, String nonce) {}
    record Credential(String credential) {}

    @GetMapping
    public Options options(HttpSession session) {
        if (clientId.isEmpty()) return new Options("", "");
        String nonce = UUID.randomUUID().toString();
        session.setAttribute(NONCE, nonce);
        return new Options(clientId, nonce);
    }

    @PostMapping
    @ResponseStatus(NO_CONTENT)
    public void login(@RequestBody Credential body, HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (clientId.isEmpty() || session == null || body.credential() == null || body.credential().length() > 8192)
            throw new ResponseStatusException(UNAUTHORIZED);
        Jwt token;
        try {
            token = decoder.decode(body.credential());
        } catch (JwtException | IllegalArgumentException invalid) {
            throw new ResponseStatusException(UNAUTHORIZED);
        }
        validate(token, clientId, (String) session.getAttribute(NONCE));
        String username;
        try {
            username = accounts.googleLogin(token.getSubject(), token.getClaimAsString("email"),
                    token.getClaimAsString("name"));
        } catch (DataIntegrityViolationException duplicate) {
            throw new ResponseStatusException(CONFLICT);
        }
        // Drop the anonymous session, including its CSRF token and login challenge.
        session.invalidate();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(username, null,
                AuthorityUtils.createAuthorityList("ROLE_CHAT_USER")));
        request.getSession(true).setAttribute(ChatAuthenticationConfiguration.CHAT_CONTEXT, context);
        SecurityContextHolder.setContext(context);
    }

    static void validate(Jwt token, String clientId, String nonce) {
        // Nimbus already checks the signature and timestamp window.
        if (!"https://accounts.google.com".equals(token.getClaimAsString("iss"))
                || token.getAudience() == null || !token.getAudience().equals(java.util.List.of(clientId))
                || token.getExpiresAt() == null || nonce == null || !nonce.equals(token.getClaim("nonce"))
                || !Boolean.TRUE.equals(token.getClaim("email_verified"))
                || token.getSubject() == null || token.getSubject().isBlank() || token.getSubject().length() > 255
                || token.getClaimAsString("email") == null || token.getClaimAsString("email").isBlank()) {
            throw new ResponseStatusException(UNAUTHORIZED);
        }
    }
}
