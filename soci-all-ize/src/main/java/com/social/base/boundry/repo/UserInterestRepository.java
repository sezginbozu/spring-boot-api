package com.social.base.boundry.repo;

import com.social.base.entity.Interest;
import com.social.base.entity.Conversation;
import com.social.base.entity.UserInterest;
import com.social.base.boundry.ext.UserInterestRepositoryExt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import java.util.List;
import java.util.UUID;

@RepositoryRestResource(exported = false)
public interface UserInterestRepository extends JpaRepository<UserInterest, UUID>, UserInterestRepositoryExt {
    @Query("select link from UserInterest link join fetch link.interest where link.user.id = :userId")
    List<UserInterest> findLinksWithInterest(@Param("userId") UUID userId);

    @Query("""
            select interest from UserInterest link join link.interest interest
            where link.user.id = :userId order by interest.name, interest.id
            """)
    List<Interest> findProfileInterests(@Param("userId") UUID userId);
    @Query("""
            select distinct c from ConversationMember m join m.conversation c join fetch c.interests
            where m.user.id = :userId and m.leftAt is null
            """)
    List<Conversation> findInterestGroups(@Param("userId") UUID userId);
}
