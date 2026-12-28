package com.social.base.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_conversation_member",
        uniqueConstraints = @UniqueConstraint(name = "chat_member_pair_uq", columnNames = {"conversation_id", "user_id"}),
        indexes = { @Index(name = "chat_member_user_idx", columnList = "user_id, left_at"),
                @Index(name = "chat_member_read_marker_idx", columnList = "last_read_message_id") })
public class ConversationMember {
    public enum Role { OWNER, ADMIN, MEMBER }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private ChatUser user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Role role;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    @Column(name = "left_at")
    private Instant leftAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "last_read_message_id", foreignKey = @ForeignKey(name = "chat_member_last_read_fk"))
    private Message lastReadMessage;

    @Column(nullable = false, columnDefinition = "integer default 0")
    private int scopeWarnings;

    private UUID lastScopeWarningAttempt;

    public int recordScopeWarning(UUID attempt) {
        if (!attempt.equals(lastScopeWarningAttempt)) {
            scopeWarnings++;
            lastScopeWarningAttempt = attempt;
        }
        return scopeWarnings;
    }

    public boolean exceededScopeWarnings(int limit) {
        return scopeWarnings > limit;
    }

    protected ConversationMember() {
    }

    public ConversationMember(Conversation conversation, ChatUser user, Role role) {
        this.conversation = conversation;
        this.user = user;
        this.role = role;
        this.joinedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Conversation getConversation() {
        return conversation;
    }

    public ChatUser getUser() {
        return user;
    }

    public Role getRole() {
        return role;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public Instant getLeftAt() {
        return leftAt;
    }

    public Message getLastReadMessage() {
        return lastReadMessage;
    }

    public void markRead(Message message) {
        lastReadMessage = message;
    }

    public void rejoin() {
        role = Role.MEMBER;
        leftAt = null;
        joinedAt = Instant.now();
    }

    public void promoteToOwner() {
        role = Role.OWNER;
    }

    public void leave() {
        if (leftAt == null) {
            leftAt = Instant.now();
        }
    }
}
