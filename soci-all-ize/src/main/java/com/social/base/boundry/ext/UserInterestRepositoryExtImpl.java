package com.social.base.boundry.ext;

import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.JPQLQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.social.base.entity.ChatUser;
import com.social.base.entity.QUserInterest;
import com.social.base.entity.UserInterest;

import java.util.List;
import java.util.UUID;

import static com.social.base.entity.QChatUser.chatUser;
import static com.social.base.entity.QInterest.interest;
import static com.social.base.entity.QUserInterest.userInterest;

class UserInterestRepositoryExtImpl implements UserInterestRepositoryExt {
    private final JPAQueryFactory queries;

    UserInterestRepositoryExtImpl(JPAQueryFactory queries) {
        this.queries = queries;
    }

    @Override
    public List<ChatUser> findMatches(UUID caller, String term, int offset, int limit) {
        var query = queries.select(chatUser).from(userInterest).join(userInterest.user, chatUser)
                .where(chatUser.id.ne(caller), userInterest.interest.id.in(interestIds(caller)));
        if (!term.isEmpty()) {
            var lowerTerm = Expressions.asString(term).lower();
            query.where(chatUser.username.lower().locate(lowerTerm).gt(0)
                    .or(chatUser.displayName.lower().locate(lowerTerm).gt(0)));
        }
        return query.groupBy(chatUser)
                .orderBy(userInterest.id.count().desc(), chatUser.displayName.asc(), chatUser.id.asc())
                .offset(offset).limit(limit).fetch();
    }

    @Override
    public List<UserInterest> findSharedInterests(UUID caller, List<UUID> users) {
        return queries.selectFrom(userInterest).join(userInterest.interest, interest).fetchJoin()
                .where(userInterest.user.id.in(users), interest.id.in(interestIds(caller)))
                .orderBy(interest.name.asc()).fetch();
    }

    @Override
    public boolean shareInterest(UUID first, UUID second) {
        return queries.selectOne().from(userInterest)
                .where(userInterest.user.id.eq(second), userInterest.interest.id.in(interestIds(first)))
                .fetchFirst() != null;
    }

    private static JPQLQuery<UUID> interestIds(UUID userId) {
        var mine = new QUserInterest("mine");
        return JPAExpressions.select(mine.interest.id).from(mine).where(mine.user.id.eq(userId));
    }
}
