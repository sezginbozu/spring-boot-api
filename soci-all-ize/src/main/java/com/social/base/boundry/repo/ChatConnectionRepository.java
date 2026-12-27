package com.social.base.boundry.repo;

import com.social.base.entity.ChatConnection;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

@RepositoryRestResource(exported = false)
public interface ChatConnectionRepository extends JpaRepository<ChatConnection, String> {
    List<ChatConnection> findByRequesterOrRecipient(UUID requester, UUID recipient);
    Optional<ChatConnection> findByConversationId(UUID conversationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatConnection> findLockedByRecipientAndId(UUID recipient, String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatConnection> findLockedByConversationId(UUID conversationId);
}
