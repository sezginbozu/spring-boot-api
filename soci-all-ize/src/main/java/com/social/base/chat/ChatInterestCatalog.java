package com.social.base.chat;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

@Component
public class ChatInterestCatalog implements ApplicationRunner {
    private final JdbcClient database;

    public ChatInterestCatalog(JdbcClient database) {
        this.database = database;
    }

    @Override
    public void run(ApplicationArguments args) {
        Map.ofEntries(
                Map.entry("software", "Software development"), Map.entry("design", "Design"),
                Map.entry("music", "Music"), Map.entry("gaming", "Gaming"), Map.entry("books", "Books"),
                Map.entry("fitness", "Fitness"), Map.entry("football", "Football"), Map.entry("travel", "Travel"),
                Map.entry("photography", "Photography"), Map.entry("cooking", "Cooking"),
                Map.entry("science", "Science"), Map.entry("film", "Film"), Map.entry("nature", "Nature"),
                Map.entry("languages", "Languages"), Map.entry("entrepreneurship", "Entrepreneurship")
        ).forEach((slug, name) -> database.sql("""
                insert into chat_interest (id, slug, name, created_at) values (:id, :slug, :name, current_timestamp)
                on conflict (slug) do nothing
                """).param("id", UUID.randomUUID()).param("slug", slug).param("name", name).update());
    }
}
