package com.social.base.control;

import com.social.base.boundry.repo.ChatUserRepository;
import com.social.base.boundry.repo.ConversationMemberRepository;
import com.social.base.boundry.repo.ConversationRepository;
import com.social.base.boundry.repo.MessageRepository;
import com.social.base.control.event.MessageChanged;
import com.social.base.control.event.ConversationMemberLeft;
import com.social.base.control.mapper.ChatMapper;
import com.social.base.entity.ChatUser;
import com.social.base.entity.Conversation;
import com.social.base.entity.ConversationMember;
import com.social.base.entity.Message;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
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

    private final ChatMapper mapper;
    private final ChatUserRepository users;
    private final ConversationRepository conversations;
    private final ConversationMemberRepository memberships;
    private final MessageRepository messages;
    private final ApplicationEventPublisher events;
    private final ChatAccounts accounts;

    public ChatService(ChatMapper mapper, ChatUserRepository users, ConversationRepository conversations,
                       ConversationMemberRepository memberships, MessageRepository messages,
                       ApplicationEventPublisher events, ChatAccounts accounts) {
        this.mapper = mapper;
        this.users = users;
        this.conversations = conversations;
        this.memberships = memberships;
        this.messages = messages;
        this.events = events;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public List<DirectPeer> directPeers(String principal) {
        return memberships.findPeers(accounts.account(principal).getId(), Conversation.Type.DIRECT).stream()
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
        return users.searchOtherUsers(caller.getId(), term, PageRequest.of(0, 20)).stream()
                .map(mapper::userView).toList();
    }

    @Transactional
    public ConversationSummary create(String principal, CreateConversation request) {
        ChatUser creator = accounts.account(principal);
        List<UUID> recipients = request.participantIds();
        if (request.type() == null || recipients == null || recipients.isEmpty()
                || recipients.size() >= MAX_MEMBERS || recipients.stream().anyMatch(Objects::isNull)
                || recipients.contains(creator.getId())
                || recipients.stream().distinct().count() != recipients.size()) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose 1 to 49 distinct other users.");
        }

        String title = null;
        if (request.type() == Conversation.Type.DIRECT) {
            if (recipients.size() != 1) {
                throw new ResponseStatusException(BAD_REQUEST, "A direct conversation needs one other user.");
            }
            UUID recipient = recipients.get(0);
            // Both participants lock the same profile before checking for a previously created direct chat.
            UUID lockId = creator.getId().compareTo(recipient) < 0 ? creator.getId() : recipient;
            users.findLockedById(lockId);
            var existing = memberships.findDirectConversation(creator.getId(), recipient);
            if (existing.isPresent()) {
                return summary(existing.get());
            }
        } else {
            title = clean(request.title(), 120, "Group name");
        }

        var conversation = new Conversation(request.type(), title, creator);
        conversations.save(conversation);
        var membership = new ConversationMember(conversation, creator, ConversationMember.Role.OWNER);
        memberships.save(membership);
        recipients.forEach(id -> {
            ChatUser participant = requireUser(id);
            accounts.requireSharedInterest(creator.getId(), id);
            memberships.save(new ConversationMember(conversation, participant, ConversationMember.Role.MEMBER));
        });
        return summary(membership);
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
        return memberships.existsByConversation_IdAndUser_IdAndLeftAtIsNull(
                conversationId, accounts.account(principal).getId());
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

    @Transactional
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
            if (!Objects.equals(previous.replyToId(), request.replyToId())
                    || (previous.editedAt() == null && previous.deletedAt() == null && !Objects.equals(previous.text(), text))) {
                throw new ResponseStatusException(CONFLICT, "Client message ID is already in use.");
            }
            return previous;
        }
        Message reply = request.replyToId() == null ? null : requireMessage(conversationId, request.replyToId());
        if (reply != null && reply.expired()) throw new ResponseStatusException(GONE, "The original message has expired.");
        var message = new Message(member.getConversation(), member.getUser(), request.clientMessageId(), text, reply);
        messages.save(message);
        events.publishEvent(new MessageChanged(message.getId()));
        return mapper.messageView(message);
    }

    @Transactional
    public TextMessage edit(String principal, UUID conversationId, UUID messageId, String text) {
        String validText = messageText(text);
        Message message = ownedMessage(principal, conversationId, messageId);
        if (message.getDeletedAt() != null) {
            throw new ResponseStatusException(CONFLICT, "This message was deleted.");
        }
        if (!message.getBody().equals(validText)) {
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

    @Transactional
    public ConversationSummary addMember(String principal, UUID conversationId, UUID userId) {
        ConversationMember manager = requireGroupManager(principal, conversationId);
        ChatUser user = requireUser(userId);
        ConversationMember existing = membership(conversationId, userId);
        if (existing != null && existing.getLeftAt() == null) {
            return summary(manager);
        }
        if (activeMembers(conversationId).size() >= MAX_MEMBERS) {
            throw new ResponseStatusException(CONFLICT, "This group has reached 50 members.");
        }
        accounts.requireSharedInterest(manager.getUser().getId(), userId);
        if (existing == null) {
            memberships.save(new ConversationMember(manager.getConversation(), user, ConversationMember.Role.MEMBER));
        } else {
            existing.rejoin();
        }
        return summary(manager);
    }

    @Transactional
    public void leaveGroup(String principal, UUID conversationId) {
        ConversationMember member = lockMember(principal, conversationId);
        requireGroup(member);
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
        if (message == null) {
            return null;
        }
        var recipients = activeMembers(message.getConversation().getId()).stream()
                .map(member -> member.getUser().getUsername()).toList();
        return new Delivery(recipients, mapper.messageView(message));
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
        if (member == null || member.getLeftAt() != null) {
            throw new ResponseStatusException(NOT_FOUND, "Conversation not found.");
        }
        return member;
    }

    private Message ownedMessage(String principal, UUID conversationId, UUID id) {
        ConversationMember member = lockMember(principal, conversationId);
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
                last == null ? null : mapper.messageView(last), unread);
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
