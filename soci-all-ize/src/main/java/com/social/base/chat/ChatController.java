package com.social.base.chat;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.social.base.chat.ChatPayloads.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final ChatService chat;
    private final ChatAccounts accounts;

    public ChatController(ChatService chat, ChatAccounts accounts) {
        this.chat = chat;
        this.accounts = accounts;
    }

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, String>> csrf(CsrfToken csrf) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("headerName", csrf.getHeaderName(), "token", csrf.getToken()));
    }

    @PostMapping("/auth/register")
    @ResponseStatus(CREATED)
    public User register(@RequestBody Register request) {
        try {
            return accounts.register(request);
        } catch (DataIntegrityViolationException duplicate) {
            throw new ResponseStatusException(CONFLICT, "That username or email is already registered.", duplicate);
        }
    }

    @GetMapping("/me")
    public User me(Principal principal) {
        return chat.me(name(principal));
    }

    @GetMapping("/profile")
    public Profile profile(Principal principal) {
        return accounts.profile(name(principal));
    }

    @PutMapping("/profile")
    public Profile updateProfile(Principal principal, @RequestBody ProfileUpdate request) {
        return accounts.updateProfile(name(principal), request);
    }

    @GetMapping("/interests")
    public List<InterestView> interests() {
        return accounts.interests();
    }

    @GetMapping("/discover")
    public Matches discover(Principal principal, @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "0") int offset, @RequestParam(defaultValue = "20") int limit) {
        return accounts.discover(name(principal), search, offset, limit);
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

    @GetMapping("/conversations/{id}")
    public ConversationSummary conversation(Principal principal, @PathVariable UUID id) {
        return chat.conversation(name(principal), id);
    }

    @PatchMapping("/conversations/{id}")
    public ConversationSummary rename(Principal principal, @PathVariable UUID id, @RequestBody TitleChange request) {
        return chat.renameGroup(name(principal), id, request.title());
    }

    @PostMapping("/conversations/{id}/members")
    public ConversationSummary invite(Principal principal, @PathVariable UUID id, @RequestBody AddMember request) {
        return chat.addMember(name(principal), id, request.userId());
    }

    @DeleteMapping("/conversations/{id}/members/{memberId}")
    public ConversationSummary remove(Principal principal, @PathVariable UUID id, @PathVariable UUID memberId) {
        return chat.removeMember(name(principal), id, memberId);
    }

    @PostMapping("/conversations/{id}/leave")
    @ResponseStatus(NO_CONTENT)
    public void leave(Principal principal, @PathVariable UUID id) {
        chat.leaveGroup(name(principal), id);
    }

    @PutMapping("/conversations/{id}/read")
    @ResponseStatus(NO_CONTENT)
    public void read(Principal principal, @PathVariable UUID id, @RequestBody MarkRead request) {
        chat.markRead(name(principal), id, request.messageId());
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

    @PatchMapping("/conversations/{id}/messages/{messageId}")
    public TextMessage edit(Principal principal, @PathVariable UUID id, @PathVariable UUID messageId,
            @RequestBody EditMessage request) {
        return chat.edit(name(principal), id, messageId, request.text());
    }

    @DeleteMapping("/conversations/{id}/messages/{messageId}")
    public TextMessage delete(Principal principal, @PathVariable UUID id, @PathVariable UUID messageId) {
        return chat.delete(name(principal), id, messageId);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> requestFailed(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).body(failure.getBody());
    }

    private static String name(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(UNAUTHORIZED);
        }
        return principal.getName();
    }
}
