package com.social.base.boundry.repo;

import com.social.base.entity.Message;
import com.social.base.boundry.ext.MessageRepositoryExt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import java.util.Optional;
import java.util.UUID;

@RepositoryRestResource(exported = false)
public interface MessageRepository extends JpaRepository<Message, UUID>, MessageRepositoryExt {
    Optional<Message> findByConversation_IdAndSender_IdAndClientMessageId(UUID conversationId, UUID senderId,
                                                                          UUID clientMessageId);

    Optional<Message> findFirstByConversation_IdAndSentAtAfterOrderBySentAtDescIdDesc(UUID conversationId, Instant cutoff);

    @Modifying
    @Query(value = """
            UPDATE chat_message SET body = NULL
            WHERE id IN (
                SELECT id FROM chat_message WHERE sent_at <= :cutoff AND body IS NOT NULL
                ORDER BY sent_at, id LIMIT 1000 FOR UPDATE SKIP LOCKED
            )
            """, nativeQuery = true)
    int purgeExpiredBodies(@Param("cutoff") Instant cutoff);
}
