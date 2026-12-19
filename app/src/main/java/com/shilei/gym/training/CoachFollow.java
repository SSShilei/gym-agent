package com.shilei.gym.training;

import com.google.gson.Gson;
import com.shilei.gym.data.Models;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.stats.TrainingStats;

import java.time.*;
import java.util.*;

import static com.shilei.gym.training.TrainingChecks.*;

/** Local, one-date decisions. No model or UI receives mutable authority over a plan. */
public final class CoachFollow {
    private CoachFollow() {}
    public static final String RECEIPT = "coachChange.v1";
    private static final String WATCH = "coachWatch.v1";
    private static final String GOAL = "coachWeek.v1";
    private static final Gson JSON = new Gson();

    public record Edit(String entryId, Integer sets, Integer reps, Integer rest) {}
    private record Decision(boolean follow, String planId, long revision, boolean changed, boolean undone,
                            String changes) {}
    private record Watch(String planId, long revision, String venue, int minutes,
                         List<String> priority, List<Edit> edits, boolean rushed, boolean timingError,
                         boolean paused, String selectedSession) {}
    private record Week(int days, boolean muted) {}

    /** Only the editor can construct a preview. Plans retained here are private detached copies. */
    public static final class Preview {
        private final String id;
        private final String dataset, today, zone, venue, summary, changes, criteria;
        private final long version, venueRevision;
        private final int minutes;
        private final List<Edit> edits;
        private final List<String> keep, explicitKeep;
        private final Map<String,Long> dependencies;
        private final Plan original, next;
        private final String previousReview;
        private final boolean changed, observing;

        private Preview(State s, Plan before, Plan after, List<Edit> edits, List<String> keep,
                        int minutes, boolean changed, Clock clock, String previousReview, String observingFrom,
                        List<String> explicitKeep) {
            this.observing = observingFrom != null;
            this.id = observing ? "observe-"+observingFrom : Models.id();
            this.dataset = s.dataset;
            this.version = s.version;
            this.today = LocalDate.now(clock).toString();
            this.zone = clock.getZone().getId();
            this.venue = venue(s);
            this.venueRevision = venueRevision(s);
            this.original = Training.copy(before, Plan.class);
            this.next = after;
            this.edits = List.copyOf(edits);
            this.keep = List.copyOf(keep);
            this.explicitKeep = List.copyOf(explicitKeep);
            this.dependencies = dependencies(s,before.day);
            this.minutes = minutes;
            if (observing) {
                int estimate = time(s,before);
                this.changes = before.day+" · 仅观察原计划，预计 "+estimate+" 分钟"
                        +(minutes > 0 && estimate > minutes ? "，预计超出观察目标" : "")
                        +"\n不应用试排修改，不改变任何日期的计划。";
            } else this.changes = describe(s,before,after,changed);
            this.criteria = criteria(after,keep,minutes);
            boolean replaces = s.local.stream().anyMatch(l -> WATCH.equals(l.kind) && before.day.equals(l.day));
            String replacement = changed ? "只改计划会结束本日旧复查。另选复查会取代它。"
                    : "确认观察会取代本日旧复查。";
            this.summary = changes+criteria+(replaces ? "\n"+replacement : "");
            this.changed = changed;
            this.previousReview = previousReview;
        }
        public String day() { return next.day; }
        public String id() { return id; }
        public String summary() { return summary; }
        public int minutes() { return minutes; }
        public boolean changed() { return changed; }
        public List<Edit> edits() { return edits; }
        public List<String> keep() { return keep; }
        public Plan plan() { return Training.copy(next,Plan.class); }
    }

    private static String venue(State s) {
        Venue v = Equipment.current(s);
        return v == null ? null : v.id;
    }

    private static long venueRevision(State s) {
        Venue current = Equipment.current(s);
        return current == null ? 0 : current.revision;
    }

    private static Plan writable(State s, String day, Clock clock) {
        checkDay(day);
        check(day.compareTo(LocalDate.now(clock).toString()) >= 0 && !s.startedDays.contains(day)
                        && !Planning.locked(s,day),
                "过去或已开练的日期不能修改计划，请返回训练");
        check(!Planning.resting(s,day),"这天已安排休息，请核对计划");
        Plan p = s.plan(day);
        check(p != null, "这天还没有正式计划，请先排课");
        check(p.venueId == null || p.venueId.equals(venue(s)), "请切换到计划指定的场地");
        return p;
    }

    private static void validate(State s, Plan p, int minutes) {
        int cap = LocalChanges.limit(s,p.day,minutes > 0 ? minutes : Integer.MAX_VALUE/60);
        check(LocalChanges.coachSeconds(s,p) <= cap*60, "超过当天时长上限，请调整方案");
        validateEntries(s,p);
    }

    private static void validateEntries(State s, Plan p) {
        Profile profile = Equipment.reachable(s);
        boolean weekday = LocalDate.parse(p.day).getDayOfWeek().getValue() <= 5;
        Set<String> excluded = new HashSet<>();
        for (Preference pref : s.preferences) {
            if (pref.enabled && pref.key.startsWith("exclude/") && p.day.compareTo(pref.fromDay) >= 0
                    && (pref.untilDay == null || p.day.compareTo(pref.untilDay) <= 0)
                    && ("all".equals(pref.scope) || (weekday ? "weekdays" : "weekends").equals(pref.scope)))
                excluded.add(pref.value);
        }
        for (Entry e : p.entries) {
            check(!excluded.contains(e.exerciseId), "计划含已排除动作，请先手动核对");
            Gear g = gear(profile,e.equipment);
            for (SetRow r : e.sets) {
                if (r.grams != null && e.load != Load.BODY)
                    check(GearWeights.allowed(g,r.grams), e.name+" 有不可用重量，请核对器械档位");
            }
        }
    }

    public static Preview preview(State s, String day, int minutes, List<Edit> edits,
                                  List<String> keep, Clock clock) {
        return preview(s,day,minutes,edits,keep,clock,null);
    }

    private static Preview preview(State s, String day, int minutes, List<Edit> edits,
                                   List<String> keep, Clock clock, String previousReview) {
        Plan before = writable(s,day,clock);
        check(minutes >= 0 && minutes <= 300 && (minutes > 0 || !edits.isEmpty()), "请选择时长或修改项");
        check(edits.size() <= before.entries.size() && keep.size() <= before.entries.size(), "请核对动作数量");
        Plan next = Training.copy(before,Plan.class);
        Set<String> locked = new LinkedHashSet<>(), edited = new HashSet<>();
        for (String id : keep) {
            State.require(before.entries,id);
            check(locked.add(id), "重复的重点动作");
        }
        for (Edit edit : edits) {
            check(edited.add(edit.entryId) && (edit.sets != null || edit.reps != null || edit.rest != null),
                    "请合并同一动作的修改，并核对参数");
            Entry entry = State.require(before.entries,edit.entryId);
            check(entry.supersetId == null && entry.sets.stream().noneMatch(r -> r.dropId != null),
                    "组合训练或递减组请在编辑器调整");
            check(!entry.timed || edit.reps == null, "计时动作不能设置次数");
            PlanFill.Draft draft = new PlanFill.Draft(s,before,entry.id);
            if (edit.sets != null) draft.resize(edit.sets);
            if (edit.reps != null) draft.fill(PlanFill.Field.COUNT,edit.reps);
            if (edit.rest != null) draft.fill(PlanFill.Field.REST,edit.rest);
            Entry updated = State.require(draft.preview().result().entries,entry.id);
            next.entries.set(before.entries.indexOf(entry),updated);
        }
        if (minutes > 0) {
            minutes = LocalChanges.limit(s,day,minutes);
            Set<String> protectedIds = new HashSet<>(locked);
            if (locked.isEmpty() && next.entries.size() > 2) {
                protectedIds.add(next.entries.get(0).id);
                protectedIds.add(next.entries.get(1).id);
            }
            protectedIds.addAll(edited);
            LocalChanges.shorten(next,minutes*60,protectedIds,p -> LocalChanges.coachSeconds(s,p));
        }
        validate(s,next,minutes);
        List<String> priority = new ArrayList<>(locked);
        if (priority.isEmpty()) {
            if (minutes == 0) for (Edit e : edits) priority.add(e.entryId);
            else for (int i=0; i<Math.min(2,next.entries.size()); i++) priority.add(next.entries.get(i).id);
        }
        boolean changed = !JSON.toJson(before).equals(JSON.toJson(next));
        return new Preview(s,before,next,edits,priority,minutes,changed,clock,previousReview,null,keep);
    }

    /** Only the evidence revisions needed to invalidate a preview, never meal data or model state. */
    private static Map<String,Long> dependencies(State s, String day) {
        Map<String,Long> revisions = new HashMap<>();
        for (Session w : s.sessions) revisions.put("session/"+w.id,w.revision);
        for (Profile p : s.profiles) revisions.put("profile/"+p.id,p.revision);
        for (Preference p : s.preferences) if (p.enabled && day.compareTo(p.fromDay)>=0
                && (p.untilDay == null || day.compareTo(p.untilDay)<=0)) revisions.put("pref/"+p.id,p.revision);
        for (Local l : s.local) if (WATCH.equals(l.kind) && day.equals(l.day))
            revisions.put("watch/"+l.id,l.revision);
        return revisions;
    }

    // Rows newly created by resize or automatic warmups get fresh IDs on every preview.
    // Preserve all existing IDs and compare the actual values/order of generated rows.
    private static String comparable(Preview p) {
        Set<String> known = new HashSet<>();
        for (Entry e : p.original.entries) for (SetRow row : e.sets) known.add(row.id);
        Plan copy = p.plan();
        for (Entry e : copy.entries) for (SetRow row : e.sets) if (!known.contains(row.id)) row.id = "";
        return JSON.toJson(copy);
    }

    private static Plan currentForRebuild(State s, Preview p, Clock clock) {
        check(!p.observing && p.dataset.equals(s.dataset) && p.today.equals(LocalDate.now(clock).toString())
                && p.zone.equals(clock.getZone().getId()) && Objects.equals(p.venue,venue(s))
                && p.venueRevision == venueRevision(s) && p.dependencies.equals(dependencies(s,p.day()))
                && s.local(RECEIPT,p.id) == null, "日期、场地或训练依据已变化，请重新核对");
        Plan current = writable(s,p.day(),clock);
        check(current.id.equals(p.original.id), "目标计划已更换，请重新选择");
        return current;
    }

    /** Explicitly identify a weights-only edit. Never carry a reference by position alone. */
    public static String changedWeight(State s, Preview p, Clock clock) {
        Plan latest = Training.copy(currentForRebuild(s,p,clock),Plan.class);
        Plan old = Training.copy(p.original,Plan.class);
        old.revision = latest.revision;
        if ("manual".equals(latest.source)) old.source = latest.source;
        StringJoiner updates = new StringJoiner("\n");
        for (Entry before : old.entries) {
            Entry after = State.require(latest.entries,before.id);
            before.sets.removeIf(r -> r.automatic && r.warmup && !r.edited);
            after.sets.removeIf(r -> r.automatic && r.warmup && !r.edited);
            Set<String> loads = new LinkedHashSet<>();
            int touched=0, work=0;
            for (SetRow row : before.sets) {
                SetRow current = State.require(after.sets,row.id);
                if (!row.warmup) work++;
                if (!row.warmup && !Objects.equals(row.grams,current.grams) && current.grams!=null) {
                    row.grams = current.grams;
                    // The plan page marks a directly edited work set, unlike batch fill.
                    if (current.edited) row.edited=true;
                    touched++;
                    loads.add(java.math.BigDecimal.valueOf(current.grams,3).stripTrailingZeros().toPlainString()+" kg");
                }
            }
            if (!loads.isEmpty()) updates.add(before.name+"已改为 "+String.join("、",loads)
                    +(touched==work?"":"（"+touched+"/"+work+" 个工作组有变化）"));
        }
        check(JSON.toJson(old).equals(JSON.toJson(latest)), "动作或目标已变化，请重新选择");
        return updates.toString();
    }

    /** Re-derive a candidate against the current snapshot. No prior write token is reused.
     * A changed load is accepted only after an explicit local rerun on the new plan. */
    public static Preview rebuild(State s, Preview p, boolean acceptWeight, Clock clock) {
        Plan current = currentForRebuild(s,p,clock);
        if (acceptWeight) check(!changedWeight(s,p,clock).isEmpty(),"重量已变化，请重新核对");
        else check(JSON.toJson(p.original).equals(JSON.toJson(current)), "原计划已变化，请重新试排");
        Preview result = preview(s,p.day(),p.minutes,p.edits,p.explicitKeep,clock,p.previousReview);
        if (!acceptWeight) check(p.summary.equals(result.summary) && comparable(p).equals(comparable(result)),
                "试排结果已变化，请重新核对");
        else for (Entry e : current.entries) {
            Entry old = State.require(p.original.entries,e.id);
            Entry updated = State.require(result.next.entries,e.id);
            for (SetRow r : e.sets) if (!r.warmup && !Objects.equals(r.grams,State.require(old.sets,r.id).grams))
                check(updated.sets.stream().anyMatch(row -> r.id.equals(row.id) && Objects.equals(r.grams,row.grams)),
                        "这次试排会移除手改重量的工作组，请重新选择组数或时长");
        }
        return result;
    }

    private static Plan source(State s, Preview p, Clock clock) {
        check(p.dataset.equals(s.dataset) && p.version == s.version && p.venueRevision == venueRevision(s)
                && p.zone.equals(clock.getZone().getId()) && p.today.equals(LocalDate.now(clock).toString())
                && Objects.equals(p.venue,venue(s)), "日期、场地或数据已变化，请重新预览");
        Plan original = writable(s,p.day(),clock);
        check(JSON.toJson(p.original).equals(JSON.toJson(original)), "计划已更新，请重新预览");
        return original;
    }

    /** Observe only the current plan. The time is a comparison target, not a write constraint.
     * A second tap on this option for the same proposal uses the same independent receipt. */
    public static Preview observe(State s, Preview from, Clock clock) {
        Plan original = source(s,from,clock);
        check(s.local(RECEIPT,from.id) == null,"该方案已处理，请核对回执");
        validateEntries(s,original);
        if (from.observing) return from;
        return new Preview(s,original,Training.copy(original,Plan.class),List.of(),from.keep,
                from.minutes,false,clock,from.previousReview,from.id,from.explicitKeep);
    }

    private static int time(State s, Plan p) {
        return (LocalChanges.coachSeconds(s,p)+59)/60;
    }

    private static String values(Entry entry, boolean rest) {
        StringJoiner joined = new StringJoiner("/");
        for (SetRow r : entry.sets) if (!r.warmup) joined.add(rest ? String.valueOf(r.restSeconds)
                : r.minCount == null ? String.valueOf(r.count) : r.count+"("+r.minCount+"–"+r.maxCount+")");
        return joined.toString();
    }

    private static String describe(State s, Plan before, Plan next, boolean changed) {
        StringBuilder out = new StringBuilder(before.day).append(" · 预计 ").append(time(s,before))
                .append(" → ").append(time(s,next)).append(" 分钟");
        if (!changed) out.append("\n原计划已符合，无需修改");
        for (int i=0; i<next.entries.size(); i++) {
            Entry old = before.entries.get(i), e = next.entries.get(i);
            int count = PlanFill.groupCount(e), was = PlanFill.groupCount(old);
            String title = (i+1)+" · "+e.name;
            if (JSON.toJson(old).equals(JSON.toJson(e))) continue;
            out.append("\n").append(title);
            if (count != was) out.append("  ").append(was).append(" → ").append(count).append(" 组");
            for (boolean rest : new boolean[]{false,true}) {
                String previous = values(old,rest), current = values(e,rest);
                if (!previous.equals(current)) out.append("\n").append(rest ? "休息秒数 " : e.timed ? "动作秒数 " : "次数 ")
                        .append(previous).append(" → ").append(current);
            }
            String warmup = LocalChanges.warmups(old), updated = LocalChanges.warmups(e);
            if (!warmup.equals(updated)) out.append("\n自动热身 ").append(warmup).append(" → ").append(updated);
        }
        out.append("\n仅本日，其他动作和日期不变");
        return out.toString();
    }

    private static String criteria(Plan next, List<String> focus, int minutes) {
        StringJoiner priorities = new StringJoiner("、");
        for (int i=0; i<next.entries.size(); i++) {
            Entry e = next.entries.get(i);
            if (focus.contains(e.id)) priorities.add((i+1)+" · "+e.name+" "+PlanFill.groupCount(e)+" 组");
        }
        return "\n复查重点  "+priorities+(minutes > 0 ? " · 整场 ≤ "+minutes+" 分钟" : "");
    }

    /** Call inside GymRepository.confirm; a replay cannot enable a previously declined watch. */
    public static void apply(State s, Preview p, boolean follow, Clock clock) {
        check(p.dataset.equals(s.dataset), "数据集已变化");
        Local prior = s.local(RECEIPT,p.id);
        if (prior != null) {
            check(JSON.fromJson(prior.payload,Decision.class).follow == follow, "请查看原应用回执");
            return;
        }
        Plan original = source(s,p,clock);
        check(p.changed || follow, "原计划无需修改");
        if (p.observing) validateEntries(s,original);
        else validate(s,p.next,p.minutes);
        Plan stored = p.changed ? Training.applyPlan(s,p.next) : original;
        s.local.removeIf(l -> WATCH.equals(l.kind) && (p.day().equals(l.day) || l.id.equals(p.previousReview)));
        long expiry = monday(LocalDate.parse(p.day())).plusWeeks(2).atStartOfDay(clock.getZone())
                .toInstant().toEpochMilli();
        if (follow) {
            Watch watch = new Watch(stored.id,stored.revision,p.venue,p.minutes,p.keep,
                    p.changed ? p.edits : List.of(),false,false,false,null);
            save(s,WATCH,p.id,p.day(),JSON.toJson(watch)).expiresAt = expiry;
        }
        String changes = p.changes+(follow ? p.criteria : "");
        Decision decision = new Decision(follow,stored.id,stored.revision,p.changed,false,changes);
        save(s,RECEIPT,p.id,p.day(),JSON.toJson(decision)).expiresAt = expiry;
    }

    public static String receipt(State s, String id) {
        Local l = s.local(RECEIPT,id);
        if (l == null) return "";
        Decision d = JSON.fromJson(l.payload,Decision.class);
        if (d.undone) return l.day+" · 修改已撤销，复查已结束";
        Local watch=s.local(WATCH,id);
        String outcome=!d.follow ? "没有新增跟进。" : watch==null ? "复查已结束。"
                : JSON.fromJson(watch.payload,Watch.class).paused ? "已暂停复查。" : "本次训练后在本机复查一次。";
        return d.changes+"\n"+(d.changed ? "修改已应用。" : "原计划保持不变。")+outcome;
    }

    public static boolean undoAvailable(State s, Preview p, Clock clock) {
        Local receipt=s.local(RECEIPT,p.id());
        if (!p.changed || receipt==null || receipt.expiresAt<=clock.millis() || !p.dataset.equals(s.dataset)
                || !p.zone.equals(clock.getZone().getId()) || p.day().compareTo(LocalDate.now(clock).toString())<0
                || Planning.locked(s,p.day()) || s.startedDays.contains(p.day())) return false;
        Plan plan=s.plan(p.day());
        Decision decision=JSON.fromJson(receipt.payload,Decision.class);
        return plan!=null && !decision.undone && plan.id.equals(decision.planId) && plan.revision==decision.revision
                && Objects.equals(venue(s),p.venue) && venueRevision(s)==p.venueRevision
                && s.local.stream().noneMatch(l -> WATCH.equals(l.kind) && p.day().equals(l.day) && !l.id.equals(p.id));
    }

    public static void undo(State s, Preview p, Clock clock) {
        check(p.dataset.equals(s.dataset) && p.changed && p.zone.equals(clock.getZone().getId()), "不能撤销该操作");
        Local receipt = s.local(RECEIPT,p.id);
        check(receipt != null, "未找到原回执");
        Decision d = JSON.fromJson(receipt.payload,Decision.class);
        if (d.undone) return;
        Plan current = writable(s,p.day(),clock);
        check(current.id.equals(d.planId) && current.revision == d.revision
                        && Objects.equals(venue(s),p.venue) && venueRevision(s) == p.venueRevision,
                "计划或场地已改变，请手动核对");
        check(s.local.stream().noneMatch(l -> WATCH.equals(l.kind) && p.day().equals(l.day) && !l.id.equals(p.id)),
                "该日期已设置新的复查，请先核对");
        Plan restored = Training.copy(p.original,Plan.class);
        restored.revision = current.revision;
        validate(s,restored,0);
        Training.applyPlan(s,restored);
        stop(s,p.id);
        receipt.payload = JSON.toJson(new Decision(d.follow,d.planId,d.revision,d.changed,true,""));
    }

    private static Local save(State s, String kind, String id, String day, String payload) {
        Local record = new Local();
        record.kind = kind;
        record.id = id;
        record.day = day;
        record.payload = payload;
        s.local.add(record);
        return record;
    }

    public record Review(String id, String day, String summary, boolean ready, int minutes,
                         String sessionId, String nextDay, boolean canRetry) {}

    /** Only for a separately authorized new turn. Never trust a rendered card, its text
     * or a caller-supplied retry flag as evidence. All criteria come from the current watch. */
    public record ReviewFacts(int targetMinutes, long elapsedSeconds, boolean prioritiesCompleted) {}

    public static ReviewFacts reviewFacts(State s, Review r, Clock clock) {
        if (r == null || !r.ready || !r.canRetry || r.sessionId == null) return null;
        Local record = s.local(WATCH,r.id);
        if (record == null || !record.day.equals(r.day)) return null;
        for (Review current : reviews(s,clock,record.day,true)) {
            if (!current.canRetry || !current.id.equals(r.id) || current.minutes != r.minutes
                    || !current.nextDay.equals(r.nextDay) || !r.sessionId.equals(current.sessionId)) continue;
            Session session = State.require(s.sessions,current.sessionId);
            // canRetry requires a reliable timer and every expected working group, including
            // the focal exercises. Round up in the same way as the on-device review.
            return new ReviewFacts(current.minutes,(session.endedAt-session.startedAt-1)/1000+1,true);
        }
        return null;
    }

    public static List<Review> reviews(State s, Clock clock) {
        return reviews(s,clock,null,true);
    }

    /** Lightweight read-only report for a single training date. Feasibility of a new proposal
     * is checked when the coach opens, off the UI thread, never while drawing calendar rows. */
    public static List<Review> reviewsFor(State s, String day, Clock clock) {
        checkDay(day);
        return reviews(s,clock,day,false);
    }

    private static List<Session> candidates(State s, Local record, Watch watch) {
        List<Session> matching = new ArrayList<>();
        for (Session w : s.sessions)
            if (record.day.equals(w.day) && w.snapshot != null && watch.planId.equals(w.snapshot.id)
                    && TrainingStats.validSession(w)) matching.add(w);
        return matching;
    }

    private static List<Session> matches(State s, Local record, Watch watch) {
        List<Session> matches=candidates(s,record,watch);
        if(watch.selectedSession!=null)matches.removeIf(w->!watch.selectedSession.equals(w.id));
        return matches;
    }

    public record Choice(String id, String label) {}
    public static List<Choice> choices(State s,String id,Clock clock) {
        Local record=s.local(WATCH,id);
        if(record==null || record.expiresAt<=clock.millis())return List.of();
        Watch watch=JSON.fromJson(record.payload,Watch.class);
        if(watch.paused)return List.of();
        List<Choice> choices=new ArrayList<>();
        var time=java.time.format.DateTimeFormatter.ofPattern("HH:mm").withZone(clock.getZone());
        for(var w:candidates(s,record,watch)){
            String start=w.startedAt>0?time.format(Instant.ofEpochMilli(w.startedAt)):"开始时间未知";
            choices.add(new Choice(w.id,"第 "+(choices.size()+1)+" 场 · "+start+" · "
                    +TrainingStats.completedGroups(w)+" 个工作组"));
        }
        return List.copyOf(choices);
    }

    public static void associate(State s,String id,String sessionId,Clock clock) {
        check(choices(s,id,clock).stream().anyMatch(c->c.id.equals(sessionId)),"关联记录已变化，请重新核对");
        Local record=s.local(WATCH,id);
        Watch w=JSON.fromJson(record.payload,Watch.class);
        if(sessionId.equals(w.selectedSession))return;
        record.payload=JSON.toJson(new Watch(w.planId,w.revision,w.venue,w.minutes,w.priority,w.edits,
                false,false,false,sessionId));
    }

    private static List<Review> reviews(State s, Clock clock, String filterDay, boolean propose) {
        LocalDate today = LocalDate.now(clock);
        List<Review> result = new ArrayList<>();
        for (Local l : s.local) {
            if (!WATCH.equals(l.kind) || l.expiresAt <= clock.millis()) continue;
            if (filterDay != null && !filterDay.equals(l.day)) continue;
            LocalDate day = LocalDate.parse(l.day);
            Watch watch = JSON.fromJson(l.payload,Watch.class);
            if (watch.paused) continue;
            Local receipt = s.local(RECEIPT,l.id);
            if (receipt == null) continue;
            Decision decision = JSON.fromJson(receipt.payload,Decision.class);
            if (!decision.follow || decision.undone || !l.day.equals(receipt.day)
                    || !watch.planId.equals(decision.planId) || watch.revision != decision.revision) continue;
            List<Session> matching = matches(s,l,watch);
            String nextDay = day.plusWeeks(1).toString();
            Session session = matching.size() == 1 ? matching.get(0) : null;
            String detail;
            boolean ready = session != null;
            Assessment assessment = ready ? assess(watch,session,decision.changed) : null;
            if (ready) detail = assessment.detail;
            else if (matching.size() > 1) detail = "有多场对应训练，请在管理本次复查中选择场次";
            else if (watch.selectedSession!=null) detail = "已关联的训练记录不再有效，请重新核对";
            else if (today.isAfter(day)) detail = "没有找到对应的完成记录，请核对历史";
            else {
                Plan plan = s.plan(l.day);
                if (plan == null || !plan.id.equals(watch.planId) || plan.revision != watch.revision)
                    detail = "原计划有变化，无法按原方案复查";
                else {
                    StringJoiner focus = new StringJoiner("、");
                    for (String id : watch.priority) {
                        Entry e = State.require(plan.entries,id);
                        focus.add(e.name+" "+PlanFill.groupCount(e)+" 组");
                    }
                    detail = "等待训练结果 · "+focus+(watch.minutes > 0 ? " · "+watch.minutes+" 分钟内" : "");
                }
            }
            Plan next = propose ? s.plan(nextDay) : null;
            if(propose && ready && assessment.successfulTrial && nextDay.compareTo(today.toString())>=0){
                if(Planning.locked(s,nextDay))detail+="\n"+nextDay+" 已开练，只展示上次结果";
                else if(next==null)detail+="\n"+nextDay+" 尚无正式计划，排课后可重新试算";
                else if(next.venueId!=null && !next.venueId.equals(venue(s)))
                    detail+="\n下次场地不同，请先核对器械";
            }
            boolean canRetry = ready && assessment.successfulTrial && nextDay.compareTo(today.toString()) >= 0
                    && next != null && !Planning.locked(s,nextDay)
                    && (next.venueId == null || next.venueId.equals(venue(s)));
            if (canRetry) {
                try {
                    List<String> priority = mapPriorities(watch,session,next);
                    Preview trial = preview(s,nextDay,watch.minutes,List.of(),priority,clock,l.id);
                    if (!trial.changed()) {
                        canRetry = false;
                        detail += "\n"+nextDay+" 预计 "+time(s,next)+" 分钟，已在时长内，无需再改";
                    } else if (trial.minutes() != watch.minutes) {
                        canRetry = false;
                        detail += "\n下次时长上限已变化，请重新试排";
                    }
                } catch (IllegalArgumentException unavailable) {
                    canRetry = false;
                    detail += "\n下次无法沿用，请手动核对。"+unavailable.getMessage();
                }
            }
            if (canRetry) detail += "\n"+nextDay+" 还需要 "+watch.minutes+" 分钟版吗？";
            result.add(new Review(l.id,l.day,detail,ready,watch.minutes,
                    ready ? session.id : null,nextDay,canRetry));
        }
        result.sort(Comparator.comparing(Review::ready).reversed().thenComparing(Review::day));
        return List.copyOf(result);
    }

    private static boolean matchesSnapshot(Watch watch, Session w) {
        return w.snapshot.revision == watch.revision && w.day.equals(w.snapshot.day)
                && Objects.equals(w.snapshot.venueId,watch.venue);
    }

    private record Assessment(String detail, boolean successfulTrial) {}

    /** Compare the accepted plan revision to the frozen snapshot, and match actual work by source
     * identities. An extra set, replacement or skipped target cannot stand in for a planned set. */
    private static Assessment assess(Watch watch, Session w, boolean changed) {
        long elapsed = w.endedAt - w.startedAt;
        // A clock rollback can leave a positive total while an actual set lies outside it.
        boolean timed = w.startedAt > 0 && w.endedAt > w.startedAt && !watch.timingError
                && w.entries.stream().flatMap(e -> e.sets.stream()).noneMatch(r -> r.status == Status.DONE
                    && (r.completedAt < w.startedAt || r.completedAt > w.endedAt));
        StringJoiner lines = new StringJoiner("\n");
        if (!changed) lines.add("仅观察原计划，未采用调整");
        if (timed) {
            long seconds = (elapsed-1)/1000+1;
            String duration = seconds/60+" 分钟";
            if (seconds%60 > 0) duration += " "+seconds%60+" 秒";
            lines.add("记录用时 "+duration+(watch.minutes == 0 ? "" :
                    elapsed <= watch.minutes*60000L ? "，在时间内" : "，超出 "+watch.minutes+" 分钟上限"));
        } else lines.add("用时无法核对");
        if (watch.rushed) lines.add("你觉得太赶，下次建议多留余量");
        if (!matchesSnapshot(watch,w)) {
            lines.add("开练版本或场地已改变，"+(changed ? "不能归因于本次调整" : "无法按原计划比较"));
            return new Assessment(lines.toString(),false);
        }

        Map<String,Edit> edits = new HashMap<>();
        for (Edit e : watch.edits) edits.put(e.entryId,e);
        Map<String,Entry> origins = new HashMap<>();
        Map<String,Entry> sourceRows = new HashMap<>();
        for (Entry e : w.snapshot.entries) {
            origins.put(e.id,e);
            for (SetRow r : e.sets) if (!r.warmup) sourceRows.put(r.id,e);
        }
        Map<String,SetRow> rows = new HashMap<>();
        boolean executed = true;
        Set<String> duplicates = new HashSet<>();
        for (Entry actual : w.entries) {
            Entry source = origins.get(actual.sourceId);
            if (source == null || !source.exerciseId.equals(actual.exerciseId)
                    || !Objects.equals(source.equipment,actual.equipment)
                    || source.load != actual.load || source.timed != actual.timed) {
                executed = false;
                continue;
            }
            for (SetRow row : actual.sets) if (!row.warmup) {
                if (sourceRows.get(row.sourceId) != source) executed = false;
                else if (rows.put(row.sourceId,row) != null) {
                    duplicates.add(row.sourceId);
                    executed = false;
                }
            }
        }
        for (Entry e : w.snapshot.entries) {
            Set<String> missing = new HashSet<>();
            for (SetRow r : e.sets) if (!r.warmup) {
                SetRow actual = rows.remove(r.id);
                if (actual == null || duplicates.contains(r.id) || !TrainingStats.validWorkSet(actual)) {
                    missing.add(r.dropId == null ? "row:"+r.id : "drop:"+r.dropId);
                    executed = false;
                    continue;
                }
                Edit edit = edits.get(e.id);
                if (edit != null && (edit.reps != null && !edit.reps.equals(actual.actualCount)
                        || edit.rest != null && edit.rest != actual.restSeconds)) executed = false;
            }
            if (watch.priority.contains(e.id)) {
                int planned = PlanFill.groupCount(e);
                lines.add(e.name+" "+(planned-missing.size())+"/"+planned+" 组");
            }
        }
        if (executed && rows.isEmpty()) lines.add("按约定完成工作组，仅核对这一次");
        else lines.add(changed ? "未完整执行本次方案，无法据此评价调整效果" : "未完整执行原计划");
        if (watch.edits.stream().anyMatch(e -> e.rest != null))
            lines.add("无法核实实际休息时长");
        return new Assessment(lines.toString(),changed && timed && elapsed <= watch.minutes*60000L &&
                !watch.rushed && executed && rows.isEmpty());
    }

    /** Rebind the priority exercises on the new date. Never reuse a position or a weight. */
    public static Preview retry(State s, String id, Clock clock) {
        Local active = s.local(WATCH,id);
        check(active != null, "复查已结束");
        Review review = reviews(s,clock,active.day,true).stream().filter(r -> r.id.equals(id) && r.canRetry)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("下次计划不可调整，请查看日期和计划"));
        Watch watch = JSON.fromJson(active.payload,Watch.class);
        Session w = State.require(s.sessions,review.sessionId);
        check(w.snapshot.revision == watch.revision, "原方案已变，请重新选择重点动作");
        Plan next = writable(s,review.nextDay,clock);
        return preview(s,review.nextDay,watch.minutes,List.of(),mapPriorities(watch,w,next),clock,id);
    }

    private static List<String> mapPriorities(Watch watch, Session w, Plan next) {
        List<String> priority = new ArrayList<>();
        for (String ref : watch.priority) {
            Entry old = State.require(w.snapshot.entries,ref);
            List<Entry> matches = new ArrayList<>();
            for (Entry e : next.entries)
                if (e.exerciseId.equals(old.exerciseId) && e.timed == old.timed && e.load == old.load
                        && Objects.equals(e.equipment,old.equipment))
                    matches.add(e);
            check(matches.size() == 1, "下次计划的"+old.name+"不唯一或已更换，请手动选择");
            priority.add(matches.get(0).id);
        }
        check(new HashSet<>(priority).size() == priority.size(), "下次重点动作重复，请手动选择");
        return priority;
    }

    public static void stop(State s, String id) {
        s.local.removeIf(l -> WATCH.equals(l.kind) && l.id.equals(id));
    }

    /** Paused tasks only expose their dates to the management sheet. Never scan training evidence. */
    public static Map<String,String> paused(State s, Clock clock) {
        Map<String,String> result = new LinkedHashMap<>();
        for(Local l:s.local) if(WATCH.equals(l.kind) && l.expiresAt>clock.millis()
                && JSON.fromJson(l.payload,Watch.class).paused) result.put(l.id,l.day);
        return result;
    }

    public static void pause(State s,String id,boolean paused,Clock clock) {
        Local l=s.local(WATCH,id);
        check(l!=null && l.expiresAt>clock.millis(),"复查已结束");
        Watch w=JSON.fromJson(l.payload,Watch.class);
        l.payload=JSON.toJson(new Watch(w.planId,w.revision,w.venue,w.minutes,w.priority,w.edits,
                w.rushed,w.timingError,paused,w.selectedSession));
    }

    public static void feedback(State s, String id, String value) {
        check("太赶".equals(value) || "计时不准".equals(value), "请选择有效反馈");
        Local l = s.local(WATCH,id);
        check(l != null, "复查已结束");
        Watch w = JSON.fromJson(l.payload,Watch.class);
        var linked=matches(s,l,w);
        check(!w.paused && linked.size() == 1,"找不到唯一的复查记录，请重新核对");
        l.payload = JSON.toJson(new Watch(w.planId,w.revision,w.venue,w.minutes,w.priority,w.edits,
                w.rushed || "太赶".equals(value),w.timingError || "计时不准".equals(value),w.paused,linked.get(0).id));
    }

    private static LocalDate monday(LocalDate day) {
        return day.with(DayOfWeek.MONDAY);
    }

    public static void goal(State s, int days, Clock clock) {
        check(days >= 0 && days <= 7, "每周应为 1 至 7 个训练日");
        LocalDate start = monday(LocalDate.now(clock));
        s.local.removeIf(l -> GOAL.equals(l.kind));
        if (days > 0) {
            Local record = save(s,GOAL,start.toString(),start.toString(),JSON.toJson(new Week(days,false)));
            record.expiresAt = start.plusWeeks(1).atStartOfDay(clock.getZone()).toInstant().toEpochMilli();
        }
    }

    private static Week week(State s, Clock clock) {
        Local target = s.local(GOAL,monday(LocalDate.now(clock)).toString());
        return target == null || target.expiresAt <= clock.millis() ? new Week(0,false)
                : JSON.fromJson(target.payload,Week.class);
    }

    public static int goalDays(State s, Clock clock) {
        return week(s,clock).days;
    }

    public static void mute(State s, Clock clock) {
        Local target = s.local(GOAL,monday(LocalDate.now(clock)).toString());
        if (target != null) target.payload = JSON.toJson(new Week(goalDays(s,clock),true));
    }

    public static String progress(State s, Clock clock) {
        String today = LocalDate.now(clock).toString();
        LocalDate monday = monday(LocalDate.now(clock));
        Week target = week(s,clock);
        if (target.days == 0 || target.muted) return "";
        String start = monday.toString(), end = monday.plusWeeks(1).toString();
        int days = target.days;
        Set<String> completed = new HashSet<>();
        for (Session w : s.sessions)
            if (w.day.compareTo(start) >= 0 && w.day.compareTo(today) <= 0 && TrainingStats.validSession(w))
                completed.add(w.day);
        int scheduled = 0;
        for (Plan plan : s.plans)
            if (plan.day.compareTo(today) >= 0 && plan.day.compareTo(end) < 0
                    && !Planning.locked(s,plan.day)) scheduled++;
        Session active = s.active();
        if (active != null && !completed.contains(active.day) && active.day.compareTo(start) >= 0
                && active.day.compareTo(end) < 0) scheduled++;
        int gap = days-completed.size()-scheduled;
        return "本周训练日 "+completed.size()+" / "+days+" · "+(completed.size() >= days ? "目标已达成"
                : "待练 "+scheduled+" 天"+(gap > 0 ? "，还差 "+gap+" 天未安排" : "，安排已覆盖目标"));
    }
}
