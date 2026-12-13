package com.shilei.gym.assistant;

import com.shilei.gym.training.PlanFill;
import com.google.gson.Gson;
import com.shilei.gym.coach.Coach;
import com.shilei.gym.agent.DialogueMemory;
import com.shilei.gym.data.*;
import com.shilei.gym.training.Training;
import static com.shilei.gym.data.Models.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Only application code assigns task identity, authorization, evidence and submission fields. */
final class CoachTask {
    static final Gson JSON = new Gson();
    static final String RECEIPT = "planReceipt";
    String id = Models.id(), dataset, day, zone, goal, checkpoint, workoutId;
    long version, consent, deadline, expires, preview = 1;
    int minutes;
    boolean review, react, weight, fourWeeks;
    List<String> excluded = new ArrayList<>();
    Coach.Result result;
    String threadId;
    List<Coach.DialogueTurn> dialogueHistory;
    transient int dialogueBefore, dialogueAfter, dialogueRound;
    transient boolean dialogueCompressed;
    private transient DialogueMemory.Window dialogueWindow;
    private transient String dialogueModel, originalQuestion;
    private transient long originalRevision;
    private transient String originalThread;
    private transient long originalConsent;
    long threadRevision;
    transient DailyThreads.Card reply;

    static CoachTask ask(State s, long consent, String question, DailyThreads.Card previous) {
        return ask(s,consent,question,previous,"deepseek-flash");
    }
    static CoachTask ask(State s, long consent, String question, DailyThreads.Card previous, String model) {
        if (consent < 0 || question == null || question.isBlank() || question.length() > Coach.DIALOGUE_QUESTION_CHARS)
            throw new IllegalArgumentException("请核对问题与云端授权");
        CoachTask task = create(s, consent, question, true, false, false, 0, List.of());
        task.prepareDialogue(previous,model);
        return task;
    }
    void prepareDialogue(DailyThreads.Card previous,String model) {
        if (dialogueWindow!=null || !review || goal.isBlank() || goal.length()>Coach.DIALOGUE_QUESTION_CHARS)
            throw new IllegalStateException("请核对本轮问答");
        threadId = previous == null ? id : previous.id();
        if (previous != null) {
            DailyThreads.Header h = previous.header();
            if (!"chat".equals(h.taskKind) || h.archived || h.consent != consent)
                throw new IllegalStateException("会话已归档或授权变化，请另建会话");
            threadRevision = previous.revision();
            if (h.dataset!=null && !dataset.equals(h.dataset))
                throw new IllegalStateException("数据集已变化，请重新打开会话");
        }
        originalQuestion=goal;
        originalRevision=threadRevision;
        originalThread=threadId;
        originalConsent=consent;
        dialogueModel=model;
        dialogueWindow=select(previous);
        dialogueHistory=messages(dialogueWindow.recent());
        dialogueBefore=dialogueWindow.before();
        dialogueAfter=dialogueWindow.after();
        dialogueRound=dialogueWindow.covered()+dialogueHistory.size()+1;
        dialogueCompressed=dialogueWindow.compressed();
    }

    private static List<Coach.DialogueTurn> messages(List<DialogueMemory.Turn> history) {
        List<Coach.DialogueTurn> result=new ArrayList<>(history.size());
        for(var turn:history) result.add(new Coach.DialogueTurn(turn.question(),turn.answer()));
        return Collections.unmodifiableList(result);
    }
    private DialogueMemory.Window select(DailyThreads.Card previous) {
        List<DialogueMemory.Turn> turns=new ArrayList<>();
        int covered=0;
        if (previous!=null) {
            if (previous.header().memoryFormat==DialogueMemory.FORMAT) covered=previous.header().covered;
            for (var t:previous.turns()) turns.add(new DialogueMemory.Turn(t.question(),t.answer(),t.day(),t.zone()));
        }
        return DialogueMemory.select(turns,covered,goal,LocalDate.parse(day),zone,
                (summary,recent)->Coach.estimateDialogue(dialogueModel,goal,summary,messages(recent)));
    }
    boolean matches(DailyThreads.Card current) {
        return frozen() && dialogueWindow.equals(select(current));
    }
    boolean frozen() {
        return dialogueWindow!=null && Objects.equals(originalQuestion,goal) && originalRevision==threadRevision
                && Objects.equals(originalThread,threadId) && originalConsent==consent
                && messages(dialogueWindow.recent()).equals(dialogueHistory);
    }
    int covered() {return dialogueWindow==null ? 0 : dialogueWindow.covered();}
    String dialoguePreview() {
        StringBuilder text=new StringBuilder("\n预计输入约 ").append(dialogueAfter).append(" token");
        if (covered()>0) text.append("\n前 ").append(covered()).append(" 轮已在本机整理。");
        if (!dialogueWindow.summary().isEmpty()) text.append("\n").append(dialogueWindow.summary());
        if (!dialogueHistory.isEmpty()) text.append("\n近期完整问答 · ").append(dialogueHistory.size()).append(" 轮");
        for (var turn:dialogueHistory)
            text.append("\n用户：").append(turn.question()).append("\n教练：").append(turn.answer());
        return text.toString();
    }

    static CoachTask create(State s, long consent, String goal, boolean review, boolean react,
            boolean weight, int minutes, List<String> excluded) {
        CoachTask task = new CoachTask();
        task.dataset = s.dataset;
        task.version = s.version;
        task.consent = consent;
        task.zone = ZoneId.systemDefault().getId();
        LocalDate date = LocalDate.now();
        task.day = date.toString();
        task.expires = date.plusDays(1).atStartOfDay(ZoneId.of(task.zone)).toInstant().toEpochMilli();
        task.deadline = System.currentTimeMillis() + 45000;
        task.goal = goal;
        task.review = review;
        task.react = !review && react;
        task.weight = !review && weight;
        task.excluded.addAll(excluded);
        if (goal.length() > 1000 || minutes < 0 || minutes > 300)
            throw new IllegalArgumentException("请检查指令和时长，最多 300 分钟");
        task.minutes = minutes;
        if (!review) {
            Matcher time = Pattern.compile("(?:今天|本次|这次|全程|总时长|总共|限时)\\s*"
                    + "(?:训练|最多|只有|只练|控制在|不超过|有|练|不超|为|约|安排|用时|\\s)*"
                    + "(?:([0-9]{1,4})\\s*分钟|(半小时))").matcher(goal);
            while (time.find()) task.limit(time.group(1) == null ? 30 : Integer.parseInt(time.group(1)));
            for (Preference p : task.preferences(s))
                if ("minutes".equals(p.key)) task.limit(Integer.parseInt(p.value));
                else if(p.key.startsWith("exclude/") && !task.excluded.contains(p.value))task.excluded.add(p.value);
        }
        task.check(s, consent);
        return task;
    }
    private void limit(int value) {
        if (value <= 0 || value > 300) throw new IllegalArgumentException("时长应为 1 至 300 分钟");
        minutes = minutes == 0 ? value : Math.min(value, minutes);
    }
    static String manualReason(State s, String day) {
        if (com.shilei.gym.training.Planning.resting(s, day))
            return "今天已安排休息。若要改练，请先在计划页修改休息安排。";
        Plan plan = s.plan(day);
        if (plan != null && plan.entries.stream().anyMatch(e ->
                s.exercises.stream().anyMatch(x -> x.id.equals(e.exerciseId))))
            return "今日计划含自建动作，已保留在本机。请在计划页手动调整。";
        return null;
    }
    void check(State s, long permission) {
        if (!dataset.equals(s.dataset) || version != s.version || consent != permission
                || !day.equals(LocalDate.now().toString()) || System.currentTimeMillis() >= expires
                || !zone.equals(ZoneId.systemDefault().getId()))
            throw new IllegalStateException("授权、日期或来源记录已变化，请重新生成");
        if (!review && (s.startedDays.contains(day) || s.local("started", day) != null || s.sessions.stream().anyMatch(w -> day.equals(w.day))))
            throw new IllegalStateException("今天已经开练，请手动调整本场");
        String reason = review ? null : manualReason(s, day);
        if (reason != null) throw new IllegalStateException(reason);
    }
    List<Preference> preferences(State s) {
        boolean weekday = LocalDate.parse(day).getDayOfWeek().getValue() <= 5;
        List<Preference> active = new ArrayList<>();
        for (Preference p : s.preferences) {
            if (p.enabled && p.fromDay.compareTo(day) <= 0 && (p.untilDay == null || p.untilDay.compareTo(day) >= 0)
                    && ("all".equals(p.scope) || (weekday ? "weekdays" : "weekends").equals(p.scope)))
                active.add(p);
        }
        active.sort(Comparator.comparing(p -> p.id));
        return active;
    }
    static String latestWeight(State s) {
        return s.measurements.stream().filter(m -> "体重".equals(m.metric))
                .max(Comparator.comparingLong(m -> m.measuredAt))
                .map(m -> m.day + " 体重 " + m.value + " g").orElse("无体重记录");
    }
    Coach.Input input(State s) {
        Coach.Input in = new Coach.Input();
        in.day = day;
        in.zone = zone;
        in.dataset = dataset;
        in.version = version + "/" + consent;
        in.taskId = id;
        in.instruction = goal;
        in.review = review;
        in.react = react;
        in.allowWeight = weight;
        in.checkpoint = checkpoint;
        if (threadId != null) {
            in.dialogue = true;
            in.dialogueHistory = dialogueHistory;
            in.dialogueSummary = dialogueWindow==null ? null : dialogueWindow.summary();
            return in;
        }
        if (review) {
            List<Session> history = Training.history(s);
            if (history.isEmpty()) throw new IllegalStateException("没有已完成的训练可复盘");
            if (fourWeeks) {
                in.context = historySummary(s, LocalDate.parse(day));
                return in;
            }
            Session w = workoutId == null ? history.stream().filter(CoachTask::effective).findFirst()
                    .orElseThrow(() -> new IllegalStateException("没有包含工作组的训练可复盘"))
                    : history.stream().filter(x -> workoutId.equals(x.id) && effective(x)).findFirst()
                    .orElseThrow(() -> new IllegalStateException("所选场次已变化，请重新选择"));
            workoutId = w.id;
            Map<String,Exercise> library = new HashMap<>();
            for (Exercise x : Training.exercises(new State())) library.put(x.id, x);
            StringBuilder facts = new StringBuilder(w.day + " 已完成工作组，重量单位为克。");
            for (Entry e : w.entries) {
                Exercise x = library.get(e.exerciseId);
                if (x == null || e.timed != x.timed || e.load != x.load) continue;
                for (SetRow row : e.sets) {
                    if (row.warmup || row.status != Status.DONE) continue;
                    facts.append(x.name).append(' ').append(row.actualCount).append(x.timed ? "秒" : "次");
                    if (row.actualGrams != null) facts.append(' ').append(x.load).append(' ').append(row.actualGrams);
                    facts.append('。');
                }
            }
            if (facts.indexOf("。") == facts.lastIndexOf("。"))
                throw new IllegalStateException("所选场次没有可分享的内置动作工作组");
            in.context = facts.toString();
        } else {
            Set<String> blocked = new HashSet<>(excluded);
            for (Exercise custom : s.exercises) blocked.add(custom.id);
            for (Exercise x : Training.search(s, "", "", "")) if (!blocked.contains(x.id)) in.exercises.add(x);
            if (in.exercises.isEmpty()) throw new IllegalArgumentException("没有可用动作，请检查器械和排除项");
            in.plan = s.plan(day);
            in.preferences = preferences(s);
            in.preferences.removeIf(p -> !"minutes".equals(p.key));
            in.context = (minutes > 0 ? "含热身和换器械，最多 " + minutes + " 分钟。" : "")
                    + (weight ? latestWeight(s) : "");
        }
        return in;
    }

    static boolean effective(Session w) {
        return w.phase == Phase.COMPLETED && w.entries.stream().anyMatch(e -> e.sets.stream()
                .anyMatch(r -> !r.warmup && r.status == Status.DONE && r.actualCount != null));
    }

    static String historySummary(State state, LocalDate end) {
        String start = end.minusDays(27).toString();
        Map<String, Exercise> builtIn = new HashMap<>();
        for (Exercise x : Training.exercises(new State())) builtIn.put(x.id, x);
        Map<String, int[]> counts = new TreeMap<>();
        Set<String> days = new HashSet<>();
        int sessions = 0;
        for (Session session : Training.history(state)) {
            if (session.day.compareTo(start) < 0 || session.day.compareTo(end.toString()) > 0) continue;
            boolean valid = false;
            Set<String> work = new HashSet<>();
            for (Entry e : session.entries) {
                Exercise x = builtIn.get(e.exerciseId);
                if (x == null || e.timed != x.timed || e.load != x.load) continue;
                for (SetRow r : e.sets) {
                    if (r.status != Status.DONE || r.warmup || r.actualCount == null) continue;
                    valid = true;
                    int[] stats = counts.computeIfAbsent(x.name, name -> new int[3]);
                    if (work.add(r.dropId == null ? r.id : r.dropId)) stats[0]++;
                    if (r.dropId == null && r.count != null && (e.load == Load.BODY ||
                            r.grams != null && r.grams.equals(r.actualGrams))) {
                        stats[1]++;
                        if (r.actualCount < r.count) stats[2]++;
                    }
                }
            }
            if (valid) { sessions++; days.add(session.day); }
        }
        if (sessions == 0) throw new IllegalStateException("近四周没有可分享的内置动作工作组");
        StringBuilder summary = new StringBuilder(start + " 至 " + end + " · " + days.size()
                + " 个训练日，" + sessions + " 场。各内置动作按工作组 / 同负荷可比组 / 未达目标组统计。");
        counts.forEach((name, row) -> summary.append("\n").append(name).append(" ")
                .append(row[0]).append("/").append(row[1]).append("/").append(row[2]));
        return summary.toString();
    }

    PlanFill.Draft fill(State state, String entryId) {
        State local=new State();
        local.exercises=state.exercises;
        local.profiles=state.profiles;
        local.venues=state.venues;
        local.plans.add(result.plan);
        return new PlanFill.Draft(local,result.plan,entryId);
    }

    CoachTask withTargets(State state, String entryId, int groups, Integer grams, int count, int rest) {
        var fill=fill(state,entryId);
        var first=fill.snapshot().sets.stream().filter(PlanFill::ordinary)
                .findFirst().orElseThrow(()->new IllegalArgumentException("没有可编辑的工作组"));
        fill.resize(groups);
        if (!java.util.Objects.equals(grams,first.grams)) fill.fill(PlanFill.Field.WEIGHT,grams);
        if (count!=first.count) fill.fill(PlanFill.Field.COUNT,count);
        if (rest!=first.restSeconds) fill.fill(PlanFill.Field.REST,rest);
        CoachTask copy=JSON.fromJson(JSON.toJson(this),CoachTask.class);
        copy.result.plan=fill.preview().result();
        copy.result.plan.source=result.plan.source;
        copy.result.seconds=copy.validate(state,copy.result.plan);
        return copy;
    }

    int validate(State s, Plan p) {
        if (!day.equals(p.day) || review) throw new IllegalArgumentException("任务日期不符");
        for (Entry e : p.entries) {
            if (excluded.contains(e.exerciseId)) throw new IllegalArgumentException("包含已排除动作");
            Training.warmup(s, e);
        }
        int seconds = Training.estimateSeconds(s, p);
        if (minutes > 0 && seconds > minutes * 60) throw new IllegalArgumentException("超出时长限制");
        return seconds;
    }

    Local record() {
        Local l = new Local();
        l.kind = "coachTask";
        l.id = id;
        l.day = day;
        l.expiresAt = result == null ? deadline : expires;
        l.payload = JSON.toJson(this);
        return l;
    }
    static CoachTask pending(State s, long permission) {
        return pending(s, permission, null);
    }
    static CoachTask pending(State s, long permission, String runId) {
        CoachTask latest = null;
        for (Local l : s.local) if ("coachTask".equals(l.kind) && l.expiresAt > System.currentTimeMillis()
                && (runId == null || runId.equals(l.id))) {
            try {
                CoachTask task = JSON.fromJson(l.payload, CoachTask.class);
                task.check(s, permission);
                if (l.id.equals(task.id) && (task.result != null || task.checkpoint != null)
                        && (latest == null || latest.deadline < task.deadline)) latest = task;
            } catch (RuntimeException expired) { /* Other run IDs can still be valid. */ }
        }
        return latest;
    }

    void apply(State s, long permission) {
        if (!dataset.equals(s.dataset)) throw new IllegalStateException("数据集已变化");
        if (s.local(RECEIPT, id) != null) return;
        check(s, permission);
        CoachTask saved = pending(s, permission, id);
        if (saved == null || !id.equals(saved.id) || saved.preview != preview || saved.result == null
                || !"draft".equals(saved.result.kind) || saved.result.plan == null)
            throw new IllegalStateException("预览已失效");
        Plan plan = saved.result.plan;
        if (saved.validate(s, plan) != saved.result.seconds
                || !JSON.toJson(plan).equals(JSON.toJson(result.plan)))
            throw new IllegalStateException("计划已变化，请再次预览");
        Plan applied = Training.applyPlan(s, plan);
        Local receipt = new Local();
        receipt.kind = RECEIPT;
        receipt.id = id;
        receipt.day = day;
        receipt.payload = applied.id;
        receipt.revision = System.currentTimeMillis();
        s.local.add(receipt);
        feedback(s, true);
    }
    void feedback(State s, boolean accepted) {
        Local feedback = new Local();
        feedback.kind = "feedback";
        feedback.id = id;
        feedback.day = day;
        feedback.payload = (accepted ? "adopted/" : "rejected/") + System.currentTimeMillis();
        s.local.add(feedback);
        for (Preference candidate : result.candidates) {
            Local l = new Local();
            l.kind = "preferenceCandidate";
            l.expiresAt = expires;
            l.id = candidate.id;
            l.day = day;
            l.revision = consent;
            l.payload = JSON.toJson(candidate);
            s.local.add(l);
        }
    }
}
