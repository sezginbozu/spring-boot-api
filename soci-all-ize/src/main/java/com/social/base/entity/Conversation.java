package com.social.base.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_conversation")
public class Conversation {
    public enum Type { DIRECT, GROUP }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Type type;

    @Column(length = 120)
    private String title;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_id", nullable = false)
    private ChatUser creator;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Conversation() {
    }

    public Conversation(Type type, String title, ChatUser creator) {
        this.type = type;
        this.title = title;
        this.creator = creator;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public String getTitle() {
        return title;
    }

    public ChatUser getCreator() {
        return creator;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void rename(String title) {
        this.title = title;
    }
}
