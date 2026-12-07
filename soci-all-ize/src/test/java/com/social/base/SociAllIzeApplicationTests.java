package com.social.base;

import com.social.base.control.ChatAccounts;
import com.social.base.control.ChatService;
import com.social.base.entity.Conversation;
import com.social.base.entity.dto.ChatPayloads.CreateConversation;
import com.social.base.entity.dto.ChatPayloads.ProfileUpdate;
import com.social.base.entity.dto.ChatPayloads.Register;
import com.social.base.entity.dto.ChatPayloads.SendMessage;
import com.social.base.entity.dto.ChatPayloads.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SociAllIzeApplicationTests {
    @Autowired
    private ChatAccounts accounts;

    @Autowired
    private ChatService chat;

    @Autowired
    private MockMvc mvc;

    @Test
    void contextLoads() {
    }

    @Test
    void csrfResponseContainsOnlyTheClientFields() throws Exception {
        mvc.perform(get("/api/chat/csrf"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.parameterName").doesNotHaveJsonPath());
    }

    @Test
    @Transactional
    void findsSharedInterestsAndPreservesConversationHistory() {
        String search = "%" + UUID.randomUUID();
        User sender = register("Sender");
        User recipient = register(search);
        var catalog = accounts.interests();
        UUID interest = catalog.get(0).id();
        UUID otherInterest = catalog.get(1).id();
        accounts.updateProfile(sender.username(), new ProfileUpdate(sender.displayName(), List.of(interest, otherInterest)));
        accounts.updateProfile(sender.username(), new ProfileUpdate(sender.displayName(), List.of(interest)));
        assertEquals(List.of(catalog.get(0)), accounts.profile(sender.username()).interests());
        accounts.updateProfile(recipient.username(), new ProfileUpdate(recipient.displayName(), List.of(interest)));

        var matches = accounts.discover(sender.username(), search, 0, 1);
        assertEquals(1, matches.matches().size());
        assertEquals(recipient.id(), matches.matches().get(0).user().id());
        assertEquals(interest, matches.matches().get(0).sharedInterests().get(0).id());

        var request = new CreateConversation(Conversation.Type.DIRECT, null, List.of(recipient.id()));
        UUID conversation = chat.create(sender.username(), request).id();
        assertEquals(conversation, chat.create(sender.username(), request).id());

        var first = chat.send(sender.username(), conversation, new SendMessage(UUID.randomUUID(), "First", null));
        var reply = new SendMessage(UUID.randomUUID(), "Second", first.id());
        var second = chat.send(sender.username(), conversation, reply);
        assertEquals(first.id(), second.replyToId());
        assertEquals(sender.id(), second.senderId());
        assertEquals(second.id(), chat.send(sender.username(), conversation, reply).id());

        var summary = chat.list(recipient.username(), 0, 1).get(0);
        assertEquals(second.id(), summary.lastMessage().id());
        assertTrue(summary.unread());

        var recent = chat.history(recipient.username(), conversation, null, 1);
        assertEquals(second.id(), recent.nextBefore());
        var earlier = chat.history(recipient.username(), conversation, recent.nextBefore(), 1);
        assertEquals(List.of(first.id()), earlier.messages().stream().map(message -> message.id()).toList());

        chat.markRead(recipient.username(), conversation, second.id());
        assertFalse(chat.conversation(recipient.username(), conversation).unread());
        assertNull(chat.delete(sender.username(), conversation, second.id()).text());
    }

    private User register(String displayName) {
        String username = "test_" + UUID.randomUUID().toString().replace("-", "");
        return accounts.register(new Register(username, username + "@example.test", displayName, "test-password"));
    }
}
