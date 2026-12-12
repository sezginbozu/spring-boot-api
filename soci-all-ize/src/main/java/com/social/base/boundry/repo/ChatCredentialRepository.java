package com.social.base.boundry.repo;

import com.social.base.entity.ChatCredential;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import java.util.Optional;
import java.util.UUID;

@RepositoryRestResource(exported = false)
public interface ChatCredentialRepository extends JpaRepository<ChatCredential, UUID> {
    Optional<ChatCredential> findByUser_Username(String username);
}
