package com.shilei.gym.training;

import com.google.gson.Gson;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import java.time.LocalDate;
import java.util.*;
import static com.shilei.gym.training.TrainingChecks.*;

/** Offline plan editing. Drafts and previews are detached, and only apply/undo touch the transaction. */
public final class PlanFill {
    private PlanFill() {}
    private static final Gson JSON = new Gson();
    public enum Field { WEIGHT, COUNT, REST }

    public static boolean ordinary(SetRow row) {
        return !row.warmup && row.dropId == null && row.status == Status.PENDING;
    }

    /** Group a drop series by its stable parent token. */
    private static List<List<SetRow>> groups(Entry e) {
        Map<String,List<SetRow>> out = new LinkedHashMap<>();
        for (SetRow r : e.sets) if (!r.warmup)
            out.computeIfAbsent(r.dropId == null ? "row:" + r.id : "drop:" + r.dropId,
                    key -> new ArrayList<>()).add(r);
        return new ArrayList<>(out.values());
    }

    public static int groupCount(Entry e) { return groups(e).size(); }

    public static final class Draft {
        private final State seen;
        private final Plan before, plan;
        private final Entry entry;
        private final Profile equipment;
        // A resize can be reversed before confirmation, including complete drop series.
        private final Deque<List<SetRow>> removed=new ArrayDeque<>();

        public Draft(State state, Plan source, String entryId) {
            seen = state;
            checkCurrent(state, source);
            before = Training.copy(source,Plan.class);
            plan = Training.copy(source,Plan.class);
            entry = State.require(plan.entries,entryId);
            equipment = Equipment.reachable(state);
        }
        public Entry snapshot() { return Training.copy(entry,Entry.class); }

        public Integer step(Integer current,int direction) {
            return Equipment.step(equipment,entry.equipment,current,direction);
        }

        /** Only affects this entry. Removing a drop parent removes its children together. */
        public void resize(int count) {
            List<List<SetRow>> work=groups(entry);
            check(count>=1 && count<=MAX_SETS,"工作组数应为 1 至 "+MAX_SETS);
            if (count<work.size()) {
                for (int i=work.size()-1;i>=count;i--) {
                    removed.push(work.get(i));
                    entry.sets.removeAll(work.get(i));
                }
            } else if (count>work.size()) {
                int required=entry.sets.size()+count-work.size();
                int restore=count-work.size();
                for (List<SetRow> group:removed) {
                    if (restore--<=0) break;
                    required+=group.size()-1;
                }
                check(required<=MAX_SETS,"包含热身和递减段后组数超限");
                SetRow source=work.get(work.size()-1).get(0);
                for (int i=work.size();i<count;i++) {
                    if (!removed.isEmpty()) {
                        List<SetRow> group=removed.pop();
                        entry.sets.addAll(group);
                        source=group.get(0);
                        continue;
                    }
                    SetRow added=Training.target(source.grams,source.count,source.restSeconds,false);
                    added.minCount=source.minCount;
                    added.maxCount=source.maxCount;
                    entry.sets.add(added);
                }
            }
        }

        /** A missing field means untouched. An explicit null weight means unknown. */
        public void fill(Field field, Integer value) {
            check(entry.sets.stream().anyMatch(PlanFill::ordinary),"递减组请逐段修改");
            for (SetRow r : entry.sets) if (ordinary(r)) set(r,field,value);
        }
        public void edit(String setId, Field field, Integer value) {
            SetRow row=State.require(entry.sets,setId);
            check(ordinary(row),"热身或递减组请单独修改");
            set(row,field,value);
        }
        private void set(SetRow row,Field field,Integer value) {
            switch (field) {
                case COUNT -> { checkValues(entry,row.grams,value); row.count=value; }
                case REST -> {
                    check(value!=null && value>=0 && value<=3600,"休息应为 0 至 3600 秒");
                    row.restSeconds=value;
                }
                case WEIGHT -> {
                    checkValues(entry,value,row.count);
                    if (value!=null) {
                        Gear g=gear(equipment,entry.equipment);
                        check(g.enabled && (g.levels.isEmpty()
                                ? value>=g.minGrams && (g.stepGrams==0 || (value-g.minGrams)%g.stepGrams==0)
                                : value>=g.minGrams && g.levels.contains(value)),
                                "该重量不在当前器械档位，请用加减按钮选择");
                    }
                    row.grams=value;
                }
            }
        }
        public Preview preview() {
            Plan next=Training.copy(plan,Plan.class);
            Entry old=State.require(before.entries,entry.id);
            Entry edited=State.require(next.entries,entry.id);
            // Reconcile the final count with the imported range once, after all tentative edits.
            // Doing this on every +/- tap would retain a temporary overshoot after the user goes back.
            Map<String,Integer> previousCounts=new HashMap<>();
            for(SetRow original:old.sets) previousCounts.put(original.id,original.count);
            for(SetRow row:edited.sets) {
                if(!ordinary(row) || row.minCount==null || row.maxCount==null
                        || Objects.equals(previousCounts.get(row.id),row.count)) continue;
                row.minCount=Math.min(row.minCount,row.count);
                row.maxCount=Math.max(row.maxCount,row.count);
            }
            SetRow was=groups(old).get(0).get(0), now=groups(edited).get(0).get(0);
            if ((!Objects.equals(was.grams,now.grams)||!Objects.equals(was.count,now.count))
                    && (Boolean.TRUE.equals(old.warmupEnabled) || old.sets.stream().anyMatch(r -> r.automatic)))
                Training.warmup(seen,edited);
            return new Preview(seen,before,next);
        }
    }

    public static Preview rest(State state, Plan source, int seconds) {
        checkCurrent(state,source);
        check(seconds>=0 && seconds<=3600,"休息应为 0 至 3600 秒");
        Plan result=Training.copy(source,Plan.class);
        for (Entry e : result.entries) if (e.supersetId==null)
            for (SetRow row : e.sets) if (ordinary(row)) row.restSeconds=seconds;
        return new Preview(state,source,result);
    }

    private static void checkCurrent(State s, Plan p) {
        Plan current=s.plan(p.day);
        check(current!=null && current.id.equals(p.id) && current.revision==p.revision
                && JSON.toJson(current).equals(JSON.toJson(p)),"计划已变化，请重新打开");
    }

    public static final class Preview {
        private final String dataset;
        private final long version;
        private final Plan before, after;
        public final int entries, rows, seconds;
        public final List<String> removed;
        public final boolean warmupsChanged;

        private Preview(State state,Plan source,Plan result) {
            dataset=state.dataset;
            version=state.version;
            before=Training.copy(source,Plan.class);
            after=result;
            after.source="manual";
            seconds=Training.estimateSeconds(state,after);
            int moves=0, work=0;
            boolean warm=false;
            List<String> deletions=new ArrayList<>();
            for (Entry original : before.entries) {
                Entry updated=State.require(after.entries,original.id);
                Map<String,SetRow> remaining=new HashMap<>();
                for (SetRow row : updated.sets) remaining.put(row.id,row);
                int changes=0;
                List<List<SetRow>> groups=groups(original);
                for (int i=0;i<groups.size();i++) {
                    List<SetRow> series=groups.get(i);
                    if (!remaining.containsKey(series.get(0).id))
                        deletions.add(original.name+" 第 "+(i+1)+" 组"+(series.size()>1?"（含 "+series.size()+" 个递减段）":""));
                }
                for (SetRow old : original.sets) {
                    SetRow row=remaining.remove(old.id);
                    if (row==null || !Objects.equals(old.grams,row.grams)
                            || !Objects.equals(old.count,row.count) || old.restSeconds!=row.restSeconds) {
                        if (old.warmup) warm=true;
                        else if (old.dropId==null || groups.stream().anyMatch(g -> g.get(0)==old)) changes++;
                    }
                }
                for (SetRow row : remaining.values()) if (row.warmup) warm=true; else changes++;
                if (changes>0) moves++;
                work+=changes;
            }
            entries=moves;
            rows=work;
            removed=Collections.unmodifiableList(deletions);
            warmupsChanged=warm;
        }
        public String day() { return before.day; }
        public Plan result() { return Training.copy(after,Plan.class); }

        public void apply(State s) {
            check(dataset.equals(s.dataset) && version==s.version,"数据已变化，请重新打开计划");
            checkCurrent(s,before);
            check(rows>0 || warmupsChanged,"没有需要修改的组");
            Training.applyPlan(s,after);
        }

        public boolean canUndo(State s) {
            Plan current=s.plan(before.day);
            if (!dataset.equals(s.dataset) || s.version!=version+1 || current==null
                    || !current.id.equals(before.id) || current.revision!=before.revision+1) return false;
            Plan expected=result();
            expected.revision=current.revision;
            return JSON.toJson(expected).equals(JSON.toJson(current));
        }
        public void undo(State s) {
            check(canUndo(s),"计划已再次变化，不能撤销，请重新打开");
            Plan original=Training.copy(before,Plan.class);
            original.revision=s.plan(before.day).revision;
            Training.applyPlan(s,original);
        }
    }

    /** Copy targets only. A preview of a future schedule must never advance its rotation. */
    public static Plan copyToday(State s, Plan source, String today) {
        check(LocalDate.parse(source.day).isAfter(LocalDate.parse(today)),"只能复制未来计划");
        checkCurrent(s,source);
        Plan target=Training.editPlan(s,today);
        target.entries=Planning.fromPlan(source,"今日副本").entries;
        target.templateId=target.scheduleId=target.rotationSlotId=null;
        target.venueId=source.venueId;
        target.title=source.title;
        target.source="manual";
        Training.validatePlan(s,target);
        return target;
    }
}
