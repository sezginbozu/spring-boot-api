package com.social.base.chat;

import com.social.base.entity.Conversation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ChatPayloads {
    private ChatPayloads() {}

    public record User(UUID id, String username, String displayName, String avatarUrl) {}

    public record CreateConversation(Conversation.Type type, String title, List<UUID> participantIds) {}

    public record ConversationSummary(UUID id, Conversation.Type type, String title, List<User> participants) {}

    public record SendMessage(UUID clientMessageId, String text, UUID replyToId) {}

    public record TextMessage(UUID id, UUID conversationId, UUID senderId, UUID clientMessageId,
                              String text, UUID replyToId, Instant sentAt, Instant deletedAt) {}

    public record History(List<TextMessage> messages, UUID nextBefore) {}

    public record Delivery(List<String> recipients, TextMessage message) {}

    record MessageCreated(UUID id) {}
}
