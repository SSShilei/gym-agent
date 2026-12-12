package com.shilei.gym.data;

import static com.shilei.gym.data.Conversation.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Worker-thread session repository. Thread sequence is the revision, independent of evidence. */
public final class ConversationStore {
    private final GymDatabase db;
    private final GymDao dao;
    private final GymRepository gym;

    public ConversationStore(GymDatabase db) {
        this.db = db;
        dao = db.dao();
        gym = new GymRepository(db);
    }

    public List<ThreadRow> list(String dataset) { return dao.threads(dataset); }
    public List<MessageRow> page(String dataset, String sessionId, long before, int count) {
        return dao.page(dataset, sessionId, before, Math.min(100, Math.max(1, count)));
    }

    public Conversation read(String dataset, String id) {
        return db.runInTransaction(() -> {
            List<ThreadRow> rows = dao.readThreadRow(dataset, id);
            if (rows.isEmpty()) return null;
            Conversation c = new Conversation();
            c.thread = rows.get(0);
            c.answers = dao.readAnswerRow(dataset, id);
            c.messages = dao.readMessageRow(dataset, id);
            c.runs = dao.readRunRow(dataset, id);
            c.drafts = dao.readDraftRow(dataset, id);
            return c;
        });
    }

    private Conversation check(String dataset, String id, long expected) {
        Conversation c = read(dataset, id);
        if ((c == null ? 0 : c.thread.sequence) != expected)
            throw new IllegalStateException("会话已变化，请重新打开");
        return c == null ? new Conversation() : c;
    }

    public Conversation edit(String dataset, String id, long expected, Consumer<Conversation> change) {
        return db.runInTransaction(() -> {
            if (!dao.owns(dataset)) throw new IllegalStateException("数据集已变化");
            Conversation c = check(dataset, id, expected);
            Delta delta = new Delta(c);
            change.accept(c);
            save(dataset, id, expected, c, delta);
            return c;
        });
    }

    public void delete(String dataset, String id, long expected) {
        db.runInTransaction(() -> {
            check(dataset, id, expected);
            remove(dao, dataset, id);
            protect();
        });
    }

    static void clear(GymDao dao, String dataset) {
        for (ThreadRow row : dao.threads(dataset)) remove(dao, dataset, row.id);
        dao.clearReceiptRow(dataset);
    }

    private static void remove(GymDao dao, String dataset, String id) {
        dao.clearThreadRow(dataset, id);
        dao.clearAnswerRow(dataset, id);
        dao.clearMessageRow(dataset, id);
        dao.clearRunRow(dataset, id);
        dao.clearDraftRow(dataset, id);
    }

    private static <T extends Row> T bind(T row, String dataset, String id) {
        GymRepository.checkSize(row.payload);
        if (row.id.isEmpty()) row.id = Models.id();
        row.dataset = dataset;
        row.sessionId = id;
        return row;
    }

    private void protect() {
        dao.ensureProtection();
        dao.bumpProtection();
    }

    /** Only changed rows are rewritten. Snapshot strings are immutable and not copied. */
    private record Stored<T extends Row>(T row, String text, long sequence) {}
    private static <T extends Row> Map<String,Stored<T>> before(List<T> rows) {
        Map<String,Stored<T>> previous = new HashMap<>();
        for (T row : rows) previous.put(row.id, new Stored<>(row, row.payload, row.sequence));
        return previous;
    }
    private static final class Delta {
        final Map<String,Stored<AnswerRow>> answers;
        final Map<String,Stored<MessageRow>> messages;
        final Map<String,Stored<DraftRow>> drafts;
        final Map<String,Stored<RunRow>> runs;
        Delta(Conversation c) {
            answers = before(c.answers);
            messages = before(c.messages);
            drafts = before(c.drafts);
            runs = before(c.runs);
        }
    }
    private static <T extends Row> void sync(String dataset, String id, List<T> rows,
            Map<String,Stored<T>> previous, Consumer<T> remove, Consumer<T> insert) {
        List<T> writes = new ArrayList<>();
        for (T row : rows) {
            Stored<T> old = previous.remove(row.id);
            if (old != null) {
                if (old.text.equals(row.payload) && old.sequence == row.sequence) continue;
                remove.accept(old.row);
            }
            writes.add(bind(row, dataset, id));
        }
        for (Stored<T> old : previous.values()) remove.accept(old.row);
        writes.forEach(insert);
    }
    private void save(String dataset, String id, long expected, Conversation c, Delta delta) {
        dao.clearThreadRow(dataset, id);
        protect();
        c.thread.sequence = expected + 1;
        c.thread.id = id;
        dao.insert(bind(c.thread, dataset, id));
        long last = 0;
        for (MessageRow message : c.messages) {
            if (message.sequence == 0) message.sequence = Math.max(last + 1, c.thread.sequence * 1000);
            if (message.sequence <= last) throw new IllegalArgumentException("消息顺序无效");
            last = message.sequence;
        }
        sync(dataset, id, c.messages, delta.messages, dao::remove, dao::insert);
        sync(dataset, id, c.answers, delta.answers, dao::remove, dao::insert);
        sync(dataset, id, c.runs, delta.runs, dao::remove, dao::insert);
        sync(dataset, id, c.drafts, delta.drafts, dao::remove, dao::insert);
    }

    /** Validator must resolve the current draft inside the transaction and check user consent. */
    public State applyWeek(State seen, String id, long expected, String commitId, String fingerprint,
                           BiConsumer<State, Conversation> apply) {
        return db.runInTransaction(() -> {
            State now = gym.read();
            if (!now.dataset.equals(seen.dataset)) throw new IllegalStateException("数据集已变化");
            List<ReceiptRow> receipts = dao.readReceiptRow(now.dataset, commitId);
            if (!receipts.isEmpty()) {
                ReceiptRow receipt = receipts.get(0);
                if (!id.equals(receipt.sessionId) || !fingerprint.equals(receipt.payload))
                    throw new IllegalStateException("提交内容不一致");
                return now;
            }
            Conversation c = check(now.dataset, id, expected);
            if (expected <= 0) throw new IllegalArgumentException("会话不存在");
            Delta delta = new Delta(c);
            gym.write(seen, s -> apply.accept(s, c));
            save(now.dataset, id, expected, c, delta);
            ReceiptRow receipt = new ReceiptRow();
            receipt.id = commitId;
            receipt.payload = fingerprint;
            dao.insert(bind(receipt, now.dataset, id));
            return gym.read();
        });
    }
}
