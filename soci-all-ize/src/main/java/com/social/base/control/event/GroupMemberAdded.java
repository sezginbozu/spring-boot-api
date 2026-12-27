package com.social.base.control.event;

import java.util.UUID;

public record GroupMemberAdded(UUID conversationId, UUID userId) {}
