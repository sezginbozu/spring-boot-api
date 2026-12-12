package com.social.base.boundry.ext;

import com.social.base.entity.ConversationMember;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConversationMemberRepositoryExt {
    Optional<ConversationMember> findDirectConversation(UUID caller, UUID recipient);

    List<ConversationMember> findRecentConversations(UUID user, int offset, int limit);
}
