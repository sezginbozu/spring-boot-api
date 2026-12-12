package com.social.base.boundry.repo;

import com.social.base.entity.Interest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.rest.core.annotation.RepositoryRestResource;

import java.util.List;
import java.util.UUID;

@RepositoryRestResource(exported = false)
public interface InterestRepository extends JpaRepository<Interest, UUID> {
    List<Interest> findAllByOrderByNameAscIdAsc();

    @Modifying
    @Query(value = """
            insert into chat_interest (id, slug, name, created_at) values (:id, :slug, :name, current_timestamp)
            on conflict (slug) do nothing
            """, nativeQuery = true)
    void insertIfAbsent(@Param("id") UUID id, @Param("slug") String slug, @Param("name") String name);
}
