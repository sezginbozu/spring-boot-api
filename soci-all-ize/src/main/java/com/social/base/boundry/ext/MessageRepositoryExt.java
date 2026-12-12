package com.social.base.boundry.ext;

import com.social.base.entity.Message;

import java.util.List;
import java.util.UUID;

public interface MessageRepositoryExt {
    List<Message> searchHistory(UUID conversation, String text, Message before, int limit);

    List<Message> findHistory(UUID conversation, Message before, int limit);

    boolean hasUnread(UUID conversation, UUID reader, Message lastRead);
}
