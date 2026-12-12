package com.social.base.boundry.ext;

import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.social.base.entity.Message;

import java.util.List;
import java.util.UUID;

import static com.social.base.entity.QMessage.message;

class MessageRepositoryExtImpl implements MessageRepositoryExt {
    private final JPAQueryFactory queries;

    MessageRepositoryExtImpl(JPAQueryFactory queries) {
        this.queries = queries;
    }

    @Override
    public List<Message> findHistory(UUID conversation, Message before, int limit) {
        var query = queries.selectFrom(message).where(message.conversation.id.eq(conversation), message.sentAt.gt(Message.retentionCutoff()));
        return page(query, before, limit);
    }

    @Override
    public List<Message> searchHistory(UUID conversation, String text, Message before, int limit) {
        var query = queries.selectFrom(message).where(message.conversation.id.eq(conversation),
                message.sentAt.gt(Message.retentionCutoff()), message.deletedAt.isNull(), message.body.containsIgnoreCase(text));
        return page(query, before, limit);
    }

    private List<Message> page(JPAQuery<Message> query, Message before, int limit) {
        if (before != null) {
            query.where(message.sentAt.lt(before.getSentAt())
                    .or(message.sentAt.eq(before.getSentAt()).and(message.id.lt(before.getId()))));
        }
        return query.orderBy(message.sentAt.desc(), message.id.desc()).limit(limit).fetch();
    }

    @Override
    public boolean hasUnread(UUID conversation, UUID reader, Message lastRead) {
        var query = queries.selectOne().from(message).where(message.conversation.id.eq(conversation),
                message.sender.id.ne(reader), message.sentAt.gt(Message.retentionCutoff()), message.deletedAt.isNull());
        if (lastRead != null) {
            query.where(message.sentAt.gt(lastRead.getSentAt())
                    .or(message.sentAt.eq(lastRead.getSentAt()).and(message.id.gt(lastRead.getId()))));
        }
        return query.fetchFirst() != null;
    }
}
