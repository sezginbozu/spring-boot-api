package com.social.base.config;

import com.social.base.entity.ChatUser;
import com.social.base.entity.Interest;
import com.social.base.entity.Message;
import com.social.base.entity.dto.ChatPayloads.InterestView;
import com.social.base.entity.dto.ChatPayloads.TextMessage;
import com.social.base.entity.dto.ChatPayloads.User;
import org.modelmapper.ModelMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ModelMapperConfiguration {
    @Bean
    ModelMapper modelMapper() {
        ModelMapper mapper = new ModelMapper();
        // These DTOs are records, so each converter supplies their constructor arguments.
        mapper.addConverter(context -> {
            ChatUser user = context.getSource();
            return new User(user.getId(), user.getUsername(), user.getDisplayName(), user.getAvatarUrl());
        }, ChatUser.class, User.class);
        mapper.addConverter(context -> {
            Interest interest = context.getSource();
            return new InterestView(interest.getId(), interest.getSlug(), interest.getName());
        }, Interest.class, InterestView.class);
        mapper.addConverter(context -> {
            Message message = context.getSource();
            return new TextMessage(message.getId(), message.getConversation().getId(), message.getSender().getId(),
                    message.getClientMessageId(), message.getDeletedAt() == null && !message.expired() ? message.getBody() : null,
                    message.getReplyTo() == null ? null : message.getReplyTo().getId(),
                    message.getSentAt(), message.getEditedAt(), message.getDeletedAt(),
                    message.getDeletedAt() == null && !message.expired() ? message.getAttachmentKind() : null);
        }, Message.class, TextMessage.class);
        return mapper;
    }
}
