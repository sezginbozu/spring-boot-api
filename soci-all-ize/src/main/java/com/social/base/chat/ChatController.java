package com.social.base.chat;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.social.base.chat.ChatPayloads.*;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(Principal principal, CsrfToken csrf) {
        name(principal);
        return Map.of("headerName", csrf.getHeaderName(), "token", csrf.getToken());
    }

    @GetMapping("/me")
    public User me(Principal principal) {
        return chat.me(name(principal));
    }

    @GetMapping("/users")
    public List<User> users(Principal principal, @RequestParam String search) {
        return chat.findUsers(name(principal), search);
    }

    @PostMapping("/conversations")
    public ConversationSummary create(Principal principal, @RequestBody CreateConversation request) {
        return chat.create(name(principal), request);
    }

    @GetMapping("/conversations")
    public List<ConversationSummary> conversations(Principal principal,
            @RequestParam(defaultValue = "0") int offset, @RequestParam(defaultValue = "25") int limit) {
        return chat.list(name(principal), offset, limit);
    }

    @GetMapping("/conversations/{id}/messages")
    public History history(Principal principal, @PathVariable UUID id,
            @RequestParam(required = false) UUID before, @RequestParam(defaultValue = "50") int limit) {
        return chat.history(name(principal), id, before, limit);
    }

    @PostMapping("/conversations/{id}/messages")
    public TextMessage send(Principal principal, @PathVariable UUID id, @RequestBody SendMessage request) {
        return chat.send(name(principal), id, request);
    }

    private static String name(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(UNAUTHORIZED);
        }
        return principal.getName();
    }
}
