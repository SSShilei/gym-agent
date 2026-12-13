package com.shilei.gym.training;

import static com.shilei.gym.data.Models.*;
import static com.shilei.gym.training.TrainingChecks.*;

import com.shilei.gym.body.Body;
import com.shilei.gym.data.State;
import java.math.BigDecimal;
import java.util.*;

/** Focus is shared by the table and the single-exercise view. */
public final class Workout {
    private Workout() {}

    public static boolean needsWeight(State s, String day) {
        if (s.active() != null || s.local("started", day) != null) return false;
        for (Measurement m : s.measurements)
            if (day.equals(m.day) && "体重".equals(m.metric)) return false;
        return true;
    }

    static void weigh(State s, Training.Time t, Integer grams) {
        if (grams == null) return;
        check(needsWeight(s, t.day()), "今天已称重或开练，请刷新");
        Measurement m = Body.create("体重", t.day(), BigDecimal.valueOf(grams, 3), t.wall());
        m.zone = t.zone();
        Body.save(s, m);
    }

    private static void select(Session w, Entry e, SetRow row) {
        w.focusEntryId = e.id;
        w.focusSetId = row == null ? null : row.id;
    }

    static void select(Session w, Entry e) {
        select(w, e, e.sets.stream().filter(r -> r.status == Status.PENDING).findFirst().orElse(null));
    }

    public static void focus(State s, String sessionId, String entryId) {
        Session w = Training.active(s, sessionId);
        select(w, State.require(w.entries, entryId));
        updateControls(w);
    }

    public static void focus(State s, String sessionId, String entryId, String setId) {
        Session w = Training.active(s, sessionId);
        Entry e = State.require(w.entries, entryId);
        SetRow row = State.require(e.sets, setId);
        check(row.status == Status.PENDING, "该组已处理，请选择待练组");
        select(w, e, row);
        updateControls(w);
    }

    /** Non-record controls reissue only the still-current receipt, invalidating older button captures. */
    static void updateControls(Session w) {
        boolean valid = w.lastSetId != null && Objects.equals(w.undoRevision, w.revision);
        w.revision++;
        if (valid) w.undoRevision = w.revision;
    }

    /** A drop series is one turn. Warmups precede the first round and are independent. */
    record Turn(Entry entry, SetRow row, boolean rest) {}

    private static List<List<SetRow>> turns(Entry entry) {
        List<List<SetRow>> result = new ArrayList<>();
        String previous = null;
        for (SetRow r : entry.sets) {
            if (r.warmup) continue;
            if (r.dropId == null || !r.dropId.equals(previous)) result.add(new ArrayList<>());
            result.get(result.size() - 1).add(r);
            previous = r.dropId;
        }
        return result;
    }

    static List<Turn> order(List<Entry> entries) {
        List<Turn> order = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        for (Entry first : entries) {
            List<Entry> group = new ArrayList<>();
            if (first.supersetId == null) {
                // Uncombined entries may also contain explicitly inserted warmups.
                for (int i = 0; i < first.sets.size(); i++) {
                    SetRow row = first.sets.get(i);
                    order.add(new Turn(first, row, row.dropId == null || i + 1 == first.sets.size()
                            || !row.dropId.equals(first.sets.get(i + 1).dropId)));
                }
                continue;
            }
            if (!visited.add(first.supersetId)) continue;
            for (Entry e : entries) if (first.supersetId.equals(e.supersetId)) group.add(e);
            List<List<List<SetRow>>> rounds = new ArrayList<>();
            int count = 0;
            for (Entry e : group) {
                for (SetRow row : e.sets) if (row.warmup) order.add(new Turn(e, row, true));
                List<List<SetRow>> blocks = turns(e);
                rounds.add(blocks);
                count = Math.max(count, blocks.size());
            }
            for (int round = 0; round < count; round++) {
                int start = order.size();
                for (int i = 0; i < group.size(); i++) {
                    if (round >= rounds.get(i).size()) continue;
                    for (SetRow row : rounds.get(i).get(round)) order.add(new Turn(group.get(i), row, false));
                }
                for (int i = order.size() - 1; i >= start; i--) {
                    Turn t = order.get(i);
                    if (t.row.status == Status.SKIPPED) continue;
                    order.set(i, new Turn(t.entry, t.row, true));
                    break;
                }
            }
        }
        return order;
    }

    static boolean advance(Session w, Entry entry, SetRow completed) {
        List<Turn> order = order(w.entries);
        int index = 0;
        while (index < order.size() && order.get(index).row != completed) index++;
        boolean rest = index == order.size() || order.get(index).rest;
        for (int i = 1; i <= order.size(); i++) {
            Turn t = order.get((index + i) % order.size());
            if (t.row.status == Status.PENDING) {
                select(w, t.entry, t.row);
                return rest;
            }
        }
        select(w, entry, null);
        // Finishing the final work or warmup row opens review, without starting another timer.
        if (completed.status == Status.SKIPPED && w.rest != null) {
            w.rest = null;
            timerChanged(w);
        }
        return false;
    }

    static void timerChanged(Session w) {
        w.timerVersion = w.timerVersion == null ? 1L : w.timerVersion + 1;
    }

    public static boolean checkClock(Rest r, Training.Time now) {
        if (r == null || r.boot >= 0 && now.boot() == r.boot) return false;
        return r.wallEnd - now.wall() > r.seconds * 1000L || r.boot < 0 || now.boot() < 0;
    }

    public static SetRow undo(State s, String sessionId, String entryId, String setId, long revision) {
        Session w = Training.active(s, sessionId);
        check(w.revision == revision && Objects.equals(w.undoRevision, revision)
                && Objects.equals(setId, w.lastSetId), "本场已变化，请使用纠错");
        Entry e = State.require(w.entries, entryId);
        SetRow row = State.require(e.sets, setId);
        check(row.status == Status.DONE, "该组尚未完成");
        check(w.rest == null || setId.equals(w.rest.setId), "休息所属记录已变化，请使用纠错");
        SetRow draft = Training.copy(row, SetRow.class);
        row.status = Status.PENDING;
        row.actualCount = row.actualGrams = row.effortHalf = null;
        row.effortScale = null;
        row.completedAt = 0;
        w.lastSetId = null;
        w.undoRevision = null;
        w.rest = null;
        timerChanged(w);
        select(w, e, row);
        w.revision++;
        return draft;
    }

    public static void removePending(State s, String sessionId, String entryId, String setId) {
        Session w = Training.active(s, sessionId);
        Entry e = State.require(w.entries, entryId);
        SetRow row = State.require(e.sets, setId);
        check(row.status == Status.PENDING, "只能移除待做组");
        if (e.sets.size() == 1) {
            withdraw(s, sessionId, entryId);
            return;
        }
        if (w.focusSetId == null || setId.equals(w.focusSetId)) {
            row.status = Status.SKIPPED;
            advance(w, e, row);
        }
        e.sets.remove(row);
        w.revision++;
    }

    public static void withdraw(State s, String sessionId, String entryId) {
        Session w = Training.active(s, sessionId);
        Entry e = State.require(w.entries, entryId);
        SetRow last = null;
        for (SetRow r : e.sets) if (r.status == Status.PENDING) {
            r.status = Status.SKIPPED;
            r.withdrawn = true;
            last = r;
        }
        check(last != null, "没有待做组");
        advance(w, e, last);
        w.revision++;
    }

    public static void restore(State s, String sessionId, String entryId) {
        Session w = Training.active(s, sessionId);
        Entry e = State.require(w.entries, entryId);
        boolean changed = false;
        for (SetRow r : e.sets) if (Boolean.TRUE.equals(r.withdrawn) && r.status == Status.SKIPPED) {
            r.status = Status.PENDING;
            r.withdrawn = null;
            changed = true;
        }
        check(changed, "没有撤下的组");
        select(w, e);
        w.revision++;
    }

    public static void addEntry(State s, String sessionId, Entry target) {
        Session w = Training.active(s, sessionId);
        check(w.entries.size() < MAX_ENTRIES, "本场动作数已达上限");
        Plan plan = new Plan();
        plan.day = w.day;
        plan.entries.add(target);
        Training.validatePlan(s, plan);
        checkFrozen(w, target.equipment);
        Entry e = Training.copy(target, Entry.class);
        e.id = id();
        for (SetRow row : e.sets) row.id = id();
        w.entries.add(e);
        select(w, e);
        w.revision++;
    }

    public static void move(State s, String sessionId, String entryId, int toIndex) {
        Session w = Training.active(s, sessionId);
        check(toIndex >= 0 && toIndex < w.entries.size(), "动作位置无效");
        Entry e = State.require(w.entries, entryId);
        w.entries.remove(e);
        w.entries.add(toIndex, e);
        w.revision++;
    }

    /** A change to grouping must not reinterpret already recorded performances. */
    private static void requireUnstarted(Entry e) {
        check(e.sets.stream().anyMatch(r -> !r.warmup && r.status==Status.PENDING)
                && e.sets.stream().noneMatch(r -> !r.warmup && r.status!=Status.PENDING),
                "仅可组合尚未开始的工作组");
    }

    public static void pair(State s,String sessionId,String entryId,String nextId) {
        Session w=Training.active(s,sessionId);
        Entry first=State.require(w.entries,entryId);
        requireUnstarted(first);
        if (nextId==null) {
            String group=first.supersetId;
            check(group!=null,"该动作没有超级组");
            for (Entry e:w.entries) if (group.equals(e.supersetId)) requireUnstarted(e);
            for (Entry e:w.entries) if (group.equals(e.supersetId)) e.supersetId=null;
        } else {
            Entry other=State.require(w.entries,nextId);
            check(first.supersetId==null && other.supersetId==null &&
                    w.entries.indexOf(other)==w.entries.indexOf(first)+1,"请先解除已有组合或重新确认动作顺序");
            requireUnstarted(other);
            first.supersetId=other.supersetId=id();
        }
        w.revision++;
    }

    public static void addDrop(State s,String sessionId,String entryId,String rowId,SetRow input) {
        Session w=Training.active(s,sessionId);
        Entry e=State.require(w.entries,entryId);
        SetRow source=State.require(e.sets,rowId);
        check(!source.warmup && source.status==Status.PENDING && !input.warmup,"请选择待练工作组");
        check(e.sets.size()<MAX_SETS,"本动作组数已达上限");
        checkRow(e,input,false);
        if (source.dropId==null) source.dropId=id();
        SetRow segment=Training.target(input.grams,input.count,input.restSeconds,false);
        segment.dropId=source.dropId;
        e.sets.add(e.sets.indexOf(source)+1,segment);
        w.revision++;
    }

    public static void splitDrop(State s,String sessionId,String entryId,String rowId) {
        Session w=Training.active(s,sessionId);
        Entry e=State.require(w.entries,entryId);
        String group=State.require(e.sets,rowId).dropId;
        check(group!=null && e.sets.stream().filter(row -> group.equals(row.dropId))
                .allMatch(row -> row.status==Status.PENDING),"只能拆分尚未开始的递减组");
        for (SetRow row:e.sets) if (group.equals(row.dropId)) row.dropId=null;
        w.revision++;
    }

    public static void note(State s, String sessionId, String setId, String text) {
        Session w = Training.active(s, sessionId);
        check(text == null || text.length() <= 500, "备注请控制在 500 字内");
        if (setId == null) w.note = text;
        else State.require(Training.owner(w, setId).sets, setId).note = text;
        w.revision++;
    }
}
