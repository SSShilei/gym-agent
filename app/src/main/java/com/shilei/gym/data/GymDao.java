package com.shilei.gym.data;

import androidx.room.*;
import java.util.List;

@Dao
public interface GymDao {
    @Query("SELECT * FROM records ORDER BY kind,id") List<GymRow> rows();
    @Insert void add(GymRow row);
    @Query("SELECT EXISTS(SELECT 1 FROM records WHERE kind='dataset' AND id=:dataset AND json=:version)")
    boolean current(String dataset, String version);
    @Delete void remove(GymRow row);
    @Query("DELETE FROM work WHERE sessionId=:session") void removeFacts(String session);
    @Insert void insert(Conversation.ThreadRow value);
    @Query("DELETE FROM coach_sessions WHERE dataset=:dataset AND sessionId=:id")
    void clearThreadRow(String dataset, String id);
    @Query("SELECT * FROM coach_sessions WHERE dataset=:dataset AND sessionId=:id ORDER BY sequence")
    List<Conversation.ThreadRow> readThreadRow(String dataset, String id);
    @Insert void insert(Conversation.AnswerRow value);
    @Query("DELETE FROM coach_answers WHERE dataset=:dataset AND sessionId=:id")
    void clearAnswerRow(String dataset, String id);
    @Query("SELECT * FROM coach_answers WHERE dataset=:dataset AND sessionId=:id ORDER BY sequence")
    List<Conversation.AnswerRow> readAnswerRow(String dataset, String id);
    @Insert void insert(Conversation.MessageRow value);
    @Delete void remove(Conversation.MessageRow value);
    @Delete void remove(Conversation.DraftRow value);
    @Delete void remove(Conversation.RunRow value);
    @Delete void remove(Conversation.AnswerRow value);
    @Query("SELECT EXISTS(SELECT 1 FROM records WHERE kind='dataset' AND id=:dataset)")
    boolean owns(String dataset);
    @Query("DELETE FROM coach_messages WHERE dataset=:dataset AND sessionId=:id")
    void clearMessageRow(String dataset, String id);
    @Query("SELECT * FROM coach_messages WHERE dataset=:dataset AND sessionId=:id ORDER BY sequence")
    List<Conversation.MessageRow> readMessageRow(String dataset, String id);
    @Insert void insert(Conversation.RunRow value);
    @Query("DELETE FROM coach_runs WHERE dataset=:dataset AND sessionId=:id")
    void clearRunRow(String dataset, String id);
    @Query("SELECT * FROM coach_runs WHERE dataset=:dataset AND sessionId=:id ORDER BY sequence")
    List<Conversation.RunRow> readRunRow(String dataset, String id);
    @Insert void insert(Conversation.DraftRow value);
    @Query("DELETE FROM week_drafts WHERE dataset=:dataset AND sessionId=:id")
    void clearDraftRow(String dataset, String id);
    @Query("SELECT * FROM week_drafts WHERE dataset=:dataset AND sessionId=:id ORDER BY sequence")
    List<Conversation.DraftRow> readDraftRow(String dataset, String id);
    @Insert void insert(Conversation.ReceiptRow value);
    @Query("DELETE FROM week_receipts WHERE dataset=:dataset")
    void clearReceiptRow(String dataset);
    @Query("SELECT * FROM week_receipts WHERE dataset=:dataset AND id=:id ORDER BY sequence")
    List<Conversation.ReceiptRow> readReceiptRow(String dataset, String id);
    @Query("SELECT * FROM coach_sessions WHERE dataset=:dataset ORDER BY sequence DESC")
    List<Conversation.ThreadRow> threads(String dataset);
    @Query("SELECT * FROM coach_messages WHERE dataset=:dataset AND sessionId=:id AND sequence<:before ORDER BY sequence DESC LIMIT :count")
    List<Conversation.MessageRow> page(String dataset, String id, long before, int count);
    /** Message sequences are sparse. Use the indexed order, never subtract a turn count from a sequence. */
    @Query("SELECT * FROM coach_messages WHERE dataset=:dataset AND sessionId=:id " +
            "ORDER BY sequence DESC LIMIT :count OFFSET :skip")
    List<Conversation.MessageRow> recentTurns(String dataset, String id, int skip, int count);
    final class FirstTurn { public String sessionId, payload; }
    @Query("SELECT s.sessionId AS sessionId, (SELECT m.payload FROM coach_messages m " +
            "WHERE m.dataset=s.dataset AND m.sessionId=s.sessionId ORDER BY m.sequence LIMIT 1) AS payload " +
            "FROM coach_sessions s WHERE s.dataset=:dataset AND s.id IN (:ids)")
    List<FirstTurn> firstTurns(String dataset, List<String> ids);
    @Query("SELECT COUNT(*) FROM coach_sessions WHERE dataset=:dataset")
    int conversationCount(String dataset);
    @Query("INSERT OR IGNORE INTO records(kind,id,json) VALUES ('protection','local','0')")
    void ensureProtection();
    @Query("UPDATE records SET json=CAST(json AS INTEGER)+1 WHERE kind='protection' AND id='local'")
    void bumpProtection();
    @Insert void addFact(WorkFact fact);
    @Query("SELECT * FROM work WHERE exerciseId=:exercise AND sessionId IN " +
           "(SELECT sessionId FROM work WHERE exerciseId=:exercise AND endedAt>=:since " +
           "GROUP BY sessionId ORDER BY MAX(endedAt) DESC, sessionId LIMIT 4) " +
           "ORDER BY endedAt DESC,sessionId,setId")
    List<WorkFact> recent(String exercise, long since);
}
