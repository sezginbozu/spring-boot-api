package com.social.base.chat;

import com.social.base.entity.ChatCredential;
import com.social.base.entity.ChatUser;
import com.social.base.entity.Interest;
import com.social.base.entity.UserInterest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.social.base.chat.ChatPayloads.*;
import static org.springframework.http.HttpStatus.*;

@Service
public class ChatAccounts {
    private final EntityManager database;
    private final PasswordEncoder passwords;

    public ChatAccounts(EntityManager database, PasswordEncoder chatPasswordEncoder) {
        this.database = database;
        this.passwords = chatPasswordEncoder;
    }

    @Transactional
    public User register(Register request) {
        String username = clean(request.username(), 50, "Username").toLowerCase(Locale.ROOT);
        String email = clean(request.email(), 254, "Email").toLowerCase(Locale.ROOT);
        String name = clean(request.displayName(), 100, "Display name");
        String password = request.password();
        if (!username.matches("[a-z0-9_]{3,50}")) {
            throw new ResponseStatusException(BAD_REQUEST, "Use 3–50 letters, numbers or underscores in your username.");
        }
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw new ResponseStatusException(BAD_REQUEST, "Enter a valid email address.");
        }
        if (password == null || password.length() < 10 || password.length() > 72
                || password.getBytes(StandardCharsets.UTF_8).length > 72 || password.indexOf(0) >= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Use at least 10 characters and at most 72 UTF-8 bytes in your password.");
        }
        if (!database.createQuery("""
                select u.id from ChatUser u where lower(u.username) = :username or lower(u.email) = :email
                """, UUID.class).setParameter("username", username).setParameter("email", email)
                .setMaxResults(1).getResultList().isEmpty()) {
            throw new ResponseStatusException(CONFLICT, "That username or email is already registered.");
        }
        ChatUser user = new ChatUser(username, email, name, null);
        database.persist(user);
        database.persist(new ChatCredential(user, passwords.encode(password)));
        return userView(user);
    }

    @Transactional(readOnly = true)
    public UserDetails loadCredentials(String login) {
        String username = login.strip().toLowerCase(Locale.ROOT);
        var credentials = database.createQuery("""
                select c from ChatCredential c where c.user.username = :username
                """, ChatCredential.class).setParameter("username", username).setMaxResults(1).getResultList();
        if (credentials.isEmpty()) {
            throw new UsernameNotFoundException("Invalid username or password");
        }
        return org.springframework.security.core.userdetails.User.withUsername(username)
                .password(credentials.get(0).getPasswordHash()).roles("CHAT_USER").build();
    }

    @Transactional(readOnly = true)
    public Profile profile(String principal) {
        return profile(account(principal));
    }

    @Transactional
    public Profile updateProfile(String principal, ProfileUpdate update) {
        ChatUser user = account(principal);
        database.lock(user, LockModeType.PESSIMISTIC_WRITE);
        String name = clean(update.displayName(), 100, "Display name");
        List<UUID> ids = update.interestIds();
        if (ids == null || ids.size() > 15 || ids.stream().anyMatch(Objects::isNull)
                || new HashSet<>(ids).size() != ids.size()) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose up to 15 distinct interests.");
        }
        List<Interest> selected = ids.isEmpty() ? List.of() : database.createQuery(
                "select i from Interest i where i.id in :ids", Interest.class).setParameter("ids", ids).getResultList();
        if (selected.size() != ids.size()) {
            throw new ResponseStatusException(BAD_REQUEST, "One of the selected interests is unavailable.");
        }
        List<UserInterest> existing = database.createQuery(
                "select ui from UserInterest ui join fetch ui.interest where ui.user.id = :id", UserInterest.class)
                .setParameter("id", user.getId()).getResultList();
        var kept = new HashSet<UUID>();
        for (UserInterest entry : existing) {
            UUID id = entry.getInterest().getId();
            if (!ids.contains(id)) {
                database.remove(entry);
            } else {
                kept.add(id);
            }
        }
        selected.stream().filter(interest -> !kept.contains(interest.getId()))
                .forEach(interest -> database.persist(new UserInterest(user, interest)));
        user.rename(name);
        return new Profile(userView(user), selected.stream().map(ChatAccounts::interestView)
                .sorted(java.util.Comparator.comparing(InterestView::name)).toList());
    }

    @Transactional(readOnly = true)
    public List<InterestView> interests() {
        return database.createQuery("select i from Interest i order by i.name, i.id", Interest.class)
                .getResultList().stream().map(ChatAccounts::interestView).toList();
    }

    @Transactional(readOnly = true)
    public Matches discover(String principal, String search, int offset, int limit) {
        ChatUser caller = account(principal);
        String term = search.strip();
        if (term.length() > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "Search can contain up to 100 characters.");
        }
        int start = Math.max(0, offset);
        int pageSize = Math.max(1, Math.min(30, limit));
        List<ChatUser> people = database.createQuery("""
                select u from UserInterest link join link.user u
                where u.id <> :me and link.interest.id in
                    (select mine.interest.id from UserInterest mine where mine.user.id = :me)
                and (:term = '' or locate(lower(:term), lower(u.username)) > 0
                    or locate(lower(:term), lower(u.displayName)) > 0)
                group by u order by count(link.id) desc, u.displayName, u.id
                """, ChatUser.class).setParameter("me", caller.getId()).setParameter("term", term)
                .setFirstResult(start).setMaxResults(pageSize + 1).getResultList();
        if (people.isEmpty()) {
            return new Matches(List.of(), null);
        }
        List<ChatUser> page = people.stream().limit(pageSize).toList();
        var sharedByUser = new java.util.HashMap<UUID, List<InterestView>>();
        for (UserInterest link : database.createQuery("""
                select link from UserInterest link join fetch link.interest where link.user.id in :users
                and link.interest.id in (select mine.interest.id from UserInterest mine where mine.user.id = :me)
                order by link.interest.name
                """, UserInterest.class).setParameter("users", page.stream().map(ChatUser::getId).toList())
                .setParameter("me", caller.getId()).getResultList()) {
            sharedByUser.computeIfAbsent(link.getUser().getId(), id -> new java.util.ArrayList<>())
                    .add(interestView(link.getInterest()));
        }
        return new Matches(page.stream().map(user -> new Match(userView(user),
                        sharedByUser.getOrDefault(user.getId(), List.of()))).toList(),
                people.size() > pageSize ? start + pageSize : null);
    }

    void requireSharedInterest(UUID first, UUID second) {
        boolean match = !database.createQuery("""
                select link.id from UserInterest link where link.user.id = :second
                and link.interest.id in (select mine.interest.id from UserInterest mine where mine.user.id = :first)
                """, UUID.class).setParameter("first", first).setParameter("second", second)
                .setMaxResults(1).getResultList().isEmpty();
        if (!match) {
            throw new ResponseStatusException(FORBIDDEN, "Choose someone who shares an interest with you.");
        }
    }

    ChatUser account(String principal) {
        return database.createQuery("select u from ChatUser u where u.username = :principal", ChatUser.class)
                .setParameter("principal", principal).setMaxResults(1).getResultList().stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "No chat profile for this account."));
    }

    private Profile profile(ChatUser user) {
        List<InterestView> interests = database.createQuery("""
                select i from UserInterest link join link.interest i where link.user.id = :id order by i.name, i.id
                """, Interest.class).setParameter("id", user.getId()).getResultList().stream()
                .map(ChatAccounts::interestView).toList();
        return new Profile(userView(user), interests);
    }

    static String clean(String text, int length, String label) {
        if (text == null || text.isBlank() || text.length() > length || text.indexOf(0) >= 0) {
            throw new ResponseStatusException(BAD_REQUEST, label + " must contain 1 to " + length + " characters.");
        }
        return text.strip();
    }

    static User userView(ChatUser user) {
        return new User(user.getId(), user.getUsername(), user.getDisplayName(), user.getAvatarUrl());
    }

    private static InterestView interestView(Interest interest) {
        return new InterestView(interest.getId(), interest.getSlug(), interest.getName());
    }
}
