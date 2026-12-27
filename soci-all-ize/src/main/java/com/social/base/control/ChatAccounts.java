package com.social.base.control;

import com.social.base.boundry.repo.ChatCredentialRepository;
import com.social.base.boundry.repo.ChatUserRepository;
import com.social.base.boundry.repo.InterestRepository;
import com.social.base.boundry.repo.UserInterestRepository;
import com.social.base.control.mapper.ChatMapper;
import com.social.base.entity.ChatCredential;
import com.social.base.entity.ChatUser;
import com.social.base.entity.Interest;
import com.social.base.entity.ProfilePlaces;
import com.social.base.entity.UserInterest;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.social.base.entity.dto.ChatPayloads.*;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;
import static org.springframework.http.HttpStatus.*;

@Service
public class ChatAccounts {
    public static final int PRIVACY_VERSION = 3;
    private final ChatMapper mapper;
    private final ChatUserRepository users;
    private final ChatCredentialRepository credentials;
    private final InterestRepository interests;
    private final UserInterestRepository userInterests;
    private final PasswordEncoder passwords;

    public ChatAccounts(ChatMapper mapper, ChatUserRepository users, ChatCredentialRepository credentials,
                        InterestRepository interests, UserInterestRepository userInterests,
                        PasswordEncoder chatPasswordEncoder) {
        this.mapper = mapper;
        this.users = users;
        this.credentials = credentials;
        this.interests = interests;
        this.userInterests = userInterests;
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
        if (users.existsByUsernameIgnoreCaseOrEmailIgnoreCase(username, email)) {
            throw new ResponseStatusException(CONFLICT, "That username or email is already registered.");
        }
        ChatUser user = new ChatUser(username, email, name, null);
        users.save(user);
        credentials.save(new ChatCredential(user, passwords.encode(password)));
        return mapper.userView(user);
    }
    @Transactional
    public String googleLogin(String subject, String email, String name) {
        return users.findByGoogleSubject(subject).orElseGet(() -> {
            String address = clean(email, 254, "Email").toLowerCase(Locale.ROOT);
            String username = "user_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            if (users.existsByUsernameIgnoreCaseOrEmailIgnoreCase(username, address)) {
                throw new ResponseStatusException(CONFLICT, "Use your existing sign-in method.");
            }
            String display = name == null || name.isBlank() || name.length() > 100 ? username : name.strip();
            return users.saveAndFlush(ChatUser.google(subject, username, address, display));
        }).getUsername();
    }


    @Transactional(readOnly = true)
    public UserDetails loadCredentials(String login) {
        String username = login.strip().toLowerCase(Locale.ROOT);
        ChatCredential credential = credentials.findByUser_Username(username)
                .orElseThrow(() -> new UsernameNotFoundException("Invalid username or password"));
        return org.springframework.security.core.userdetails.User.withUsername(username)
                .password(credential.getPasswordHash()).roles("CHAT_USER").build();
    }

    @Transactional(readOnly = true)
    public Profile profile(String principal) {
        return profile(account(principal));
    }

    @Transactional
    public Profile updateProfile(String principal, ProfileUpdate update) {
        ChatUser user = users.findLockedByUsername(principal).orElseThrow(ChatAccounts::missingProfile);
        String name = clean(update.displayName(), 100, "Display name");
        List<UUID> ids = update.interestIds();
        if (ids == null || ids.size() > 15 || ids.stream().anyMatch(Objects::isNull)
                || ids.stream().distinct().count() != ids.size()) {
            throw new ResponseStatusException(BAD_REQUEST, "Choose up to 15 distinct interests.");
        }
        List<Interest> selected = interests.findAllById(ids);
        if (selected.size() != ids.size()) {
            throw new ResponseStatusException(BAD_REQUEST, "One of the selected interests is unavailable.");
        }
        for (var group : userInterests.findInterestGroups(user.getId())) {
            if (group.getInterests().stream().noneMatch(interest -> ids.contains(interest.getId()))) {
                throw new ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                        "Keep a matching interest or leave the group: " + group.getTitle());
            }
        }
        List<UserInterest> existing = userInterests.findLinksWithInterest(user.getId());
        Set<UUID> existingIds = existing.stream()
                .map(UserInterest::getInterest).map(Interest::getId).collect(toSet());
        existing.stream().filter(link -> !ids.contains(link.getInterest().getId()))
                .forEachOrdered(userInterests::delete);
        selected.stream().filter(interest -> !existingIds.contains(interest.getId()))
                .map(interest -> new UserInterest(user, interest))
                .forEachOrdered(userInterests::save);
        if (update.nearbyRadiusKm() != null) {
            int radius = update.nearbyRadiusKm();
            if (radius < 1 || radius > 500) {
                throw new ResponseStatusException(BAD_REQUEST, "Choose a nearby radius from 1 to 500 km.");
            }
            user.setNearbyRadiusKm(radius);
        }
        user.rename(name);
        if (update.places() != null) {
            var places = update.places();
            String current = city(places.current());
            String past = city(places.past());
            String upcoming = city(places.upcoming());
            String wishlist = city(places.wishlist());
            var previous = places(user);
            var areas = places.areas() != null ? places.areas() : previous.areas();
            var validated = new HashMap<String, PlaceArea>();
            updateArea(validated, areas, "current", current, previous.current(), places.areas() != null);
            updateArea(validated, areas, "past", past, previous.past(), places.areas() != null);
            updateArea(validated, areas, "upcoming", upcoming, previous.upcoming(), places.areas() != null);
            updateArea(validated, areas, "wishlist", wishlist, previous.wishlist(), places.areas() != null);
            user.setPlaces(new ProfilePlaces(current, past, upcoming, wishlist, places.share(), validated));
        }
        return new Profile(mapper.userView(user), selected.stream().map(mapper::interestView)
                .sorted(Comparator.comparing(InterestView::name)).toList(), places(user), user.getNearbyRadiusKm());
    }

    @Transactional(readOnly = true)
    public List<User> nearby(String principal) {
        var caller = account(principal);
        var places = caller.getPlaces();
        var area = places == null ? null : places.areas().get("current");
        if (area == null || !places.share()) return List.of();
        return users.findNearbyMatches(caller.getId(), area.lat(), area.lng(), caller.getNearbyRadiusKm())
                .stream().map(mapper::userView).toList();
    }

    @Transactional(readOnly = true)
    public List<InterestView> interests() {
        return interests.findAllByOrderByNameAscIdAsc().stream().map(mapper::interestView).toList();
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
        List<ChatUser> people = userInterests.findMatches(caller.getId(), term, start, pageSize + 1);
        if (people.isEmpty()) {
            return new Matches(List.of(), null);
        }
        List<ChatUser> page = people.stream().limit(pageSize).toList();
        List<UUID> pageIds = page.stream().map(ChatUser::getId).toList();
        var sharedByUser = userInterests.findSharedInterests(caller.getId(), pageIds).stream()
                .collect(groupingBy(link -> link.getUser().getId(),
                        mapping(link -> mapper.interestView(link.getInterest()), toList())));
        return new Matches(page.stream().map(user -> new Match(mapper.userView(user),
                        sharedByUser.getOrDefault(user.getId(), List.of()), sharedPlaces(caller, user))).toList(),
                people.size() > pageSize ? start + pageSize : null);
    }

    String sharedTopics(UUID first, UUID second) {
        var own = userInterests.findProfileInterests(first).stream()
                .map(Interest::getId).collect(toSet());
        return userInterests.findProfileInterests(second).stream()
                .filter(interest -> own.contains(interest.getId()))
                .map(Interest::getName).sorted().collect(java.util.stream.Collectors.joining(", "));
    }

    void requireSharedInterest(UUID first, UUID second) {
        if (!userInterests.shareInterest(first, second)) {
            throw new ResponseStatusException(FORBIDDEN, "Choose someone who shares an interest with you.");
        }
    }

    @Transactional(readOnly = true)
    public boolean hasAcceptedPrivacy(String principal) {
        return users.findByUsername(principal).map(user -> user.hasAcceptedPrivacy(PRIVACY_VERSION)).orElse(false);
    }

    @Transactional
    public void acceptPrivacy(String principal, int version) {
        if (version != PRIVACY_VERSION) {
            throw new ResponseStatusException(CONFLICT, "The privacy notice has changed. Reload and review it again.");
        }
        var user = users.findLockedByUsername(principal).orElseThrow(ChatAccounts::missingProfile);
        user.acceptPrivacy(version);
    }

    ChatUser account(String principal) {
        return users.findByUsername(principal).orElseThrow(ChatAccounts::missingProfile);
    }

    private static ResponseStatusException missingProfile() {
        return new ResponseStatusException(FORBIDDEN, "No chat profile for this account.");
    }

    private Profile profile(ChatUser user) {
        List<InterestView> interests = userInterests.findProfileInterests(user.getId()).stream()
                .map(mapper::interestView).toList();
        return new Profile(mapper.userView(user), interests, places(user), user.getNearbyRadiusKm());
    }

    private static Places places(ChatUser user) {
        var places = user.getPlaces();
        return places == null ? new Places(null, null, null, null, false, Map.of())
                : new Places(places.current(), places.past(), places.upcoming(), places.wishlist(), places.share(), places.areas());
    }

    private static void updateArea(Map<String, PlaceArea> target, Map<String, PlaceArea> source,
            String category, String name, String previousName, boolean replacing) {
        var area = source.get(category);
        if (area == null || name == null || (!replacing && !name.equals(previousName))) return;
        if (!Double.isFinite(area.lat()) || Math.abs(area.lat()) > 90
                || !Double.isFinite(area.lng()) || Math.abs(area.lng()) > 180
                || area.radiusKm() < 10 || area.radiusKm() > 50) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid map area.");
        }
        target.put(category, new PlaceArea(Math.round(area.lat() * 10) / 10.0,
                Math.round(area.lng() * 10) / 10.0, area.radiusKm()));
    }

    private static Places sharedPlaces(ChatUser caller, ChatUser user) {
        var own = places(caller);
        var other = places(user);
        if (!own.share() || !other.share()) return null;
        return new Places(sameCity(own.current(), other.current()), sameCity(own.past(), other.past()),
                sameCity(own.upcoming(), other.upcoming()), sameCity(own.wishlist(), other.wishlist()), true);
    }

    private static String sameCity(String own, String other) {
        return own != null && own.equalsIgnoreCase(other) ? other : null;
    }

    private static String city(String value) {
        return value == null || value.isBlank() ? null : clean(value.strip(), 100, "City");
    }

    static String clean(String text, int length, String label) {
        if (text == null || text.isBlank() || text.length() > length || text.indexOf(0) >= 0) {
            throw new ResponseStatusException(BAD_REQUEST, label + " must contain 1 to " + length + " characters.");
        }
        return text.strip();
    }
}
