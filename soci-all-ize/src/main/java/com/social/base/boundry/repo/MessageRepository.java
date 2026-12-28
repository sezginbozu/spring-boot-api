package com.social.base.boundry.repo;

import com.social.base.entity.Message;
import com.social.base.boundry.ext.MessageRepositoryExt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import java.util.Optional;
import java.util.UUID;

@RepositoryRestResource(exported = false)
public interface MessageRepository extends JpaRepository<Message, UUID>, MessageRepositoryExt {
    Optional<Message> findByConversation_IdAndSender_IdAndClientMessageId(UUID conversationId, UUID senderId,
                                                                          UUID clientMessageId);

    Optional<Message> findFirstByConversation_IdAndSentAtAfterOrderBySentAtDescIdDesc(UUID conversationId, Instant cutoff);

}
