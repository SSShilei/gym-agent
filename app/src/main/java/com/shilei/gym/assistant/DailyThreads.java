package com.shilei.gym.assistant;

import static com.shilei.gym.assistant.CoachTask.JSON;
import static com.shilei.gym.assistant.WeekPlanner.check;
import com.google.gson.JsonParser;
import com.shilei.gym.agent.DialogueMemory;
import com.shilei.gym.data.*;
import com.shilei.gym.data.Conversation.*;
import com.shilei.gym.training.Training;
import java.time.LocalDate;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Terminal daily cards. The task id is the join key to the business receipt and checkpoint.
 * Raw prompts, hidden reasoning, tokens, tool returns and unfinished deltas never enter this store. */
final class DailyThreads {
    static final class Header {
        int payloadVersion = 1;
        // A boundary is committed with a completed reply. Conditions are rebuilt from source turns.
        int memoryFormat, covered;
        transient String dataset;
        String taskKind, day, title, status, workoutId;
        long updated, consent, sourceVersion;
        boolean archived;
        final Set<String> dependencies = new HashSet<>();
    }
    record Turn(String question, String answer, String day, String zone) {
        Turn(String question,String answer) { this(question,answer,null,null); }
    }
    record Card(String id, long revision, Header header, String body, int bytes, List<Turn> turns) {}

    private final GymDatabase db;
    private final ConversationStore store;
    private final GymRepository repo;
    DailyThreads(GymDatabase db) {
        this.db = db;
        store = new ConversationStore(db);
        repo = new GymRepository(db);
    }

    static boolean daily(ThreadRow row) {
        try {
            var data = JsonParser.parseString(row.payload);
            return data.isJsonObject() && data.getAsJsonObject().has("taskKind");
        } catch (RuntimeException bad) { return false; }
    }
    static Header decode(ThreadRow row) {
        check(daily(row), "请打开对应的会话");
        Header h = JSON.fromJson(row.payload, Header.class);
        h.dataset=row.dataset;
        check(h.payloadVersion == 1 && ("today".equals(h.taskKind) || "review".equals(h.taskKind)
                || "four".equals(h.taskKind) || "chat".equals(h.taskKind)), "此会话需更新应用后打开");
        return h;
    }
    private static void save(Conversation c, Header h, String visible) {
        h.updated = System.currentTimeMillis();
        h.covered=h.memoryFormat=0;
        c.thread.payload = JSON.toJson(h);
        c.messages.clear();
        if (visible != null && !visible.isEmpty()) {
            MessageRow text = new MessageRow();
            text.payload = JSON.toJson(visible);
            c.messages.add(text);
        }
    }
    void begin(State source, CoachTask task, BooleanSupplier valid) {
        db.runInTransaction(() -> {
            check(valid.getAsBoolean() && repo.current(source), "任务已失效");
            if (task.threadId != null) {
                // No durable message until the complete answer passes validation.
                task.check(source,task.consent);
                if (task.threadRevision == 0) {
                    check(task.threadId.equals(task.id) && task.dialogueHistory.isEmpty()
                            && task.matches(null)
                            && store.read(source.dataset, task.id) == null, "请重新核对问题");
                } else {
                    Card previous = read(source,task.threadId,task.consent);
                    check(previous.revision == task.threadRevision && !previous.header.archived
                            && previous.header.consent == task.consent && "chat".equals(previous.header.taskKind)
                            && task.matches(previous), "会话已变化，请重新核对");
                }
                check(valid.getAsBoolean(),"任务已取消");
                return;
            }
            Conversation old = store.read(source.dataset, task.id);
            if (old != null) {
                check(task.checkpoint != null && !decode(old.thread).archived, "请重新核对任务");
                return;
            }
            store.edit(source.dataset, task.id, 0, c -> {
                Header h = new Header();
                h.taskKind = !task.review ? "today" : task.fourWeeks ? "four" : "review";
                h.day = task.day;
                h.title = !task.review ? "今日计划" : task.fourWeeks ? "近四周复盘" : "训练复盘";
                h.consent = task.consent;
                h.sourceVersion = source.version;
                h.workoutId = task.workoutId;
                h.status = "未完成";
                if (task.workoutId != null) h.dependencies.add(task.workoutId);
                if (task.fourWeeks || task.react) {
                    String start = LocalDate.parse(task.day).minusDays(task.react ? 91 : 27).toString();
                    for (Models.Session w : Training.history(source))
                        if (w.day.compareTo(start) >= 0 && w.day.compareTo(task.day) <= 0) h.dependencies.add(w.id);
                }
                save(c, h, null);
                check(valid.getAsBoolean(), "任务已取消");
            });
        });
    }
    void finish(State source, CoachTask task, BooleanSupplier valid) {
        db.runInTransaction(() -> {
            check(valid.getAsBoolean() && repo.current(source), "任务已失效");
            if (task.threadId != null) {
                task.check(source,task.consent);
                check(task.frozen() && "chat".equals(task.result.kind) && !task.result.text.isBlank(), "未收到完整答复");
                store.edit(source.dataset,task.threadId,task.threadRevision,c -> {
                    Header h = task.threadRevision == 0 ? new Header() : decode(c.thread);
                    if (task.threadRevision == 0) {
                        check(task.threadId.equals(task.id), "会话已删除");
                        h.taskKind = "chat";
                        h.title = "训练问答";
                        h.consent = task.consent;
                    }
                    check(!h.archived && "chat".equals(h.taskKind) && h.consent == task.consent, "会话已变化");
                    h.day = task.day;
                    h.status = "已答复";
                    h.memoryFormat=DialogueMemory.FORMAT;
                    h.covered=task.covered();
                    h.sourceVersion = task.version;
                    h.updated = System.currentTimeMillis();
                    c.thread.payload = JSON.toJson(h);
                    MessageRow message = new MessageRow();
                    message.payload = JSON.toJson(new Turn(task.goal,task.result.text,task.day,task.zone));
                    c.messages.add(message);
                    check(valid.getAsBoolean(), "任务已取消");
                });
                task.reply = read(source,task.threadId,task.consent);
                check(valid.getAsBoolean(), "任务已取消");
                return;
            }
            Conversation old = store.read(source.dataset, task.id);
            check(old != null, "会话已删除");
            store.edit(source.dataset, task.id, old.thread.sequence, c -> {
                Header h = decode(c.thread);
                check(!h.archived && task.consent == h.consent && h.sourceVersion == task.version
                        && "未完成".equals(h.status), "原会话已失效");
                h.status = task.review ? "已完成" : task.result.plan == null ? "已答复" : "待确认";
                save(c, h, task.result.text);
                check(valid.getAsBoolean(), "任务已取消");
            });
        });
    }
    Card read(State s, String id, long grant) {
        Conversation c = store.read(s.dataset, id);
        check(c != null, "会话已删除");
        Header h = decode(c.thread);
        List<Turn> turns = new ArrayList<>();
        boolean chat = "chat".equals(h.taskKind);
        String body = chat || c.messages.isEmpty() ? "" : JSON.fromJson(c.messages.get(0).payload, String.class);
        int bytes = (c.thread.payload + body).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if (chat && h.consent == grant) for (MessageRow message : c.messages) {
            turns.add(JSON.fromJson(message.payload,Turn.class));
            bytes += message.payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        }
        if (h.consent != grant) body = "";
        status(s,id,grant,h);
        return new Card(id, c.thread.sequence, h, body, bytes, Collections.unmodifiableList(turns));
    }
    static void status(State s,String id,long grant,Header h) {
        Models.Local receipt = s.local(CoachTask.RECEIPT, id);
        Models.Local feedback = s.local("feedback", id);
        if (h.consent != grant) h.status = "授权已变化";
        if (receipt != null) {
            h.status = "已导入";
            h.updated = Math.max(h.updated, receipt.revision);
        } else if (feedback != null && feedback.payload.startsWith("rejected/")) h.status = "已拒绝";
        else if ("待确认".equals(h.status) && CoachTask.pending(s, grant, id) == null) h.status = "预览已失效";
    }
    void manage(State s, Card card, String action, String title) {
        db.runInTransaction(() -> {
            check(repo.current(s), "数据已变化");
            if ("delete".equals(action)) {
                store.delete(s.dataset, card.id, card.revision);
                repo.clearCheckpoint(s, card.id);
                return;
            }
            store.edit(s.dataset, card.id, card.revision, c -> {
                Header h = decode(c.thread);
                if ("archive".equals(action)) h.archived = !h.archived;
                else {
                    check("rename".equals(action) && !h.archived && title != null && !title.trim().isEmpty()
                            && title.length() <= 50, "会话名需为 1 至 50 字");
                    h.title = title.trim();
                }
                h.updated = System.currentTimeMillis();
                c.thread.payload = JSON.toJson(h);
            });
        });
    }
    static void invalidate(ConversationStore store, ThreadRow row, Set<String> changed, long consent) {
        Header h = decode(row);
        if (changed == null ? h.consent == consent || h.consent == -1
                : Collections.disjoint(h.dependencies, changed)) return;
        store.edit(row.dataset, row.id, row.sequence, c -> {
            h.status = changed == null ? "授权已变化" : "相关记录已变更";
            h.dependencies.clear();
            h.workoutId = null;
            if (changed == null) h.consent = -1;
            save(c, h, null);
        });
    }
}
