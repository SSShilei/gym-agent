package com.shilei.gym.assistant;

import static com.shilei.gym.assistant.CoachTask.JSON;
import static com.shilei.gym.assistant.WeekPlanner.check;
import static com.shilei.gym.agent.WeekSurvey.Key.*;
import static com.shilei.gym.data.Conversation.*;
import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.agent.WeekSurvey.*;
import com.shilei.gym.assistant.WeekPlanner.Draft;
import com.shilei.gym.data.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

/** Persistent assistant sessions. No prompt, request, raw model response or credential is retained. */
public final class WeekSessions {
    static final AtomicBoolean BUSY = new AtomicBoolean();
    public static boolean isRunning() { return BUSY.get(); }

    static final class Header {
        String title = "安排一周", zone, monday, current, run, status = "答题";
        Key question;
        int schema = WeekSurvey.VERSION;
        long created, updated, answers, appliedAt;
        String firstWrittenDay, receipt;
        boolean archived;
        WeekInline inline;
    }
    static final class Run {
        String id = Models.id(), status = "生成中", config = "single-1";
        long version, consent, deadline;
        int requests, prompt, completion, unknown;
    }
    record Message(String role, String text, String draftId, long consent) {}
    record Summary(String id, long revision, Header header) {}
    record View(String dataset, String id, long revision, Header header, WeekSurvey survey,
                Draft draft, List<Message> messages, List<Draft> versions, long before, long bytes) {}
    record Page(List<Message> messages, long before) {}

    private final GymDatabase db;
    private final ConversationStore store;
    private final Clock clock;
    private final LongSupplier permission;

    WeekSessions(GymDatabase db, Clock clock, LongSupplier permission) {
        this.db = db;
        store = new ConversationStore(db);
        this.clock = clock;
        this.permission = permission;
    }

    private static Header header(Conversation c) {
        return JSON.fromJson(c.thread.payload, Header.class);
    }
    private static WeekSurvey survey(Conversation c) {
        List<Answer> list = new ArrayList<>();
        for (AnswerRow row : c.answers) list.add(JSON.fromJson(row.payload, Answer.class));
        return new WeekSurvey(list);
    }
    private static void append(Conversation c, String role, String text, Draft d) {
        MessageRow message = new MessageRow();
        message.payload = JSON.toJson(new Message(role, text, d == null ? null : d.id, d == null ? 0 : d.consent));
        c.messages.add(message);
    }
    private void persist(Conversation c, Header h) {
        h.updated = clock.millis();
        c.thread.payload = JSON.toJson(h);
    }
    List<Summary> list(String dataset) {
        List<Summary> result = new ArrayList<>();
        for (ThreadRow row : store.list(dataset)) if (!DailyThreads.daily(row))
            result.add(new Summary(row.id, row.sequence, JSON.fromJson(row.payload, Header.class)));
        result.sort(Comparator.comparingLong((Summary row) -> row.header.updated).reversed());
        return result;
    }

    View create(State s) {
        String id = Models.id();
        return view(store.edit(s.dataset, id, 0, c -> {
            Header h = new Header();
            h.question = WEEK;
            h.zone = clock.getZone().getId();
            h.created = clock.millis();
            persist(c, h);
            append(c, "教练", WEEK.prompt, null);
        }));
    }
    View inline(State s,LocalDate monday,AssistDecision seed) {
        String id=Models.id();
        return view(store.edit(s.dataset,id,0,c->{
            c.thread.id=id;
            Header h=new Header();
            h.created=clock.millis();
            h.zone=clock.getZone().getId();
            h.monday=monday.toString();
            h.title="安排训练 · "+monday;
            h.inline=new WeekInline();
            append(c,"我","安排 "+monday+" 至 "+monday.plusDays(6)+" 的训练",null);
            if(seed!=null && seed.text().isEmpty() && seed.value().isEmpty()
                    && seed.minutes()==0 && seed.keep().isEmpty()) {
                check(seed.kind()==AssistDecision.Kind.WEEK,"请重新选择排课条件");
                stage(c,h,s,null,null);
            } else stage(c,h,s,seed,null);
            persist(c,h);
        }));
    }
    View inlineAnswer(View v,State s,AssistDecision fields,Map<Integer,String> perDay,long grant) {
        check(s.dataset.equals(v.dataset),"数据集已变化");
        return edit(v,(c,h)->{
            check(h.inline!=null && !h.inline.advanced && h.run==null && h.current==null
                    && ("答题".equals(h.status) || "核对".equals(h.status)),"周条件已变化，请重新核对");
            check(h.zone.equals(clock.getZone().getId()),"时区已变化，请重新选择周次");
            check(grant==0 || grant>0 && grant==permission.getAsLong(),"授权已变化");
            stage(c,h,s,fields,perDay);
            check(grant==0 || grant==permission.getAsLong(),"授权已变化");
        });
    }
    private void stage(Conversation c,Header h,State s,AssistDecision fields,Map<Integer,String> perDay) {
        WeekSurvey form=h.inline.apply(s,LocalDate.parse(h.monday),fields,perDay,clock);
        replaceAnswers(c,form);
        h.answers++;
        h.question=form.next(!WeekPlanner.conflicts(s,form,LocalDate.now(clock)).isEmpty());
        h.status=h.question==null?"核对":"答题";
        if(fields!=null)append(c,"我","已知条件 · "+h.inline.known(),null);
    }
    View advanced(View v) {
        return edit(v,(c,h)->{
            check(h.inline!=null && h.run==null && h.current==null,"周条件已变化，请重新核对");
            h.inline.advanced=true;
        });
    }

    private static void replaceAnswers(Conversation c,WeekSurvey form) {
        c.answers.clear();
        for(Answer item:form.all()){
            AnswerRow row=new AnswerRow();
            row.id=c.thread.id+"-"+item.key;
            row.payload=JSON.toJson(item);
            row.sequence=item.key.ordinal();
            c.answers.add(row);
        }
    }
    View open(String dataset, String id) {
        Conversation c = store.read(dataset, id);
        check(c != null && !DailyThreads.daily(c.thread), "会话已删除或类型不符");
        long consent = permission.getAsLong();
        if (c.runs.stream().anyMatch(row -> JSON.fromJson(row.payload, Run.class).consent != consent)
                || c.drafts.stream().anyMatch(row -> {
                    long grant = JSON.fromJson(row.payload, Draft.class).consent;
                    return grant != 0 && grant != consent;
                })) {
            revoke(db, consent);
            c = store.read(dataset, id);
            check(c != null, "会话已删除");
        }
        if (header(c).run != null && !isRunning()) {
            c = store.edit(dataset, id, c.thread.sequence, current ->
                    stop(current, "上次请求未完成，原单次额度不再续用。请核对后重新发送。"));
        }
        return view(c);
    }
    View reuse(State s, View previous) {
        check(previous.dataset.equals(s.dataset), "数据集已变化");
        return db.runInTransaction(() -> {
            View copy = create(s);
            Answer monday = new Answer(WEEK, LocalDate.now(clock)
                    .with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).toString());
            copy = answer(copy, s, monday, "新一周 · " + monday.value);
            for (Key key : Arrays.asList(GOAL, EXPERIENCE, AVAILABILITY, DURATION)) {
                Answer old = previous.survey.get(key);
                if (old == null) break;
                copy = answer(copy, s, JSON.fromJson(JSON.toJson(old), Answer.class), "沿用并检查 · " + old.key.prompt);
            }
            return copy;
        });
    }
    Page earlier(View v, long before) {
        return db.runInTransaction(() -> {
            List<ThreadRow> found = db.dao().readThreadRow(v.dataset, v.id);
            if (found.size() != 1 || found.get(0).sequence != v.revision)
                throw new IllegalStateException("会话已变化，请重新打开");
            List<MessageRow> rows = store.page(v.dataset, v.id, before, 21);
            List<Message> messages = new ArrayList<>();
            for (int i = Math.min(rows.size(), 20) - 1; i >= 0; i--) {
                Message m = JSON.fromJson(rows.get(i).payload, Message.class);
                if (m.consent == 0 || m.consent == permission.getAsLong()) messages.add(m);
            }
            return new Page(messages, rows.size() > 20 ? rows.get(19).sequence : 0L);
        });
    }

    private static long bytes(List<? extends Row> rows) {
        long n = 0;
        for (Row r : rows) n += r.payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        return n;
    }

    private View view(Conversation c) {
        Header h = header(c);
        Draft draft = null;
        List<Draft> versions = new ArrayList<>();
        for (DraftRow row : c.drafts) {
            Draft d = JSON.fromJson(row.payload, Draft.class);
            if (d.consent != 0 && d.consent != permission.getAsLong()) continue;
            versions.add(d);
            if (row.id.equals(h.current)) draft = d;
        }
        List<Message> messages = new ArrayList<>();
        for (int i = Math.max(0, c.messages.size() - 20); i < c.messages.size(); i++) {
            Message message = JSON.fromJson(c.messages.get(i).payload, Message.class);
            if (message.consent == 0 || message.consent == permission.getAsLong()) messages.add(message);
        }
        return new View(c.thread.dataset, c.thread.id, c.thread.sequence, h, survey(c), draft, messages, versions,
                c.messages.size() > 20 ? c.messages.get(c.messages.size() - 20).sequence : 0,
                bytes(Collections.singletonList(c.thread)) + bytes(c.messages) + bytes(c.answers)
                        + bytes(c.runs) + bytes(c.drafts));
    }

    private View edit(View v, BiConsumer<Conversation, Header> change) {
        return view(store.edit(v.dataset, v.id, v.revision, c -> {
            Header h = header(c);
            check(!h.archived, "归档会话只读，请先恢复");
            change.accept(c, h);
            persist(c, h);
        }));
    }
    View rename(View v, String title) {
        check(!title.trim().isEmpty() && title.length() <= 50, "会话名需为 1 至 50 字");
        return edit(v, (c, h) -> h.title = title.trim());
    }
    View archive(View v) {
        return view(store.edit(v.dataset, v.id, v.revision, c -> {
            Header h = header(c);
            check(h.run == null, "请先取消正在运行的任务");
            h.archived = !h.archived;
            persist(c, h);
        }));
    }
    void delete(View v) { store.delete(v.dataset, v.id, v.revision); }

    View answer(View v, State s, Answer answer, String visible) {
        check(s.dataset.equals(v.dataset), "数据集已变化");
        return edit(v, (c, h) -> {
            check(h.run == null && !"已应用".equals(h.status) && !"已拒绝".equals(h.status), "会话已处理，请沿用并重新核对");
            WeekSurvey form = survey(c);
            LocalDate today = LocalDate.now(clock);
            boolean modified = form.get(answer.key) != null;
            Set<Integer> conflicts = WeekPlanner.conflicts(s, form, today);
            form.submit(answer, today, conflicts, clock.millis());
            if (answer.key == WEEK) {
                h.zone = clock.getZone().getId();
                h.monday = answer.value;
                h.inline = null;
            }
            if(h.inline!=null)h.inline.advanced=true;
            if (answer.key == EXISTING) {
                answer.items.clear();
                for (int i : conflicts) answer.items.add(WeekPlanner.baseline(s, form.date(i).toString()));
            }
            h.answers++;
            h.current = null;
            replaceAnswers(c,form);
            append(c, "我", (modified ? "已修改 · " : "") + visible, null);
            h.question = form.next(!WeekPlanner.conflicts(s, form, today).isEmpty());
            h.status = h.question == null ? "核对" : "答题";
            append(c, "教练", h.question == null ? "请核对条件。你也可以手动排课。" : h.question.prompt, null);
        });
    }

    View reject(View v) {
        return edit(v, (c,h) -> {
            check(h.run == null && h.current != null && "待确认".equals(h.status), "此版本已处理");
            h.status = "已拒绝";
            append(c, "我", "暂不采用本次计划，原安排不变", v.draft);
        });
    }

    View review(View v) {
        return edit(v, (c, h) -> {
            check(h.run == null && !"已应用".equals(h.status) && !"已拒绝".equals(h.status), "会话已处理，请沿用并重新核对");
            h.current = null;
            h.status = "核对";
        });
    }
    View explain(View v, String explanation) {
        return edit(v, (c, h) -> {
            append(c, "我", "为什么这样安排？", null);
            append(c, "本地分析", explanation, v.draft);
        });
    }
    View start(View v, Run run, String text) {
        return edit(v, (c, h) -> {
            check(h.run == null && run.consent > 0 && run.consent == permission.getAsLong(), "授权无效");
            h.run = run.id;
            h.status = "生成中";
            RunRow row = new RunRow();
            row.id = run.id;
            row.sequence = c.runs.size() + 1;
            row.payload = JSON.toJson(run);
            c.runs.add(row);
            append(c, "我", text, null);
        });
    }
    private static RunRow running(Conversation c, Header h) {
        for (RunRow row : c.runs) if (row.id.equals(h.run)) return row;
        throw new IllegalStateException("请求已失效");
    }
    private void stop(Conversation c, String reason) {
        Header h = header(c);
        RunRow row = running(c, h);
        Run run = JSON.fromJson(row.payload, Run.class);
        run.status = "未完成";
        row.payload = JSON.toJson(run);
        h.run = null;
        h.status = h.current == null ? "核对" : "待确认";
        append(c, "教练", reason, null);
        persist(c, h);
    }
    View fail(View v, String reason) {
        return view(store.edit(v.dataset, v.id, v.revision, c -> stop(c, reason)));
    }

    View preview(View v, Draft d, String reason, Run run, BooleanSupplier valid) {
        return edit(v, (c, h) -> {
            check(!"已应用".equals(h.status) && !"已拒绝".equals(h.status), "会话已处理，请沿用并重新核对");
            check(valid.getAsBoolean() && Objects.equals(h.current, d.parentId)
                    && h.answers == d.answers, "草案已变化，请刷新");
            check(d.consent == 0 || d.consent == permission.getAsLong(), "本次授权已撤销");
            if (run != null) {
                check(run.id.equals(h.run) && clock.millis() < run.deadline && run.consent == d.consent, "请求已失效");
                run.status = "已完成";
                running(c, h).payload = JSON.toJson(run);
                h.run = null;
            } else check(h.run == null, "请求尚未完成");
            h.status = "待确认";
            h.current = d.id;
            DraftRow row = new DraftRow();
            row.id = d.id;
            row.sequence = Math.max(c.thread.sequence + 1, c.drafts.stream()
                    .mapToLong(x -> x.sequence).max().orElse(0) + 1);
            d.preview = row.sequence;
            row.payload = JSON.toJson(d);
            c.drafts.add(row);
            append(c, "教练", reason, d);
            check(valid.getAsBoolean(), "本次任务已取消");
        });
    }

    State applyWeek(State seen, View v) {
        Draft displayed = Objects.requireNonNull(v.draft);
        check(seen.dataset.equals(v.dataset), "数据集已变化");
        String signature = displayed.id + "/" + displayed.preview + "/" + displayed.selected;
        return store.applyWeek(seen, v.id, v.revision, displayed.commitId, signature, (s, c) -> {
            Header h = header(c);
            check(!h.archived && h.run == null && displayed.id.equals(h.current)
                    && "待确认".equals(h.status), "仅能提交当前草案");
            DraftRow row = c.drafts.stream().filter(x -> x.id.equals(h.current)).findFirst().orElseThrow(
                    () -> new IllegalStateException("找不到草案"));
            Draft draft = JSON.fromJson(row.payload, Draft.class);
            check(!draft.applied && draft.answers == h.answers && draft.commitId.equals(displayed.commitId)
                    && draft.preview == displayed.preview && draft.selected.equals(displayed.selected)
                    && draft.target == displayed.target && !draft.selected.isEmpty(), "预览已失效或未选择日期");
            check(draft.consent == 0 || draft.consent == permission.getAsLong(), "本次授权已撤销");
            WeekPlanner planner = new WeekPlanner(s, survey(c), clock);
            int moves = 0, training = 0;
            for (int i : draft.selected) {
                if (planner.moves.containsKey(i)) moves++;
                if (draft.plans[i] != null) training++;
            }
            planner.apply(draft);
            draft.appliedAt = clock.millis();
            draft.receipt = (moves > 0 ? "已移动 " + moves + " 项 · 涉及 " + (moves * 2) + " 天\n" : "")
                    + "已导入 " + training + " 个训练日、" + (draft.selected.size() - training)
                    + " 个休息日 · 保留 " + (7 - draft.selected.size()) + " 天";
            h.appliedAt = draft.appliedAt;
            h.receipt = draft.receipt;
            h.firstWrittenDay = planner.day(Collections.min(draft.selected));
            draft.applied = true;
            row.payload = JSON.toJson(draft);
            h.status = "已应用";
            append(c, "我", "已确认写入 " + draft.selected.size() + " 天", draft);
            persist(c, h);
            check(draft.consent == 0 || draft.consent == permission.getAsLong(), "授权已变化");
        });
    }

    /** Called within the history edit transaction. Confirmed plans and replay receipts stay intact. */
    public static void invalidateHistory(GymDatabase db, String dataset, Set<String> changed) {
        ConversationStore store = new ConversationStore(db);
        for (ThreadRow thread : store.list(dataset)) {
            if (DailyThreads.daily(thread)) {
                DailyThreads.invalidate(store, thread, changed, -1);
                continue;
            }
            Set<String> expired = new HashSet<>();
            for (DraftRow row : db.dao().readDraftRow(dataset, thread.id)) {
                Draft draft = JSON.fromJson(row.payload, Draft.class);
                if (!Collections.disjoint(draft.historyIds, changed)) expired.add(row.id);
            }
            if (expired.isEmpty()) continue;
            store.edit(dataset, thread.id, thread.sequence, c -> {
                c.drafts.removeIf(r -> expired.contains(r.id));
                c.messages.removeIf(r -> expired.contains(JSON.fromJson(r.payload, Message.class).draftId));
                Header h = header(c);
                if (expired.contains(h.current)) {
                    h.current = null;
                    if (h.run == null && h.question == null && h.appliedAt==0) h.status = "核对";
                }
                c.thread.payload = JSON.toJson(h);
                append(c, "系统", "训练记录已更改，相关建议已清理。已确认计划保留。", null);
            });
        }
    }

    /** Called on the settings worker after a credential, consent or model change. */
    public static void revoke(GymDatabase db, long currentConsent) {
        db.runInTransaction(() -> {
            WeekSessions service = new WeekSessions(db, Clock.systemDefaultZone(), () -> currentConsent);
            String dataset = new GymRepository(db).read().dataset;
            for (ThreadRow row : service.store.list(dataset))
                if (DailyThreads.daily(row)) DailyThreads.invalidate(service.store, row, null, currentConsent);
            for (Summary summary : service.list(dataset)) {
                Conversation c = service.store.read(dataset, summary.id);
                if (c.runs.isEmpty() && c.drafts.isEmpty()) continue;
                service.store.edit(dataset, summary.id, summary.revision, data -> {
                    Header h = header(data);
                    data.runs.removeIf(r -> JSON.fromJson(r.payload, Run.class).consent != currentConsent);
                    data.drafts.removeIf(r -> {
                        Draft d = JSON.fromJson(r.payload, Draft.class);
                        return d.consent != 0 && d.consent != currentConsent;
                    });
                    data.messages.removeIf(r -> {
                        Message m = JSON.fromJson(r.payload, Message.class);
                        return m.consent != 0 && m.consent != currentConsent;
                    });
                    if (h.run != null && data.runs.stream().noneMatch(r -> r.id.equals(h.run))) h.run = null;
                    if (h.current != null && data.drafts.stream().noneMatch(r -> r.id.equals(h.current))) h.current = null;
                    if (h.current == null && h.run == null && h.question == null && h.appliedAt==0) h.status = "核对";
                    service.persist(data, h);
                });
            }
        });
    }
}
