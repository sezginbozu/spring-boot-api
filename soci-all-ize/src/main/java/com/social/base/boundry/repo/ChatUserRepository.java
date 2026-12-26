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

    @Query("""
            select u from ChatUser u where u.id <> :caller
            and (locate(lower(:term), lower(u.username)) > 0
            or locate(lower(:term), lower(u.displayName)) > 0)
            order by u.displayName, u.id
            """)
    List<ChatUser> searchOtherUsers(@Param("caller") UUID caller, @Param("term") String term, Pageable page);
}
