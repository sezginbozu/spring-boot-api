package com.social.base.boundry.ext;

import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.social.base.entity.Conversation;
import com.social.base.entity.ChatConnection;
import static com.social.base.entity.QChatConnection.chatConnection;
import com.social.base.entity.ConversationMember;
import com.social.base.entity.QConversationMember;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.social.base.entity.QConversation.conversation;
import static com.social.base.entity.QConversationMember.conversationMember;
import static com.social.base.entity.QMessage.message;

class ConversationMemberRepositoryExtImpl implements ConversationMemberRepositoryExt {
    private final JPAQueryFactory queries;

    ConversationMemberRepositoryExtImpl(JPAQueryFactory queries) {
        this.queries = queries;
    }

    @Override
    public Optional<ConversationMember> findDirectConversation(UUID caller, UUID recipient) {
        var other = new QConversationMember("other");
        var recipientIsActive = JPAExpressions.selectOne().from(other)
                .where(other.conversation.eq(conversationMember.conversation),
                        other.user.id.eq(recipient), other.leftAt.isNull()).exists();
        return Optional.ofNullable(queries.selectFrom(conversationMember)
                .where(conversationMember.conversation.type.eq(Conversation.Type.DIRECT),
                        conversationMember.user.id.eq(caller), conversationMember.leftAt.isNull(), recipientIsActive)
                .orderBy(conversationMember.joinedAt.asc(), conversationMember.id.asc()).fetchFirst());
    }

    @Override
    public List<ConversationMember> findRecentConversations(UUID user, int offset, int limit) {
        var lastMessageAt = JPAExpressions.select(message.sentAt.max()).from(message)
                .where(message.conversation.eq(conversation));
        var activityAt = Expressions.dateTimeTemplate(Instant.class, "coalesce({0}, {1})",
                lastMessageAt, conversation.createdAt);
        var accepted = JPAExpressions.selectOne().from(chatConnection).where(
                chatConnection.conversationId.eq(conversation.id),
                chatConnection.status.eq(ChatConnection.Status.ACCEPTED),
                chatConnection.warningUntil.isNull().or(chatConnection.warningUntil.gt(Instant.now()))).exists();
        return queries.selectFrom(conversationMember).join(conversationMember.conversation, conversation).fetchJoin()
                .where(conversationMember.user.id.eq(user), conversationMember.leftAt.isNull(),
                        accepted.or(conversation.type.eq(Conversation.Type.GROUP).and(conversation.interests.isNotEmpty())))
                .orderBy(activityAt.desc(), conversation.id.desc()).offset(offset).limit(limit).fetch();
    }
}
