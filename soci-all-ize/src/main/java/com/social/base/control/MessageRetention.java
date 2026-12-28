package com.social.base.control;

import com.social.base.entity.Message;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class MessageRetention {
    static final int PAGE_SIZE = 1000;
    private final NamedParameterJdbcTemplate database;

    public MessageRetention(NamedParameterJdbcTemplate database) {
        this.database = database;
    }

    @Transactional
    public int purgeExpiredMessages(Instant cutoff) {
        var ids = database.query("""
                SELECT id FROM chat_message WHERE sent_at <= :cutoff
                ORDER BY sent_at, id LIMIT :limit FOR UPDATE SKIP LOCKED
                """, Map.of("cutoff", Timestamp.from(cutoff), "limit", PAGE_SIZE),
                (row, index) -> row.getObject("id", UUID.class));
        if (ids.isEmpty()) return 0;
        var rows = Map.of("ids", ids);
        database.update("UPDATE chat_message SET reply_to_id = NULL WHERE reply_to_id IN (:ids)", rows);
        database.update("UPDATE chat_conversation_member SET last_read_message_id = NULL WHERE last_read_message_id IN (:ids)", rows);
        return database.update("DELETE FROM chat_message WHERE id IN (:ids)", rows);
    }

    public Instant cutoff() {
        return Message.retentionCutoff();
    }
}
