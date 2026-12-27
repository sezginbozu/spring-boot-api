package com.social.base.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chat_user", uniqueConstraints = {
        @UniqueConstraint(name = "chat_user_username_uq", columnNames = "username"),
        @UniqueConstraint(name = "chat_user_email_uq", columnNames = "email")
})
public class ChatUser {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 50)
    private String username;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "google_subject", length = 255, unique = true, updatable = false)
    private String googleSubject;

    public static ChatUser google(String subject, String username, String email, String name) {
        var user = new ChatUser(username, email, name, null);
        user.googleSubject = subject;
        return user;
    }

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(name = "avatar_url", length = 2048)
    private String avatarUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Column(name = "nearby_radius_km")
    private Integer nearbyRadiusKm;

    public int getNearbyRadiusKm() {
        return nearbyRadiusKm == null ? 100 : nearbyRadiusKm;
    }

    public void setNearbyRadiusKm(int radius) {
        nearbyRadiusKm = radius;
    }

    @Embedded
    private ProfilePlaces places;

    public ProfilePlaces getPlaces() { return places; }

    public void setPlaces(ProfilePlaces places) { this.places = places; }

    @Column(name = "privacy_version")
    private Integer privacyVersion;

    @Column(name = "privacy_accepted_at")
    private Instant privacyAcceptedAt;

    public boolean hasAcceptedPrivacy(int version) {
        return privacyVersion != null && privacyVersion == version && privacyAcceptedAt != null;
    }

    public void acceptPrivacy(int version) {
        if (!hasAcceptedPrivacy(version)) {
            privacyVersion = version;
            privacyAcceptedAt = Instant.now();
        }
    }

    protected ChatUser() {
    }

    public ChatUser(String username, String email, String displayName, String avatarUrl) {
        this.username = username;
        this.email = email;
        this.displayName = displayName;
        this.avatarUrl = avatarUrl;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }

    public void rename(String displayName) {
        this.displayName = displayName;
    }
}
