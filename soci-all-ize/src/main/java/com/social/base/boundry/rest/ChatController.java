package com.social.base.boundry.rest;

import com.social.base.boundry.websocket.ChatSocket;
import com.social.base.control.ChatAccounts;
import com.social.base.control.ChatService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.social.base.entity.dto.ChatPayloads.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final ChatService chat;
    private final ChatAccounts accounts;
    private final ObjectMapper objectMapper;
    private final ChatSocket socket;

    public ChatController(ChatService chat, ChatAccounts accounts, ObjectMapper objectMapper, ChatSocket socket) {
        this.chat = chat;
        this.accounts = accounts;
        this.objectMapper = objectMapper;
        this.socket = socket;
    }

    @GetMapping("/csrf")
    public ResponseEntity<CsrfResponse> csrf(CsrfToken csrf) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(objectMapper.convertValue(csrf, CsrfResponse.class));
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

    public record PrivacyStatus(int version, boolean accepted, boolean callsEnabled) {}
    public record PrivacyAcceptance(int version) {}

    @Value("${app.chat.calls.enabled:true}")
    private boolean callsEnabled;

    @GetMapping("/privacy")
    public PrivacyStatus privacy(Principal principal) {
        return new PrivacyStatus(ChatAccounts.PRIVACY_VERSION, accounts.hasAcceptedPrivacy(name(principal)), callsEnabled);
    }

    @PutMapping("/privacy")
    @ResponseStatus(NO_CONTENT)
    public void acceptPrivacy(Principal principal, @RequestBody PrivacyAcceptance request) {
        accounts.acceptPrivacy(name(principal), request.version());
    }

    @GetMapping("/profile")
    public Profile profile(Principal principal) {
        return accounts.profile(name(principal));
    }

    @PutMapping("/profile")
    public Profile updateProfile(Principal principal, @RequestBody ProfileUpdate request) {
        return accounts.updateProfile(name(principal), request);
    }

    @GetMapping("/profile/nearby")
    public ResponseEntity<List<User>> nearby(Principal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(accounts.nearby(name(principal)));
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

    @GetMapping("/connections")
    public ResponseEntity<List<ConnectionView>> connections(Principal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(chat.connections(name(principal)));
    }

    @PostMapping("/connections")
    public ConnectionView requestConnection(Principal principal, @RequestBody ConnectionRequest request) {
        return chat.requestConnection(name(principal), request.userId());
    }

    @DeleteMapping("/connections/{conversationId}")
    public ResponseEntity<Void> removeConnection(Principal principal, @PathVariable UUID conversationId) {
        chat.endConnection(name(principal), conversationId, false);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/connections/{conversationId}/block")
    public ResponseEntity<Void> blockConnection(Principal principal, @PathVariable UUID conversationId) {
        chat.endConnection(name(principal), conversationId, true);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/connections/{id}")
    public ConnectionView decideConnection(Principal principal, @PathVariable String id, @RequestBody ConnectionDecision request) {
        return chat.decideConnection(name(principal), id, request.accept());
    }

    @GetMapping("/groups")
    public GroupPage discoverGroups(Principal principal, @RequestParam(defaultValue = "") String search,
                                    @RequestParam(defaultValue = "0") int page) {
        return chat.discoverGroups(name(principal), search, page);
    }

    @PostMapping("/groups")
    public ConversationSummary createGroup(Principal principal, @RequestBody CreateGroup request) {
        return chat.createGroup(name(principal), request);
    }

    @GetMapping("/groups/{id}/candidates")
    public List<User> groupCandidates(Principal principal, @PathVariable UUID id,
                                      @RequestParam(defaultValue = "") String search) {
        return chat.groupCandidates(name(principal), id, search);
    }

    @PostMapping("/groups/{id}/join")
    public ConversationSummary joinGroup(Principal principal, @PathVariable UUID id) {
        return chat.joinGroup(name(principal), id);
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

    @GetMapping("/presence")
    public ResponseEntity<List<ContactPresence>> contactPresence(Principal principal) {
        var contacts = chat.directPeers(name(principal)).stream()
                .map(peer -> new ContactPresence(peer.conversationId(), peer.user(), socket.isOnline(peer.user().username())))
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(contacts);
    }

    @GetMapping("/conversations/{id}/presence/{userId}")
    public ResponseEntity<Boolean> presence(Principal principal, @PathVariable UUID id, @PathVariable UUID userId) {
        var participant = chat.conversation(name(principal), id).participants().stream()
                .filter(user -> user.id().equals(userId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(socket.isOnline(participant.username()));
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
            @RequestParam(required = false) UUID before, @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String search) {
        return chat.history(name(principal), id, before, limit, search);
    }

    @PostMapping("/conversations/{id}/messages")
    public TextMessage send(Principal principal, @PathVariable UUID id, @RequestBody SendMessage request) {
        return chat.send(name(principal), id, request);
    }

    @PostMapping("/conversations/{id}/attachments")
    public TextMessage attach(Principal principal, @PathVariable UUID id, @RequestBody SendAttachment request) {
        return chat.sendAttachment(name(principal), id, request);
    }

    @PostMapping("/conversations/{id}/attachments/{messageId}/signal")
    @ResponseStatus(NO_CONTENT)
    public void attachmentSignal(Principal principal, @PathVariable UUID id, @PathVariable UUID messageId,
                                 @RequestBody AttachmentSignal request) {
        var route = chat.attachmentRoute(name(principal), id, messageId, request);
        socket.relayToUser(route.recipient(), Map.of(
                "type", "attachment-signal", "conversationId", id, "messageId", messageId,
                "transferId", request.transferId(), "senderId", route.senderId(), "clientMessageId", route.clientMessageId(),
                "description", Map.of("type", request.type(), "sdp", request.sdp())));
    }

    @Value("${app.chat.audio.ice-servers:[]}")
    private String iceServers;

    @GetMapping("/attachments/ice")
    public tools.jackson.databind.JsonNode attachmentIce() {
        return objectMapper.readTree(iceServers);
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
