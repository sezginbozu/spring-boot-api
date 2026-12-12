package com.social.base.control;

import com.social.base.boundry.repo.InterestRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Component
public class ChatInterestCatalog implements ApplicationRunner {
    private final InterestRepository interests;

    public ChatInterestCatalog(InterestRepository interests) {
        this.interests = interests;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Map.ofEntries(
                Map.entry("software", "Software development"), Map.entry("design", "Design"),
                Map.entry("music", "Music"), Map.entry("gaming", "Gaming"), Map.entry("books", "Books"),
                Map.entry("fitness", "Fitness"), Map.entry("football", "Football"), Map.entry("travel", "Travel"),
                Map.entry("photography", "Photography"), Map.entry("cooking", "Cooking"),
                Map.entry("science", "Science"), Map.entry("film", "Film"), Map.entry("nature", "Nature"),
                Map.entry("languages", "Languages"), Map.entry("entrepreneurship", "Entrepreneurship")
        ).forEach((slug, name) -> interests.insertIfAbsent(UUID.randomUUID(), slug, name));
    }
}
