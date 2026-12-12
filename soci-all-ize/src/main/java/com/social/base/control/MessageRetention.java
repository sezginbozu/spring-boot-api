package com.social.base.control;

import com.social.base.boundry.repo.MessageRepository;
import com.social.base.entity.Message;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class MessageRetention {
    private final MessageRepository messages;

    public MessageRetention(MessageRepository messages) {
        this.messages = messages;
    }

    @Scheduled(fixedDelay = 30000)
    @Transactional
    public void purgeExpiredBodies() {
        var cutoff = Message.retentionCutoff();
        for (int batch = 0; batch < 10 && messages.purgeExpiredBodies(cutoff) == 1000; batch++) {
            // Limit each sweep so a large backlog does not monopolize the database.
        }
    }
}
