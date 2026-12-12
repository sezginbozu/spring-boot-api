package com.social.base.control.event;

import java.util.UUID;

public record ConversationMemberLeft(UUID conversationId, String username) {
}
