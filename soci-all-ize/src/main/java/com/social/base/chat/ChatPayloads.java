package com.social.base.chat;

import com.social.base.entity.Conversation;
import com.social.base.entity.ConversationMember;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ChatPayloads {
    private ChatPayloads() {}

    public record User(UUID id, String username, String displayName, String avatarUrl) {}
    public record Register(String username, String email, String displayName, String password) {}
    public record InterestView(UUID id, String slug, String name) {}
    public record Profile(User user, List<InterestView> interests) {}
    public record ProfileUpdate(String displayName, List<UUID> interestIds) {}
    public record Match(User user, List<InterestView> sharedInterests) {}
    public record Matches(List<Match> matches, Integer nextOffset) {}

    public record CreateConversation(Conversation.Type type, String title, List<UUID> participantIds) {}
    public record ConversationSummary(UUID id, Conversation.Type type, String title, List<User> participants,
                                      ConversationMember.Role myRole, List<UUID> managerIds, TextMessage lastMessage, boolean unread) {}
    public record TitleChange(String title) {}
    public record AddMember(UUID userId) {}
    public record MarkRead(UUID messageId) {}

    public record SendMessage(UUID clientMessageId, String text, UUID replyToId) {}
    public record EditMessage(String text) {}
    public record TextMessage(UUID id, UUID conversationId, UUID senderId, UUID clientMessageId,
                              String text, UUID replyToId, Instant sentAt, Instant editedAt, Instant deletedAt) {}
    public record History(List<TextMessage> messages, UUID nextBefore) {}
    public record Delivery(List<String> recipients, TextMessage message) {}

    record MessageChanged(UUID id) {}
}
