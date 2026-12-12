package com.social.base.boundry.repo;

import com.social.base.entity.ConversationMember;
import com.social.base.boundry.ext.ConversationMemberRepositoryExt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RepositoryRestResource(exported = false)
public interface ConversationMemberRepository extends JpaRepository<ConversationMember, UUID>, ConversationMemberRepositoryExt {
    boolean existsByConversation_IdAndUser_IdAndLeftAtIsNull(UUID conversationId, UUID userId);

    Optional<ConversationMember> findByConversation_IdAndUser_Id(UUID conversationId, UUID userId);

    @Query("""
            select m from ConversationMember m join fetch m.user where m.conversation.id = :conversationId
            and m.leftAt is null order by m.joinedAt, m.id
            """)
    List<ConversationMember> findActiveMembers(@Param("conversationId") UUID conversationId);
}
