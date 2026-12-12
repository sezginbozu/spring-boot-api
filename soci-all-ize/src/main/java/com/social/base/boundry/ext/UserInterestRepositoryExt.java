package com.social.base.boundry.ext;

import com.social.base.entity.ChatUser;
import com.social.base.entity.UserInterest;

import java.util.List;
import java.util.UUID;

public interface UserInterestRepositoryExt {
    List<ChatUser> findMatches(UUID caller, String term, int offset, int limit);

    List<UserInterest> findSharedInterests(UUID caller, List<UUID> users);

    boolean shareInterest(UUID first, UUID second);
}
