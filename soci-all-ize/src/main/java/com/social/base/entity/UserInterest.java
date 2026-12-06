package com.social.base.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_user_interest",
        uniqueConstraints = @UniqueConstraint(name = "chat_user_interest_pair_uq", columnNames = {"user_id", "interest_id"}),
        indexes = @Index(name = "chat_interest_users_idx", columnList = "interest_id, user_id"))
public class UserInterest {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private ChatUser user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "interest_id", nullable = false)
    private Interest interest;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected UserInterest() {
    }

    public UserInterest(ChatUser user, Interest interest) {
        this.user = user;
        this.interest = interest;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public ChatUser getUser() {
        return user;
    }

    public Interest getInterest() {
        return interest;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
