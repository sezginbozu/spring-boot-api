package com.social.base.control;

import com.social.base.boundry.repo.ChatUserRepository;
import com.social.base.boundry.repo.InterestRepository;
import com.social.base.boundry.repo.UserInterestRepository;
import com.social.base.entity.Interest;
import org.springframework.data.domain.PageRequest;
import com.social.base.boundry.repo.ChatConnectionRepository;
import com.social.base.entity.ChatConnection;
import com.social.base.entity.ChatConnection.Status;
import java.nio.charset.StandardCharsets;
import com.social.base.boundry.repo.ConversationMemberRepository;
import com.social.base.boundry.repo.ConversationRepository;
import com.social.base.boundry.repo.MessageRepository;
import com.social.base.control.event.MessageChanged;
import com.social.base.control.event.GroupMemberAdded;
import com.social.base.control.event.ConversationMemberLeft;
import com.social.base.control.mapper.ChatMapper;
import com.social.base.entity.ChatUser;
import com.social.base.entity.Conversation;
import com.social.base.entity.ConversationMember;
import com.social.base.entity.Message;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.social.base.control.ChatAccounts.clean;
import static com.social.base.entity.dto.ChatPayloads.*;
import static org.springframework.http.HttpStatus.*;

@Service
public class ChatService {
    private static final int MAX_MEMBERS = 50;
    private static final int MAX_SCOPE_WARNINGS = 5;
    private static final int REVIEW_CONTEXT_MESSAGES = 24;

    private final ChatMapper mapper;
    private final ChatUserRepository users;
    private final ConversationRepository conversations;
    private final ConversationMemberRepository memberships;
    private final MessageRepository messages;
    private final ApplicationEventPublisher events;
    private final ChatAccounts accounts;
    private final ChatConnectionRepository connections;
    private final ChatModeration moderation;
    private final InterestRepository interests;
    private final UserInterestRepository userInterests;

    public ChatService(ChatMapper mapper, ChatUserRepository users, ConversationRepository conversations,
                       ConversationMemberRepository memberships, MessageRepository messages,
                       ApplicationEventPublisher events, ChatAccounts accounts,
                       ChatConnectionRepository connections, ChatModeration moderation,
                       InterestRepository interests, UserInterestRepository userInterests) {
        this.mapper = mapper;
        this.users = users;
        this.conversations = conversations;
        this.memberships = memberships;
        this.messages = messages;
        this.events = events;
        this.accounts = accounts;
        this.connections = connections;
        this.moderation = moderation;
        this.interests = interests;
        this.userInterests = userInterests;
    }

    @Transactional(readOnly = true)
    public List<DirectPeer> directPeers(String principal) {
        return memberships.findPeers(accounts.account(principal).getId(), Conversation.Type.DIRECT).stream()
                .filter(member -> connections.findByConversationId(member.getConversation().getId())
                        .filter(ChatConnection::canChat).isPresent())
                .map(member -> new DirectPeer(member.getConversation().getId(), mapper.userView(member.getUser())))
                .toList();
    }

    @Transactional(readOnly = true)
    public User me(String principal) {
        return mapper.userView(accounts.account(principal));
    }

    @Transactional(readOnly = true)
    public List<User> findUsers(String principal, String search) {
        ChatUser caller = accounts.account(principal);
        String term = search.strip();
        if (term.length() < 2 || term.length() > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "Use 2 to 100 search characters.");
        }
        return accounts.discover(principal, term, 0, 20).matches().stream().map(Match::user).toList();
    }

    @Transactional(readOnly = true)
    public List<ConnectionView> connections(String principal) {
        UUID caller = accounts.account(principal).getId();
        return connections.findByRequesterOrRecipient(caller, caller).stream()
                .map(connection -> connectionView(connection, caller)).toList();
    }

    @Transactional
    public ConnectionView requestConnection(String principal, UUID recipient) {
        UUID caller = accounts.account(principal).getId();
        if (recipient == null || recipient.equals(caller)) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose another person.");
        }
        lockPair(caller, recipient);
        var existing = connections.findById(pair(caller, recipient)).orElse(null);
        if (existing != null) {
            if (existing.status == Status.BLOCKED || existing.status == Status.DECLINED) {
                throw new ResponseStatusException(CONFLICT, "This connection is unavailable.");
            }
            return connectionView(existing, caller);
        }
        requireUser(recipient);
        accounts.requireSharedInterest(caller, recipient);
        return connectionView(connections.save(new ChatConnection(pair(caller, recipient), caller, recipient)), caller);
    }

    @Transactional
    public ConnectionView decideConnection(String principal, String id, boolean accept) {
        ChatUser caller = accounts.account(principal);
        var connection = connections.findLockedByRecipientAndId(caller.getId(), id)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Request not found."));
        if (connection.status != Status.PENDING) return connectionView(connection, caller.getId());
        if (!accept) {
            connection.status = Status.DECLINED;
        } else {
            String topics = accounts.sharedTopics(connection.requester, caller.getId());
            if (topics.isEmpty()) throw new ResponseStatusException(CONFLICT, "You no longer share an interest.");
            ChatUser requester = requireUser(connection.requester);
            var conversation = conversations.save(new Conversation(Conversation.Type.DIRECT, null, requester));
            memberships.save(new ConversationMember(conversation, requester, ConversationMember.Role.OWNER));
            memberships.save(new ConversationMember(conversation, caller, ConversationMember.Role.MEMBER));
            connection.conversationId = conversation.getId();
            connection.topics = topics;
            connection.status = Status.ACCEPTED;
        }
        return connectionView(connection, caller.getId());
    }

    @Transactional
    public void endConnection(String principal, UUID conversationId, boolean block) {
        UUID caller = accounts.account(principal).getId();
        var connection = connections.findLockedByConversationId(conversationId)
                .filter(item -> caller.equals(item.requester) || caller.equals(item.recipient))
                .orElse(null);
        if (connection == null || !connection.canChat()) return;

        if (block) {
            connection.status = Status.BLOCKED;
        } else {
            connections.delete(connection);
            connections.flush();
        }
    }

    @Transactional(readOnly = true)
    public ConversationSummary create(String principal, CreateConversation request) {
        UUID caller = accounts.account(principal).getId();
        if (request.type() != Conversation.Type.DIRECT || request.participantIds() == null
                || request.participantIds().size() != 1 || request.participantIds().get(0) == null) {
            throw new ResponseStatusException(FORBIDDEN, "Only accepted one-to-one text chats are available.");
        }
        var connection = connections.findById(pair(caller, request.participantIds().get(0)))
                .filter(ChatConnection::canChat)
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "An accepted chat request is required."));
        return summary(requireMembership(connection.conversationId, caller));
    }

    @Transactional(readOnly = true)
    public GroupPage discoverGroups(String principal, String search, int page) {
        UUID caller = accounts.account(principal).getId();
        var ids = userInterests.findProfileInterests(caller).stream().map(Interest::getId).toList();
        if (ids.isEmpty()) return new GroupPage(List.of(), false);
        if (search.length() > 120 || page < 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid group search.");
        var result = conversations.discoverGroups(Conversation.Type.GROUP, search.strip(), ids, PageRequest.of(page, 24));
        return new GroupPage(result.stream().map(group -> new GroupView(group.getId(), group.getTitle(),
                        group.getInterests().stream().map(mapper::interestView).toList(),
                        memberships.existsByConversation_IdAndUser_IdAndLeftAtIsNull(group.getId(), caller))).toList(),
                result.hasNext());
    }

    @Transactional
    public ConversationSummary createGroup(String principal, CreateGroup request) {
        ChatUser creator = accounts.account(principal);
        var ids = request.interestIds();
        if (ids == null || ids.isEmpty() || ids.size() > 3 || ids.stream().anyMatch(Objects::isNull)
                || ids.stream().distinct().count() != ids.size()) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose one to three distinct group interests.");
        }
        var selected = interests.findAllById(ids);
        if (selected.size() != ids.size()) throw new ResponseStatusException(BAD_REQUEST, "An interest is unavailable.");
        var people = List.of(creator);
        if (request.sourceConversationId() != null) {
            var source = lockMember(principal, request.sourceConversationId()).getConversation();
            if (source.getType() != Conversation.Type.DIRECT) {
                throw new ResponseStatusException(BAD_REQUEST, "Choose a one-to-one conversation.");
            }
            if (connections.findLockedByConversationId(source.getId()).filter(ChatConnection::canChat).isEmpty()) {
                throw new ResponseStatusException(GONE, "The original chat has ended.");
            }
            people = activeMembers(source.getId()).stream().map(ConversationMember::getUser).toList();
        }
        for (var person : people.stream().sorted(java.util.Comparator.comparing(ChatUser::getId)).toList()) {
            requireGroupInterest(person.getId(), selected);
        }
        var group = new Conversation(Conversation.Type.GROUP, clean(request.title(), 120, "Group name"), creator);
        group.getInterests().addAll(selected);
        conversations.save(group);
        var owner = memberships.save(new ConversationMember(group, creator, ConversationMember.Role.OWNER));
        for (var person : people) {
            if (!person.getId().equals(creator.getId())) {
                memberships.save(new ConversationMember(group, person, ConversationMember.Role.MEMBER));
                events.publishEvent(new GroupMemberAdded(group.getId(), person.getId()));
            }
        }
        return summary(owner);
    }

    @Transactional
    public ConversationSummary joinGroup(String principal, UUID id) {
        ChatUser caller = accounts.account(principal);
        var group = conversations.findLockedById(id)
                .filter(item -> item.getType() == Conversation.Type.GROUP && !item.getInterests().isEmpty())
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Group not found."));
        var existing = membership(id, caller.getId());
        if (existing != null && existing.getLeftAt() == null) return summary(existing);
        if (activeMembers(id).isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Group not found.");
        return summary(enroll(group, caller, existing));
    }

    private void requireGroupInterest(UUID userId, java.util.Collection<Interest> selected) {
        users.findLockedById(userId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "User not found."));
        var mine = userInterests.findProfileInterests(userId).stream().map(Interest::getId).toList();
        if (selected.stream().noneMatch(interest -> mine.contains(interest.getId()))) {
            throw new ResponseStatusException(FORBIDDEN, "Every member must have at least one of the group's interests.");
        }
    }

    private ConversationMember enroll(Conversation group, ChatUser user, ConversationMember existing) {
        if (activeMembers(group.getId()).size() >= MAX_MEMBERS) {
            throw new ResponseStatusException(CONFLICT, "This group has reached 50 members.");
        }
        if (existing != null && existing.exceededScopeWarnings(MAX_SCOPE_WARNINGS)) {
            throw new ResponseStatusException(FORBIDDEN, "This member was removed for exceeding the group's scope warnings.");
        }
        requireGroupInterest(user.getId(), group.getInterests());
        if (existing == null) return memberships.save(new ConversationMember(group, user, ConversationMember.Role.MEMBER));
        existing.rejoin();
        return existing;
    }

    private ConnectionView connectionView(ChatConnection connection, UUID caller) {
        boolean incoming = caller.equals(connection.recipient);
        Status status = connection.status;
        return new ConnectionView(connection.id, mapper.userView(requireUser(incoming ? connection.requester : connection.recipient)),
                incoming, status.name(), status == Status.ACCEPTED ? connection.conversationId : null,
                status == Status.ACCEPTED ? connection.topics : null);
    }

    private static String pair(UUID first, UUID second) {
        return first.compareTo(second) < 0 ? first + ":" + second : second + ":" + first;
    }

    private void lockPair(UUID first, UUID second) {
        users.findLockedById(first.compareTo(second) < 0 ? first : second);
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> list(String principal, int offset, int limit) {
        ChatUser caller = accounts.account(principal);
        return memberships.findRecentConversations(caller.getId(), Math.max(0, offset), pageSize(limit)).stream()
                .map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public ConversationSummary conversation(String principal, UUID conversationId) {
        return summary(requireMembership(conversationId, accounts.account(principal).getId()));
    }

    @Transactional(readOnly = true)
    public boolean isActiveMember(String principal, UUID conversationId) {
        requireMembership(conversationId, accounts.account(principal).getId());
        return true;
    }

    @Transactional(readOnly = true)
    public List<String> callInvitees(String principal, UUID conversationId) {
        requireMembership(conversationId, accounts.account(principal).getId());
        return activeMembers(conversationId).stream().map(member -> member.getUser().getUsername())
                .filter(username -> !username.equals(principal)).limit(31).toList();
    }

    @Transactional(readOnly = true)
    public History history(String principal, UUID conversationId, UUID before, int limit) {
        return history(principal, conversationId, before, limit, null);
    }

    @Transactional(readOnly = true)
    public History history(String principal, UUID conversationId, UUID before, int limit, String search) {
        requireMembership(conversationId, accounts.account(principal).getId());
        int pageSize = pageSize(limit);
        Message cursor = before == null ? null : requireMessage(conversationId, before);
        var rows = search == null ? messages.findHistory(conversationId, cursor, pageSize + 1)
                : messages.searchHistory(conversationId, clean(search, 100, "Search text"), cursor, pageSize + 1);
        UUID next = rows.size() > pageSize ? rows.get(pageSize - 1).getId() : null;
        return new History(rows.stream().limit(pageSize).map(mapper::messageView).toList(), next);
    }

    @Transactional(noRollbackFor = OffTopicMessage.class)
    public TextMessage send(String principal, UUID conversationId, SendMessage request) {
        String text = messageText(request.text());
        if (request.clientMessageId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Provide a client message ID.");
        }
        ConversationMember member = lockMember(principal, conversationId);
        var prior = messages.findByConversation_IdAndSender_IdAndClientMessageId(
                conversationId, member.getUser().getId(), request.clientMessageId());
        if (prior.isPresent()) {
            if (prior.get().expired()) throw new ResponseStatusException(GONE, "This message has expired.");
            TextMessage previous = mapper.messageView(prior.get());
            if (previous.attachmentKind() != null || !Objects.equals(previous.replyToId(), request.replyToId())
                    || (previous.editedAt() == null && previous.deletedAt() == null && !Objects.equals(previous.text(), text))) {
                throw new ResponseStatusException(CONFLICT, "Client message ID is already in use.");
            }
            return previous;
        }
        Message reply = request.replyToId() == null ? null : requireMessage(conversationId, request.replyToId());
        if (reply != null && reply.expired()) throw new ResponseStatusException(GONE, "The original message has expired.");
        review(member, text, "send:" + request.clientMessageId(), reply, null);
        var message = new Message(member.getConversation(), member.getUser(), request.clientMessageId(), text, reply);
        messages.save(message);
        events.publishEvent(new MessageChanged(message.getId()));
        return mapper.messageView(message);
    }

    @Transactional
    public TextMessage sendAttachment(String principal, UUID conversationId, SendAttachment request) {
        if (request.clientMessageId() == null || !("IMAGE".equals(request.kind()) || "VIDEO".equals(request.kind()))) {
            throw new ResponseStatusException(BAD_REQUEST, "Provide a valid attachment ID and type.");
        }
        var member = lockMember(principal, conversationId);
        var prior = messages.findByConversation_IdAndSender_IdAndClientMessageId(
                conversationId, member.getUser().getId(), request.clientMessageId());
        if (prior.isPresent()) {
            var saved = prior.get();
            if (saved.expired() || saved.getDeletedAt() != null) throw new ResponseStatusException(GONE, "Attachment expired.");
            if (!request.kind().equals(saved.getAttachmentKind())) {
                throw new ResponseStatusException(CONFLICT, "Client message ID is already in use.");
            }
            return mapper.messageView(saved);
        }
        var message = messages.save(Message.attachment(member.getConversation(), member.getUser(),
                request.clientMessageId(), request.kind()));
        events.publishEvent(new MessageChanged(message.getId()));
        return mapper.messageView(message);
    }

    public record AttachmentRoute(String recipient, UUID senderId, UUID clientMessageId) {}

    @Transactional(readOnly = true)
    public AttachmentRoute attachmentRoute(String principal, UUID conversationId, UUID messageId, AttachmentSignal signal) {
        UUID caller = accounts.account(principal).getId();
        requireMembership(conversationId, caller);
        var message = requireMessage(conversationId, messageId);
        if (message.getAttachmentKind() == null || message.expired() || message.getDeletedAt() != null) {
            throw new ResponseStatusException(GONE, "This attachment is unavailable.");
        }
        UUID owner = message.getSender().getId();
        boolean valid = signal.transferId() != null && signal.recipientId() != null && signal.sdp() != null
                && signal.sdp().length() <= 32768 && signal.sdp().startsWith("v=0")
                && (("offer".equals(signal.type()) && !caller.equals(owner) && owner.equals(signal.recipientId()))
                    || ("answer".equals(signal.type()) && caller.equals(owner) && !owner.equals(signal.recipientId())));
        if (!valid) throw new ResponseStatusException(BAD_REQUEST, "Invalid attachment signal.");
        var recipient = requireMembership(conversationId, signal.recipientId()).getUser();
        return new AttachmentRoute(recipient.getUsername(), caller, message.getClientMessageId());
    }

    @Transactional(noRollbackFor = OffTopicMessage.class)
    public TextMessage edit(String principal, UUID conversationId, UUID messageId, String text) {
        String validText = messageText(text);
        ConversationMember member = lockMember(principal, conversationId);
        Message message = requireOwnedMessage(member, conversationId, messageId);
        if (message.getDeletedAt() != null) {
            throw new ResponseStatusException(CONFLICT, "This message was deleted.");
        }
        if (message.getAttachmentKind() != null) throw new ResponseStatusException(CONFLICT, "Attachments cannot be edited.");
        if (!message.getBody().equals(validText)) {
            review(member, validText, "edit:" + messageId + ":" + validText, message.getReplyTo(), messageId);
            message.edit(validText);
            events.publishEvent(new MessageChanged(messageId));
        }
        return mapper.messageView(message);
    }

    @Transactional
    public TextMessage delete(String principal, UUID conversationId, UUID messageId) {
        Message message = ownedMessage(principal, conversationId, messageId);
        if (message.getDeletedAt() == null) {
            message.delete();
            events.publishEvent(new MessageChanged(messageId));
        }
        return mapper.messageView(message);
    }

    @Transactional
    public void markRead(String principal, UUID conversationId, UUID messageId) {
        if (messageId == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Provide a message ID.");
        }
        ConversationMember member = lockMember(principal, conversationId);
        Message message = requireMessage(conversationId, messageId);
        Message lastRead = member.getLastReadMessage();
        if (lastRead == null || isLater(message, lastRead)) {
            member.markRead(message);
        }
    }

    @Transactional
    public ConversationSummary renameGroup(String principal, UUID conversationId, String title) {
        ConversationMember manager = requireGroupManager(principal, conversationId);
        manager.getConversation().rename(clean(title, 120, "Group name"));
        return summary(manager);
    }

    @Transactional(readOnly = true)
    public List<User> groupCandidates(String principal, UUID conversationId, String search) {
        var manager = requireMembership(conversationId, accounts.account(principal).getId());
        requireGroup(manager);
        if (manager.getRole() == ConversationMember.Role.MEMBER) {
            throw new ResponseStatusException(FORBIDDEN, "Only a group owner or admin can do that.");
        }
        if (search.length() > 100) throw new ResponseStatusException(BAD_REQUEST, "Use up to 100 search characters.");
        var ids = manager.getConversation().getInterests().stream().map(Interest::getId).toList();
        return users.searchGroupCandidates(conversationId, search.strip(), ids, PageRequest.of(0, 20))
                .stream().map(mapper::userView).toList();
    }

    @Transactional
    public ConversationSummary addMember(String principal, UUID conversationId, UUID userId) {
        ConversationMember manager = requireGroupManager(principal, conversationId);
        ChatUser user = requireUser(userId);
        ConversationMember existing = membership(conversationId, userId);
        if (existing != null && existing.getLeftAt() == null) {
            return summary(manager);
        }
        enroll(manager.getConversation(), user, existing);
        events.publishEvent(new GroupMemberAdded(conversationId, userId));
        return summary(manager);
    }

    @Transactional
    public void leaveGroup(String principal, UUID conversationId) {
        ConversationMember member = lockMember(principal, conversationId);
        requireGroup(member);
        leaveGroupMember(member);
    }

    private void leaveGroupMember(ConversationMember member) {
        UUID conversationId = member.getConversation().getId();
        member.leave();
        events.publishEvent(new ConversationMemberLeft(conversationId, member.getUser().getUsername()));
        if (member.getRole() == ConversationMember.Role.OWNER) {
            activeMembers(conversationId).stream().findFirst().ifPresent(ConversationMember::promoteToOwner);
        }
    }

    @Transactional
    public ConversationSummary removeMember(String principal, UUID conversationId, UUID userId) {
        ConversationMember manager = requireGroupManager(principal, conversationId);
        ConversationMember target = requireMembership(conversationId, userId);
        if (target.getUser().getId().equals(manager.getUser().getId())
                || target.getRole() == ConversationMember.Role.OWNER
                || (target.getRole() == ConversationMember.Role.ADMIN
                    && manager.getRole() != ConversationMember.Role.OWNER)) {
            throw new ResponseStatusException(FORBIDDEN, "This member cannot be removed.");
        }
        target.leave();
        events.publishEvent(new ConversationMemberLeft(conversationId, target.getUser().getUsername()));
        return summary(manager);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public Delivery delivery(UUID messageId) {
        Message message = messages.findById(messageId).orElse(null);
        if (message == null || !conversationAvailable(message.getConversation())) {
            return null;
        }
        var recipients = activeMembers(message.getConversation().getId()).stream()
                .map(member -> member.getUser().getUsername()).toList();
        return new Delivery(recipients, mapper.messageView(message));
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public String groupNotificationRecipient(GroupMemberAdded event) {
        var member = membership(event.conversationId(), event.userId());
        if (member == null || member.getLeftAt() != null
                || member.getConversation().getType() != Conversation.Type.GROUP) return null;
        return member.getUser().getUsername();
    }

    private void review(ConversationMember member, String text, String attempt, Message reply, UUID editedId) {
        Conversation conversation = member.getConversation();
        UUID conversationId = conversation.getId();
        boolean group = conversation.getType() == Conversation.Type.GROUP;
        var connection = group ? null : connections.findLockedByConversationId(conversationId)
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "An accepted chat request is required."));
        if (connection != null && !connection.canChat()) throw new ResponseStatusException(GONE, "This connection has ended.");
        var recent = new java.util.ArrayList<>(messages.findHistory(conversationId, null, REVIEW_CONTEXT_MESSAGES).stream()
                .filter(message -> !message.expired() && message.getBody() != null && !message.getId().equals(editedId))
                .map(message -> contextText(message, member.getUser().getId()))
                .toList());
        java.util.Collections.reverse(recent);
        if (reply != null && !reply.expired() && reply.getBody() != null) {
            recent.add("Explicit reply target — " + contextText(reply, member.getUser().getId()));
        }
        String topics = group ? conversation.getInterests().stream().map(Interest::getName)
                .collect(java.util.stream.Collectors.joining(", ")) : connection.topics;
        var verdict = moderation.classify(topics, recent, text);
        if (connection != null && !connection.canChat()) throw new ResponseStatusException(GONE, "This connection has ended.");
        switch (verdict) {
            case CONTACT_DETAILS -> throw new ResponseStatusException(UNPROCESSABLE_ENTITY,
                    "Keep contact details and social handles out of chat.");
            case PROHIBITED -> throw new ResponseStatusException(UNPROCESSABLE_ENTITY,
                    "Messages with abuse, profanity, vulgar slang, or sexual content cannot be sent.");
            case UNINTERPRETABLE -> throw new ResponseStatusException(UNPROCESSABLE_ENTITY,
                    "Could not understand this message in context. Try rephrasing it.");
            case OFF_TOPIC -> {
                UUID attemptKey = UUID.nameUUIDFromBytes(attempt.getBytes(StandardCharsets.UTF_8));
                int warnings = member.recordScopeWarning(attemptKey);
                if (warnings > MAX_SCOPE_WARNINGS) {
                    if (group) {
                        leaveGroupMember(member);
                    } else {
                        connection.status = Status.BLOCKED;
                    }
                    throw new OffTopicMessage("You were removed from this chat after exceeding five scope warnings.", true);
                }
                throw new OffTopicMessage("Scope warning " + warnings + " of " + MAX_SCOPE_WARNINGS
                        + ". Keep the conversation focused on its shared interests.", false);
            }
            case ALLOW, ALLOW_NEUTRAL -> { }
        }
    }

    private static String contextText(Message message, UUID candidateSender) {
        String body = message.getBody();
        String speaker = message.getSender().getId().equals(candidateSender) ? "Sender" : "Other participant";
        return speaker + ": " + body.substring(0, Math.min(500, body.length()));
    }

    private static final class OffTopicMessage extends ResponseStatusException {
        private OffTopicMessage(String reason, boolean removed) {
            super(removed ? GONE : UNPROCESSABLE_ENTITY, reason);
            if (removed) getBody().setProperty("removedFromChat", true);
        }
    }

    private ChatUser requireUser(UUID userId) {
        ChatUser user = userId == null ? null : users.findById(userId).orElse(null);
        if (user == null) {
            throw new ResponseStatusException(NOT_FOUND, "User not found.");
        }
        return user;
    }

    private ConversationMember lockMember(String principal, UUID conversationId) {
        UUID userId = accounts.account(principal).getId();
        if (!memberships.existsByConversation_IdAndUser_IdAndLeftAtIsNull(conversationId, userId)) {
            throw new ResponseStatusException(NOT_FOUND, "Conversation not found.");
        }
        // Serialize conversation writes, then load the membership after waiting for the lock.
        conversations.findLockedById(conversationId);
        return requireMembership(conversationId, userId);
    }

    private ConversationMember requireGroupManager(String principal, UUID conversationId) {
        ConversationMember member = lockMember(principal, conversationId);
        requireGroup(member);
        if (member.getRole() == ConversationMember.Role.MEMBER) {
            throw new ResponseStatusException(FORBIDDEN, "Only a group owner or admin can do that.");
        }
        return member;
    }

    private static void requireGroup(ConversationMember member) {
        if (member.getConversation().getType() != Conversation.Type.GROUP) {
            throw new ResponseStatusException(BAD_REQUEST, "This operation is only available for group conversations.");
        }
    }

    private ConversationMember membership(UUID conversation, UUID user) {
        return memberships.findByConversation_IdAndUser_Id(conversation, user).orElse(null);
    }

    private ConversationMember requireMembership(UUID conversation, UUID user) {
        ConversationMember member = membership(conversation, user);
        if (member == null || member.getLeftAt() != null
                || !conversationAvailable(member.getConversation())) {
            throw new ResponseStatusException(NOT_FOUND, "Conversation not found.");
        }
        return member;
    }

    private boolean conversationAvailable(Conversation conversation) {
        return conversation.getType() == Conversation.Type.GROUP ? !conversation.getInterests().isEmpty()
                : connections.findByConversationId(conversation.getId()).filter(ChatConnection::canChat).isPresent();
    }

    private Message ownedMessage(String principal, UUID conversationId, UUID id) {
        return requireOwnedMessage(lockMember(principal, conversationId), conversationId, id);
    }

    private Message requireOwnedMessage(ConversationMember member, UUID conversationId, UUID id) {
        Message message = requireMessage(conversationId, id);
        if (message.expired()) throw new ResponseStatusException(GONE, "This message has expired.");
        if (!message.getSender().getId().equals(member.getUser().getId())) {
            throw new ResponseStatusException(FORBIDDEN, "You can only change your own messages.");
        }
        return message;
    }

    private Message requireMessage(UUID conversation, UUID id) {
        Message message = messages.findById(id).orElse(null);
        if (message == null || !message.getConversation().getId().equals(conversation)) {
            throw new ResponseStatusException(NOT_FOUND, "Message not found in this conversation.");
        }
        return message;
    }

    private List<ConversationMember> activeMembers(UUID conversation) {
        return memberships.findActiveMembers(conversation);
    }

    private ConversationSummary summary(ConversationMember member) {
        Conversation conversation = member.getConversation();
        UUID id = conversation.getId();
        var people = activeMembers(id);
        Message last = messages.findFirstByConversation_IdAndSentAtAfterOrderBySentAtDescIdDesc(id, Message.retentionCutoff()).orElse(null);
        boolean unread = messages.hasUnread(id, member.getUser().getId(), member.getLastReadMessage());
        return new ConversationSummary(id, conversation.getType(), conversation.getTitle(),
                people.stream().map(ConversationMember::getUser).map(mapper::userView).toList(), member.getRole(),
                people.stream().filter(person -> person.getRole() != ConversationMember.Role.MEMBER)
                        .map(ConversationMember::getUser).map(ChatUser::getId).toList(),
                last == null ? null : mapper.messageView(last), unread,
                conversation.getInterests().stream().map(mapper::interestView).toList());
    }

    private static boolean isLater(Message next, Message current) {
        int time = next.getSentAt().compareTo(current.getSentAt());
        return time > 0 || (time == 0 && next.getId().toString().compareTo(current.getId().toString()) > 0);
    }

    private static int pageSize(int limit) {
        return Math.max(1, Math.min(100, limit));
    }

    private static String messageText(String text) {
        clean(text, 4096, "Message");
        return text;
    }
}
