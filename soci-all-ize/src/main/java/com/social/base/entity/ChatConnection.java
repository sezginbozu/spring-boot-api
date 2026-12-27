package com.social.base.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_connection")
public class ChatConnection {
    public enum Status { PENDING, ACCEPTED, DECLINED, BLOCKED }

    @Id @Column(length = 73)
    public String id;
    @Column(nullable = false, updatable = false)
    public UUID requester;
    @Column(nullable = false, updatable = false)
    public UUID recipient;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16)
    public Status status;
    @Column(unique = true)
    public UUID conversationId;
    @Column(length = 2000)
    public String topics;
    public Instant offTopicSince;
    public Instant warningUntil;

    protected ChatConnection() {}

    public ChatConnection(String id, UUID requester, UUID recipient) {
        this.id = id;
        this.requester = requester;
        this.recipient = recipient;
        this.status = Status.PENDING;
    }

    public Status statusAt(Instant now) {
        return warningUntil != null && !now.isBefore(warningUntil) ? Status.BLOCKED : status;
    }

    public boolean canChat() {
        return statusAt(Instant.now()) == Status.ACCEPTED;
    }
}
