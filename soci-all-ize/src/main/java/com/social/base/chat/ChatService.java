package com.social.base.chat;

import com.social.base.entity.ChatUser;
import com.social.base.entity.Conversation;
import com.social.base.entity.ConversationMember;
import com.social.base.entity.Message;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.social.base.chat.ChatPayloads.*;
import static org.springframework.http.HttpStatus.*;

@Service
public class ChatService {
    private final EntityManager database;
    private final ApplicationEventPublisher events;

    public ChatService(EntityManager database, ApplicationEventPublisher events) {
        this.database = database;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public User me(String principal) {
        return userView(account(principal));
    }

    @Transactional(readOnly = true)
    public List<User> findUsers(String principal, String search) {
        ChatUser caller = account(principal);
        String term = search.strip();
        if (term.length() < 2 || term.length() > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "Use 2 to 100 search characters");
        }
        return database.createQuery("""
                select u from ChatUser u where u.id <> :me
                and (locate(lower(:term), lower(u.username)) > 0
                or locate(lower(:term), lower(u.displayName)) > 0)
                order by u.displayName, u.id
                """, ChatUser.class).setParameter("me", caller.getId())
                .setParameter("term", term).setMaxResults(20).getResultList().stream()
                .map(ChatService::userView).toList();
    }

    @Transactional
    public ConversationSummary create(String principal, CreateConversation request) {
        ChatUser creator = account(principal);
        if (request == null || request.type() == null || request.participantIds() == null
                || request.participantIds().isEmpty() || request.participantIds().size() > 49
                || request.participantIds().stream().anyMatch(Objects::isNull)) {
            throw new ResponseStatusException(BAD_REQUEST, "Specify a type and 1 to 49 other users");
        }
        var members = new HashSet<>(request.participantIds());
        if (members.size() != request.participantIds().size() || !members.add(creator.getId())) {
            throw new ResponseStatusException(BAD_REQUEST, "Participants must be distinct other users");
        }

        String title = request.title() == null ? null : request.title().strip();
        if (request.type() == Conversation.Type.DIRECT) {
            if (members.size() != 2) {
                throw new ResponseStatusException(BAD_REQUEST, "A direct conversation needs two users");
            }
            // Both callers lock the same user row, serializing creation for this pair.
            database.find(ChatUser.class, members.stream().min(UUID::compareTo).orElseThrow(), LockModeType.PESSIMISTIC_WRITE);
            UUID recipient = request.participantIds().get(0);
            var existing = database.createQuery("""
                    select c from Conversation c where c.type = :type
                    and exists (select m.id from ConversationMember m where m.conversation = c and m.user.id = :me and m.leftAt is null)
                    and exists (select m.id from ConversationMember m where m.conversation = c and m.user.id = :recipient and m.leftAt is null)
                    order by c.createdAt, c.id
                    """, Conversation.class).setParameter("type", Conversation.Type.DIRECT)
                    .setParameter("me", creator.getId()).setParameter("recipient", recipient)
                    .setMaxResults(1).getResultList();
            if (!existing.isEmpty()) {
                return summary(existing.get(0));
            }
            title = null;
        } else if (title == null || title.isBlank() || title.length() > 120) {
            throw new ResponseStatusException(BAD_REQUEST, "Group title must contain 1 to 120 characters");
        }

        var conversation = new Conversation(request.type(), title, creator);
        database.persist(conversation);
        for (UUID memberId : members) {
            ChatUser member = database.find(ChatUser.class, memberId);
            if (member == null) {
                throw new ResponseStatusException(NOT_FOUND, "Participant not found");
            }
            var role = memberId.equals(creator.getId())
                    ? ConversationMember.Role.OWNER : ConversationMember.Role.MEMBER;
            database.persist(new ConversationMember(conversation, member, role));
        }
        return summary(conversation);
    }

    @Transactional(readOnly = true)
    public List<ConversationSummary> list(String principal, int offset, int limit) {
        ChatUser caller = account(principal);
        return database.createQuery("""
                select m.conversation from ConversationMember m where m.user.id = :me and m.leftAt is null
                order by m.conversation.createdAt desc, m.conversation.id desc
                """, Conversation.class).setParameter("me", caller.getId())
                .setFirstResult(Math.max(0, offset)).setMaxResults(pageSize(limit)).getResultList().stream()
                .map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public History history(String principal, UUID conversationId, UUID before, int limit) {
        requireMembership(conversationId, account(principal).getId());
        int pageSize = pageSize(limit);
        String query = "select m from Message m where m.conversation.id = :conversation";
        Message cursor = before == null ? null : requireMessage(conversationId, before);
        if (cursor != null) {
            query += " and (m.sentAt < :sentAt or (m.sentAt = :sentAt and m.id < :before))";
        }
        var typed = database.createQuery(query + " order by m.sentAt desc, m.id desc", Message.class)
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
        if (request == null || request.clientMessageId() == null || request.text() == null
                || request.text().isBlank() || request.text().length() > 4096
                || request.text().indexOf(0) >= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Provide a client message ID and 1 to 4096 text characters");
        }
        ChatUser sender = account(principal);
        requireMembership(conversationId, sender.getId());
        Conversation conversation = database.find(Conversation.class, conversationId, LockModeType.PESSIMISTIC_WRITE);
        requireMembership(conversationId, sender.getId());
        var prior = database.createQuery("""
                select m from Message m where m.conversation.id = :conversation
                and m.sender.id = :sender and m.clientMessageId = :client
                """, Message.class).setParameter("conversation", conversationId)
                .setParameter("sender", sender.getId()).setParameter("client", request.clientMessageId())
                .setMaxResults(1).getResultList();
        if (!prior.isEmpty()) {
            TextMessage previous = messageView(prior.get(0));
            if (previous.deletedAt() == null && (!Objects.equals(previous.text(), request.text())
                    || !Objects.equals(previous.replyToId(), request.replyToId()))) {
                throw new ResponseStatusException(CONFLICT, "Client message ID is already in use");
            }
            return previous;
        }
        Message reply = request.replyToId() == null ? null : requireMessage(conversationId, request.replyToId());
        var message = new Message(conversation, sender, request.clientMessageId(), request.text(), reply);
        database.persist(message);
        events.publishEvent(new MessageCreated(message.getId()));
        return messageView(message);
    }

    @Transactional(readOnly = true, propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public ChatPayloads.Delivery delivery(UUID messageId) {
        Message message = database.find(Message.class, messageId);
        if (message == null) {
            return null;
        }
        var recipients = activeUsers(message.getConversation().getId()).stream()
                .map(ChatUser::getUsername).toList();
        return new ChatPayloads.Delivery(recipients, messageView(message));
    }

    private ChatUser account(String principal) {
        return database.createQuery("select u from ChatUser u where u.username = :principal", ChatUser.class)
                .setParameter("principal", principal).setMaxResults(2).getResultList().stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "No chat profile for this account"));
    }

    private void requireMembership(UUID conversation, UUID user) {
        if (database.createQuery("""
                select m.id from ConversationMember m where m.conversation.id = :conversation
                and m.user.id = :user and m.leftAt is null
                """, UUID.class).setParameter("conversation", conversation).setParameter("user", user)
                .setMaxResults(1).getResultList().isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Conversation not found");
        }
    }

    private Message requireMessage(UUID conversation, UUID id) {
        Message message = database.find(Message.class, id);
        if (message == null || !message.getConversation().getId().equals(conversation)) {
            throw new ResponseStatusException(NOT_FOUND, "Message not found in this conversation");
        }
        return message;
    }

    private List<ChatUser> activeUsers(UUID conversation) {
        return database.createQuery("""
                select m.user from ConversationMember m where m.conversation.id = :id
                and m.leftAt is null order by m.user.displayName, m.user.id
                """, ChatUser.class).setParameter("id", conversation).getResultList();
    }

    private ConversationSummary summary(Conversation conversation) {
        return new ConversationSummary(conversation.getId(), conversation.getType(), conversation.getTitle(),
                activeUsers(conversation.getId()).stream().map(ChatService::userView).toList());
    }

    private static int pageSize(int limit) {
        return Math.max(1, Math.min(100, limit));
    }

    private static User userView(ChatUser user) {
        return new User(user.getId(), user.getUsername(), user.getDisplayName(), user.getAvatarUrl());
    }

    private static TextMessage messageView(Message message) {
        return new TextMessage(message.getId(), message.getConversation().getId(), message.getSender().getId(),
                message.getClientMessageId(), message.getDeletedAt() == null ? message.getBody() : null,
                message.getReplyTo() == null ? null : message.getReplyTo().getId(),
                message.getSentAt(), message.getDeletedAt());
    }
}
