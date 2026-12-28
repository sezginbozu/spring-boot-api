package com.social.base.entity.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.social.base.entity.Conversation;
import com.social.base.entity.ConversationMember;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ChatPayloads {
    private ChatPayloads() {}

    @JsonIgnoreProperties("parameterName")
    public record CsrfResponse(String headerName, String token) {}

    public record User(UUID id, String username, String displayName, String avatarUrl) {}
    public record Register(String username, String email, String displayName, String password) {}
    public record InterestView(UUID id, String slug, String name) {}
    public record PlaceArea(double lat, double lng, int radiusKm) {}
    public record Places(String current, String past, String upcoming, String wishlist, boolean share,
                         Map<String, PlaceArea> areas) {
        public Places(String current, String past, String upcoming, String wishlist, boolean share) {
            this(current, past, upcoming, wishlist, share, null);
        }
    }
    public record PlacePrompt(String text) {}
    public record PlaceSuggestions(String past, String upcoming, String wishlist) {}
    public record Profile(User user, List<InterestView> interests, Places places, int nearbyRadiusKm) {}
    public record ProfileUpdate(String displayName, List<UUID> interestIds, Places places, Integer nearbyRadiusKm) {
        public ProfileUpdate(String displayName, List<UUID> interestIds, Places places) {
            this(displayName, interestIds, places, null);
        }
        public ProfileUpdate(String displayName, List<UUID> interestIds) {
            this(displayName, interestIds, null);
        }
    }
    public record Match(User user, List<InterestView> sharedInterests, Places sharedPlaces) {}
    public record Matches(List<Match> matches, Integer nextOffset) {}

    public record ConnectionRequest(UUID userId) {}
    public record ConnectionDecision(boolean accept) {}
    public record ConnectionView(String id, User peer, boolean incoming, String status,
                                 UUID conversationId, String topics) {}

    public record DirectPeer(UUID conversationId, User user) {}
    public record ContactPresence(UUID conversationId, User user, boolean online) {}

    public record CreateConversation(Conversation.Type type, String title, List<UUID> participantIds) {}
    public record ConversationSummary(UUID id, Conversation.Type type, String title, List<User> participants,
                                      ConversationMember.Role myRole, List<UUID> managerIds, TextMessage lastMessage, boolean unread, List<InterestView> interests) {}
    public record CreateGroup(String title, List<UUID> interestIds, UUID sourceConversationId) {}
    public record GroupView(UUID id, String title, List<InterestView> interests, boolean member) {}
    public record GroupPage(List<GroupView> groups, boolean more) {}
    public record TitleChange(String title) {}
    public record AddMember(UUID userId) {}
    public record MarkRead(UUID messageId) {}

    public record SendMessage(UUID clientMessageId, String text, UUID replyToId) {}
    public record SendAttachment(UUID clientMessageId, String kind) {}
    public record AttachmentSignal(UUID transferId, UUID recipientId, String type, String sdp) {}
    public record EditMessage(String text) {}
    public record TextMessage(UUID id, UUID conversationId, UUID senderId, UUID clientMessageId,
                              String text, UUID replyToId, Instant sentAt, Instant editedAt, Instant deletedAt, String attachmentKind) {}
    public record History(List<TextMessage> messages, UUID nextBefore) {}
    public record Delivery(List<String> recipients, TextMessage message) {}
}
