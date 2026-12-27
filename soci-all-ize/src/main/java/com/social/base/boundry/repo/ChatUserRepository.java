package com.social.base.boundry.repo;

import com.social.base.entity.ChatUser;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RepositoryRestResource(exported = false)
public interface ChatUserRepository extends JpaRepository<ChatUser, UUID> {
    Optional<ChatUser> findByUsername(String username);
    Optional<ChatUser> findByGoogleSubject(String subject);

    boolean existsByUsernameIgnoreCaseOrEmailIgnoreCase(String username, String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatUser> findLockedByUsername(String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChatUser> findLockedById(UUID id);

    @Query(value = """
            select candidate.* from chat_user candidate
            cross join lateral (
                select 6371 * acos(least(1.0, greatest(-1.0,
                    sin(radians(:lat)) * sin(radians(cast(candidate.place_areas -> 'current' ->> 'lat' as double precision)))
                    + cos(radians(:lat)) * cos(radians(cast(candidate.place_areas -> 'current' ->> 'lat' as double precision)))
                    * cos(radians(cast(candidate.place_areas -> 'current' ->> 'lng' as double precision) - :lng))
                ))) as distance_km
            ) distance
            where candidate.id <> :caller and candidate.place_share = true
              and candidate.place_areas -> 'current' ->> 'lat' is not null
              and candidate.place_areas -> 'current' ->> 'lng' is not null
              and distance.distance_km <= :radius
              and exists (
                  select 1 from chat_user_interest mine join chat_user_interest theirs using (interest_id)
                  where mine.user_id = :caller and theirs.user_id = candidate.id
              )
            order by distance.distance_km, candidate.id limit 100
            """, nativeQuery = true)
    List<ChatUser> findNearbyMatches(@Param("caller") UUID caller, @Param("lat") double lat,
                                     @Param("lng") double lng, @Param("radius") int radius);

    @Query("""
            select u from ChatUser u where u.id <> :caller
            and (locate(lower(:term), lower(u.username)) > 0
            or locate(lower(:term), lower(u.displayName)) > 0)
            order by u.displayName, u.id
            """)
    List<ChatUser> searchOtherUsers(@Param("caller") UUID caller, @Param("term") String term, Pageable page);

    @Query("""
            select u from ChatUser u
            where (:search = '' or locate(lower(:search), lower(u.username)) > 0
                                 or locate(lower(:search), lower(u.displayName)) > 0)
              and exists (select link from UserInterest link where link.user = u and link.interest.id in :interests)
              and not exists (select m from ConversationMember m where m.conversation.id = :groupId
                               and m.user = u and m.leftAt is null)
            order by u.displayName, u.id
            """)
    List<ChatUser> searchGroupCandidates(@Param("groupId") UUID groupId, @Param("search") String search,
                                        @Param("interests") List<UUID> interests, Pageable page);
}
