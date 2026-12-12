package com.social.base.control.mapper;

import com.social.base.entity.ChatUser;
import com.social.base.entity.Interest;
import com.social.base.entity.Message;
import com.social.base.entity.dto.ChatPayloads.InterestView;
import com.social.base.entity.dto.ChatPayloads.TextMessage;
import com.social.base.entity.dto.ChatPayloads.User;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Component;

@Component
public final class ChatMapper {
    private final ModelMapper modelMapper;

    public ChatMapper(ModelMapper modelMapper) {
        this.modelMapper = modelMapper;
    }

    public User userView(ChatUser user) {
        return modelMapper.map(user, User.class);
    }

    public InterestView interestView(Interest interest) {
        return modelMapper.map(interest, InterestView.class);
    }

    public TextMessage messageView(Message message) {
        return modelMapper.map(message, TextMessage.class);
    }
}
