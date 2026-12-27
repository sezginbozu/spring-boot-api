package com.social.base.boundry.repo;

import com.social.base.entity.Conversation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.UUID;

@RepositoryRestResource(exported = false)
public interface ConversationRepository extends JpaRepository<Conversation, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Conversation> findLockedById(UUID id);
    @Query("""
            select c from Conversation c
            where c.type = :type and (:search = '' or locate(lower(:search), lower(c.title)) > 0)
              and exists (select m from ConversationMember m where m.conversation = c and m.leftAt is null)
              and exists (select i from Conversation candidate join candidate.interests i
                          where candidate = c and i.id in :interests)
            order by c.createdAt desc, c.id desc
            """)
    Slice<Conversation> discoverGroups(@Param("type") Conversation.Type type, @Param("search") String search,
                                      @Param("interests") List<UUID> interests, Pageable page);
}
