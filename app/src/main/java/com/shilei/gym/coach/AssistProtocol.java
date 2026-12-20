package com.shilei.gym.coach;

import static com.shilei.gym.coach.Jsons.*;
import com.google.gson.*;
import com.shilei.gym.agent.AgentRunner;
import com.shilei.gym.agent.AgentRunner.*;
import com.shilei.gym.agent.AssistDecision;
import com.shilei.gym.agent.AssistDecision.Edit;
import com.shilei.gym.agent.AssistDecision.Kind;
import com.shilei.gym.agent.WeekSurvey;
import com.shilei.gym.data.Models.*;
import com.shilei.gym.data.State;
import com.shilei.gym.stats.TrainingStats;
import com.shilei.gym.training.MassUnit;
import com.shilei.gym.training.Planning;
import com.shilei.gym.training.CoachFollow;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/** One authorized turn. The model sees only the projection shown in preview(), never the State. */
public final class AssistProtocol implements AgentRunner.Tools, AgentRunner.Decoder<AssistDecision> {
    private static final String OVERVIEW = "training_overview";
    private static final String HISTORY = "entry_history";
    private static final String HISTORY_TAG = HISTORY + ":";
    private static final String WEEKDAYS = "一二三四五六日";
    private static final String BASE = """
            先理解用户整句、否定、插问和更正。只输出一个JSON对象，不要代码块。无写权限，不能声称已修改、已记忆或已应用。
            只问建议就简短回答，先说结论再说依据。只追问影响选择的一个未知条件。按当前列表解析“后两项”等指代，不要求重复选择已明确的对象。日期不明、同名或指代冲突先问。
            回答、追问一个必要问题、说明无解分别返回 {"kind":"ANSWER","text":"中文"}、QUESTION、INFEASIBLE。
            仅当询问未完成的原因是时间不足还是体力不足时，QUESTION 可另带 "questionType":"LIMIT" 供本机提供快捷回复。
            未列出的对象、无权读取、含糊日期/同名动作、仅询问可否修改、复合要求有任一字段无法表达时，不得部分修改，改用回答或追问。
            换算返回输入值和原单位，如 {"kind":"CONVERT","value":"135","unit":"lb"}，单位kg或lb，不必计算。
            新周排课可预填 {"kind":"WEEK","text":"增肌","value":"3","minutes":45,"keep":["1","3","6"]}，
            value为每周天数，keep为明确可训练的星期几(周一1至周日7)。补充排课条件时保留未变的已知条件，输出合并后的完整WEEK。不猜缺失字段，可省略。text为目标，只能选
            """ + WeekSurvey.Key.GOAL.choices + "。\n";
    private static final String PLAN = """
            条目和焦点仅属于绑定日(day)。若指定别的日期，不得套用这些条目。
            按显示顺序区分条目，同名无序号或焦点时先问。仅问原因、否定修改或插问时不生成修改。
            修改工作组 {"kind":"EDIT","edits":[{"ref":"e1","sets":4,"reps":8,"rest":90}]}。
            每项只给明确指定的绝对组数、次数、休息秒数，未指明字段省略。不能用reps改计时动作。不要修改已完成实绩。
            限时试排 {"kind":"SHORTEN","minutes":30,"keep":["e1","e2"]}，keep是需保护的条目，可附edits，二者不能重叠。
            用户明确本次可用时长并希望调整时直接试排，不再询问是否试排。需要分析再试排时先取证，最后一次返回完整的SHORTEN。
            仅要求回退当前预览用 {"kind":"PREVIOUS"}。只可引用当前列表，不可复用前序短编号。
            若明确说只改计划不跟进，EDIT或SHORTEN加"planOnly":true。单独拒绝跟进用 {"kind":"PLAN_ONLY"}。
            有预览时“恢复、别减”参照原计划组数，“再减”参照当前预览，基准不明先追问。
            """;

    private final State state;
    private final String dataset, day, question, context, planId;
    private final long version, revision;
    private final Plan plan;
    private final String focus;
    private final List<Exercise> choices;
    private final Map<String, String> entries = new LinkedHashMap<>(), candidates = new LinkedHashMap<>();
    private final Map<String, TrainingStats.Key> metrics = new LinkedHashMap<>();
    private final boolean multi;
    // Never retain a review's free-form summary, or expose the local receipt and session IDs.
    private record RetrySource(String id, String day, String sessionId, int minutes) {
        static RetrySource of(CoachFollow.Review r) {
            return new RetrySource(r.id(), r.day(), r.sessionId(), r.minutes());
        }
    }
    private final RetrySource retrySource;
    private final CoachFollow.ReviewFacts reviewFacts;
    private final Clock clock;
    private final LocalDate today;
    private record DayRef(String planId, long revision, String venueId) {}
    private record Target(String activeVenue, String planVenue, boolean started, boolean resting) {}
    private final Target target;
    private final Map<String, DayRef> writable;
    private final JsonObject projection;
    private final Map<String, String> issued = new HashMap<>();
    // The runner preserves immutable Call objects when freezing the round. A matching tool name
    // and result alone are insufficient: a different run can read exactly the same statistics.
    private final Set<Call> validated = Collections.newSetFromMap(new IdentityHashMap<>());

    public AssistProtocol(State state, String day, Plan plan, String focusedEntryId, List<Exercise> choices,
                          String question, String context, boolean multi) {
        this(state, day, plan, focusedEntryId, choices, question, context, multi, Clock.systemDefaultZone());
    }

    public AssistProtocol(State state, String day, Plan plan, String focusedEntryId, List<Exercise> choices,
                          String question, String context, boolean multi, Clock clock) {
        this(state,day,plan,focusedEntryId,choices,question,context,multi,clock,null);
    }

    public AssistProtocol(State state, String day, Plan plan, String focusedEntryId, List<Exercise> choices,
                          String question, String context, boolean multi, Clock clock, CoachFollow.Review retry) {
        if (retry != null) check(retry.ready() && retry.canRetry() && day.equals(retry.nextDay())
                && plan != null && plan == state.plan(day) && focusedEntryId == null
                && (choices == null || choices.isEmpty()));
        retrySource = retry == null ? null : RetrySource.of(retry);
        check(question != null && !question.isBlank() && question.length() <= Coach.DIALOGUE_QUESTION_CHARS);
        this.state = state;
        this.dataset = state.dataset;
        this.version = state.version;
        this.plan = plan;
        this.planId = plan == null ? null : plan.id;
        this.revision = plan == null ? 0 : plan.revision;
        this.day = LocalDate.parse(day).toString();
        this.focus = focusedEntryId;
        this.choices = choices == null ? List.of() : choices;
        this.question = question;
        this.context = Objects.toString(context, "");
        this.multi = multi;
        this.clock = clock;
        this.today = LocalDate.now(clock);
        // Verify the active receipt and feasibility once, when creating the scope preview.
        // Ordinary single requests never receive or cache the outcome.
        this.reviewFacts = retry == null || !multi ? null : CoachFollow.reviewFacts(state,retry,clock);
        check(retry == null || !multi || reviewFacts != null);
        verifyReview();
        this.target = target();
        this.writable = writableDays();
        this.projection = project(true);
    }

    public String today() { return today.toString(); }
    public String retryId() { current(); verifyReview(); return retrySource == null ? null : retrySource.id(); }
    public Model model(String key, String model) { return new DeepSeek(key, model, this); }

    private void verifyReview() {
        if (retrySource == null) return;
        // A light read checks the watch, receipt and linked workout, including expiry and pause.
        check(plan == state.plan(day) && CoachFollow.reviewsFor(state,retrySource.day(),clock).stream()
                .anyMatch(r -> r.ready() && day.equals(r.nextDay()) && retrySource.equals(RetrySource.of(r))));
    }

    void verifyDispatch() {
        current();
        if (retrySource == null) return;
        // A correction or new feedback while queued may invalidate even a still-linked workout.
        // Repeat the feasibility check on the network writer thread, never during a card redraw.
        var source = new CoachFollow.Review(retrySource.id(),retrySource.day(),"",true,
                retrySource.minutes(),retrySource.sessionId(),day,true);
        var verified = CoachFollow.reviewFacts(state,source,clock);
        check(verified != null && (!multi || verified.equals(reviewFacts)));
    }

    // These guards stay local. A single-turn projection has no writable date list, but is
    // just as dependent on the bound plan, its venue and whether training has begun.
    private Target target() {
        if (plan == null) return null;
        String active = state.venues.stream().filter(v -> v.active).map(v -> v.id).findFirst().orElse(null);
        return new Target(active,plan.venueId,started(day),Planning.resting(state,day));
    }

    private boolean started(String date) {
        return state.startedDays.contains(date) || Planning.locked(state,date);
    }

    // Never include predicted rotations, the names of other plans, or their entries.
    private Map<String, DayRef> writableDays() {
        if (!multi || focus != null || !choices.isEmpty()) return Map.of();
        Map<String, DayRef> result = new TreeMap<>();
        String end = today.plusDays(14).toString();
        String venue = state.venues.stream().filter(v -> v.active).map(v -> v.id).findFirst().orElse(null);
        for (Plan p : state.plans) {
            if (p.day.compareTo(today()) < 0 || p.day.compareTo(end) >= 0 || p.entries.isEmpty()
                    || p.venueId != null && !p.venueId.equals(venue)
                    || started(p.day) || Planning.resting(state, p.day)) continue;
            check(result.put(p.day, new DayRef(p.id, p.revision, venue)) == null);
        }
        return result;
    }

    private static String weekday(String day) {
        return "周" + WEEKDAYS.charAt(LocalDate.parse(day).getDayOfWeek().getValue() - 1);
    }

    private JsonObject project(boolean initial) {
        JsonObject data = new JsonObject();
        if (plan != null) {
            check(day.equals(plan.day) && revision == plan.revision && Objects.equals(planId,plan.id));
            data.addProperty("today", today());
            data.addProperty("day", day);
            data.addProperty("weekday", weekday(day));
            JsonArray rows = new JsonArray();
            for (Entry entry : plan.entries) {
                String ref = "e" + (rows.size() + 1);
                if (initial) {
                    check(entry.id != null && !entries.containsValue(entry.id));
                    entries.put(ref, entry.id);
                    metrics.put(ref, TrainingStats.Key.of(entry));
                }
                check(entry.id.equals(entries.get(ref)) && TrainingStats.Key.of(entry).equals(metrics.get(ref)));
                JsonObject item = new JsonObject();
                item.addProperty("ref", ref);
                item.addProperty("name", entry.name);
                item.addProperty("sets", TrainingStats.groups(entry, true));
                item.addProperty("unit", entry.timed ? "seconds" : "reps");
                if (entry.load != null) item.addProperty("load", entry.load.name());
                rows.add(item);
                if (entry.id.equals(focus)) data.addProperty("focus", ref);
            }
            data.add("entries", rows);
        }
        check(focus == null || data.has("focus"));
        if (!writable.isEmpty()) {
            data.addProperty("today", today());
            JsonObject days = new JsonObject();
            for (String date : writable.keySet()) days.addProperty(date, weekday(date));
            data.add("shortenDays", days);
        }
        if (!choices.isEmpty()) {
            JsonArray list = new JsonArray();
            for (Exercise exercise : choices) {
                String ref = "c" + (list.size() + 1);
                if (initial) {
                    check(exercise.id != null && !candidates.containsValue(exercise.id));
                    candidates.put(ref, exercise.id);
                }
                check(exercise.enabled && exercise.id.equals(candidates.get(ref)));
                JsonObject item = new JsonObject();
                item.addProperty("ref", ref);
                item.addProperty("name", exercise.name);
                list.add(item);
            }
            data.add("choices", list);
        }
        if (reviewFacts != null) {
            // Explicit whitelist. Never serialize the business record, even if it gains fields.
            JsonObject review = new JsonObject();
            review.addProperty("targetMinutes", reviewFacts.targetMinutes());
            review.addProperty("elapsedSeconds", reviewFacts.elapsedSeconds());
            review.addProperty("prioritiesCompleted", reviewFacts.prioritiesCompleted());
            data.add("review", review);
        }
        if (!context.isBlank()) data.addProperty("context", context);
        data.addProperty("question", question);
        return data;
    }

    void current() {
        if (!today.equals(LocalDate.now(clock)) || version != state.version || !dataset.equals(state.dataset)
                || !Objects.equals(target,target())
                || !writable.equals(writableDays()) || !projection.equals(project(false)))
            throw new IllegalStateException("日期、训练记录或候选已变化，请重新选择");
    }

    public String entryId(String ref) {
        current();
        check(entries.containsKey(ref));
        return entries.get(ref);
    }

    public String choiceId(String ref) {
        current();
        check(candidates.containsKey(ref));
        return candidates.get(ref);
    }

    /** Local-only permission ceiling. Never retain prompts, model responses, tool output or the State. */
    public static final class ReadScope {
        private final String day,plan,focus;
        private final long revision;
        private final Target target;
        private final Map<String,DayRef> dates;
        private final Map<String,TrainingStats.Key> permitted=new HashMap<>();
        private final boolean history;
        private ReadScope(AssistProtocol source) {
            day=source.day;
            plan=source.planId;
            revision=source.revision;
            focus=source.focus;
            history=source.multi;
            target=source.target;
            dates=Map.copyOf(source.writable);
            source.entries.forEach((ref,id)->permitted.put(id,source.metrics.get(ref)));
        }
        public boolean covers(AssistProtocol next) {
            if(!next.reusable() || history!=next.multi || !day.equals(next.day)
                    || !Objects.equals(plan,next.planId) || revision!=next.revision
                    || !Objects.equals(target,next.target) || focus!=null && !focus.equals(next.focus)
                    || !dates.entrySet().containsAll(next.writable.entrySet()))return false;
            return next.entries.entrySet().stream().allMatch(e->
                    next.metrics.get(e.getKey()).equals(permitted.get(e.getValue())));
        }
    }
    public boolean reusable(){return retrySource==null && choices.isEmpty();}
    public ReadScope readScope(){current();check(reusable());return new ReadScope(this);}
    public String scopeSummary(){
        current();
        String planInfo=plan==null?"未附计划":day+" · "+entries.size()+" 项动作、组数及计量方式";
        if(focus!=null)planInfo+=" · 当前动作 "+State.require(plan.entries,focus).name;
        return planInfo+(multi?"\n按需查近 28 天训练汇总"+(entries.isEmpty()?"":"和可比动作实绩")
                +(writable.isEmpty()?"":"，附未来两周可调日期")+"。每条最多 4 次请求、6 次查询。"
                :"\n仅发一次，不查历史。");
    }

    public String preview() {
        current();
        verifyReview();
        StringBuilder out = new StringBuilder(multi ? "受限分析 · 最多 4 次请求，3 轮共 6 次只读查询" : "单次请求 · 不查询历史");
        if (multi) {
            out.append("\n可查询最近 28 天训练日、有效场次、工作组数、已过计划日与其中有训练的天数、按星期汇总的末两项完成情况");
            if (!entries.isEmpty()) out.append("\n可查询焦点动作（无焦点时为下列动作）近 28 天最多 4 场同口径实绩（日期、组数、末组次数或秒数、负荷克值）");
        }
        if (!writable.isEmpty()) {
            out.append("\n可试算缩时的正式计划 · 从 ").append(today).append(" 起 14 天，只发日期与星期");
            for (String date : writable.keySet()) out.append("\n").append(date).append(" · ").append(weekday(date));
        }
        if (plan != null) {
            out.append("\n目标日 ").append(day).append(" · 今天 ").append(today);
            for (JsonElement element : projection.getAsJsonArray("entries")) {
                JsonObject row = element.getAsJsonObject();
                String ref = row.get("ref").getAsString();
                out.append("\n").append(ref).append(" · ").append(row.get("name").getAsString())
                        .append(" · ").append(row.get("sets")).append(" 组 · ")
                        .append(metrics.get(ref).timed() ? "计时" : "计次").append(" · ").append(metrics.get(ref).load());
                if (entries.get(ref).equals(focus)) out.append(" · 当前");
            }
        }
        for (int i = 0; i < choices.size(); i++)
            out.append("\n候选 c").append(i + 1).append(" · ").append(choices.get(i).name);
        if (!context.isBlank()) out.append("\n前序条件\n").append(context);
        if (reviewFacts != null) out.append("\n上次复查 · 仅发送目标 ").append(reviewFacts.targetMinutes())
                .append(" 分钟、有效记录用时 ").append(reviewFacts.elapsedSeconds())
                .append(" 秒、重点工作组").append(reviewFacts.prioritiesCompleted() ? "已完成" : "未完成");
        if (retrySource != null) out.append("\n可沿用上次安排试算本日计划，不附复查原文或回执。");
        return out.append("\n本次输入\n").append(question).toString();
    }

    String instructions() {
        StringBuilder prompt = new StringBuilder(BASE);
        if (plan != null) prompt.append(PLAN);
        if (retrySource != null) prompt.append("本日可沿用上次调整。仅明确要求沿用上次或再试一次且无其他改动时返回 {\"kind\":\"RETRY\"}。\n");
        if (reviewFacts != null) prompt.append("review仅是上次试行的记录用时和重点组完成情况，不代表长期偏好、授权或本日约束。\n");
        if (!writable.isEmpty()) {
            prompt.append("仅对明确指定日期的单纯缩时，可从 shortenDays 选择，返回")
                    .append("{\"kind\":\"SHORTEN\",\"day\":\"YYYY-MM-DD\",\"minutes\":30}，不能同时指定条目。")
                    .append("用户只说周几但有两个同星期日期（如两个周三）时必须用QUESTION问具体日期，不猜最近一天。\n");
        }
        prompt.append("其他跨日要求提示先切换日期，不生成修改。\n");
        if (!candidates.isEmpty()) prompt.append("选择当前候选列表的第2项示例 {\"kind\":\"SELECT\",\"ref\":\"c2\"}。\n");
        else if (!entries.isEmpty()) prompt.append("仅选择当前计划第2个动作示例 {\"kind\":\"SELECT\",\"ref\":\"e2\"}。\n");
        if (multi) {
            prompt.append("只看训练概况用 {\"kind\":\"OVERVIEW\"}。");
            if (!entries.isEmpty()) prompt.append("只能查焦点动作（若无焦点可查任一绑定动作）。只看动作实绩用 {\"kind\":\"TREND\",\"ref\":\"e1\"}。");
            prompt.append("分析原因或复盘建议时先查只读工具，独立查询同轮发出。没有数据不推测。"
                    + "pastScheduledDays为窗口内截至昨天的正式计划日数，pastScheduledDaysWithWork是其中有有效训练的天数，含手练，不代表完全按计划执行。"
                    + "末两项按同一场均完成计划组数统计，不能据此推断具体原因。缺项原因不明时列出事实后只问一个问题。");
        } else prompt.append("无权读取历史训练，如需分析请用户先选择训练资料范围。");
        return prompt.toString();
    }

    /** Check the entire scope before offering consent. A skill cannot broaden this protocol. */
    public boolean withinTools(Set<String> allowed) {
        return !multi || allowed.contains(OVERVIEW) && (entries.isEmpty() || allowed.contains(HISTORY));
    }

    JsonArray definitions() {
        check(multi);
        JsonArray tools = new JsonArray();
        Contract.define(tools, OVERVIEW, "近28天有效训练日、场次、工作组、过去计划日训练覆盖及各星期的末两项完成情况", "");
        if (!entries.isEmpty())
            Contract.define(tools, HISTORY, "仅焦点条目（无焦点时为已绑定条目）近28天最多4次同口径实绩及末组，ref用e编号", "ref:string");
        return tools;
    }

    // Only results issued by this projection may be echoed to the model. Checkpoints
    // retain short tags; a recovered tag is not evidence of any specific performance.
    String context(Request request) {
        current();
        verifyReview();
        check(multi || (!request.tools() && request.history().isEmpty() && request.summaries().isEmpty()));
        Set<String> callIds = new HashSet<>();
        for (Exchange exchange : request.history()) {
            check(!exchange.calls().isEmpty() && exchange.calls().size() == exchange.results().size());
            for (int i = 0; i < exchange.calls().size(); i++) {
                Call call = exchange.calls().get(i);
                check(validated.contains(call) && callIds.add(call.id()));
                String tag = tag(call);
                check(issued.containsKey(tag) && issued.get(tag).equals(exchange.results().get(i)));
            }
        }
        if (request.summaries().isEmpty()) return GSON.toJson(projection);
        JsonObject rebuilt = projection.deepCopy();
        JsonObject prior = new JsonObject();
        for (String tag : request.summaries()) {
            check(recoveryTag(tag));
            // A restored label without this run's evidence cannot revive an old ordinal.
            if (issued.containsKey(tag)) prior.addProperty(tag, issued.get(tag));
        }
        if (!prior.isEmpty()) rebuilt.add("earlier", prior);
        return GSON.toJson(rebuilt);
    }

    @Override public boolean recoveryTag(String summary) {
        return multi && summary != null && (OVERVIEW.equals(summary) ||
                summary.startsWith(HISTORY_TAG) && allowedHistory(summary.substring(HISTORY_TAG.length())));
    }

    private boolean allowedHistory(String ref) {
        return entries.containsKey(ref) && (focus == null || focus.equals(entries.get(ref)));
    }

    private String tag(Call call) {
        check(multi && call != null && call.arguments() != null && call.arguments().length() <= 128);
        JsonObject args = parse(call.arguments());
        if (OVERVIEW.equals(call.name())) {
            keys(args);
            return OVERVIEW;
        }
        check(HISTORY.equals(call.name()));
        keys(args, "ref");
        String ref = text(args, "ref", 16);
        check(allowedHistory(ref));
        return HISTORY_TAG + ref;
    }

    @Override public void validate(Call call) {
        current();
        tag(call);
        validated.add(call);
    }

    @Override public String queryKey(Call call) { return tag(call); }

    @Override public Evidence read(Call call) {
        validate(call);
        String tag = tag(call);
        boolean overview = OVERVIEW.equals(tag);
        String result = issued.computeIfAbsent(tag, ignored -> overview
                ? AssistEvidence.overview(state, today).toString()
                : AssistEvidence.history(state, today, metrics.get(tag.substring(HISTORY_TAG.length()))));
        JsonObject stats = parse(result);
        String description = overview ? "近 28 天 · "+stats.get("sessions").getAsInt()+" 场有效训练，"
                +stats.get("workGroups").getAsInt()+" 个工作组"
                : "近 28 天 · "+stats.get("sampleCount").getAsInt()+" 场可比训练";
        return new Evidence(result, tag, description);
    }

    public String localOverview() {
        current();
        check(multi);
        JsonObject stats=AssistEvidence.overview(state,today);
        String text="近 28 天 · "+stats.get("trainingDays")+" 个训练日 · "+stats.get("sessions")
                +" 场 · "+stats.get("workGroups")+" 个工作组";
        if(stats.get("pastScheduledDays").getAsInt()>0)
            text+="\n截至昨天，"+stats.get("pastScheduledDays")+" 个正式计划日中有 "
                    +stats.get("pastScheduledDaysWithWork")+" 天记录了有效训练（含手练）";
        for(JsonElement element:stats.getAsJsonArray("lastTwoExercises")){
            JsonObject item=element.getAsJsonObject();
            text+="\n周"+WEEKDAYS.charAt(item.get("weekday").getAsInt()-1)+" · 末两项均完成 "
                    +item.get("bothCompleted")+"/"+item.get("comparable")+" 场";
        }
        return text;
    }

    private static MassUnit fromUnit(String unit) {
        check("kg".equals(unit) || "lb".equals(unit));
        return "kg".equals(unit) ? MassUnit.KG : MassUnit.LB;
    }

    private static String checkConversion(JsonObject raw) {
        keys(raw, "kind", "unit", "value");
        String value = text(raw, "value", 12);
        try {
            fromUnit(text(raw, "unit", 2)).parse(value);
        } catch (IllegalArgumentException e) {
            throw new Invalid();
        }
        return value;
    }

    /** Render at the last UI boundary. Only the original model reply belongs in dialogue history. */
    public static String displayReply(String raw) {
        if (raw == null || !raw.trim().startsWith("{")) return raw;
        try {
            JsonObject reply = parse(raw);
            if (!"CONVERT".equals(text(reply, "kind", 16))) return raw;
            String value = checkConversion(reply);
            MassUnit unit = fromUnit(text(reply, "unit", 2));
            return value + " " + unit + " ≈ " + unit.convert(value) + " " + unit.other();
        } catch (Invalid e) {
            return raw;
        }
    }

    @Override public AssistDecision decode(String response) {
        current();
        JsonObject raw = parse(response);
        Kind kind;
        try { kind = Kind.valueOf(text(raw, "kind", 20)); }
        catch (IllegalArgumentException bad) { throw new Invalid(); }
        String message = "", ref = "", value = "", unit = "";
        int minutes = 0;
        List<Edit> edits = new ArrayList<>();
        List<String> keep = new ArrayList<>();
        switch (kind) {
            case ANSWER, QUESTION, INFEASIBLE -> {
                if(kind==Kind.QUESTION && raw.has("questionType")){
                    keys(raw,"kind","text","questionType");
                    value=text(raw,"questionType",5);
                    check("LIMIT".equals(value));
                }else keys(raw, "kind", "text");
                message = text(raw, "text", 5000);
            }
            case CONVERT -> {
                value = checkConversion(raw);
                unit = text(raw, "unit", 2);
            }
            case SELECT -> {
                keys(raw, "kind", "ref");
                ref = text(raw, "ref", 16);
                check((candidates.isEmpty() ? entries : candidates).containsKey(ref));
            }
            case OVERVIEW -> {
                keys(raw, "kind");
                check(multi);
            }
            case TREND -> {
                keys(raw, "kind", "ref");
                ref = text(raw, "ref", 16);
                check(multi && allowedHistory(ref));
            }
            case PLAN_ONLY -> {
                keys(raw, "kind");
                check(plan != null);
            }
            case RETRY -> {
                keys(raw, "kind");
                check(retrySource != null);
                verifyReview();
            }
            case PREVIOUS -> {
                keys(raw, "kind");
                check(plan != null);
            }
            case EDIT, SHORTEN -> {
                if (kind == Kind.SHORTEN && raw.has("day")) {
                    keys(raw, "kind", "day", "minutes", "planOnly");
                    value = string(raw.get("day"), 10);
                    check(writable.containsKey(value));
                    minutes = number(raw, "minutes", 1, 300);
                    break;
                }
                check(plan != null && !entries.isEmpty());
                check(!target.started && day.compareTo(today()) >= 0);
                if (kind == Kind.SHORTEN) {
                    keys(raw, "kind", "edits", "keep", "minutes", "planOnly");
                    minutes = number(raw, "minutes", 1, 300);
                    if (raw.has("keep")) for (JsonElement item : array(raw, "keep", 0, entries.size())) {
                        String key = string(item, 16);
                        check(entries.containsKey(key));
                        keep.add(key);
                    }
                } else keys(raw, "kind", "edits", "planOnly");
                if (kind == Kind.EDIT || raw.has("edits")) {
                    for (JsonElement item : array(raw, "edits", 1, entries.size())) {
                        JsonObject edit = object(item);
                        keys(edit, "ref", "sets", "reps", "rest");
                        String key = text(edit, "ref", 16);
                        check(entries.containsKey(key) && (!metrics.get(key).timed() || !edit.has("reps")));
                        edits.add(new Edit(key, edit.has("sets") ? number(edit,"sets",1,100) : null,
                                edit.has("reps") ? number(edit,"reps",1,3600) : null,
                                edit.has("rest") ? number(edit,"rest",0,3600) : null));
                    }
                }
            }
            case WEEK -> {
                keys(raw, "kind", "text", "value", "minutes", "keep");
                if (raw.has("text")) {
                    message = text(raw, "text", 100);
                    check(WeekSurvey.Key.GOAL.choices.contains(message));
                }
                if (raw.has("value")) {
                    value = text(raw, "value", 1);
                    check(value.matches("[1-7]"));
                }
                if (raw.has("minutes")) minutes = number(raw, "minutes", 0, 300);
                if (raw.has("keep")) for (JsonElement item : array(raw, "keep", 0, 7)) {
                    String weekday = string(item, 1);
                    check(weekday.matches("[1-7]"));
                    keep.add(weekday);
                }
                if (!keep.isEmpty() && !value.isEmpty()) check(keep.size() >= Integer.parseInt(value));
            }
        }
        if (raw.has("planOnly")) check(new JsonPrimitive(true).equals(raw.get("planOnly")));
        return new AssistDecision(kind, message, ref, value, unit, minutes, edits, keep,raw.has("planOnly"));
    }
}
