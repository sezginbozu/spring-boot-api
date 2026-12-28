package com.social.base.entity;

import jakarta.persistence.*;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "chat_message",
        uniqueConstraints = @UniqueConstraint(name = "chat_message_client_uq",
                columnNames = {"conversation_id", "sender_id", "client_message_id"}),
        indexes = { @Index(name = "chat_message_history_idx", columnList = "conversation_id, sent_at, id"),
                @Index(name = "chat_message_retention_idx", columnList = "sent_at, id"),
                @Index(name = "chat_message_reply_idx", columnList = "reply_to_id") })
public class Message {
    public enum Kind { TEXT }

    public static Instant retentionCutoff() { return Instant.now().minus(Duration.ofDays(7)); }

    public boolean expired() { return !sentAt.isAfter(retentionCutoff()); }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private ChatUser sender;

    @Column(name = "client_message_id", nullable = false, updatable = false)
    private UUID clientMessageId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Kind kind;

    @Column(columnDefinition = "text")
    private String body;

    @Column(name = "attachment_kind", length = 5)
    private String attachmentKind;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reply_to_id")
    private Message replyTo;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    @Column(name = "edited_at")
    private Instant editedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected Message() {
    }

    public Message(Conversation conversation, ChatUser sender, UUID clientMessageId, String body, Message replyTo) {
        this.conversation = conversation;
        this.sender = sender;
        this.clientMessageId = clientMessageId;
        this.kind = Kind.TEXT;
        this.body = body;
        this.replyTo = replyTo;
        this.sentAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public static Message attachment(Conversation conversation, ChatUser sender, UUID clientMessageId, String kind) {
        var message = new Message(conversation, sender, clientMessageId, null, null);
        message.attachmentKind = kind;
        return message;
    }

    public String getAttachmentKind() {
        return attachmentKind;
    }

    public UUID getId() {
        return id;
    }

    public Conversation getConversation() {
        return conversation;
    }

    public ChatUser getSender() {
        return sender;
    }

    public UUID getClientMessageId() {
        return clientMessageId;
    }

    public Kind getKind() {
        return kind;
    }

    public String getBody() {
        return body;
    }

    public Message getReplyTo() {
        return replyTo;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getEditedAt() {
        return editedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void edit(String text) {
        body = text;
        editedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public void delete() {
        body = null;
        deletedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }
}
