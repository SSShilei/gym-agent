package com.shilei.gym.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import java.util.ArrayList;
import java.util.List;

/** Small versioned payloads belong to the coach module. Only visible text may be retained. */
public final class Conversation {
    public static class Row {
        @NonNull public String dataset = "", sessionId = "", id = "", payload = "";
        public long sequence;
    }
    @Entity(tableName="coach_sessions", primaryKeys={"dataset","id"},
            indices=@Index(value={"dataset","sessionId","sequence"}))
    public static final class ThreadRow extends Row {}
    @Entity(tableName="coach_answers", primaryKeys={"dataset","id"},
            indices=@Index(value={"dataset","sessionId","sequence"}))
    public static final class AnswerRow extends Row {}
    @Entity(tableName="coach_messages", primaryKeys={"dataset","id"},
            indices=@Index(value={"dataset","sessionId","sequence"}, unique=true))
    public static final class MessageRow extends Row {}
    @Entity(tableName="coach_runs", primaryKeys={"dataset","id"},
            indices=@Index(value={"dataset","sessionId","sequence"}))
    public static final class RunRow extends Row {}
    @Entity(tableName="week_drafts", primaryKeys={"dataset","id"},
            indices=@Index(value={"dataset","sessionId","sequence"}))
    public static final class DraftRow extends Row {}
    @Entity(tableName="week_receipts", primaryKeys={"dataset","id"},
            indices=@Index(value={"dataset","sessionId","sequence"}))
    public static final class ReceiptRow extends Row {}
    public ThreadRow thread = new ThreadRow();
    public List<AnswerRow> answers = new ArrayList<>();
    public List<MessageRow> messages = new ArrayList<>();
    public List<RunRow> runs = new ArrayList<>();
    public List<DraftRow> drafts = new ArrayList<>();
}
