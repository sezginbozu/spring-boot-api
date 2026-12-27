package com.social.base.boundry.websocket;

import com.social.base.control.ChatService;
import com.social.base.control.event.GroupMemberAdded;
import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.chat.rabbit.enabled", havingValue = "true")
public class ChatRabbitConfiguration {
    private static final String EXCHANGE = "socialize.chat.live";
    private final RabbitTemplate rabbit;
    private final ChatService chat;
    private final ChatSocket socket;

    public ChatRabbitConfiguration(RabbitTemplate rabbit, ChatService chat, ChatSocket socket) {
        this.rabbit = rabbit;
        this.chat = chat;
        this.socket = socket;
    }

    @Bean
    static FanoutExchange chatLiveExchange() {
        return new FanoutExchange(EXCHANGE);
    }

    @Bean
    static AnonymousQueue chatLiveQueue() {
        return new AnonymousQueue();
    }

    @Bean
    static Binding chatLiveBinding(AnonymousQueue chatLiveQueue, FanoutExchange chatLiveExchange) {
        return BindingBuilder.bind(chatLiveQueue).to(chatLiveExchange);
    }

    void publish(UUID messageId) {
        rabbit.convertAndSend(EXCHANGE, "", messageId.toString());
    }

    void publish(GroupMemberAdded event) {
        rabbit.convertAndSend(EXCHANGE, "", "group-added:" + event.conversationId() + ":" + event.userId());
    }

    @RabbitListener(queues = "#{chatLiveQueue.name}", ackMode = "AUTO")
    public void receive(String payload) {
        if (payload.startsWith("group-added:")) {
            var fields = payload.split(":", -1);
            if (fields.length != 3) return;
            var event = new GroupMemberAdded(UUID.fromString(fields[1]), UUID.fromString(fields[2]));
            socket.deliverGroupAdded(chat.groupNotificationRecipient(event), event);
        } else {
            socket.deliver(chat.delivery(UUID.fromString(payload)));
        }
    }
}
