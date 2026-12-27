package com.social.base.boundry.websocket;

import com.social.base.control.ChatService;
import com.social.base.control.event.MessageChanged;
import com.social.base.control.event.GroupMemberAdded;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ChatDelivery {
    private static final Logger log = LoggerFactory.getLogger(ChatDelivery.class);
    private final ChatService chat;
    private final ChatSocket socket;
    private final ObjectProvider<ChatRabbitConfiguration> rabbit;

    public ChatDelivery(ChatService chat, ChatSocket socket, ObjectProvider<ChatRabbitConfiguration> rabbit) {
        this.chat = chat;
        this.socket = socket;
        this.rabbit = rabbit;
    }

    @TransactionalEventListener
    public void afterCommit(MessageChanged event) {
        try {
            var broker = rabbit.getIfAvailable();
            if (broker == null) {
                socket.deliver(chat.delivery(event.id()));
            } else {
                broker.publish(event.id());
            }
        } catch (RuntimeException error) {
            log.warn("Live delivery failed for committed chat message {}", event.id(), error);
        }
    }

    @TransactionalEventListener
    public void afterCommit(GroupMemberAdded event) {
        try {
            var broker = rabbit.getIfAvailable();
            if (broker == null) {
                socket.deliverGroupAdded(chat.groupNotificationRecipient(event), event);
            } else {
                broker.publish(event);
            }
        } catch (RuntimeException error) {
            log.warn("Live group notification failed for group {}", event.conversationId(), error);
        }
    }
}
