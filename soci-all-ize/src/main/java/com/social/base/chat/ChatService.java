package com.social.base.chat;

import com.social.base.entity.ChatUser;
import com.social.base.entity.Conversation;
import com.social.base.entity.ConversationMember;
import com.social.base.entity.Message;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.social.base.chat.ChatAccounts.clean;
import static com.social.base.chat.ChatAccounts.userView;
import static com.social.base.chat.ChatPayloads.*;
import static org.springframework.http.HttpStatus.*;

@Service
public class ChatService {
    private static final int MAX_MEMBERS = 50;
    private static final String HISTORY_ORDER = " order by m.sentAt desc, m.id desc";

    private final EntityManager database;
    private final ApplicationEventPublisher events;
    private final ChatAccounts accounts;

    public ChatService(EntityManager database, ApplicationEventPublisher events, ChatAccounts accounts) {
        this.database = database;
        this.events = events;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public User me(String principal) {
        return userView(accounts.account(principal));
    }

    @Transactional(readOnly = true)
    public List<User> findUsers(String principal, String search) {
        ChatUser caller = accounts.account(principal);
        String term = search.strip();
        if (term.length() < 2 || term.length() > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "Use 2 to 100 search characters.");
        }
        return database.createQuery("""
                select u from ChatUser u where u.id <> :me
                and (locate(lower(:term), lower(u.username)) > 0
                or locate(lower(:term), lower(u.displayName)) > 0)
                order by u.displayName, u.id
                """, ChatUser.class).setParameter("me", caller.getId())
                .setParameter("term", term).setMaxResults(20).getResultList().stream()
                .map(ChatAccounts::userView).toList();
    }

    @Transactional
    public ConversationSummary create(String principal, CreateConversation request) {
        ChatUser creator = accounts.account(principal);
        List<UUID> recipients = request.participantIds();
        if (request.type() == null || recipients == null || recipients.isEmpty()
                || recipients.size() >= MAX_MEMBERS || recipients.stream().anyMatch(Objects::isNull)
                || recipients.contains(creator.getId()) || new HashSet<>(recipients).size() != recipients.size()) {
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
            database.find(ChatUser.class, lockId, LockModeType.PESSIMISTIC_WRITE);
            var existing = database.createQuery("""
                    select m from ConversationMember m where m.conversation.type = :type
                    and m.user.id = :me and m.leftAt is null and exists (
                        select other.id from ConversationMember other where other.conversation = m.conversation
                        and other.user.id = :recipient and other.leftAt is null)
                    order by m.joinedAt, m.id
                    """, ConversationMember.class).setParameter("type", Conversation.Type.DIRECT)
                    .setParameter("me", creator.getId()).setParameter("recipient", recipient)
                    .setMaxResults(1).getResultList();
            if (!existing.isEmpty()) {
                return summary(existing.get(0));
            }
        } else {
            title = clean(request.title(), 120, "Group name");
        }

        var conversation = new Conversation(request.type(), title, creator);
        database.persist(conversation);
        var membership = new ConversationMember(conversation, creator, ConversationMember.Role.OWNER);
        database.persist(membership);
        for (UUID id : recipients) {
            ChatUser participant = requireUser(id);
            accounts.requireSharedInterest(creator.getId(), id);
            database.persist(new ConversationMember(conversation, participant, ConversationMember.Role.MEMBER));
        }
        return summary(membership);
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> list(String principal, int offset, int limit) {
        ChatUser caller = accounts.account(principal);
        return database.createQuery("""
                select m from ConversationMember m join fetch m.conversation c
                where m.user.id = :me and m.leftAt is null
                order by coalesce((select max(msg.sentAt) from Message msg where msg.conversation = c), c.createdAt) desc,
                         c.id desc
                """, ConversationMember.class).setParameter("me", caller.getId())
                .setFirstResult(Math.max(0, offset)).setMaxResults(pageSize(limit)).getResultList().stream()
                .map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public ConversationSummary conversation(String principal, UUID conversationId) {
        return summary(requireMembership(conversationId, accounts.account(principal).getId()));
    }

    @Transactional(readOnly = true)
    public History history(String principal, UUID conversationId, UUID before, int limit) {
        requireMembership(conversationId, accounts.account(principal).getId());
        int pageSize = pageSize(limit);
        String query = "select m from Message m where m.conversation.id = :conversation";
        Message cursor = before == null ? null : requireMessage(conversationId, before);
        if (cursor != null) {
            query += " and (m.sentAt < :sentAt or (m.sentAt = :sentAt and m.id < :before))";
        }
        var typed = database.createQuery(query + HISTORY_ORDER, Message.class)
                .setParameter("conversation", conversationId).setMaxResults(pageSize + 1);
        if (cursor != null) {
            typed.setParameter("sentAt", cursor.getSentAt()).setParameter("before", cursor.getId());
        }
        var rows = typed.getResultList();
        UUID next = rows.size() > pageSize ? rows.get(pageSize - 1).getId() : null;
        return new History(rows.stream().limit(pageSize).map(ChatService::messageView).toList(), next);
    }

    @Transactional
    public TextMessage send(String principal, UUID conversationId, SendMessage request) {
        String text = messageText(request.text());
        if (request.clientMessageId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Provide a client message ID.");
        }
        ConversationMember member = lockMember(principal, conversationId);
        var prior = database.createQuery("""
                select m from Message m where m.conversation.id = :conversation
                and m.sender.id = :sender and m.clientMessageId = :client
                """, Message.class).setParameter("conversation", conversationId)
                .setParameter("sender", member.getUser().getId()).setParameter("client", request.clientMessageId())
                .setMaxResults(1).getResultList();
        if (!prior.isEmpty()) {
            TextMessage previous = messageView(prior.get(0));
            if (!Objects.equals(previous.replyToId(), request.replyToId())
                    || (previous.editedAt() == null && previous.deletedAt() == null && !Objects.equals(previous.text(), text))) {
                throw new ResponseStatusException(CONFLICT, "Client message ID is already in use.");
            }
            return previous;
        }
        Message reply = request.replyToId() == null ? null : requireMessage(conversationId, request.replyToId());
        var message = new Message(member.getConversation(), member.getUser(), request.clientMessageId(), text, reply);
        database.persist(message);
        events.publishEvent(new MessageChanged(message.getId()));
        return messageView(message);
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
        return messageView(message);
    }

    @Transactional
    public TextMessage delete(String principal, UUID conversationId, UUID messageId) {
        Message message = ownedMessage(principal, conversationId, messageId);
        if (message.getDeletedAt() == null) {
            message.delete();
            events.publishEvent(new MessageChanged(messageId));
        }
        return messageView(message);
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
            database.persist(new ConversationMember(manager.getConversation(), user, ConversationMember.Role.MEMBER));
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
        return summary(manager);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public Delivery delivery(UUID messageId) {
        Message message = database.find(Message.class, messageId);
        if (message == null) {
            return null;
        }
        var recipients = activeMembers(message.getConversation().getId()).stream()
                .map(member -> member.getUser().getUsername()).toList();
        return new Delivery(recipients, messageView(message));
    }

    private ChatUser requireUser(UUID userId) {
        ChatUser user = userId == null ? null : database.find(ChatUser.class, userId);
        if (user == null) {
            throw new ResponseStatusException(NOT_FOUND, "User not found.");
        }
        return user;
    }

    private ConversationMember lockMember(String principal, UUID conversationId) {
        UUID userId = accounts.account(principal).getId();
        requireMembership(conversationId, userId);
        database.find(Conversation.class, conversationId, LockModeType.PESSIMISTIC_WRITE);
        // Lock the common conversation row for writes, then refresh membership in case it changed while waiting.
        ConversationMember member = requireMembership(conversationId, userId);
        database.refresh(member);
        if (member.getLeftAt() != null) {
            throw new ResponseStatusException(NOT_FOUND, "Conversation not found.");
        }
        return member;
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
        return database.createQuery("""
                select m from ConversationMember m where m.conversation.id = :conversation and m.user.id = :user
                """, ConversationMember.class).setParameter("conversation", conversation).setParameter("user", user)
                .setMaxResults(1).getResultList().stream().findFirst().orElse(null);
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
        if (!message.getSender().getId().equals(member.getUser().getId())) {
            throw new ResponseStatusException(FORBIDDEN, "You can only change your own messages.");
        }
        return message;
    }

    private Message requireMessage(UUID conversation, UUID id) {
        Message message = database.find(Message.class, id);
        if (message == null || !message.getConversation().getId().equals(conversation)) {
            throw new ResponseStatusException(NOT_FOUND, "Message not found in this conversation.");
        }
        return message;
    }

    private List<ConversationMember> activeMembers(UUID conversation) {
        return database.createQuery("""
                select m from ConversationMember m join fetch m.user where m.conversation.id = :id
                and m.leftAt is null order by m.joinedAt, m.id
                """, ConversationMember.class).setParameter("id", conversation).getResultList();
    }

    private ConversationSummary summary(ConversationMember member) {
        Conversation conversation = member.getConversation();
        UUID id = conversation.getId();
        var people = activeMembers(id);
        var latest = database.createQuery("select m from Message m where m.conversation.id = :id" + HISTORY_ORDER,
                        Message.class).setParameter("id", id).setMaxResults(1).getResultList();
        var last = latest.isEmpty() ? null : latest.get(0);
        var cursor = member.getLastReadMessage();

        String query = """
                select m.id from Message m where m.conversation.id = :id
                and m.sender.id <> :me and m.deletedAt is null
                """;
        if (cursor != null) {
            query += " and (m.sentAt > :readAt or (m.sentAt = :readAt and m.id > :readId))";
        }
        var unread = database.createQuery(query, UUID.class).setParameter("id", id)
                .setParameter("me", member.getUser().getId()).setMaxResults(1);
        if (cursor != null) {
            unread.setParameter("readAt", cursor.getSentAt()).setParameter("readId", cursor.getId());
        }
        return new ConversationSummary(id, conversation.getType(), conversation.getTitle(),
                people.stream().map(person -> userView(person.getUser())).toList(), member.getRole(),
                people.stream().filter(person -> person.getRole() != ConversationMember.Role.MEMBER)
                        .map(person -> person.getUser().getId()).toList(),
                last == null ? null : messageView(last), !unread.getResultList().isEmpty());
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

    private static TextMessage messageView(Message message) {
        return new TextMessage(message.getId(), message.getConversation().getId(), message.getSender().getId(),
                message.getClientMessageId(), message.getDeletedAt() == null ? message.getBody() : null,
                message.getReplyTo() == null ? null : message.getReplyTo().getId(),
                message.getSentAt(), message.getEditedAt(), message.getDeletedAt());
    }
}
