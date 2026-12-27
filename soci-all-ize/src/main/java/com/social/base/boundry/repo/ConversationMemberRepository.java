package com.social.base.boundry.repo;

import com.social.base.entity.Conversation;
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
            select peer from ConversationMember peer join fetch peer.user join fetch peer.conversation conversation
            where peer.leftAt is null and peer.user.id <> :caller
              and conversation.type = :type
              and exists (
                  select mine.id from ConversationMember mine
                  where mine.conversation = conversation and mine.user.id = :caller and mine.leftAt is null
              )
            """)
    List<ConversationMember> findPeers(@Param("caller") UUID caller, @Param("type") Conversation.Type type);

    @Query("""
            select m from ConversationMember m join fetch m.user where m.conversation.id = :conversationId
            and m.leftAt is null order by m.joinedAt, m.id
            """)
    List<ConversationMember> findActiveMembers(@Param("conversationId") UUID conversationId);
}
