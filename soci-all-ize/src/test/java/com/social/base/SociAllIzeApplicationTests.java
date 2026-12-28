package com.social.base;

import com.social.base.control.ChatAccounts;
import com.social.base.control.ChatService;
import com.social.base.control.MessageRetention;
import jakarta.persistence.EntityManager;
import com.social.base.entity.Conversation;
import com.social.base.entity.dto.ChatPayloads.CreateConversation;
import com.social.base.entity.dto.ChatPayloads.PlaceArea;
import com.social.base.entity.dto.ChatPayloads.Places;
import com.social.base.entity.dto.ChatPayloads.ProfileUpdate;
import com.social.base.entity.dto.ChatPayloads.Register;
import com.social.base.entity.dto.ChatPayloads.SendMessage;
import com.social.base.entity.dto.ChatPayloads.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import jakarta.servlet.http.Cookie;
import java.net.HttpCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.chat.android-origin=https://app.sociallize.invalid", "GOOGLE_CLIENT_ID=client"})
@AutoConfigureMockMvc
class SociAllIzeApplicationTests {
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.social.base.control.ChatModeration moderation;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.social.base.boundry.rest.GoogleLoginController.GoogleTokens tokens;

    @Test
    @Transactional
    void googleAccountUsesStableSubjectAndCannotClaimAnotherEmail() {
        String subject = UUID.randomUUID().toString();
        String email = subject + "@example.test";
        String username = accounts.googleLogin(subject, email, "Google user");
        assertEquals(username, accounts.googleLogin(subject, "changed@example.test", "New name"));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> accounts.googleLogin("different", email, "Other"));
    }

    @Test
    void googleSessionRequiresChallengeAndRespectsPrivacy() throws Exception {
        String url = "/api/chat/auth/google";
        var options = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse();
        var before = HttpCookie.parse(options.getHeader("Set-Cookie")).get(0);
        var cookie = new Cookie(before.getName(), before.getValue());
        String nonce = new tools.jackson.databind.json.JsonMapper()
                .readTree(options.getContentAsString()).get("nonce").asString();
        String subject = UUID.randomUUID().toString();
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test")
                .header("alg", "RS256").issuer("https://accounts.google.com")
                .subject(subject).audience(List.of("client")).expiresAt(java.time.Instant.now().plusSeconds(60))
                .claim("email", subject + "@example.test").claim("email_verified", true);
        org.mockito.Mockito.when(tokens.decode("test")).thenReturn(jwt.claim("nonce", "wrong").build())
                .thenReturn(jwt.claim("nonce", nonce).build());
        String body = "{\"credential\":\"test\"}";
        mvc.perform(post(url).cookie(cookie).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(url).cookie(cookie).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());
        var response = mvc.perform(post(url).cookie(cookie).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isNoContent()).andReturn().getResponse();
        var after = HttpCookie.parse(response.getHeader("Set-Cookie")).get(0);
        assertFalse(after.getValue().equals(before.getValue()));
        var signedIn = new Cookie(after.getName(), after.getValue());
        mvc.perform(get("/api/chat/privacy").cookie(signedIn))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(false));
        mvc.perform(get("/api/chat/profile").cookie(signedIn)).andExpect(status().isForbidden());
        mvc.perform(post("/api/chat/auth/logout").cookie(signedIn).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/chat/privacy").cookie(signedIn)).andExpect(status().isUnauthorized());
    }

    @Autowired
    private ChatAccounts accounts;

    @Autowired
    private ChatService chat;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entities;

    @Autowired
    private MessageRetention retention;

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
    void allowsCredentialedAndroidPreflightOnlyForThePackagedOrigin() throws Exception {
        String origin = "https://app.sociallize.invalid";
        mvc.perform(options("/api/chat/auth/session")
                        .header("Origin", origin)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "X-CSRF-TOKEN"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(options("/api/chat/auth/session")
                        .header("Origin", "https://other.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    @Transactional
    void findsSharedInterestsAndPreservesConversationHistory() {
        String search = "%" + UUID.randomUUID();
        User sender = register("Sender");
        assertFalse(accounts.hasAcceptedPrivacy(sender.username()));
        accounts.acceptPrivacy(sender.username(), ChatAccounts.PRIVACY_VERSION);
        assertTrue(accounts.hasAcceptedPrivacy(sender.username()));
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

        accounts.updateProfile(sender.username(), new ProfileUpdate(sender.displayName(), List.of(interest),
                new Places("Istanbul", null, null, null, true, Map.of("current", new PlaceArea(41.034, 28.974, 25)))));
        assertEquals(new PlaceArea(41.0, 29.0, 25), accounts.profile(sender.username()).places().areas().get("current"));
        accounts.updateProfile(recipient.username(), new ProfileUpdate(recipient.displayName(), List.of(interest),
                new Places("istanbul", "Ankara", null, null, false)));
        assertNull(accounts.discover(sender.username(), search, 0, 1).matches().get(0).sharedPlaces());
        accounts.updateProfile(recipient.username(), new ProfileUpdate(recipient.displayName(), List.of(interest),
                new Places("istanbul", "Ankara", null, null, true)));
        var sharedPlaces = accounts.discover(sender.username(), search, 0, 1).matches().get(0).sharedPlaces();
        assertEquals("istanbul", sharedPlaces.current());
        assertNull(sharedPlaces.past());
        assertNull(sharedPlaces.areas());

        var request = new CreateConversation(Conversation.Type.DIRECT, null, List.of(recipient.id()));
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> chat.create(sender.username(), request));
        var pending = chat.requestConnection(sender.username(), recipient.id());
        assertEquals("PENDING", pending.status());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.decideConnection(sender.username(), pending.id(), true));
        var accepted = chat.decideConnection(recipient.username(), pending.id(), true);
        UUID conversation = accepted.conversationId();
        org.mockito.Mockito.when(moderation.classify(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(com.social.base.control.ChatModeration.Verdict.ALLOW);
        assertEquals(conversation, chat.create(sender.username(), request).id());
        assertEquals(List.of(recipient.id()), chat.directPeers(sender.username()).stream().map(peer -> peer.user().id()).toList());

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
        assertEquals(List.of(second.id()), chat.history(recipient.username(), conversation, null, 25, "SECOND")
                .messages().stream().map(message -> message.id()).toList());
        assertNull(chat.delete(sender.username(), conversation, second.id()).text());
        assertTrue(chat.history(recipient.username(), conversation, null, 25, "second").messages().isEmpty());

        entities.flush();
        jdbc.update("UPDATE chat_message SET sent_at = CURRENT_TIMESTAMP - INTERVAL '8 days' WHERE id = ?", first.id());
        entities.clear();
        assertFalse(chat.history(recipient.username(), conversation, null, 25).messages().stream()
                .anyMatch(message -> message.id().equals(first.id())));
        retention.purgeExpiredMessages(retention.cutoff());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM chat_message WHERE id = ?", Integer.class, first.id()));
        assertNull(jdbc.queryForObject("SELECT reply_to_id FROM chat_message WHERE id = ?", UUID.class, second.id()));
    }

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("chatMessageRetentionJob")
    private org.springframework.batch.core.job.Job retentionJob;

    @Autowired
    private org.springframework.batch.core.launch.JobOperator jobOperator;

    @Test
    void launchesRetentionAsASpringBatchJob() throws Exception {
        var params = new org.springframework.batch.core.job.parameters.JobParametersBuilder()
                .addString("cutoff", retention.cutoff().toString()).toJobParameters();
        var execution = jobOperator.start(retentionJob, params);
        assertEquals(org.springframework.batch.core.BatchStatus.COMPLETED, execution.getStatus());
    }

    @Test
    @Transactional
    void attachmentSignalingIsLimitedToCurrentMembersAndStoresOnlyMetadata() {
        User sender = register("Attachment owner");
        User recipient = register("Attachment recipient");
        User outsider = register("Attachment outsider");
        UUID interest = accounts.interests().get(0).id();
        for (User user : List.of(sender, recipient, outsider)) {
            accounts.updateProfile(user.username(), new ProfileUpdate(user.displayName(), List.of(interest)));
        }
        UUID conversation = chat.createGroup(sender.username(),
                new com.social.base.entity.dto.ChatPayloads.CreateGroup("Attachment test", List.of(interest), null)).id();
        chat.joinGroup(recipient.username(), conversation);
        var request = new com.social.base.entity.dto.ChatPayloads.SendAttachment(UUID.randomUUID(), "IMAGE");
        var attachment = chat.sendAttachment(sender.username(), conversation, request);
        assertEquals(attachment.id(), chat.sendAttachment(sender.username(), conversation, request).id());
        assertNull(attachment.text());
        assertEquals("IMAGE", attachment.attachmentKind());
        assertTrue(chat.isActiveMember(recipient.username(), conversation));
        var offer = new com.social.base.entity.dto.ChatPayloads.AttachmentSignal(UUID.randomUUID(), sender.id(),
                "offer", "v=0");
        assertEquals(sender.username(), chat.attachmentRoute(recipient.username(), conversation, attachment.id(), offer).recipient());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.attachmentRoute(outsider.username(), conversation, attachment.id(), offer));
        chat.delete(sender.username(), conversation, attachment.id());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.attachmentRoute(recipient.username(), conversation, attachment.id(), offer));
    }

    @Test
    @Transactional
    void requiresVersionedPrivacyAcceptanceBeforeWorkspaceRequests() throws Exception {
        User user = register("Prototype user");
        var login = mvc.perform(post("/api/chat/auth/session").with(csrf())
                .param("username", user.username()).param("password", "test-password"))
                .andExpect(status().isNoContent()).andReturn();
        var session = HttpCookie.parse(login.getResponse().getHeader("Set-Cookie")).get(0);
        var cookie = new Cookie(session.getName(), session.getValue());
        mvc.perform(get("/api/chat/profile").cookie(cookie)).andExpect(status().isForbidden());
        mvc.perform(get("/api/chat/privacy").cookie(cookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(false));
        mvc.perform(put("/api/chat/privacy").cookie(cookie).with(csrf())
                .contentType("application/json").content("{\"version\":" + ChatAccounts.PRIVACY_VERSION + "}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/chat/profile").cookie(cookie)).andExpect(status().isOk());
    }

    @Test
    @Transactional
    void scopeWarningsApplyImmediatelyAndRemoveOnlyTheOffendingGroupMember() {
        User owner = register("Scope owner");
        User offender = register("Scope offender");
        UUID interest = accounts.interests().get(0).id();
        for (User user : List.of(owner, offender)) {
            accounts.updateProfile(user.username(), new ProfileUpdate(user.displayName(), List.of(interest)));
        }
        UUID group = chat.createGroup(owner.username(),
                new com.social.base.entity.dto.ChatPayloads.CreateGroup("Scope test", List.of(interest), null)).id();
        chat.joinGroup(offender.username(), group);
        org.mockito.Mockito.when(moderation.classify(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(com.social.base.control.ChatModeration.Verdict.OFF_TOPIC);
        var first = new SendMessage(UUID.randomUUID(), "Unrelated book", null);
        assertTrue(assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.send(offender.username(), group, first)).getReason().contains("1 of 5"));
        assertTrue(assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.send(offender.username(), group, first)).getReason().contains("1 of 5"));
        for (int number = 2; number <= 5; number++) {
            var warning = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> chat.send(offender.username(), group, new SendMessage(UUID.randomUUID(), "Unrelated", null)));
            assertTrue(warning.getReason().contains(number + " of 5"));
        }
        var removed = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.send(offender.username(), group, new SendMessage(UUID.randomUUID(), "Another tangent", null)));
        assertEquals(410, removed.getStatusCode().value());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.joinGroup(offender.username(), group));
        assertEquals(1, chat.conversation(owner.username(), group).participants().size());
        assertTrue(chat.history(owner.username(), group, null, 10).messages().isEmpty());
    }

    @Test
    @Transactional
    void removingRequiresAnotherAcceptedRequestButBlockingPreventsEitherDirection() {
        User alice = register("Remove Alice");
        User bob = register("Remove Bob");
        User stranger = register("Stranger");
        UUID interest = accounts.interests().get(0).id();
        accounts.updateProfile(alice.username(), new ProfileUpdate(alice.displayName(), List.of(interest)));
        accounts.updateProfile(bob.username(), new ProfileUpdate(bob.displayName(), List.of(interest)));

        var request = chat.requestConnection(alice.username(), bob.id());
        UUID first = chat.decideConnection(bob.username(), request.id(), true).conversationId();
        chat.endConnection(stranger.username(), first, true);
        assertEquals("ACCEPTED", chat.connections(alice.username()).get(0).status());

        chat.endConnection(alice.username(), first, false);
        assertTrue(chat.list(bob.username(), 0, 20).isEmpty());
        var newRequest = chat.requestConnection(bob.username(), alice.id());
        assertEquals("PENDING", newRequest.status());
        UUID second = chat.decideConnection(alice.username(), newRequest.id(), true).conversationId();
        assertNotEquals(first, second);

        chat.endConnection(alice.username(), second, true);
        chat.endConnection(bob.username(), second, false);
        assertTrue(chat.list(alice.username(), 0, 20).isEmpty());
        assertTrue(chat.list(bob.username(), 0, 20).isEmpty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.requestConnection(alice.username(), bob.id()));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.requestConnection(bob.username(), alice.id()));
    }

    @Test
    @Transactional
    void groupsRequireMatchingInterestsForDiscoveryJoiningAndProfileChanges() {
        User owner = register("Group owner");
        User peer = register("Group peer");
        User newcomer = register("Group newcomer");
        User outsider = register("Group outsider");
        UUID interest = accounts.interests().get(0).id();
        for (User user : List.of(owner, peer, newcomer)) {
            accounts.updateProfile(user.username(), new ProfileUpdate(user.displayName(), List.of(interest)));
        }
        var request = chat.requestConnection(owner.username(), peer.id());
        UUID direct = chat.decideConnection(peer.username(), request.id(), true).conversationId();
        var group = chat.createGroup(owner.username(),
                new com.social.base.entity.dto.ChatPayloads.CreateGroup("Shared interest group", List.of(interest), direct));
        assertNotEquals(direct, group.id());
        assertEquals("OWNER", group.myRole().name());
        assertEquals(2, group.participants().size());
        assertTrue(chat.discoverGroups(newcomer.username(), "Shared interest group", 0).groups().stream()
                .anyMatch(item -> item.id().equals(group.id()) && !item.member()));
        assertTrue(chat.discoverGroups(outsider.username(), "", 0).groups().isEmpty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.joinGroup(outsider.username(), group.id()));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> chat.addMember(owner.username(), group.id(), outsider.id()));
        assertEquals(3, chat.joinGroup(newcomer.username(), group.id()).participants().size());
        assertTrue(chat.list(newcomer.username(), 0, 20).stream().anyMatch(item -> item.id().equals(group.id())));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> accounts.updateProfile(newcomer.username(), new ProfileUpdate(newcomer.displayName(), List.of())));
    }

    @Test
    @Transactional
    void nearbyAlertsUseSavedRadiusAndSharedAreas() {
        User caller = register("Caller");
        User peer = register("Nearby");
        jdbc.update("INSERT INTO chat_interest (id, slug, name, created_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP)",
                UUID.randomUUID(), "nearby-" + caller.id(), "Nearby test");
        UUID interest = accounts.interests().stream().filter(item -> item.slug().equals("nearby-" + caller.id()))
                .findFirst().orElseThrow().id();
        var here = new Places("My city", null, null, null, true, Map.of("current", new PlaceArea(0, 0, 20)));
        var there = new Places("Their city", null, null, null, true, Map.of("current", new PlaceArea(0, .7, 20)));
        assertEquals(100, accounts.profile(caller.username()).nearbyRadiusKm());
        accounts.updateProfile(caller.username(), new ProfileUpdate(caller.displayName(), List.of(interest), here));
        accounts.updateProfile(peer.username(), new ProfileUpdate(peer.displayName(), List.of(interest), there));
        entities.flush();
        assertTrue(accounts.nearby(caller.username()).stream().anyMatch(user -> user.id().equals(peer.id())));

        accounts.updateProfile(caller.username(), new ProfileUpdate(caller.displayName(), List.of(interest), null, 50));
        entities.flush();
        assertTrue(accounts.nearby(caller.username()).isEmpty());

        accounts.updateProfile(caller.username(), new ProfileUpdate(caller.displayName(), List.of(interest), null, 100));
        var privateArea = new Places("Their city", null, null, null, false, there.areas());
        accounts.updateProfile(peer.username(), new ProfileUpdate(peer.displayName(), List.of(interest), privateArea));
        entities.flush();
        assertTrue(accounts.nearby(caller.username()).isEmpty());
    }

    private User register(String displayName) {
        String username = "test_" + UUID.randomUUID().toString().replace("-", "");
        return accounts.register(new Register(username, username + "@example.test", displayName, "test-password"));
    }
}
